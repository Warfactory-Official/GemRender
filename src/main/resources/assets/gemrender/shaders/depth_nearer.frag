uniform sampler2D _gr_scene;
uniform sampler2D _gr_merged;

// Where the replayed layer moved the depth, keep it; 0 elsewhere.
void main() {
    ivec2 px = ivec2(gl_FragCoord.xy);
    float merged = texelFetch(_gr_merged, px, 0).r;
    gl_FragDepth = merged < texelFetch(_gr_scene, px, 0).r ? merged : 0.0;
}
