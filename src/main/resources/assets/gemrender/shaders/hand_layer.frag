uniform sampler2D _gr_layer;
uniform int _gr_scale;
uniform ivec2 _gr_origin;

layout(location = 0) out vec4 _gr_fragColor;

void main() {
    ivec2 base = (ivec2(gl_FragCoord.xy) - _gr_origin) * _gr_scale;
    vec4 sum = vec4(0.0);
    for (int y = 0; y < _gr_scale; y++) {
        for (int x = 0; x < _gr_scale; x++) {
            sum += texelFetch(_gr_layer, base + ivec2(x, y), 0);
        }
    }
    _gr_fragColor = sum / float(_gr_scale * _gr_scale);
}
