layout(location = 0) in vec3 _gr_position;
layout(location = 1) in vec3 _gr_normal;
layout(location = 2) in vec2 _gr_uv;

layout(location = 3) in vec4 _gr_weights;
layout(location = 4) in vec2 _gr_joints;
// (morph set | mesh-local vertex << 8, RGBA8 vertex colour)
layout(location = 5) in uvec2 _gr_extra;

#ifdef GR_MULTI
// Instance records (34 words) of the culled mirror, read here instead of attributes 6..15.
layout(std430, binding = 20) readonly buffer _GrRecords {
    uint _gr_records[];
};
mat4 _gr_pose;
uint _gr_boneBase;
uint _gr_morphBase;
vec2 _gr_light;
vec4 _gr_color;
vec4 _gr_overlayUv;
vec4 _gr_paint;
#else
layout(location = 6) in mat4 _gr_pose;
layout(location = 10) in uint _gr_boneBase;
layout(location = 11) in uint _gr_morphBase;
layout(location = 12) in vec2 _gr_light;
layout(location = 13) in vec4 _gr_color;
layout(location = 14) in vec4 _gr_overlayUv;
// (layer or -1, repeats per block, reference 0xRRGGBB, rest palette base)
layout(location = 15) in vec4 _gr_paint;
#endif

uniform mat4 _gr_modelView;
// Slot UV 0..1 -> atlas sprite (u0, v0, du, dv); du == 0 => whole texture.
uniform vec4 _gr_uvRegion;
uniform mat4 _gr_projection;

#ifdef GR_MULTI
// Per draw, 2 words: alpha cutoff, banded.
layout(std430, binding = 19) readonly buffer _GrDraws {
    uint _gr_draws[];
};
// Word of this multi-draw's first entry; < 0 => uniforms below.
uniform int _gr_drawBase;
uniform float _gr_alphaCutoff;
uniform int _gr_bands;
// Record words 29..33: texture slot ((array + 1) << 16 | layer, 0 = atlas unit), uv region.
flat out int _gr_array;
flat out float _gr_layer;
flat out float _gr_cutoff;
flat out int _gr_sheetBands;
#endif

out vec2 _gr_texCoord;
out vec2 _gr_lightCoord;
out vec4 _gr_tint;
out vec3 _gr_shadeNormal;
out vec2 _gr_overlayCoord;
out vec3 _gr_paintCoord;
flat out int _gr_paintLayer;
flat out int _gr_paintReference;
#ifdef GEMRENDER_LIGHTS
out vec3 _gr_lightPos;
#endif
out vec3 _gr_posedPos;
// Glint coordinate: mesh position, not UV (slot / atlas UVs span a sub-rectangle).
out vec2 _gr_glintCoord;

vec4 gemrender_unpackRgba8(uint c) {
    return vec4(uvec4(c, c >> 8u, c >> 16u, c >> 24u) & 0xFFu) / 255.0;
}

#ifdef GR_MULTI
vec4 _gr_recordVec4(uint at) {
    return uintBitsToFloat(uvec4(_gr_records[at], _gr_records[at + 1u], _gr_records[at + 2u], _gr_records[at + 3u]));
}
#endif

void main() {
#ifdef GR_MULTI
    uint record = uint(gl_BaseInstance + gl_InstanceID) * 34u;
    _gr_pose = mat4(_gr_recordVec4(record), _gr_recordVec4(record + 4u), _gr_recordVec4(record + 8u),
            _gr_recordVec4(record + 12u));
    _gr_boneBase = _gr_records[record + 16u];
    _gr_morphBase = _gr_records[record + 17u];
    _gr_light = uintBitsToFloat(uvec2(_gr_records[record + 18u], _gr_records[record + 19u]));
    _gr_color = unpackUnorm4x8(_gr_records[record + 20u]);
    _gr_overlayUv = _gr_recordVec4(record + 21u);
    _gr_paint = _gr_recordVec4(record + 25u);
#endif
    vec3 position = _gr_position;
    vec3 normal = _gr_normal;

    gemrender_applyMorph(_gemrender_bones, _gr_morphBase, int(_gr_extra.x & 0xFFu), _gr_extra.x >> 8u,
            position, normal);

    mat4 skin = gemrender_skinMatrix(_gr_boneBase, _gr_joints, _gr_weights);

    vec4 posed = _gr_pose * (skin * vec4(position, 1.0));
    gl_Position = _gr_projection * _gr_modelView * posed;
    _gr_posedPos = posed.xyz;
#ifdef GEMRENDER_LIGHTS
    _gr_lightPos = posed.xyz;
#endif

    _gr_shadeNormal = normalize(mat3(_gr_pose) * (mat3(skin) * normal));

#ifdef GR_MULTI
    int slot = int(_gr_records[record + 29u]);
    _gr_array = slot >> 16;
    _gr_layer = float(slot & 0xFFFF);
    vec4 region = _gr_recordVec4(record + 30u);
    if (_gr_drawBase >= 0) {
        uint at = uint(_gr_drawBase) + uint(gl_DrawID) * 2u;
        _gr_cutoff = uintBitsToFloat(_gr_draws[at]);
        _gr_sheetBands = int(_gr_draws[at + 1u]);
    } else {
        _gr_cutoff = _gr_alphaCutoff;
        _gr_sheetBands = _gr_bands;
    }
#else
    vec4 region = _gr_uvRegion;
#endif
    vec2 meshUv = gemrender_variantUv(_gr_uv, _gr_overlayUv.zw);
    _gr_texCoord = region.z == 0.0 ? meshUv : region.xy + meshUv * region.zw;
    _gr_lightCoord = _gr_light;
    _gr_tint = _gr_color * gemrender_unpackRgba8(_gr_extra.y);
    _gr_overlayCoord = _gr_overlayUv.xy;
    _gr_paintCoord = _gr_paint.x < 0.0 ? vec3(0.0)
            : (gemrender_skinMatrix(uint(_gr_paint.w), _gr_joints, _gr_weights) * vec4(position, 1.0)).xyz * _gr_paint.y;
    _gr_glintCoord = vec2(position.x + position.z, position.y);
    _gr_paintLayer = int(_gr_paint.x);
    _gr_paintReference = int(_gr_paint.z);
}
