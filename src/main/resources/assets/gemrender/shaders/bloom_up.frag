uniform sampler2D _gr_src;
uniform vec2 _gr_dst;
uniform float _gr_scale;

out vec4 frag;

// 3x3 tent upsample of the smaller level; blended (ONE, ONE) onto the larger one, or onto the frame (_gr_scale = intensity).
void main() {
    vec2 texel = 1. / vec2(textureSize(_gr_src, 0));
    vec2 uv = gl_FragCoord.xy / _gr_dst;
    vec3 o = texture(_gr_src, uv).rgb * 4.;
    o += texture(_gr_src, uv + texel * vec2(-1., 0.)).rgb * 2.;
    o += texture(_gr_src, uv + texel * vec2(1., 0.)).rgb * 2.;
    o += texture(_gr_src, uv + texel * vec2(0., -1.)).rgb * 2.;
    o += texture(_gr_src, uv + texel * vec2(0., 1.)).rgb * 2.;
    o += texture(_gr_src, uv + texel * vec2(-1., -1.)).rgb;
    o += texture(_gr_src, uv + texel * vec2(1., -1.)).rgb;
    o += texture(_gr_src, uv + texel * vec2(-1., 1.)).rgb;
    o += texture(_gr_src, uv + texel * vec2(1., 1.)).rgb;
    frag = vec4(o / 16. * _gr_scale, 0.);
}
