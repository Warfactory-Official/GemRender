#include "gemrender:paint.glsl"

// Painted instance: overlay.x = -1 - layer, vertex colour = pattern coordinate.
void gemrender_applyPaint(float coverage) {
    if (flw_vertexOverlay.x < 0) {
        vec4 reference = gemrender_unpackPaint(flw_vertexOverlay.y);
        flw_fragColor = vec4(flw_sampleColor.rgb, flw_sampleColor.a * reference.a);
        flw_fragOverlay = ivec2(0, 10);
        vec4 paint = gemrender_paint(-1 - flw_vertexOverlay.x, flw_vertexColor.xyz, coverage);
        vec3 repainted = min(vec3(1.0), flw_fragColor.rgb * paint.rgb / max(reference.rgb, vec3(1.0 / 255.0)));
        flw_fragColor.rgb = mix(flw_fragColor.rgb, repainted, paint.a);
    }
}
