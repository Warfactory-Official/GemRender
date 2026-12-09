package com.wf.gemrender.render;

import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.NodeTable;
import org.joml.Matrix4f;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import static org.lwjgl.opengl.GL43C.*;

/**
 * {@link BoneBuffer} heap writes of one upload: copies, and palettes composed from node TRS + resident rigs by
 * {@code shaders/palette_compose.comp}. GL &lt; 4.3 => same jobs on the CPU.
 */
final class PaletteJobs {
    static final int COPY = 0;
    static final int COMPOSE = 1;

    private static final int GROUP_LIMIT = 65535;

    private static final Map<GltfPaletteLayout, Integer> RIG_OFFSETS = new WeakHashMap<>();
    // TODO: rig words of released run-time models are never reclaimed (append-only buffer).
    private static int[] rigWords = new int[4096];
    private static int rigWordCount;

    private static final ComputeState STATE = new ComputeState(new int[]{ComputeBindings.PALETTE_HEAP,
            ComputeBindings.PALETTE_JOBS, ComputeBindings.PALETTE_INPUTS, ComputeBindings.PALETTE_RIGS}, new int[0],
            GL_SHADER_STORAGE_BUFFER, GL_COPY_READ_BUFFER);

    private static boolean probed;
    @Nullable
    private static ComputeProgram program;
    private static int jobBaseLoc;
    private static int jobBuffer, inputBuffer, rigBuffer;
    private static long jobCapacity, inputCapacity;
    private static int rigCapacity, rigUploaded;

    /** {@link #onCpu} scratch; grown, freed by {@link #delete}. */
    @Nullable
    private static FloatBuffer cpuOut;
    /** LWJGL 3.4 / JDK 25: {@code memAddress(buffer)} allocates a segment per call => cached at (re)alloc. */
    private static long cpuOutAddress;
    private static Matrix4f[] cpuNodes = new Matrix4f[0];
    private static final Matrix4f CPU_LOCAL = new Matrix4f();
    private static final float[] CPU_MATRIX = new float[16];

    private PaletteJobs() {
    }

    /** Render thread. False => CPU composition. */
    static boolean gpu() {
        if (!probed) {
            probed = true;
            ComputeProgram built = ComputeProgram.build("palette_compose.comp", ComputeBindings.PALETTE_RIGS,
                    "Bone palettes compose on the CPU");
            if (built != null) {
                init(built);
            }
        }
        return program != null;
    }

    /** Test seam: GPU composition with {@code linked}; GL 4.3 context current. */
    static void init(ComputeProgram linked) {
        program = linked;
        jobBaseLoc = linked.uniform("_gr_jobBase");
        jobBuffer = glGenBuffers();
        inputBuffer = glGenBuffers();
        rigBuffer = glGenBuffers();
        probed = true;
    }

    /** Test seam: CPU composition while a context is current. */
    static void forceCpu() {
        delete();
        probed = true;
    }

    static void delete() {
        if (program != null) {
            program.delete();
            glDeleteBuffers(jobBuffer);
            glDeleteBuffers(inputBuffer);
            glDeleteBuffers(rigBuffer);
        }
        if (cpuOut != null) {
            MemoryUtil.memFree(cpuOut);
            cpuOut = null;
        }
        program = null;
        jobBuffer = inputBuffer = rigBuffer = 0;
        jobCapacity = inputCapacity = 0;
        rigCapacity = rigUploaded = 0;
        probed = false;
    }

