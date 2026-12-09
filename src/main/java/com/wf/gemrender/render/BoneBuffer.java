package com.wf.gemrender.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.NodeTable;
import org.joml.Matrix4fc;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

import static org.lwjgl.opengl.GL32C.*;

/**
 * Resident bone heap behind one texture buffer. Every block is keyed by content: a palette, float block or node state
 * seen again (static pose, shared instant, next frame) returns the resident base and sends nothing. Blocks unused for
 * a whole frame ({@link FrameBoundary}) are freed; bases stay valid while used.
 *
 * <p>Freed spans are rewritten without a fence: every heap write is a GL command (compute or buffer update) ordered
 * after the draws that read the old block. Never map the heap.
 */
public final class BoneBuffer {
    public static final int TEXTURE_UNIT = TextureUnits.BONES;

    public static final int FLOATS_PER_MATRIX = 16;
    private static final int INITIAL_MATRICES = 4096;
    private static final int POOLED_ENTRIES = 4096;

    private static final int PALETTE = 0, FLOATS = 1, STATE = 2;

    private static final BoneBuffer INSTANCE = new BoneBuffer(TextureUnits.BONES, "world");

    private static final BoneBuffer DIRECT = new BoneBuffer(TextureUnits.BONES, "direct");

    private final int unit;

    private final String name;

    private final Object lock = new Object();

    private int bufferId;
    private int textureId;
    private int residentMatrices;

    private final Spans spans = new Spans(INITIAL_MATRICES);
    private final EntryTable entries = new EntryTable();
    private final Entry probe = new Entry();
    private final Consumer<Entry> evict = this::evicted;
    private final ArrayDeque<Entry> pool = new ArrayDeque<>();
    private final PaletteJobs.Batch jobs = new PaletteJobs.Batch();
    private float[] scratch = new float[256 * FLOATS_PER_MATRIX];

    /** {@link #addSharedPalette} bases this frame. */
    private final Map<Object, Integer> shared = new IdentityHashMap<>();

    private int frame;

    private volatile int lastUploadedCount;

    private long requests, hits, composed, writtenFloats, sentFloats;

    private BoneBuffer(int unit, String name) {
        this.unit = unit;
        this.name = name;
    }

    public static BoneBuffer getInstance() {
        return INSTANCE;
    }

    public static BoneBuffer direct() {
        return DIRECT;
    }

    public int unit() {
        return unit;
    }

    public int addPalette(Matrix4fc[] palette) {
        return addPalette(palette, palette.length);
    }

    public int addPalette(Matrix4fc[] palette, int count) {
        synchronized (lock) {
            int floats = count * FLOATS_PER_MATRIX;
            float[] data = scratch(floats);
            for (int i = 0; i < count; i++) {
                palette[i].get(data, i * FLOATS_PER_MATRIX);
            }
            return resident(PALETTE, null, data, floats);
        }
    }

    /**
     * Palette of {@code layout} composed from node {@code state} (TRS part read), on the GPU where compute exists.
     * Same base as {@link #addPalette} of what {@code GltfPose} would compose.
     */
    public int addState(GltfPaletteLayout layout, float[] state) {
        synchronized (lock) {
            return resident(STATE, layout, state, layout.nodeTable()
                    .nodeCount() * NodeTable.TRS_STRIDE);
        }
    }

    /**
     * {@link #addPalette}, looked up once per frame per array: later calls with the same array (identity) this
     * frame return the first base. Contents MUST NOT change within the frame. Rest palettes, anything many instances
     * share.
     */
    public int addSharedPalette(Matrix4fc[] palette, int count) {
        synchronized (lock) {
            Integer base = shared.get(palette);
            if (base != null) {
                return base;
            }
            int staged = addPalette(palette, count);
            shared.put(palette, staged);
            return staged;
        }
    }

    /** Float offset of {@code block[0..length)}, matrix-aligned. Morph deltas, per-joint UVs. */
    public int addFloatBlock(float[] block, int length) {
        return addMorphBlock(block, length);
    }

    public int addMorphBlock(float[] block, int length) {
        synchronized (lock) {
            return resident(FLOATS, null, block, length) * FLOATS_PER_MATRIX;
        }
    }

    private float[] scratch(int floats) {
        if (scratch.length < floats) {
            scratch = new float[floats];
        }
        return scratch;
    }

