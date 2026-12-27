#version 330 core

const int SOLID = 0;
const int TEXTURE = 1;
const int INTENSITY = 2;
const int LINE = 3;
const int ARC = 4;
const int ROUND_RECT = 5;
const int VECTOR = 6;
const float TAU = 6.28318530718;

uniform sampler2D uTex0;
uniform sampler2D uTex1;
uniform sampler2D uTex2;
uniform sampler2D uTex3;
uniform sampler2D uTex4;
uniform sampler2D uTex5;
uniform sampler2D uTex6;
uniform sampler2D uTex7;
uniform bool uInvert;

in vec2 vUv;
in vec4 vColor;
in vec4 vParam;
flat in ivec2 vKind;

out vec4 fragColor;

vec4 sampleSlot(int slot, vec2 uv, vec2 dx, vec2 dy) {
    if (slot == 0) return textureGrad(uTex0, uv, dx, dy);
    if (slot == 1) return textureGrad(uTex1, uv, dx, dy);
    if (slot == 2) return textureGrad(uTex2, uv, dx, dy);
    if (slot == 3) return textureGrad(uTex3, uv, dx, dy);
    if (slot == 4) return textureGrad(uTex4, uv, dx, dy);
    if (slot == 5) return textureGrad(uTex5, uv, dx, dy);
    if (slot == 6) return textureGrad(uTex6, uv, dx, dy);
    return textureGrad(uTex7, uv, dx, dy);
}

ivec2 sizeSlot(int slot) {
    if (slot == 0) return textureSize(uTex0, 0);
    if (slot == 1) return textureSize(uTex1, 0);
    if (slot == 2) return textureSize(uTex2, 0);
    if (slot == 3) return textureSize(uTex3, 0);
    if (slot == 4) return textureSize(uTex4, 0);
    if (slot == 5) return textureSize(uTex5, 0);
    if (slot == 6) return textureSize(uTex6, 0);
    return textureSize(uTex7, 0);
}

vec4 fetchSlot(int slot, ivec2 p) {
    if (slot == 0) return texelFetch(uTex0, p, 0);
    if (slot == 1) return texelFetch(uTex1, p, 0);
    if (slot == 2) return texelFetch(uTex2, p, 0);
    if (slot == 3) return texelFetch(uTex3, p, 0);
    if (slot == 4) return texelFetch(uTex4, p, 0);
    if (slot == 5) return texelFetch(uTex5, p, 0);
    if (slot == 6) return texelFetch(uTex6, p, 0);
    return texelFetch(uTex7, p, 0);
}

// Sharp bilinear: texel edges blend over one screen pixel => == nearest at integer scale, even columns at fractional.
vec4 samplePixelated(int slot, vec2 uv) {
    ivec2 size = sizeSlot(slot);
    vec2 t = uv * vec2(size) - 0.5;
    vec2 base = floor(t);
    vec2 f = clamp((t - base - 0.5) / max(fwidth(t), vec2(1e-4)) + 0.5, 0.0, 1.0);
    ivec2 p0 = clamp(ivec2(base), ivec2(0), size - 1);
    ivec2 p1 = clamp(ivec2(base) + 1, ivec2(0), size - 1);
    vec4 top = mix(fetchSlot(slot, p0), fetchSlot(slot, ivec2(p1.x, p0.y)), f.x);
    vec4 bottom = mix(fetchSlot(slot, ivec2(p0.x, p1.y)), fetchSlot(slot, p1), f.x);
    return mix(top, bottom, f.y);
}

float cover(float d, float pixel) {
    return clamp(0.5 - d / max(pixel, 1e-6), 0.0, 1.0);
}

// Slug algorithm (Eric Lengyel, MIT, https://github.com/EricLengyel/Slug): ported from SlugPixelShader.hlsl.
// Curve + band data in one RGBA32F texture addressed linearly, 4096 texels wide.
int slugIndex(float hi, float lo) {
    return int(hi + 0.5) * 4096 + int(lo + 0.5);
}

vec4 slugTexel(int slot, int i) {
    return texelFetch(uTex7, ivec2(i & 4095, i >> 12), 0);
}

uint slugRootCode(float y1, float y2, float y3) {
    uint i1 = floatBitsToUint(y1) >> 31u;
    uint i2 = floatBitsToUint(y2) >> 30u;
    uint i3 = floatBitsToUint(y3) >> 29u;
    uint shift = (i2 & 2u) | (i1 & ~2u);
    shift = (i3 & 4u) | (shift & ~4u);
    return (0x2E74u >> shift) & 0x0101u;
}

