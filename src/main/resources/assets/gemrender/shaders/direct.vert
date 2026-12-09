layout(location = 0) in vec3 _gr_position;
layout(location = 1) in vec3 _gr_normal;
layout(location = 2) in vec2 _gr_uv;

layout(location = 3) in vec4 _gr_weights;
layout(location = 4) in vec2 _gr_joints;
// (morph set, RGBA8 vertex colour)
layout(location = 5) in uvec2 _gr_extra;

layout(location = 6) in mat4 _gr_pose;
layout(location = 10) in uint _gr_boneBase;
layout(location = 11) in uint _gr_morphBase;
layout(location = 12) in vec2 _gr_light;
layout(location = 13) in vec4 _gr_color;
layout(location = 14) in vec4 _gr_overlayUv;
// (layer or -1, repeats per block, reference 0xRRGGBB, rest palette base)
layout(location = 15) in vec4 _gr_paint;

uniform mat4 _gr_modelView;
// Slot UV 0..1 -> atlas sprite (u0, v0, du, dv); du == 0 => whole texture.
uniform vec4 _gr_uvRegion;
uniform mat4 _gr_projection;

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

void main() {
    vec3 position = _gr_position;
    vec3 normal = _gr_normal;

    gemrender_applyMorph(_gemrender_bones, _gr_morphBase, int(_gr_extra.x), uint(gl_VertexID),
            position, normal);

    mat4 skin = gemrender_skinMatrix(_gr_boneBase, _gr_joints, _gr_weights);

    vec4 posed = _gr_pose * (skin * vec4(position, 1.0));
    gl_Position = _gr_projection * _gr_modelView * posed;
    _gr_posedPos = posed.xyz;
#ifdef GEMRENDER_LIGHTS
    _gr_lightPos = posed.xyz;
#endif

    _gr_shadeNormal = normalize(mat3(_gr_pose) * (mat3(skin) * normal));

    _gr_texCoord = _gr_uvRegion.z == 0.0 ? _gr_uv + _gr_overlayUv.zw
            : _gr_uvRegion.xy + (_gr_uv + _gr_overlayUv.zw) * _gr_uvRegion.zw;
    _gr_lightCoord = _gr_light;
    _gr_tint = _gr_color * gemrender_unpackRgba8(_gr_extra.y);
    _gr_overlayCoord = _gr_overlayUv.xy;
    _gr_paintCoord = _gr_paint.x < 0.0 ? vec3(0.0)
            : (gemrender_skinMatrix(uint(_gr_paint.w), _gr_joints, _gr_weights) * vec4(position, 1.0)).xyz * _gr_paint.y;
    _gr_glintCoord = vec2(position.x + position.z, position.y);
    _gr_paintLayer = int(_gr_paint.x);
    _gr_paintReference = int(_gr_paint.z);
}
