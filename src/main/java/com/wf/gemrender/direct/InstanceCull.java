package com.wf.gemrender.direct;

import com.wf.gemrender.render.GlState;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.skin.BoneAttributeCodec;
import com.wf.gemrender.gltf.skin.SkinnedBounds;
import com.wf.gemrender.render.BoneBuffer;
import com.wf.gemrender.render.ComputeBindings;
import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.render.ComputeState;
import com.wf.gemrender.render.Spans;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4fc;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.Locale;

import static org.lwjgl.opengl.GL43C.*;

/**
 * Direct-path frustum cull ({@code shaders/direct_cull.comp}): per instance, the part's bone boxes posed by its
 * palette in the bone heap, tested against the flush's clip volume; survivors compacted into the ring's
 * {@link InstanceRing#mirror}, one indirect command per batch. GL &lt; 4.3 => {@link #available} false, every instance
 * drawn.
 */
final class InstanceCull {
    /** Batch table entry; {@code DrawElementsIndirectCommand} written over its first 5 words. */
    static final int ENTRY_BYTES = 32;
    /**
     * Below this many indices per batch: records copied, drawn direct with the CPU count. Indirect draw measured
     * +0.34 us GPU each on radeonsi (1176 one-instance armour batches: flush 0.42 -> 0.81 ms) ~= a small draw's whole
     * cost. TODO: value unmeasured; tune on an instance-heavy scene.
     */
    private static final long MIN_INDICES = 1 << 16;
    private static final int GROUP_LIMIT = 65535;
    private static final int BOX_FLOATS = 8;
    private static final int INITIAL_BOXES = 4096;

    private static final ComputeState STATE = new ComputeState(new int[]{ComputeBindings.CULL_RECORDS,
            ComputeBindings.CULL_CULLED, ComputeBindings.CULL_BOUNDS, ComputeBindings.CULL_VISIBLE}, new int[0],
            GL_SHADER_STORAGE_BUFFER, GL_COPY_READ_BUFFER);

    private static boolean probed;
    @Nullable
    private static ComputeProgram program;
    private static int viewProjectionLoc, tableLoc, groupBaseLoc, countLoc;
    private static int boundsBuffer, visibleBuffer;

    private static final Spans SPANS = new Spans(INITIAL_BOXES);
    private static float[] boxes = new float[INITIAL_BOXES * BOX_FLOATS];
    private static int boxCount;
    /** Boxes written since the last upload: {@code [dirtyFrom, dirtyTo)}. */
    private static int dirtyFrom = Integer.MAX_VALUE, dirtyTo;
    /** GPU buffer size in boxes. */
    private static int boxCapacity;

    private static long submitted;

    private InstanceCull() {
    }

    /** Render thread. */
    static boolean available() {
        if (!probed) {
            probed = true;
            ComputeProgram built = ComputeProgram.build("direct_cull.comp", ComputeBindings.CULL_VISIBLE,
                    "Direct path draws unculled");
            if (built != null) {
                init(built, BoneBuffer.direct()
                        .unit());
            }
        }
        return program != null;
    }

