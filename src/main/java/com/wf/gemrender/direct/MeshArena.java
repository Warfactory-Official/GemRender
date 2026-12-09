package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.render.Spans;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.ARBInstancedArrays;
import org.lwjgl.opengl.GL;

import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.lwjgl.opengl.GL15C.*;
import static org.lwjgl.opengl.GL20C.glEnableVertexAttribArray;
import static org.lwjgl.opengl.GL20C.glVertexAttribPointer;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL31C.GL_COPY_READ_BUFFER;
import static org.lwjgl.opengl.GL31C.GL_COPY_WRITE_BUFFER;
import static org.lwjgl.opengl.GL31C.glCopyBufferSubData;
import static org.lwjgl.opengl.GL33C.glVertexAttribDivisor;

/**
 * Every {@link ResidentMesh}'s vertices and indices in one vertex / index buffer pair: one VAO per layout for all
 * meshes, draws offset by base vertex / first index. Growth copies GPU-side. Guest extras (location 15) in a third
 * buffer at the same vertex offsets, allocated on first guest draw. Render thread.
 */
final class MeshArena {
    static final int VERTEX_STRIDE = 52;
    private static final int EXTRAS_STRIDE = 16;
    private static final int EXTRAS_LOCATION = 15;
    private static final int INITIAL_VERTICES = 1 << 16;
    private static final int INITIAL_INDICES = 1 << 18;

    @Nullable
    private static MeshArena direct;

    private final Spans vertices = new Spans(INITIAL_VERTICES);
    private final Spans indices = new Spans(INITIAL_INDICES);
    private int vertexBuffer;
    private int indexBuffer;
    private int extrasBuffer;
    /** Bumped per replaced buffer: VAOs built against an older one rebuild. */
    private int generation = 1;

    /** Resident meshes by {@link MeshGeometry#contentSignature}; signature clashes share a list. */
    private final Long2ObjectOpenHashMap<List<ResidentMesh>> shared = new Long2ObjectOpenHashMap<>();
    private int uniqueMeshes;

    private final Layout body = new Layout(true);
    private final Layout guest = new Layout(false);

    private MeshArena() {
        vertexBuffer = buffer(GL_ARRAY_BUFFER, (long) INITIAL_VERTICES * VERTEX_STRIDE);
        indexBuffer = buffer(GL_ARRAY_BUFFER, (long) INITIAL_INDICES * 4L);
    }

    static MeshArena direct() {
        if (direct == null) {
            direct = new MeshArena();
        }
        return direct;
    }

    /** Uploaded copy equal to {@code geometry}; null => none. */
    @Nullable
    ResidentMesh shared(MeshGeometry geometry) {
        List<ResidentMesh> candidates = shared.get(geometry.contentSignature());
        if (candidates != null) {
            for (ResidentMesh mesh : candidates) {
                if (mesh.geometry()
                        .sameAs(geometry)) {
                    return mesh;
                }
            }
        }
        return null;
    }

    void share(MeshGeometry geometry, ResidentMesh mesh) {
        shared.computeIfAbsent(geometry.contentSignature(), key -> new ArrayList<>(1))
                .add(mesh);
        uniqueMeshes++;
    }

    void unshare(MeshGeometry geometry, ResidentMesh mesh) {
        List<ResidentMesh> candidates = shared.get(geometry.contentSignature());
        candidates.remove(mesh);
        if (candidates.isEmpty()) {
            shared.remove(geometry.contentSignature());
        }
        uniqueMeshes--;
    }

    /** Distinct resident meshes. */
    int uniqueMeshes() {
        return uniqueMeshes;
    }

    /** Tests: new GL context, old names dead. */
    static void forget() {
        direct = null;
    }

    /** {@code count} vertices' first slot; grows. */
    int takeVertices(int count) {
        if (count == 0) {
            return 0;
        }
        int first = vertices.take(count);
        if (first < 0) {
            int old = vertices.capacity();
            vertices.grow(Math.max(old * 2, old + count));
            vertexBuffer = regrow(vertexBuffer, (long) old * VERTEX_STRIDE,
                    (long) vertices.capacity() * VERTEX_STRIDE);
            if (extrasBuffer != 0) {
                extrasBuffer = regrow(extrasBuffer, (long) old * EXTRAS_STRIDE,
                        (long) vertices.capacity() * EXTRAS_STRIDE);
            }
            first = vertices.take(count);
        }
        return first;
    }

