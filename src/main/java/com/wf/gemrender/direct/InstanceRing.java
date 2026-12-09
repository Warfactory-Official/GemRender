package com.wf.gemrender.direct;

import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryUtil;

import java.util.Locale;

import static org.lwjgl.opengl.GL15C.GL_STREAM_DRAW;
import static org.lwjgl.opengl.GL15C.glBindBuffer;
import static org.lwjgl.opengl.GL15C.glBufferData;
import static org.lwjgl.opengl.GL15C.glDeleteBuffers;
import static org.lwjgl.opengl.GL15C.glGenBuffers;
import static org.lwjgl.opengl.GL15C.nglBufferSubData;
import static org.lwjgl.opengl.GL30C.GL_MAP_WRITE_BIT;
import static org.lwjgl.opengl.GL30C.nglMapBufferRange;
import static org.lwjgl.opengl.GL31C.GL_COPY_WRITE_BUFFER;
import static org.lwjgl.opengl.GL32C.*;
import static org.lwjgl.opengl.GL44C.GL_MAP_COHERENT_BIT;
import static org.lwjgl.opengl.GL44C.GL_MAP_PERSISTENT_BIT;
import static org.lwjgl.opengl.GL44C.glBufferStorage;

/**
 * Every direct-path draw's instance records in one buffer, {@link #SEGMENTS} fenced segments; one flush = one
 * contiguous reservation inside a segment ({@link #begin}, {@link #write} per batch, {@link #commit}, then draws).
 * Persistent mode: coherent mapping, no GL call per write. Else (no buffer storage): one sub-data per flush, orphan on
 * wrap. {@link #cull}: GPU-only {@link #mirror} of equal size, same offsets, covered by the same fences / orphans.
 */
final class InstanceRing {
    private static final int SEGMENTS = 4;
    private static final long MAX_BYTES = 64L << 20;
    private static final int STORAGE_FLAGS = GL_MAP_WRITE_BIT | GL_MAP_PERSISTENT_BIT | GL_MAP_COHERENT_BIT;

    @Nullable
    private static InstanceRing direct;

    private final int stride;
    private final boolean persistent;
    private final boolean baseInstance;
    private final boolean cull;
    private final long[] fences = new long[SEGMENTS];

    private int segmentBytes;
    private int buffer;
    private int mirror;
    private long mapped;
    private int segment;
    private int head;
    /** Current reservation {@code [reserved, end)}. */
    private int reserved;
    private int end;
    /** Sub-data mode: the reservation's bytes before {@link #commit}. */
    private long staging;
    /** Bumped per new buffer: VAOs pointed at an older one re-point. */
    private int generation;

    private long writtenBytes;
    private int grows;
    private int stalls;

    InstanceRing(int stride, int segmentInstances, boolean persistent, boolean baseInstance, boolean cull) {
        if (cull && !baseInstance) {
            throw new IllegalArgumentException("Culled draws are indirect: base instance required");
        }
        this.stride = stride;
        this.persistent = persistent;
        this.baseInstance = baseInstance;
        this.cull = cull;
        allocate(segmentInstances * stride);
    }

    static InstanceRing direct() {
        if (direct == null) {
            GLCapabilities caps = GL.getCapabilities();
            direct = new InstanceRing(ResidentMesh.INSTANCE_STRIDE, 2048, caps.glBufferStorage != 0L,
                    caps.glDrawElementsInstancedBaseInstance != 0L, InstanceCull.available());
        }
        return direct;
    }

    int buffer() {
        return buffer;
    }

    /** {@link InstanceCull} output: compacted records + indirect commands. 0 unless {@link #cull}. */
    int mirror() {
        return mirror;
    }

    boolean cull() {
        return cull;
    }

    int generation() {
        return generation;
    }

    long capacityBytes() {
        return (long) segmentBytes * SEGMENTS;
    }

    /** False: attributes re-pointed per draw at {@code first * stride}. */
    boolean baseInstance() {
        return baseInstance;
    }

    /**
     * Reserves {@code bytes} for one flush's {@link #write}s. Every draw from the previous reservation must already be
     * issued: a fence placed on leaving a segment covers only commands before it.
     */
    void begin(int bytes) {
        if (bytes > segmentBytes) {
            grow(bytes);
        } else if (head + bytes > (segment + 1) * segmentBytes) {
            advance();
        }
        reserved = head;
        end = head + bytes;
    }

    /** {@code bytes} at {@code from}; its first instance index. */
    int write(long from, int bytes) {
        int at = head;
        if (at + bytes > end) {
            throw new IllegalStateException("Instance ring write past its reservation");
        }
        MemoryUtil.memCopy(from, (persistent ? mapped : staging - reserved) + at, bytes);
        head += bytes;
        writtenBytes += bytes;
        return at / stride;
    }