    /** Matrix base of {@code data[0..length)} under {@code kind}; staged on a miss. Holds {@link #lock}. */
    private int resident(int kind, Object owner, float[] data, int length) {
        requests++;
        Entry found = entries.find(probe.set(kind, owner, data, length));
        if (found != null) {
            found.frame = frame;
            hits++;
            return found.base;
        }
        int matrices = kind == STATE ? ((GltfPaletteLayout) owner).size()
                : (length + FLOATS_PER_MATRIX - 1) / FLOATS_PER_MATRIX;
        Entry entry = pool.isEmpty() ? new Entry() : pool.poll();
        entry.copy(probe);
        probe.set(PALETTE, null, entry.data, 0);
        entry.base = allocate(matrices);
        entry.matrices = matrices;
        entry.frame = frame;
        entries.add(entry);
        if (kind == STATE) {
            jobs.compose(entry.base * FLOATS_PER_MATRIX, (GltfPaletteLayout) owner, data);
            composed++;
        } else {
            jobs.copy(entry.base * FLOATS_PER_MATRIX, data, length);
        }
        return entry.base;
    }

    private int allocate(int matrices) {
        int at = spans.take(matrices);
        while (at < 0) {
            spans.grow(Math.max(spans.capacity() * 2, spans.capacity() + matrices));
            at = spans.take(matrices);
        }
        return at;
    }

    /** Matrices written by the last upload. */
    public int lastUploadedCount() {
        return lastUploadedCount;
    }

    public boolean isInitialized() {
        return textureId != 0;
    }

    public int textureId() {
        return textureId;
    }

    /** Staged writes into the heap (grown first), then bound. */
    public void uploadAndBind() {
        RenderSystem.assertOnRenderThread();

        synchronized (lock) {
            if (textureId == 0) {
                textureId = glGenTextures();
                GemRender.LOGGER.info("Bone heap '{}' created on texture unit {}", name, unit);
            }
            if (residentMatrices < spans.capacity()) {
                resize();
            }
            lastUploadedCount = (jobs.writtenFloats() + FLOATS_PER_MATRIX - 1) / FLOATS_PER_MATRIX;
            if (!jobs.isEmpty()) {
                writtenFloats += jobs.writtenFloats();
                sentFloats += jobs.sentFloats();
                PaletteJobs.execute(bufferId, jobs);
                jobs.clear();
            }
        }

        bind();
    }

    /** Copies resident content into a buffer of {@link Spans#capacity()}; bases unchanged. */
    private void resize() {
        int texels = spans.capacity() * FLOATS_PER_MATRIX;
        if (texels > glGetInteger(GL_MAX_TEXTURE_BUFFER_SIZE)) {
            throw new IllegalStateException("bone heap '" + name + "' needs " + texels + " texels, over "
                    + "GL_MAX_TEXTURE_BUFFER_SIZE");
        }
        int previousRead = glGetInteger(GL_COPY_READ_BUFFER);
        int previousWrite = glGetInteger(GL_COPY_WRITE_BUFFER);
        int buffer = glGenBuffers();
        try {
            glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
            glBufferData(GL_COPY_WRITE_BUFFER, (long) texels * Float.BYTES, GL_DYNAMIC_DRAW);
            if (residentMatrices > 0) {
                glBindBuffer(GL_COPY_READ_BUFFER, bufferId);
                glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0L, 0L,
                        (long) residentMatrices * FLOATS_PER_MATRIX * Float.BYTES);
            }
        } finally {
            glBindBuffer(GL_COPY_READ_BUFFER, previousRead);
            glBindBuffer(GL_COPY_WRITE_BUFFER, previousWrite);
        }
        if (bufferId != 0) {
            glDeleteBuffers(bufferId);
        }
        bufferId = buffer;
        residentMatrices = spans.capacity();