vec2 slugSolveHoriz(vec4 p12, vec2 p3) {
    vec2 a = p12.xy - p12.zw * 2.0 + p3;
    vec2 b = p12.xy - p12.zw;
    float ra = 1.0 / a.y;
    float rb = 0.5 / b.y;
    float d = sqrt(max(b.y * b.y - a.y * p12.y, 0.0));
    float t1 = (b.y - d) * ra;
    float t2 = (b.y + d) * ra;
    if (abs(a.y) < 1.0 / 65536.0) t1 = t2 = p12.y * rb;
    return vec2((a.x * t1 - b.x * 2.0) * t1 + p12.x, (a.x * t2 - b.x * 2.0) * t2 + p12.x);
}

vec2 slugSolveVert(vec4 p12, vec2 p3) {
    vec2 a = p12.xy - p12.zw * 2.0 + p3;
    vec2 b = p12.xy - p12.zw;
    float ra = 1.0 / a.x;
    float rb = 0.5 / b.x;
    float d = sqrt(max(b.x * b.x - a.x * p12.x, 0.0));
    float t1 = (b.x - d) * ra;
    float t2 = (b.x + d) * ra;
    if (abs(a.x) < 1.0 / 65536.0) t1 = t2 = p12.x * rb;
    return vec2((a.y * t1 - b.y * 2.0) * t1 + p12.y, (a.y * t2 - b.y * 2.0) * t2 + p12.y);
}

float slugCoverageAt(int slot, vec2 coord, vec2 pixelsPerEm, vec4 bandT, int bandMaxX, int bandMaxY, int bandBase, bool evenOdd) {
    ivec2 bandIndex = clamp(ivec2(coord * bandT.xy + bandT.zw), ivec2(0), ivec2(bandMaxX, bandMaxY));

    float xcov = 0.0;
    float xwgt = 0.0;
    vec4 hb = slugTexel(slot, bandBase + bandIndex.y);
    int hList = bandBase + slugIndex(hb.y, hb.z);
    for (int k = 0; k < int(hb.x + 0.5); k++) {
        int curve = hList + k * 2;
        vec4 p12 = slugTexel(slot, curve) - vec4(coord, coord);
        vec2 p3 = slugTexel(slot, curve + 1).xy - coord;
        if (max(max(p12.x, p12.z), p3.x) * pixelsPerEm.x < -0.5) break;
        uint code = slugRootCode(p12.y, p12.w, p3.y);
        if (code != 0u) {
            vec2 r = slugSolveHoriz(p12, p3) * pixelsPerEm.x;
            if ((code & 1u) != 0u) {
                xcov += clamp(r.x + 0.5, 0.0, 1.0);
                xwgt = max(xwgt, clamp(1.0 - abs(r.x) * 2.0, 0.0, 1.0));
            }
            if (code > 1u) {
                xcov -= clamp(r.y + 0.5, 0.0, 1.0);
                xwgt = max(xwgt, clamp(1.0 - abs(r.y) * 2.0, 0.0, 1.0));
            }
        }
    }

    float ycov = 0.0;
    float ywgt = 0.0;
    vec4 vb = slugTexel(slot, bandBase + bandMaxY + 1 + bandIndex.x);
    int vList = bandBase + slugIndex(vb.y, vb.z);
    for (int k = 0; k < int(vb.x + 0.5); k++) {
        int curve = vList + k * 2;
        vec4 p12 = slugTexel(slot, curve) - vec4(coord, coord);
        vec2 p3 = slugTexel(slot, curve + 1).xy - coord;
        if (max(max(p12.y, p12.w), p3.y) * pixelsPerEm.y < -0.5) break;
        uint code = slugRootCode(p12.x, p12.z, p3.x);
        if (code != 0u) {
            vec2 r = slugSolveVert(p12, p3) * pixelsPerEm.y;
            if ((code & 1u) != 0u) {
                ycov -= clamp(r.x + 0.5, 0.0, 1.0);
                ywgt = max(ywgt, clamp(1.0 - abs(r.x) * 2.0, 0.0, 1.0));
            }
            if (code > 1u) {
                ycov += clamp(r.y + 0.5, 0.0, 1.0);
                ywgt = max(ywgt, clamp(1.0 - abs(r.y) * 2.0, 0.0, 1.0));
            }
        }
    }

    float c = max(abs(xcov * xwgt + ycov * ywgt) / max(xwgt + ywgt, 1.0 / 65536.0), min(abs(xcov), abs(ycov)));
    return evenOdd ? 1.0 - abs(1.0 - fract(c * 0.5) * 2.0) : clamp(c, 0.0, 1.0);
}

