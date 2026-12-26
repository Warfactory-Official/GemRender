uniform sampler2D _gr_layer;
uniform sampler2D _gr_mask;
uniform int _gr_scale;
uniform ivec2 _gr_origin;
// Blur radius in layer px; 0 => off.
uniform float _gr_blur;
uniform vec2 _gr_viewSize;

layout(location = 0) out vec4 _gr_fragColor;

const int TAPS = 16;
const float RIM_PX = 1.25, RIM_LIGHT = 0.85, RIM = 0.6;

vec2 tapOffset(int i) {
    float a = float(i & 7) * 0.7853982;
    return vec2(cos(a), sin(a)) * (i < 8 ? 1.0 : 0.5);
}

void main() {
    ivec2 pixel = ivec2(gl_FragCoord.xy) - _gr_origin;
    ivec2 base = pixel * _gr_scale;
    vec4 sum = vec4(0.0);
    for (int y = 0; y < _gr_scale; y++) {
        for (int x = 0; x < _gr_scale; x++) {
            sum += texelFetch(_gr_layer, base + ivec2(x, y), 0);
        }
    }
    vec4 sharp = sum / float(_gr_scale * _gr_scale);
    vec2 centre = (vec2(pixel) + 0.5) / _gr_viewSize;
    // Front sight: light rim where the world shows beside it.
    float front = texture(_gr_mask, centre).g;
    if (front > 0.01) {
        float open = 0.0;
        for (int i = 0; i < 8; i++) {
            open = max(open, 1.0 - texture(_gr_layer, centre + tapOffset(i) * RIM_PX / _gr_viewSize).a);
        }
        sharp.rgb = mix(sharp.rgb, vec3(RIM_LIGHT * sharp.a), front * open * RIM);
    }
    _gr_fragColor = sharp;
    if (_gr_blur <= 0.0) {
        return;
    }
    vec2 size = vec2(textureSize(_gr_layer, 0));
    vec2 step = vec2(_gr_blur) / size;
    float m = texture(_gr_mask, centre).r;
    for (int i = 0; i < TAPS; i++) {
        m += texture(_gr_mask, centre + tapOffset(i) * step).r;
    }
    m /= float(TAPS + 1);
    if (m <= 0.002) {
        return;
    }
    vec4 blurred = texture(_gr_layer, centre);
    for (int i = 0; i < TAPS; i++) {
        blurred += texture(_gr_layer, centre + tapOffset(i) * step);
    }
    blurred /= float(TAPS + 1);
    _gr_fragColor = mix(sharp, blurred, min(1.0, m * 1.5));
}
