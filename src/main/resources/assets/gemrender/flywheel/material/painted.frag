#include "flywheel:internal/diffuse.glsl"
#include "gemrender:paint_material.glsl"

// pbr.frag at metallic 0, roughness 1, flat normal, no emission. Sheet bands: base, coverage.
const float GEMRENDER_COVERAGE_BAND = 0.5;
const float GEMRENDER_DIELECTRIC_F0 = 0.04;

void flw_materialFragment() {
    gemrender_applyPaint(texture(flw_diffuseTex, flw_vertexTexCoord + vec2(0.0, GEMRENDER_COVERAGE_BAND)).a);
    flw_fragColor.rgb = (flw_fragColor.rgb + GEMRENDER_DIELECTRIC_F0)
            * diffuseFromLightDirections(normalize(flw_vertexNormal));
}
