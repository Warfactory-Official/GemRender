// Texture of its own beside a variant sheet: no variant offset.
void flw_materialVertex() {
    #ifdef GEMRENDER_SKINNED
    flw_vertexTexCoord = gemrender_meshUv;
    #endif
}