    /** Written records visible to draws issued after. */
    void commit() {
        if (!persistent && head > reserved) {
            glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
            nglBufferSubData(GL_COPY_WRITE_BUFFER, reserved, head - reserved, staging);
            glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
        }
        reserved = head;
        end = head;
    }

    /** Fence the segment left (its draws are all issued); the next one must be free of the previous lap's. */
    private void advance() {
        if (persistent) {
            fences[segment] = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
        }
        segment = (segment + 1) % SEGMENTS;
        head = segment * segmentBytes;
        if (persistent) {
            long fence = fences[segment];
            if (fence != 0L) {
                if (!signalled(fence)) {
                    if ((long) segmentBytes * 2 * SEGMENTS <= MAX_BYTES) {
                        // GPU a lap behind => ring too small for the frames in flight.
                        grow(segmentBytes * 2);
                        return;
                    }
                    stalls++;
                    while (glClientWaitSync(fence, GL_SYNC_FLUSH_COMMANDS_BIT, 1_000_000_000L) == GL_TIMEOUT_EXPIRED) {
                        Thread.onSpinWait();
                    }
                }
                glDeleteSync(fence);
                fences[segment] = 0L;
            }
        } else if (segment == 0) {
            glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
            glBufferData(GL_COPY_WRITE_BUFFER, (long) segmentBytes * SEGMENTS, GL_STREAM_DRAW);
            if (cull) {
                glBindBuffer(GL_COPY_WRITE_BUFFER, mirror);
                glBufferData(GL_COPY_WRITE_BUFFER, (long) segmentBytes * SEGMENTS, GL_DYNAMIC_COPY);
            }
            glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
        }
    }

    private static boolean signalled(long fence) {
        // Flush bit: a fence still in the client queue never signals.
        int status = glClientWaitSync(fence, GL_SYNC_FLUSH_COMMANDS_BIT, 0L);
        return status == GL_ALREADY_SIGNALED || status == GL_CONDITION_SATISFIED;
    }

    /** New buffer; the old one lives on in GL until draws already issued from it finish. */
    private void grow(int minSegmentBytes) {
        grows++;
        release();
        allocate(Math.max(minSegmentBytes, segmentBytes * 2));
    }

    private void allocate(int minSegmentBytes) {
        segmentBytes = (minSegmentBytes + stride - 1) / stride * stride;
        long total = (long) segmentBytes * SEGMENTS;
        buffer = glGenBuffers();
        glBindBuffer(GL_COPY_WRITE_BUFFER, buffer);
        if (persistent) {
            glBufferStorage(GL_COPY_WRITE_BUFFER, total, STORAGE_FLAGS);
            mapped = nglMapBufferRange(GL_COPY_WRITE_BUFFER, 0L, total, STORAGE_FLAGS);
            if (mapped == 0L) {
                throw new IllegalStateException("Persistent map of the instance ring failed");
            }
        } else {
            glBufferData(GL_COPY_WRITE_BUFFER, total, GL_STREAM_DRAW);
            staging = MemoryUtil.nmemAlloc(segmentBytes);
        }
        if (cull) {
            mirror = glGenBuffers();
            glBindBuffer(GL_COPY_WRITE_BUFFER, mirror);
            if (persistent) {
                glBufferStorage(GL_COPY_WRITE_BUFFER, total, 0);
            } else {
                glBufferData(GL_COPY_WRITE_BUFFER, total, GL_DYNAMIC_COPY);
            }
        }
        glBindBuffer(GL_COPY_WRITE_BUFFER, 0);
        segment = 0;
        head = 0;
        generation++;
    }

    private void release() {
        for (int i = 0; i < SEGMENTS; i++) {
            if (fences[i] != 0L) {
                glDeleteSync(fences[i]);
                fences[i] = 0L;
            }
        }
        // Deleting unmaps.
        glDeleteBuffers(buffer);
        buffer = 0;
        if (mirror != 0) {
            glDeleteBuffers(mirror);
            mirror = 0;
        }
        mapped = 0L;
        if (staging != 0L) {
            MemoryUtil.nmemFree(staging);
            staging = 0L;
        }
    }

    void delete() {
        release();
    }

    void resetStats() {
        writtenBytes = 0;
        grows = 0;
        stalls = 0;
    }

    String stats() {
        return String.format(Locale.ROOT, "ring(%s,writtenKiB=%d,sizeKiB=%d,grows=%d,stalls=%d)",
                persistent ? (baseInstance ? "persistent" : "persistent,repoint") : (baseInstance ? "subdata"
                        : "subdata,repoint"),
                writtenBytes >> 10, capacityBytes() >> 10, grows, stalls);
    }

    static String directStats() {
        return direct == null ? "ring(unused)" : direct.stats();
    }

    static void resetDirectStats() {
        if (direct != null) {
            direct.resetStats();
        }
    }
}