        int previousUnit = TextureUnits.activate(unit);
        try {
            glBindTexture(GL_TEXTURE_BUFFER, textureId);
            glTexBuffer(GL_TEXTURE_BUFFER, GL_R32F, bufferId);
        } finally {
            TextureUnits.restore(previousUnit);
        }
        GemRender.LOGGER.debug("Bone heap '{}' grown to {} matrices", name, residentMatrices);
    }

    public void bind() {
        int previousUnit = TextureUnits.activate(unit);
        try {
            glBindTexture(GL_TEXTURE_BUFFER, textureId);
        } finally {
            TextureUnits.restore(previousUnit);
        }
    }

    /** {@link FrameBoundary} only: blocks unused since the last boundary are freed. */
    public void endFrame() {
        synchronized (lock) {
            frame++;
            shared.clear();
            entries.evictBefore(frame - 1, evict);
        }
    }

    private void evicted(Entry entry) {
        spans.free(entry.base, entry.matrices);
        if (pool.size() < POOLED_ENTRIES) {
            entry.owner = null;
            pool.add(entry);
        }
    }

    /** Lookups answered resident / all, blocks composed on the GPU, KiB written / sent since {@link #resetStats}. */
    public String stats() {
        synchronized (lock) {
            return String.format(Locale.ROOT, "bones(hits=%d/%d,composed=%d,writtenKiB=%d,sentKiB=%d,resident=%d)",
                    hits, requests, composed, writtenFloats * 4 / 1024, sentFloats * 4 / 1024, entries.size());
        }
    }

    int residentBlocks() {
        synchronized (lock) {
            return entries.size();
        }
    }

    public void resetStats() {
        synchronized (lock) {
            requests = hits = composed = writtenFloats = sentFloats = 0;
        }
    }

    public void delete() {
        RenderSystem.assertOnRenderThread();
        synchronized (lock) {
            if (textureId != 0) {
                glDeleteTextures(textureId);
                glDeleteBuffers(bufferId);
                textureId = 0;
                bufferId = 0;
            }
            residentMatrices = 0;
            entries.clear();
            shared.clear();
            jobs.clear();
            spans.reset(INITIAL_MATRICES);
        }
    }

    /** Key and resident record in one; {@link #probe} wraps caller arrays, stored entries own a copy. */
    private static final class Entry {
        private int kind;
        private Object owner;
        private float[] data = new float[0];
        private int length;
        private int hash;

        private int base;
        private int matrices;
        private int frame;

        Entry set(int kind, Object owner, float[] data, int length) {
            this.kind = kind;
            this.owner = owner;
            this.data = data;
            this.length = length;
            // 4 independent chains: one serial h * 31 chain = multiply latency per float. Raw bits: NaN payloads
            // hashing apart only miss (equals is Arrays.equals).
            int h0 = kind * 31 + System.identityHashCode(owner), h1 = 0, h2 = 0, h3 = 0;
            int i = 0;
            for (; i + 3 < length; i += 4) {
                h0 = h0 * 31 + Float.floatToRawIntBits(data[i]);
                h1 = h1 * 31 + Float.floatToRawIntBits(data[i + 1]);
                h2 = h2 * 31 + Float.floatToRawIntBits(data[i + 2]);
                h3 = h3 * 31 + Float.floatToRawIntBits(data[i + 3]);
            }
            for (; i < length; i++) {
                h0 = h0 * 31 + Float.floatToRawIntBits(data[i]);
            }
            this.hash = ((h0 * 31 + h1) * 31 + h2) * 31 + h3;
            return this;
        }

        void copy(Entry from) {
            if (data.length < from.length) {
                data = new float[from.length];
            }
            System.arraycopy(from.data, 0, data, 0, from.length);
            kind = from.kind;
            owner = from.owner;
            length = from.length;
            hash = from.hash;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Entry e && e.hash == hash && e.kind == kind && e.owner == owner
                    && e.length == length && Arrays.equals(data, 0, length, e.data, 0, length);
        }

        @Override
        public int hashCode() {
            return hash;
        }
    }

    /** Open addressing, linear probing, backward-shift delete: no per-insert allocation. */
    private static final class EntryTable {
        private Entry[] slots = new Entry[1024];
        private Entry[] spare = new Entry[1024];
        private int size;

        Entry find(Entry key) {
            int mask = slots.length - 1;
            for (int i = mix(key.hash) & mask; ; i = (i + 1) & mask) {
                Entry at = slots[i];
                if (at == null || at.equals(key)) {
                    return at;
                }
            }
        }

        void add(Entry entry) {
            if ((size + 1) * 2 > slots.length) {
                Entry[] old = slots;
                slots = new Entry[old.length * 2];
                for (Entry e : old) {
                    if (e != null) {
                        place(e);
                    }
                }
            }
            place(entry);
            size++;
        }

        private void place(Entry entry) {
            int mask = slots.length - 1;
            int i = mix(entry.hash) & mask;
            while (slots[i] != null) {
                i = (i + 1) & mask;
            }
            slots[i] = entry;
        }

        /** Removes entries last used before {@code frame}, each handed to {@code removed}. Rehashes survivors. */
        void evictBefore(int frame, Consumer<Entry> removed) {
            Entry[] old = slots;
            if (spare.length != old.length) {
                spare = new Entry[old.length];
            }
            slots = spare;
            spare = old;
            for (int i = 0; i < old.length; i++) {
                Entry at = old[i];
                if (at == null) {
                    continue;
                }
                old[i] = null;
                if (at.frame < frame) {
                    removed.accept(at);
                    size--;
                } else {
                    place(at);
                }
            }
        }

        int size() {
            return size;
        }

        void clear() {
            Arrays.fill(slots, null);
            Arrays.fill(spare, null);
            size = 0;
        }

        private static int mix(int hash) {
            return hash ^ (hash >>> 16);
        }
    }
}