    int takeIndices(int count) {
        if (count == 0) {
            return 0;
        }
        int first = indices.take(count);
        if (first < 0) {
            int old = indices.capacity();
            indices.grow(Math.max(old * 2, old + count));
            indexBuffer = regrow(indexBuffer, (long) old * 4L, (long) indices.capacity() * 4L);
            first = indices.take(count);
        }
        return first;
    }

    void writeVertices(int first, ByteBuffer data) {
        sub(vertexBuffer, (long) first * VERTEX_STRIDE, data);
    }

    void writeIndices(int first, IntBuffer data) {
        int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glBindBuffer(GL_ARRAY_BUFFER, indexBuffer);
        glBufferSubData(GL_ARRAY_BUFFER, (long) first * 4L, data);
        glBindBuffer(GL_ARRAY_BUFFER, previous);
    }

    void writeExtras(int firstVertex, FloatBuffer data) {
        if (extrasBuffer == 0) {
            extrasBuffer = buffer(GL_ARRAY_BUFFER, (long) vertices.capacity() * EXTRAS_STRIDE);
            generation++;
        }
        int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glBindBuffer(GL_ARRAY_BUFFER, extrasBuffer);
        glBufferSubData(GL_ARRAY_BUFFER, (long) firstVertex * EXTRAS_STRIDE, data);
        glBindBuffer(GL_ARRAY_BUFFER, previous);
    }

    void free(int firstVertex, int vertexCount, int firstIndex, int indexCount) {
        if (vertexCount > 0) {
            vertices.free(firstVertex, vertexCount);
        }
        if (indexCount > 0) {
            indices.free(firstIndex, indexCount);
        }
    }

    /**
     * Binds the VAO of {@code paint} (location 15 = paint) or guest (15 = extras) layout, instance attributes on
     * {@code instances} from byte {@code base}; re-points only when buffers changed. {@code base} != 0 (no base
     * instance) => re-pointed every call.
     */
    void bind(boolean paint, int instances, int ringGeneration, long base) {
        (paint ? body : guest).bind(this, instances, ringGeneration, base);
    }

    private static int buffer(int target, long bytes) {
        int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int buffer = glGenBuffers();
        glBindBuffer(target, buffer);
        glBufferData(target, bytes, GL_STATIC_DRAW);
        glBindBuffer(GL_ARRAY_BUFFER, previous);
        return buffer;
    }

    private static void sub(int buffer, long offset, ByteBuffer data) {
        int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        glBufferSubData(GL_ARRAY_BUFFER, offset, data);
        glBindBuffer(GL_ARRAY_BUFFER, previous);
    }

