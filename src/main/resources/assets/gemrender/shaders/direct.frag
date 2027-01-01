uniform sampler2D _gr_atlas;
uniform sampler2D _gr_lightmap;
uniform sampler2D _gr_overlayTex;

uniform vec3 _gr_light0;
uniform vec3 _gr_light1;

#ifdef GR_MULTI
// Array 0 => the atlas unit (texture not in a GemRender array).
flat in int _gr_array;
flat in float _gr_layer;
flat in float _gr_cutoff;
flat in int _gr_sheetBands;
uniform sampler2DArray _gr_arrays[16];

// Constant indices: valid whether or not the array index is dynamically uniform.
vec4 _gr_sampleAtlas(vec2 uv) {
    vec3 at = vec3(uv, _gr_layer);
    switch (_gr_array) {
        case 1: return texture(_gr_arrays[0], at);
        case 2: return texture(_gr_arrays[1], at);
        case 3: return texture(_gr_arrays[2], at);
        case 4: return texture(_gr_arrays[3], at);
        case 5: return texture(_gr_arrays[4], at);
        case 6: return texture(_gr_arrays[5], at);
        case 7: return texture(_gr_arrays[6], at);
        case 8: return texture(_gr_arrays[7], at);
        case 9: return texture(_gr_arrays[8], at);
        case 10: return texture(_gr_arrays[9], at);
        case 11: return texture(_gr_arrays[10], at);
        case 12: return texture(_gr_arrays[11], at);
        case 13: return texture(_gr_arrays[12], at);
        case 14: return texture(_gr_arrays[13], at);
        case 15: return texture(_gr_arrays[14], at);
        case 16: return texture(_gr_arrays[15], at);
        default: return texture(_gr_atlas, uv);
    }
}
#define GR_ATLAS(uv) _gr_sampleAtlas(uv)
#define GR_CUTOFF _gr_cutoff
#define GR_BANDS _gr_sheetBands
#else
uniform float _gr_alphaCutoff;
uniform int _gr_bands;
#define GR_ATLAS(uv) texture(_gr_atlas, uv)
#define GR_CUTOFF _gr_alphaCutoff
#define GR_BANDS _gr_bands
#endif

// Blended parts of the level pass: tested against the depth taken before translucent terrain (water writes depth).
uniform bool _gr_sceneTest;
uniform sampler2D _gr_sceneDepth;
// 1: only behind the nearest translucent surface, 2: the rest. Depth 0 => none there.
uniform int _gr_translucentPhase;
uniform sampler2D _gr_translucentDepth;
uniform float _gr_znear;
uniform float _gr_zfar;

// start, end, FogShape index, on
uniform vec4 _gr_fog;
uniform vec4 _gr_fogColour;
// World up in the space of _gr_posedPos.
uniform vec3 _gr_fogUp;

uniform bool _gr_opaquePass;
uniform bool _gr_outline;
uniform bool _gr_glint;
uniform sampler2D _gr_glintTex;
uniform mat4 _gr_glintMatrix;
uniform float _gr_glintAlpha;
uniform vec4 _gr_focusA;
uniform vec4 _gr_focusB;
uniform vec4 _gr_focusC;

in vec3 _gr_posedPos;
in vec2 _gr_glintCoord;
in vec2 _gr_texCoord;
in vec2 _gr_lightCoord;
in vec4 _gr_tint;
in vec3 _gr_shadeNormal;
in vec2 _gr_overlayCoord;
in vec3 _gr_paintCoord;
flat in int _gr_paintLayer;
flat in int _gr_paintReference;
#ifdef GEMRENDER_LIGHTS
in vec3 _gr_lightPos;
#endif

// Last sheet band: rgb = emission (3 bands), a = paint coverage.
#define GR_LAST_BAND vec2(0.0, 1.0 - 1.0 / float(GR_BANDS))

layout(location = 0) out vec4 _gr_fragColor;
// Hand layer only: rear-sight weight in r, front-sight in g (unbound draw buffer elsewhere).
layout(location = 2) out vec4 _gr_rearOut;
#ifdef GEMRENDER_LIGHTS
layout(location = 1) out vec4 _grl_irOut;
#endif

// Light coord x < -2: slot texture alpha = emission mask (1 glowing, 0 world-lit), true coord = x + 4.
const float GR_MASKED_BELOW = -2.0;
const float GR_MASKED_OFFSET = 4.0;

float _gr_fogged(vec3 at) {
    if (_gr_fog.w == 0.0) {
        return 0.0;
    }
    float d = length(at);
    if (_gr_fog.z != 0.0) {
        float y = dot(at, _gr_fogUp);
        d = max(length(at - y * _gr_fogUp), abs(y));
    }
    return (d < _gr_fog.y ? smoothstep(_gr_fog.x, _gr_fog.y, d) : 1.0) * _gr_fogColour.a;
}

