uniform sampler2D _gr_full;
uniform sampler2D _gr_reduced;
uniform int _gr_factor;

out vec4 frag;

// Emission is HDR and sparse: Karis-weighted 4x4 block (one weight per 2x2) so a lone hot texel cannot flicker the pyramid.
vec3 emission(ivec2 q) {
    vec3 e = texelFetch(_gr_full, q, 0).rgb;
    if (_gr_factor > 0) {
        e += texelFetch(_gr_reduced, q / _gr_factor, 0).rgb;
    }
    return e;
}

float karis(vec3 c) {
    return 1. / (1. + dot(c, vec3(0.2126, 0.7152, 0.0722)));
}

void main() {
    ivec2 base = ivec2(gl_FragCoord.xy) * 2 - 1;
    ivec2 size = textureSize(_gr_full, 0) - 1;
    vec3 sum = vec3(0.);
    float weight = 0.;
    for (int by = 0; by < 2; by++) {
        for (int bx = 0; bx < 2; bx++) {
            vec3 block = vec3(0.);
            for (int y = 0; y < 2; y++) {
                for (int x = 0; x < 2; x++) {
                    block += emission(clamp(base + ivec2(bx * 2 + x, by * 2 + y), ivec2(0), size));
                }
            }
            block *= 0.25;
            float w = karis(block);
            sum += block * w;
            weight += w;
        }
    }
    frag = vec4(sum / weight, 1.);
}