    /** New buffer of {@code bytes}, old {@code [0, used)} copied GPU-side, old deleted. */
    private int regrow(int old, long used, long bytes) {
        int read = glGetInteger(GL_COPY_READ_BUFFER);
        int write = glGetInteger(GL_COPY_WRITE_BUFFER);
        int grown = glGenBuffers();
        glBindBuffer(GL_COPY_WRITE_BUFFER, grown);
        glBufferData(GL_COPY_WRITE_BUFFER, bytes, GL_STATIC_DRAW);
        glBindBuffer(GL_COPY_READ_BUFFER, old);
        glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0L, 0L, used);
        glBindBuffer(GL_COPY_READ_BUFFER, read);
        glBindBuffer(GL_COPY_WRITE_BUFFER, write);
        glDeleteBuffers(old);
        generation++;
        return grown;
    }

    private static final class Layout {
        private final boolean paint;
        private int vao;
        private int arenaGeneration;
        private int instances;
        private int ringGeneration;
        private long base = -1;

        Layout(boolean paint) {
            this.paint = paint;
        }

        void bind(MeshArena arena, int instanceBuffer, int ring, long instanceBase) {
            if (vao == 0) {
                vao = glGenVertexArrays();
            }
            glBindVertexArray(vao);
            if (arenaGeneration != arena.generation) {
                glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, arena.indexBuffer);
                int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
                vertexLayout(arena.vertexBuffer);
                if (!paint) {
                    glBindBuffer(GL_ARRAY_BUFFER, arena.extrasBuffer);
                    attribute(EXTRAS_LOCATION, 4, GL_FLOAT, false, EXTRAS_STRIDE, 0);
                }
                glBindBuffer(GL_ARRAY_BUFFER, previous);
                arenaGeneration = arena.generation;
            }
            if (instances != instanceBuffer || ringGeneration != ring || base != instanceBase || instanceBase != 0) {
                instanceLayout(instanceBuffer, instanceBase, paint);
                instances = instanceBuffer;
                ringGeneration = ring;
                base = instanceBase;
            }
        }
    }

    /** VAO bound. */
    private static void vertexLayout(int vertexBuffer) {
        glBindBuffer(GL_ARRAY_BUFFER, vertexBuffer);
        attribute(0, 3, GL_FLOAT, false, VERTEX_STRIDE, 0);
        attribute(1, 3, GL_FLOAT, false, VERTEX_STRIDE, 12);
        attribute(2, 2, GL_FLOAT, false, VERTEX_STRIDE, 24);
        attribute(3, 4, GL_UNSIGNED_BYTE, true, VERTEX_STRIDE, 32);
        attribute(4, 2, GL_FLOAT, false, VERTEX_STRIDE, 36);
        // (morph set | mesh-local vertex << 8, RGBA8 colour)
        glEnableVertexAttribArray(5);
        glVertexAttribIPointer(5, 2, GL_UNSIGNED_INT, VERTEX_STRIDE, 44);
    }

    /** VAO bound; records from byte {@code base} of {@code buffer}. {@code paint} false: location 15 left alone. */
    private static void instanceLayout(int buffer, long base, boolean paint) {
        int stride = ResidentMesh.INSTANCE_STRIDE;
        int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        glBindBuffer(GL_ARRAY_BUFFER, buffer);
        for (int column = 0; column < 4; column++) {
            attribute(6 + column, 4, GL_FLOAT, false, stride, base + column * 16);
            perInstance(6 + column);
        }
        integerAttribute(10, stride, base + 64);
        perInstance(10);
        integerAttribute(11, stride, base + 68);
        perInstance(11);
        attribute(12, 2, GL_FLOAT, false, stride, base + 72);
        perInstance(12);
        attribute(13, 4, GL_UNSIGNED_BYTE, true, stride, base + 80);
        perInstance(13);
        // 14 = (overlay, uvOffset), 15 = paint: 16 attributes is the GL minimum.
        attribute(14, 4, GL_FLOAT, false, stride, base + 84);
        perInstance(14);
        if (paint) {
            attribute(15, 4, GL_FLOAT, false, stride, base + 100);
            perInstance(15);
        }
        glBindBuffer(GL_ARRAY_BUFFER, previous);
    }

    /**
     * Divisor 1. Core 3.3, else ARB_instanced_arrays: Minecraft asks for 3.2 core, and without FML's early window
     * (Fabric, earlyWindowControl=false) NVIDIA returns exactly 3.2, where LWJGL never loads the core entry point.
     */
    private static void perInstance(int index) {
        if (GL.getCapabilities().OpenGL33) {
            glVertexAttribDivisor(index, 1);
        } else {
            ARBInstancedArrays.glVertexAttribDivisorARB(index, 1);
        }
    }

    private static void attribute(int index, int size, int type, boolean normalized, int stride, long offset) {
        glEnableVertexAttribArray(index);
        glVertexAttribPointer(index, size, type, normalized, stride, offset);
    }

    private static void integerAttribute(int index, int stride, long offset) {
        glEnableVertexAttribArray(index);
        glVertexAttribIPointer(index, 1, GL_UNSIGNED_INT, stride, offset);
    }
}
