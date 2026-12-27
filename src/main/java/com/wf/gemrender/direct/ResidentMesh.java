package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.BoneAttributeCodec;
import com.wf.gemrender.gltf.skin.SkinnedBounds;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;

import static org.lwjgl.opengl.GL11C.GL_TRIANGLES;
import static org.lwjgl.opengl.GL11C.GL_UNSIGNED_INT;
import static org.lwjgl.opengl.GL32C.glDrawElementsInstancedBaseVertex;
import static org.lwjgl.opengl.GL40C.glDrawElementsIndirect;
import static org.lwjgl.opengl.GL42C.glDrawElementsInstancedBaseVertexBaseInstance;

/**
 * One mesh's span of the {@link MeshArena}, shared by every part whose geometry is {@link MeshGeometry#sameAs} (reskins:
 * same mesh, other texture); freed with its last user. Draws leave the arena VAO bound; callers restore theirs.
 */
final class ResidentMesh {

    /** 34 words: pose, bone / morph base, light, colour, overlay + uv offset, paint, texture slot, uv region. */
    static final int INSTANCE_STRIDE = 136;
    private static final int VERTEX_STRIDE = MeshArena.VERTEX_STRIDE;
    private final MeshGeometry geometry;
    private final int firstVertex;
    private final int vertexCount;
    private final int firstIndex;
    private final int indexCount;
    private boolean extras;
    private int users = 1;
    /** Any vertex in a morph set: cull boxes are the model's, not the mesh's => not merged across models. */
    private final boolean morphed;
    /** Unmorphed: {@link InstanceCull#register}ed once for every user, packed first << 32 | count; 0 = none yet. */
    private long boxes;
    private boolean boxesRegistered;
    /** Until {@link #boxes}; null => computed there. */
    @Nullable
    private SkinnedBounds bounds;

    private ResidentMesh(MeshGeometry geometry, int firstVertex, int vertexCount, int firstIndex, int indexCount) {
        this.geometry = geometry;
        this.firstVertex = firstVertex;
        this.vertexCount = vertexCount;
        this.firstIndex = firstIndex;
        this.indexCount = indexCount;
        this.morphed = InstanceCull.morphed(geometry);
    }

    boolean resident() {
        return users > 0;
    }

    boolean morphed() {
        return morphed;
    }

    /** Unmorphed mesh's cull boxes; {@link InstanceCull} available. */
    long boxes() {
        if (!boxesRegistered) {
            boxes = bounds == null ? InstanceCull.register(geometry, null) : InstanceCull.register(bounds);
            bounds = null;
            boxesRegistered = true;
        }
        return boxes;
    }

    /** Resident copy of {@code geometry}: an equal one already uploaded, else a new span. Render thread. */
    static ResidentMesh upload(MeshGeometry geometry) {
        return upload(geometry, null);
    }

    /** {@code encoded}: {@code geometry}'s, stays the caller's; null => encoded here. */
    static ResidentMesh upload(MeshGeometry geometry, @Nullable Encoded encoded) {
        MeshArena arena = MeshArena.direct();
        ResidentMesh shared = arena.shared(geometry);
        if (shared != null) {
            shared.users++;
            return shared;
        }
        if (encoded == null) {
            try (Encoded own = encode(geometry)) {
                return upload(geometry, own);
            }
        }
        int vertexCount = geometry.vertexCount();
        int indexCount = geometry.indexCount();
        int firstVertex = arena.takeVertices(vertexCount);
        int firstIndex = arena.takeIndices(indexCount);
        arena.writeVertices(firstVertex, encoded.vertices);
        arena.writeIndices(firstIndex, encoded.indices);
        ResidentMesh mesh = new ResidentMesh(geometry, firstVertex, vertexCount, firstIndex, indexCount);
        mesh.bounds = encoded.bounds;
        arena.share(geometry, mesh);
        return mesh;
    }

    /** {@code bounds}: cull boxes, null => morphed or empty. */
    record Encoded(ByteBuffer vertices, IntBuffer indices, @Nullable SkinnedBounds bounds) implements AutoCloseable {
        @Override
        public void close() {
            MemoryUtil.memFree(vertices);
            MemoryUtil.memFree(indices);
        }
    }

