#include "gemrender:paint_pack.glsl"

// Painted instance, unpainted material: skinned.vert's painted colour and overlay undone.
void flw_materialFragment() {
    if (flw_vertexOverlay.x < 0) {
        flw_fragColor = vec4(flw_sampleColor.rgb, flw_sampleColor.a * gemrender_unpackPaint(flw_vertexOverlay.y).a);
        flw_fragOverlay = ivec2(0, 10);
    }
}