void main() {
#ifdef GEMRENDER_LIGHTS
    gemrender_lightPrepare(_gr_lightPos);
    _grl_irOut = vec4(0.0);
#endif
    bool masked = _gr_lightCoord.x < GR_MASKED_BELOW;
    vec2 lightCoord = masked ? _gr_lightCoord + vec2(GR_MASKED_OFFSET, 0.0) : _gr_lightCoord;
    vec4 colour = GR_ATLAS(_gr_texCoord) * _gr_tint;
    float glow = 0.0;
    if (masked) {
        glow = colour.a;
        colour.a = 1.0;
    }
    if (_gr_paintLayer >= 0 && GR_BANDS > 1) {
        vec4 paint = gemrender_paint(_gr_paintLayer, _gr_paintCoord,
                GR_ATLAS(_gr_texCoord + GR_LAST_BAND).a);
        vec3 reference = gemrender_unpackPaint(_gr_paintReference).rgb;
        vec3 repainted = min(vec3(1.0), colour.rgb * paint.rgb / max(reference, vec3(1.0 / 255.0)));
        colour.rgb = mix(colour.rgb, repainted, paint.a);
    }

    if (colour.a <= GR_CUTOFF) {
        discard;
    }
    if (_gr_outline) {
        _gr_fragColor = vec4(_gr_tint.rgb, 1.0);
        return;
    }
    if (_gr_glint) {
        vec4 glint = texture(_gr_glintTex, (_gr_glintMatrix * vec4(_gr_glintCoord, 0.0, 1.0)).xy);
        if (glint.a < 0.1) {
            discard;
        }
        // Blend (SRC_COLOR, ONE): zero leaves the other targets as they are.
        _gr_fragColor = vec4(glint.rgb * _gr_glintAlpha * (1.0 - _gr_fogged(_gr_posedPos)), glint.a);
        _gr_rearOut = vec4(0.0);
        return;
    }
    if (_gr_sceneTest) {
        float n = 2.0 * gl_FragCoord.z - 1.0;
        float linear = 2.0 * _gr_znear * _gr_zfar / (_gr_zfar + _gr_znear - n * (_gr_zfar - _gr_znear));
        if (linear > texelFetch(_gr_sceneDepth, ivec2(gl_FragCoord.xy), 0).r * 1.0005 + 0.0005) {
            discard;
        }
    }

    if (_gr_translucentPhase != 0) {
        float surface = texelFetch(_gr_translucentDepth, ivec2(gl_FragCoord.xy), 0).r;
        bool behind = surface > 0.0 && gl_FragCoord.z > surface;
        if (behind != (_gr_translucentPhase == 1)) {
            discard;
        }
    }

    vec3 lit = colour.rgb;
    float rearMask = 0.0;
    vec3 emission = GR_BANDS == 3 ? GR_ATLAS(_gr_texCoord + GR_LAST_BAND).rgb : vec3(0.0);
    // Emissive: light coord < 0.
    if (lightCoord.x >= 0.0) {
        float light0 = max(0.0, dot(normalize(_gr_light0), _gr_shadeNormal));
        float light1 = max(0.0, dot(normalize(_gr_light1), _gr_shadeNormal));
        float diffuse = min(1.0, (light0 + light1) * 0.6 + 0.4);

        lit = colour.rgb * diffuse * texture(_gr_lightmap, lightCoord).rgb;
        if (_gr_focusA.w > 0.0) {
            vec3 axis = normalize(_gr_focusA.xyz - _gr_focusB.xyz);
            vec3 rel = _gr_posedPos - _gr_focusB.xyz;
            float along = dot(rel, axis);
            float lateral = length(rel - axis * along);
            float rear = (1.0 - smoothstep(0.7 * _gr_focusC.y, _gr_focusC.y, along))
                    * (1.0 - smoothstep(0.6 * _gr_focusC.z, _gr_focusC.z, lateral));
            rearMask = rear * _gr_focusA.w;
            lit *= mix(1.0, _gr_focusC.x, rearMask);
        }
#ifdef GEMRENDER_LIGHTS
        float skyLevel = clamp((lightCoord.y * 16.0 - 0.5) / 15.0, 0.0, 1.0);
        lit += colour.rgb * (gemrender_lights(_gr_lightPos, _gr_shadeNormal) + gemrender_mergedNight(skyLevel));
        _grl_irOut = vec4(colour.rgb * (_grl_irSum + gemrender_nightSky(skyLevel)), colour.a);
#endif
        lit += emission;
        lit = mix(lit, colour.rgb, glow);
    }

    float frontMask = 0.0;
    if (_gr_focusA.w > 0.0) {
        float front = 1.0 - smoothstep(0.6 * _gr_focusB.w, _gr_focusB.w, distance(_gr_posedPos, _gr_focusA.xyz));
        lit = mix(lit, colour.rgb + vec3(_gr_focusC.w), front * _gr_focusA.w);
        frontMask = front * _gr_focusA.w;
    }

    vec4 overlay = texture(_gr_overlayTex, _gr_overlayCoord);
    lit = mix(overlay.rgb, lit, overlay.a);

    lit = mix(lit, _gr_fogColour.rgb, _gr_fogged(_gr_posedPos));
    _gr_fragColor = vec4(lit, _gr_opaquePass ? 1.0 : colour.a);
    _gr_rearOut = vec4(rearMask, frontMask, 0.0, 1.0);
}