    /** Any thread. */
    static Encoded encode(MeshGeometry geometry) {
        int vertexCount = geometry.vertexCount();
        int indexCount = geometry.indexCount();
        SkinnedBounds bounds = vertexCount == 0 || InstanceCull.morphed(geometry) ? null
                : InstanceCull.partBounds(geometry);
        ByteBuffer vertices = MemoryUtil.memAlloc(vertexCount * VERTEX_STRIDE);
        IntBuffer indices = MemoryUtil.memAllocInt(indexCount);
        for (int v = 0; v < vertexCount; v++) {
            int base = v * VERTEX_STRIDE;

            vertices.putFloat(base, geometry.position(v, 0));
            vertices.putFloat(base + 4, geometry.position(v, 1));
            vertices.putFloat(base + 8, geometry.position(v, 2));

            vertices.putFloat(base + 12, geometry.normal(v, 0));
            vertices.putFloat(base + 16, geometry.normal(v, 1));
            vertices.putFloat(base + 20, geometry.normal(v, 2));

            vertices.putFloat(base + 24, geometry.texCoord(v, 0));
            vertices.putFloat(base + 28, geometry.texCoord(v, 1));

            for (int influence = 0; influence < BoneAttributeCodec.INFLUENCES; influence++) {
                int quantised = (int) (geometry.weightChannel(v, influence) * 255.0f);
                vertices.put(base + 32 + influence, (byte) quantised);
            }

            int packed = geometry.packedJoints(v);
            vertices.putFloat(base + 36, (packed & 0xFFFF) / 256.0f);
            vertices.putFloat(base + 40, ((packed >>> 16) & 0xFFFF) / 256.0f);

            int morphSet = geometry.morphSet(v);
            if (morphSet > 0xFF) {
                MemoryUtil.memFree(vertices);
                MemoryUtil.memFree(indices);
                throw new IllegalArgumentException("morph set " + morphSet + " > 255");
            }
            // gl_VertexID includes the arena base vertex: mesh-local index carried here.
            vertices.putInt(base + 44, morphSet == 0 ? 0 : morphSet | v << 8);
            int argb = geometry.color(v);
            vertices.put(base + 48, (byte) (argb >> 16));
            vertices.put(base + 49, (byte) (argb >> 8));
            vertices.put(base + 50, (byte) argb);
            vertices.put(base + 51, (byte) (argb >>> 24));
        }

        for (int i = 0; i < indexCount; i++) {
            indices.put(i, geometry.index(i));
        }
        return new Encoded(vertices, indices, bounds);
    }

    /** {@code count} records from instance {@code first} of {@code ring}, written and committed. */
    void draw(InstanceRing ring, int first, int count) {
        drawWith(ring, ring.buffer(), true, first, count);
    }