    /** {@code linked}, bones sampled from texture unit {@code boneUnit}; GL 4.3 context current. Tests. */
    static void init(ComputeProgram linked, int boneUnit) {
        program = linked;
        viewProjectionLoc = linked.uniform("_gr_viewProjection");
        tableLoc = linked.uniform("_gr_table");
        groupBaseLoc = linked.uniform("_gr_groupBase");
        countLoc = linked.uniform("_gr_count");
        int previous = glGetInteger(GL_CURRENT_PROGRAM);
        linked.use();
        glUniform1i(linked.uniform("_gemrender_bones"), boneUnit);
        GlState.restoreProgram(previous);

        int previousSsbo = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
        visibleBuffer = glGenBuffers();
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, visibleBuffer);
        glBufferData(GL_SHADER_STORAGE_BUFFER, 4L, GL_DYNAMIC_READ);
        glClearBufferData(GL_SHADER_STORAGE_BUFFER, GL_R32UI, GL_RED_INTEGER, GL_UNSIGNED_INT, (IntBuffer) null);
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, previousSsbo);
        boundsBuffer = glGenBuffers();
        boxCapacity = 0;
        probed = true;
    }

    static void delete() {
        if (program != null) {
            program.delete();
            glDeleteBuffers(boundsBuffer);
            glDeleteBuffers(visibleBuffer);
        }
        program = null;
        boundsBuffer = visibleBuffer = 0;
        boxCapacity = 0;
        freeAll();
        probed = false;
    }

    static boolean worth(int instances, int indexCount, int boxes) {
        return boxes > 0 && (long) instances * indexCount >= MIN_INDICES;
    }

    /** Every part freed (resource reload): box space restarts. */
    static void freeAll() {
        SPANS.reset(INITIAL_BOXES);
        boxCount = 0;
        dirtyFrom = Integer.MAX_VALUE;
        dirtyTo = 0;
    }

    /**
     * Boxes of {@code geometry} per palette slot; returns {@code (first box, count)} packed as
     * {@code first << 32 | count}, released by {@link #free}. Morphed geometry => {@code model}'s whole-model bounds
     * (they carry morph extents).
     */
    static long register(MeshGeometry geometry, SkinnedBounds model) {
        return geometry.vertexCount() == 0 ? 0L : register(morphed(geometry) ? model : partBounds(geometry));
    }

    /** An unmorphed mesh's {@link #partBounds}. */
    static long register(SkinnedBounds bounds) {
        int count = bounds.size();
        if (count == 0) {
            return 0L;
        }
        int first = SPANS.take(count);
        while (first < 0) {
            SPANS.grow(Math.max(SPANS.capacity() * 2, SPANS.capacity() + count));
            first = SPANS.take(count);
        }
        if (SPANS.capacity() * BOX_FLOATS > boxes.length) {
            boxes = Arrays.copyOf(boxes, SPANS.capacity() * BOX_FLOATS);
        }
        float[] box = new float[6];
        for (int i = 0; i < count; i++) {
            bounds.box(i, box);
            int at = (first + i) * BOX_FLOATS;
            boxes[at] = (box[0] + box[3]) * 0.5f;
            boxes[at + 1] = (box[1] + box[4]) * 0.5f;
            boxes[at + 2] = (box[2] + box[5]) * 0.5f;
            boxes[at + 3] = Float.intBitsToFloat(bounds.slot(i));
            // Half-extent from the rounded centre must still reach both faces.
            boxes[at + 4] = Math.max(boxes[at] - box[0], box[3] - boxes[at]);
            boxes[at + 5] = Math.max(boxes[at + 1] - box[1], box[4] - boxes[at + 1]);
            boxes[at + 6] = Math.max(boxes[at + 2] - box[2], box[5] - boxes[at + 2]);
            boxes[at + 7] = 0.0f;
        }
        boxCount += count;
        dirtyFrom = Math.min(dirtyFrom, first);
        dirtyTo = Math.max(dirtyTo, first + count);
        return (long) first << 32 | count;
    }

    /** A {@link #register}ed span back to the free list; render thread. */
    static void free(int first, int count) {
        if (count > 0) {
            SPANS.free(first, count);
            boxCount -= count;
        }
    }

    static boolean morphed(MeshGeometry geometry) {
        for (int v = 0; v < geometry.vertexCount(); v++) {
            if (geometry.morphSet(v) != 0) {
                return true;
            }
        }
        return false;
    }

    /** {@link SkinnedBounds.Builder#add} over the uploaded vertex encoding. Any thread. */
    static SkinnedBounds partBounds(MeshGeometry geometry) {
        SkinnedBounds.Builder builder = new SkinnedBounds.Builder();
        for (int v = 0; v < geometry.vertexCount(); v++) {
            float x = geometry.position(v, 0);
            float y = geometry.position(v, 1);
            float z = geometry.position(v, 2);
            int packed = geometry.packedJoints(v);
            boolean any = false;
            for (int influence = 0; influence < BoneAttributeCodec.INFLUENCES; influence++) {
                if (geometry.weightChannel(v, influence) > 0.0f) {
                    builder.addBox(BoneAttributeCodec.unpackJoint(packed, influence), x, y, z, x, y, z);
                    any = true;
                }
            }
            if (!any) {
                builder.addBox(BoneAttributeCodec.unpackJoint(packed, 0), x, y, z, x, y, z);
            }
        }
        return builder.build();
    }

    /**
     * Culls {@code batches} table entries at byte {@code tableByte} of {@code ring}'s committed reservation into its
     * mirror. Bone heap bound and its writes fenced by a texture-fetch barrier before. GL state it touches restored.
     */
    static void dispatch(InstanceRing ring, int tableByte, int batches, int instances, Matrix4fc viewProjection) {
        STATE.save();
        try {
            uploadBoxes();
            program.use();
            try (MemoryStack stack = MemoryStack.stackPush()) {
                glUniformMatrix4fv(viewProjectionLoc, false, viewProjection.get(stack.mallocFloat(16)));
            }
            glUniform1ui(tableLoc, tableByte / 4);
            glUniform1i(countLoc, DirectStats.enabled() ? 1 : 0);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.CULL_RECORDS, ring.buffer());
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.CULL_CULLED, ring.mirror());
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.CULL_BOUNDS, boundsBuffer);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.CULL_VISIBLE, visibleBuffer);
            for (int first = 0; first < batches; first += GROUP_LIMIT) {
                glUniform1ui(groupBaseLoc, first);
                glDispatchCompute(Math.min(GROUP_LIMIT, batches - first), 1, 1);
            }
            glMemoryBarrier(GL_COMMAND_BARRIER_BIT | GL_VERTEX_ATTRIB_ARRAY_BARRIER_BIT);
            submitted += instances;
        } finally {
            STATE.restore();
        }
    }

    /** Boxes written since the last dispatch; grown GPU-side. Generic SSBO + copy-read bindings clobbered. */
    private static void uploadBoxes() {
        if (dirtyFrom >= dirtyTo) {
            return;
        }
        int capacity = SPANS.capacity();
        if (capacity > boxCapacity) {
            int buffer = glGenBuffers();
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffer);
            glBufferData(GL_SHADER_STORAGE_BUFFER, (long) capacity * BOX_FLOATS * 4L, GL_STATIC_DRAW);
            if (boxCapacity > 0) {
                glBindBuffer(GL_COPY_READ_BUFFER, boundsBuffer);
                glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_SHADER_STORAGE_BUFFER, 0L, 0L,
                        (long) boxCapacity * BOX_FLOATS * 4L);
            }
            glDeleteBuffers(boundsBuffer);
            boundsBuffer = buffer;
            boxCapacity = capacity;
        }
        int from = dirtyFrom, to = Math.min(dirtyTo, capacity);
        FloatBuffer fresh = MemoryUtil.memAllocFloat((to - from) * BOX_FLOATS);
        try {
            fresh.put(boxes, from * BOX_FLOATS, (to - from) * BOX_FLOATS).flip();
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, boundsBuffer);
            glBufferSubData(GL_SHADER_STORAGE_BUFFER, (long) from * BOX_FLOATS * 4L, fresh);
        } finally {
            MemoryUtil.memFree(fresh);
        }
        dirtyFrom = Integer.MAX_VALUE;
        dirtyTo = 0;
    }

    /** Instances drawn since {@link #resetStats}; GPU readback (stall): stats only. */
    static long visible() {
        int previous = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer out = stack.mallocInt(1);
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, visibleBuffer);
            glGetBufferSubData(GL_SHADER_STORAGE_BUFFER, 0L, out);
            return Integer.toUnsignedLong(out.get(0));
        } finally {
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, previous);
        }
    }

    static void resetStats() {
        submitted = 0;
        if (program != null) {
            int previous = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, visibleBuffer);
            glClearBufferData(GL_SHADER_STORAGE_BUFFER, GL_R32UI, GL_RED_INTEGER, GL_UNSIGNED_INT, (IntBuffer) null);
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, previous);
        }
    }

    static String stats() {
        if (program == null) {
            return "cull(off)";
        }
        return String.format(Locale.ROOT, "cull(visible=%d/%d,boxes=%d)", visible(), submitted, boxCount);
    }
}
