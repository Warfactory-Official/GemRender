uniform sampler2D _gr_src;

out vec4 frag;

// Jimenez 13-tap downsample (CoD: Advanced Warfare).
void main() {
    vec2 texel = 1. / vec2(textureSize(_gr_src, 0));
    vec2 uv = gl_FragCoord.xy * 2. * texel;
    vec3 a = texture(_gr_src, uv + texel * vec2(-2., 2.)).rgb;
    vec3 b = texture(_gr_src, uv + texel * vec2(0., 2.)).rgb;
    vec3 c = texture(_gr_src, uv + texel * vec2(2., 2.)).rgb;
    vec3 d = texture(_gr_src, uv + texel * vec2(-2., 0.)).rgb;
    vec3 e = texture(_gr_src, uv).rgb;
    vec3 f = texture(_gr_src, uv + texel * vec2(2., 0.)).rgb;
    vec3 g = texture(_gr_src, uv + texel * vec2(-2., -2.)).rgb;
    vec3 h = texture(_gr_src, uv + texel * vec2(0., -2.)).rgb;
    vec3 i = texture(_gr_src, uv + texel * vec2(2., -2.)).rgb;
    vec3 j = texture(_gr_src, uv + texel * vec2(-1., 1.)).rgb;
    vec3 k = texture(_gr_src, uv + texel * vec2(1., 1.)).rgb;
    vec3 l = texture(_gr_src, uv + texel * vec2(-1., -1.)).rgb;
    vec3 m = texture(_gr_src, uv + texel * vec2(1., -1.)).rgb;
    vec3 o = e * 0.125 + (a + c + g + i) * 0.03125 + (b + d + f + h) * 0.0625 + (j + k + l + m) * 0.125;
    frag = vec4(o, 1.);
}