// Axis-aligned footprints: one Slug evaluation. Rotated / skewed (document axes off the screen axes): rays still run along
// the document axes, so a 2x2 subpixel grid at half-pixel windows replaces the single full-pixel window.
float slugCoverage(int slot, vec2 coord, vec4 bandT, int bandMaxX, int bandMaxY, int bandBase, bool evenOdd) {
    vec2 dx = dFdx(coord);
    vec2 dy = dFdy(coord);
    vec2 pixelsPerEm = 1.0 / max(abs(dx) + abs(dy), vec2(1e-9));
    float diagonal = abs(dx.x) + abs(dy.y);
    float skew = abs(dx.y) + abs(dy.x);
    if (skew < 0.1 * diagonal) {
        return slugCoverageAt(slot, coord, pixelsPerEm, bandT, bandMaxX, bandMaxY, bandBase, evenOdd);
    }
    vec2 fine = pixelsPerEm * 2.0;
    float sum = 0.0;
    sum += slugCoverageAt(slot, coord + 0.25 * (dx + dy), fine, bandT, bandMaxX, bandMaxY, bandBase, evenOdd);
    sum += slugCoverageAt(slot, coord + 0.25 * (dx - dy), fine, bandT, bandMaxX, bandMaxY, bandBase, evenOdd);
    sum += slugCoverageAt(slot, coord - 0.25 * (dx - dy), fine, bandT, bandMaxX, bandMaxY, bandBase, evenOdd);
    sum += slugCoverageAt(slot, coord - 0.25 * (dx + dy), fine, bandT, bandMaxX, bandMaxY, bandBase, evenOdd);
    return 0.25 * sum;
}

void main() {
    vec2 dx = dFdx(vUv);
    vec2 dy = dFdy(vUv);
    float pixel = 0.5 * (length(dx) + length(dy));
    int mode = vKind.x;

    vec4 color = vColor;
    if (mode == TEXTURE) {
        color *= vParam.x > 0.0 ? samplePixelated(vKind.y, vUv) : sampleSlot(vKind.y, vUv, dx, dy);
    } else if (mode == INTENSITY) {
        color *= (vParam.x > 0.0 ? samplePixelated(vKind.y, vUv) : sampleSlot(vKind.y, vUv, dx, dy)).rrrr;
    } else if (mode == LINE) {
        vec2 q = abs(vUv) - vParam.xy;
        color.a *= cover(max(q.x, q.y), pixel);
    } else if (mode == ARC) {
        float r = length(vUv);
        float d = max(r - vParam.x, vParam.y - r);
        if (vParam.w < TAU) {
            float a = mod(atan(vUv.y, vUv.x) - vParam.z, TAU);
            float edge = a <= vParam.w ? -min(a, vParam.w - a) : min(a - vParam.w, TAU - a);
            d = max(d, edge * max(r, pixel));
        }
        color.a *= cover(d, pixel);
    } else if (mode == ROUND_RECT) {
        vec2 q = abs(vUv) - vParam.xy + vParam.z;
        float d = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - vParam.z;
        if (vParam.w > 0.0) {
            d = abs(d + 0.5 * vParam.w) - 0.5 * vParam.w;
        }
        color.a *= cover(d, pixel);
    } else if (mode == VECTOR) {
        int slot = vKind.y;
        int base = int(vParam.x + 0.5);
        vec4 bandT = slugTexel(slot, base);
        vec4 info = slugTexel(slot, base + 1);
        vec4 g0 = slugTexel(slot, base + 2);
        vec4 g1 = slugTexel(slot, base + 3);
        bool evenOdd = g1.w > 7.5;
        float coverage = slugCoverage(slot, vUv * slugTexel(slot, base + 4).z, bandT, int(info.x + 0.5), int(info.y + 0.5), slugIndex(info.z, info.w), evenOdd);
        if (g0.w > -0.5) {
            float mode = g1.w - (evenOdd ? 8.0 : 0.0);
            bool radial = mode > 3.5;
            float spread = mode - (radial ? 4.0 : 0.0);
            vec2 g = vec2(g0.x * vUv.x + g0.y * vUv.y + g0.z, g1.x * vUv.x + g1.y * vUv.y + g1.z);
            float t = g.x;
            if (radial) {
                vec2 f = slugTexel(slot, base + 4).xy;
                vec2 d = g - f;
                float a = dot(d, d);
                float b = dot(f, d);
                float k = (-b + sqrt(max(b * b - a * (dot(f, f) - 1.0), 0.0))) / max(a, 1e-12);
                t = a < 1e-12 ? 0.0 : 1.0 / k;
            }
            if (spread > 1.5) {
                t = fract(t);
            } else if (spread > 0.5) {
                t = 1.0 - abs(1.0 - mod(t, 2.0));
            } else {
                t = clamp(t, 0.0, 1.0);
            }
            float x = t * 255.0;
            int i0 = int(floor(x));
            int row = int(g0.w + 0.5) * 256;
            color *= mix(slugTexel(slot, row + i0), slugTexel(slot, row + min(i0 + 1, 255)), x - float(i0));
        }
        color.a *= coverage;
    }
    if (color.a <= 0.0) {
        discard;
    }
    fragColor = uInvert ? vec4(color.a) : color;
}