    /** Word offset of {@code layout}'s rig, appended on first use. Any thread. */
    static int rig(GltfPaletteLayout layout) {
        synchronized (RIG_OFFSETS) {
            Integer known = RIG_OFFSETS.get(layout);
            if (known != null) {
                return known;
            }
            NodeTable table = layout.nodeTable();
            int nodes = table.nodeCount();
            int fixed = 0;
            for (int slot = 0; slot < nodes; slot++) {
                if (table.fixedLocal(slot) != null) {
                    fixed++;
                }
            }
            List<GltfPaletteLayout.SkinBlock> skins = layout.skins();
            int joints = 0;
            for (GltfPaletteLayout.SkinBlock block : skins) {
                joints += block.jointCount();
            }

            int base = rigWordCount;
            int words = 4 + 3 * nodes + 16 * fixed + 18 * joints;
            if (base + words > rigWords.length) {
                rigWords = Arrays.copyOf(rigWords, Math.max(base + words, rigWords.length * 2));
            }
            int[] w = rigWords;
            w[base] = nodes;
            w[base + 1] = joints;
            w[base + 2] = fixed;
            w[base + 3] = 0;
            int order = base + 4;
            int parents = order + nodes;
            int fixedIndex = parents + nodes;
            int fixedMatrices = fixedIndex + nodes;
            System.arraycopy(table.evaluationOrder(), 0, w, order, nodes);
            System.arraycopy(table.parentSlots(), 0, w, parents, nodes);
            float[] matrix = new float[16];
            int f = 0;
            for (int slot = 0; slot < nodes; slot++) {
                Matrix4f local = table.fixedLocal(slot);
                if (local == null) {
                    w[fixedIndex + slot] = -1;
                    continue;
                }
                w[fixedIndex + slot] = f;
                putMatrix(w, fixedMatrices + f * 16, local, matrix);
                f++;
            }
            int pairs = fixedMatrices + fixed * 16;
            int inverse = pairs + joints * 2;
            int j = 0;
            for (GltfPaletteLayout.SkinBlock block : skins) {
                for (int k = 0; k < block.jointCount(); k++, j++) {
                    w[pairs + j * 2] = block.base() + k;
                    w[pairs + j * 2 + 1] = block.jointSlots()[k];
                    putMatrix(w, inverse + j * 16, block.inverseBind()[k], matrix);
                }
            }
            rigWordCount = base + words;
            RIG_OFFSETS.put(layout, base);
            return base;
        }
    }

    private static void putMatrix(int[] out, int at, Matrix4f m, float[] scratch) {
        m.get(scratch);
        for (int i = 0; i < 16; i++) {
            out[at + i] = Float.floatToRawIntBits(scratch[i]);
        }
    }

    /** {@code batch} into {@code heap}; render thread. */
    static void execute(int heap, Batch batch) {
        if (gpu()) {
            dispatch(heap, batch);
        } else {
            onCpu(heap, batch);
        }
    }