    /**
     * Culled {@link InstanceRing}: records from its mirror, count from the indirect command at byte {@code command}
     * of the bound {@code GL_DRAW_INDIRECT_BUFFER} (the mirror).
     */
    void drawCulled(InstanceRing ring, long command) {
        MeshArena.direct()
                .bind(true, ring.mirror(), ring.generation(), 0L);
        glDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, command);
    }

    /** Culling ring, batch below {@link InstanceCull#worth}: its records copied whole to the mirror. */
    void drawMirror(InstanceRing ring, int first, int count) {
        drawWith(ring, ring.mirror(), true, first, count);
    }

    int indexCount() {
        return indexCount;
    }

    MeshGeometry geometry() {
        return geometry;
    }

    int firstIndex() {
        return firstIndex;
    }

    int firstVertex() {
        return firstVertex;
    }

    /** Location 15 = {@link #extras} instead of paint. */
    void drawGuest(InstanceRing ring, int first, int count) {
        guestExtras();
        drawWith(ring, ring.buffer(), false, first, count);
    }

    /** {@link #drawCulled} through the guest layout. */
    void drawGuestCulled(InstanceRing ring, long command) {
        guestExtras();
        MeshArena.direct()
                .bind(false, ring.mirror(), ring.generation(), 0L);
        glDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, command);
    }

    /** {@link #drawMirror} through the guest layout. */
    void drawGuestMirror(InstanceRing ring, int first, int count) {
        guestExtras();
        drawWith(ring, ring.mirror(), false, first, count);
    }

    private void drawWith(InstanceRing ring, int instances, boolean paint, int first, int count) {
        MeshArena arena = MeshArena.direct();
        if (ring.baseInstance()) {
            arena.bind(paint, instances, ring.generation(), 0L);
            glDrawElementsInstancedBaseVertexBaseInstance(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT,
                    (long) firstIndex * 4L, count, firstVertex, first);
        } else {
            arena.bind(paint, instances, ring.generation(), (long) first * INSTANCE_STRIDE);
            glDrawElementsInstancedBaseVertex(GL_TRIANGLES, indexCount, GL_UNSIGNED_INT, (long) firstIndex * 4L,
                    count, firstVertex);
        }
    }

    private void guestExtras() {
        if (extras) {
            return;
        }
        FloatBuffer data = extras(geometry);
        try {
            MeshArena.direct()
                    .writeExtras(firstVertex, data);
        } finally {
            MemoryUtil.memFree(data);
        }
        extras = true;
    }

    /**
     * Per vertex {@code (octTangent.x + (w < 0 ? 4 : 0), octTangent.y, midUv)}: tangent from incident triangles' UV
     * gradients (Gram-Schmidt against the normal), mid-UV = mean of incident triangles' UV centroids.
     */
    static FloatBuffer extras(MeshGeometry geometry) {
        int vertexCount = geometry.vertexCount();
        float[] tangent = new float[vertexCount * 3];
        float[] bitangent = new float[vertexCount * 3];
        float[] mid = new float[vertexCount * 3];

        for (int i = 0; i + 2 < geometry.indexCount(); i += 3) {
            int a = geometry.index(i);
            int b = geometry.index(i + 1);
            int c = geometry.index(i + 2);

            float e1x = geometry.position(b, 0) - geometry.position(a, 0);
            float e1y = geometry.position(b, 1) - geometry.position(a, 1);
            float e1z = geometry.position(b, 2) - geometry.position(a, 2);
            float e2x = geometry.position(c, 0) - geometry.position(a, 0);
            float e2y = geometry.position(c, 1) - geometry.position(a, 1);
            float e2z = geometry.position(c, 2) - geometry.position(a, 2);
            float du1 = geometry.texCoord(b, 0) - geometry.texCoord(a, 0);
            float dv1 = geometry.texCoord(b, 1) - geometry.texCoord(a, 1);
            float du2 = geometry.texCoord(c, 0) - geometry.texCoord(a, 0);
            float dv2 = geometry.texCoord(c, 1) - geometry.texCoord(a, 1);

            float det = du1 * dv2 - du2 * dv1;
            float r = Math.abs(det) < 1e-12f ? 0.0f : 1.0f / det;
            float tx = (e1x * dv2 - e2x * dv1) * r;
            float ty = (e1y * dv2 - e2y * dv1) * r;
            float tz = (e1z * dv2 - e2z * dv1) * r;
            float bx = (e2x * du1 - e1x * du2) * r;
            float by = (e2y * du1 - e1y * du2) * r;
            float bz = (e2z * du1 - e1z * du2) * r;

            float midU = (geometry.texCoord(a, 0) + geometry.texCoord(b, 0) + geometry.texCoord(c, 0)) / 3.0f;
            float midV = (geometry.texCoord(a, 1) + geometry.texCoord(b, 1) + geometry.texCoord(c, 1)) / 3.0f;

            for (int vertex : new int[] {a, b, c}) {
                tangent[vertex * 3] += tx;
                tangent[vertex * 3 + 1] += ty;
                tangent[vertex * 3 + 2] += tz;
                bitangent[vertex * 3] += bx;
                bitangent[vertex * 3 + 1] += by;
                bitangent[vertex * 3 + 2] += bz;
                mid[vertex * 3] += midU;
                mid[vertex * 3 + 1] += midV;
                mid[vertex * 3 + 2] += 1.0f;
            }
        }

        FloatBuffer out = MemoryUtil.memAllocFloat(vertexCount * 4);
        for (int v = 0; v < vertexCount; v++) {
            float nx = geometry.normal(v, 0);
            float ny = geometry.normal(v, 1);
            float nz = geometry.normal(v, 2);
            float tx = tangent[v * 3];
            float ty = tangent[v * 3 + 1];
            float tz = tangent[v * 3 + 2];
            float along = nx * tx + ny * ty + nz * tz;
            tx -= nx * along;
            ty -= ny * along;
            tz -= nz * along;
            float length = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            if (length < 1e-8f) {
                // Any unit vector orthogonal to the normal keeps a pack's TBN finite.
                boolean upright = Math.abs(ny) < 0.999f;
                tx = upright ? nz : 0.0f;
                ty = upright ? 0.0f : -nz;
                tz = upright ? -nx : ny;
                length = (float) Math.sqrt(tx * tx + ty * ty + tz * tz);
            }
            tx /= length;
            ty /= length;
            tz /= length;

            float handed = (ny * tz - nz * ty) * bitangent[v * 3] + (nz * tx - nx * tz) * bitangent[v * 3 + 1]
                    + (nx * ty - ny * tx) * bitangent[v * 3 + 2];

            float l1 = Math.abs(tx) + Math.abs(ty) + Math.abs(tz);
            float ox = tx / l1;
            float oy = ty / l1;
            if (tz < 0.0f) {
                float fx = (1.0f - Math.abs(oy)) * Math.signum(ox == 0.0f ? 1.0f : ox);
                oy = (1.0f - Math.abs(ox)) * Math.signum(oy == 0.0f ? 1.0f : oy);
                ox = fx;
            }

            float weight = mid[v * 3 + 2];
            out.put(v * 4, handed < 0.0f ? ox + 4.0f : ox);
            out.put(v * 4 + 1, oy);
            out.put(v * 4 + 2, weight == 0.0f ? geometry.texCoord(v, 0) : mid[v * 3] / weight);
            out.put(v * 4 + 3, weight == 0.0f ? geometry.texCoord(v, 1) : mid[v * 3 + 1] / weight);
        }
        return out;
    }

    /** One user gone; the last frees the span. */
    void delete() {
        if (--users > 0) {
            return;
        }
        if (boxesRegistered) {
            InstanceCull.free((int) (boxes >>> 32), (int) boxes);
        }
        MeshArena arena = MeshArena.direct();
        arena.unshare(geometry, this);
        arena.free(firstVertex, vertexCount, firstIndex, indexCount);
    }
}