    private static void dispatch(int heap, Batch batch) {
        STATE.save();
        try {
            uploadRigs();
            jobCapacity = stream(jobBuffer, jobCapacity, batch.jobs.position(0).limit(batch.jobCount * 4));
            inputCapacity = stream(inputBuffer, inputCapacity, batch.inputs.position(0).limit(Math.max(1,
                    batch.inputCount)));
            batch.jobs.clear();
            batch.inputs.clear();

            program.use();
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.PALETTE_HEAP, heap);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.PALETTE_JOBS, jobBuffer);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.PALETTE_INPUTS, inputBuffer);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.PALETTE_RIGS, rigBuffer);
            for (int first = 0; first < batch.jobCount; first += GROUP_LIMIT) {
                glUniform1i(jobBaseLoc, first);
                glDispatchCompute(Math.min(GROUP_LIMIT, batch.jobCount - first), 1, 1);
            }
            glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_BUFFER_UPDATE_BARRIER_BIT);
        } finally {
            STATE.restore();
        }
    }

    /** Orphaned stream write; returns the capacity. */
    private static long stream(int buffer, long capacity, java.nio.Buffer data) {
        long bytes = (long) data.remaining() * 4L;
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffer);
        if (bytes > capacity) {
            capacity = Long.highestOneBit(Math.max(bytes - 1, 1)) * 2;
        }
        glBufferData(GL_SHADER_STORAGE_BUFFER, capacity, GL_STREAM_DRAW);
        if (data instanceof IntBuffer ints) {
            glBufferSubData(GL_SHADER_STORAGE_BUFFER, 0L, ints);
        } else {
            glBufferSubData(GL_SHADER_STORAGE_BUFFER, 0L, (FloatBuffer) data);
        }
        return capacity;
    }

    /** Rig words appended since the last dispatch; grown GPU-side. Generic SSBO + copy-read bindings clobbered. */
    private static void uploadRigs() {
        synchronized (RIG_OFFSETS) {
            if (rigWordCount == rigUploaded) {
                return;
            }
            if (rigWordCount > rigCapacity) {
                int grown = Math.max(rigWordCount, Math.max(4096, rigCapacity * 2));
                int buffer = glGenBuffers();
                glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffer);
                glBufferData(GL_SHADER_STORAGE_BUFFER, (long) grown * 4L, GL_STATIC_DRAW);
                if (rigUploaded > 0) {
                    glBindBuffer(GL_COPY_READ_BUFFER, rigBuffer);
                    glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_SHADER_STORAGE_BUFFER, 0L, 0L, (long) rigUploaded * 4L);
                }
                glDeleteBuffers(rigBuffer);
                rigBuffer = buffer;
                rigCapacity = grown;
            }
            IntBuffer words = MemoryUtil.memAllocInt(rigWordCount - rigUploaded);
            try {
                words.put(rigWords, rigUploaded, rigWordCount - rigUploaded).flip();
                glBindBuffer(GL_SHADER_STORAGE_BUFFER, rigBuffer);
                glBufferSubData(GL_SHADER_STORAGE_BUFFER, (long) rigUploaded * 4L, words);
            } finally {
                MemoryUtil.memFree(words);
            }
            rigUploaded = rigWordCount;
        }
    }

    private static void onCpu(int heap, Batch batch) {
        int[] words;
        synchronized (RIG_OFFSETS) {
            words = rigWords;
        }
        int previous = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        try {
            glBindBuffer(GL_ARRAY_BUFFER, heap);
            for (int i = 0; i < batch.jobCount; i++) {
                int kind = batch.jobs.get(i * 4);
                int dst = batch.jobs.get(i * 4 + 1);
                int src = batch.jobs.get(i * 4 + 2);
                int last = batch.jobs.get(i * 4 + 3);
                if (kind == COPY) {
                    nglBufferSubData(GL_ARRAY_BUFFER, (long) dst * 4L, (long) last * 4L,
                            batch.inputsAddress + (long) src * 4L);
                    continue;
                }
                FloatBuffer out = composeOnCpu(words, last, batch.inputs, src);
                nglBufferSubData(GL_ARRAY_BUFFER, (long) dst * 4L, (long) out.limit() * 4L, cpuOutAddress);
            }
        } finally {
            glBindBuffer(GL_ARRAY_BUFFER, previous);
        }
    }

    private static FloatBuffer cpuOut(int floats) {
        if (cpuOut == null || cpuOut.capacity() < floats) {
            int capacity = Math.max(floats, 256 * 16);
            cpuOut = cpuOut == null ? MemoryUtil.memAllocFloat(capacity) : MemoryUtil.memRealloc(cpuOut, capacity);
            cpuOutAddress = MemoryUtil.memAddress(cpuOut);
        }
        cpuOut.clear();
        return cpuOut;
    }

    /** {@code palette_compose.comp} in Java: palette of rig {@code rig} from TRS at {@code inputs[src]}. */
    private static FloatBuffer composeOnCpu(int[] w, int rig, FloatBuffer inputs, int src) {
        int nodeCount = w[rig];
        int jointCount = w[rig + 1];
        int order = rig + 4;
        int parents = order + nodeCount;
        int fixedIndex = parents + nodeCount;
        int fixedMatrices = fixedIndex + nodeCount;
        int pairs = fixedMatrices + w[rig + 2] * 16;
        int inverse = pairs + jointCount * 2;
        int floats = nodeCount * 16;
        for (int j = 0; j < jointCount; j++) {
            floats = Math.max(floats, (w[pairs + j * 2] + 1) * 16);
        }
        FloatBuffer out = cpuOut(floats);
        if (cpuNodes.length < nodeCount) {
            int from = cpuNodes.length;
            cpuNodes = Arrays.copyOf(cpuNodes, Math.max(nodeCount, 256));
            for (int i = from; i < cpuNodes.length; i++) {
                cpuNodes[i] = new Matrix4f();
            }
        }
        Matrix4f[] nodes = cpuNodes;
        Matrix4f local = CPU_LOCAL;
        for (int k = 0; k < nodeCount; k++) {
            int slot = w[order + k];
            int parent = w[parents + slot];
            int fixedAt = w[fixedIndex + slot];
            if (fixedAt >= 0) {
                rigMatrix(w, fixedMatrices + fixedAt * 16, CPU_MATRIX, local);
            } else {
                int at = src + slot * NodeTable.TRS_STRIDE;
                local.translationRotateScale(inputs.get(at), inputs.get(at + 1), inputs.get(at + 2),
                        inputs.get(at + 3), inputs.get(at + 4), inputs.get(at + 5), inputs.get(at + 6),
                        inputs.get(at + 7), inputs.get(at + 8), inputs.get(at + 9));
            }
            if (parent < 0) {
                nodes[slot].set(local);
            } else {
                nodes[parent].mul(local, nodes[slot]);
            }
        }
        for (int slot = 0; slot < nodeCount; slot++) {
            nodes[slot].get(slot * 16, out);
        }
        for (int j = 0; j < jointCount; j++) {
            int slot = w[pairs + j * 2];
            rigMatrix(w, inverse + j * 16, CPU_MATRIX, local);
            nodes[w[pairs + j * 2 + 1]].mul(local, local)
                    .get(slot * 16, out);
        }
        return out.limit(floats);
    }

    private static void rigMatrix(int[] w, int at, float[] scratch, Matrix4f out) {
        for (int i = 0; i < 16; i++) {
            scratch[i] = Float.intBitsToFloat(w[at + i]);
        }
        out.set(scratch);
    }

    /** One upload's jobs: {@code (kind, heap float, input float, copy floats | rig word)}. */
    static final class Batch {
        private IntBuffer jobs = MemoryUtil.memAllocInt(256);
        private FloatBuffer inputs = MemoryUtil.memAllocFloat(16384);
        private long inputsAddress = MemoryUtil.memAddress(inputs);
        private int jobCount;
        private int inputCount;
        private int writtenFloats;

        boolean isEmpty() {
            return jobCount == 0;
        }

        /** Heap floats these jobs write. */
        int writtenFloats() {
            return writtenFloats;
        }

        /** Floats crossing the bus: inputs + job words. */
        int sentFloats() {
            return inputCount + jobCount * 4;
        }

        void copy(int heapFloat, float[] data, int length) {
            int src = input(data, length);
            job(COPY, heapFloat, src, length);
            writtenFloats += length;
        }

        void compose(int heapFloat, GltfPaletteLayout layout, float[] state) {
            int src = input(state, layout.nodeTable().nodeCount() * NodeTable.TRS_STRIDE);
            job(COMPOSE, heapFloat, src, rig(layout));
            writtenFloats += layout.size() * BoneBuffer.FLOATS_PER_MATRIX;
        }

        private int input(float[] data, int length) {
            if (inputCount + length > inputs.capacity()) {
                inputs = MemoryUtil.memRealloc(inputs, Math.max(inputCount + length, inputs.capacity() * 2));
                inputsAddress = MemoryUtil.memAddress(inputs);
            }
            int at = inputCount;
            inputs.put(at, data, 0, length);
            inputCount += length;
            return at;
        }

        private void job(int kind, int dst, int src, int last) {
            if ((jobCount + 1) * 4 > jobs.capacity()) {
                jobs = MemoryUtil.memRealloc(jobs, jobs.capacity() * 2);
            }
            int at = jobCount * 4;
            jobs.put(at, kind).put(at + 1, dst).put(at + 2, src).put(at + 3, last);
            jobCount++;
        }

        void clear() {
            jobCount = 0;
            inputCount = 0;
            writtenFloats = 0;
        }
    }
}
