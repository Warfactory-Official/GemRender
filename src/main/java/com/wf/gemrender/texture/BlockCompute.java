package com.wf.gemrender.texture;

import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.ComputeBindings;
import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.render.ComputeState;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Random;
import java.util.concurrent.atomic.AtomicInteger;

import static org.lwjgl.opengl.GL43C.*;

/**
 * BC7 on the GPU ({@code shaders/bc7_encode.comp}), a few block rows per frame. GL &lt; 4.3, a failed build or a
 * wrong picture from the driver => {@link #encode} answers null for good.
 */
@ApiStatus.Internal
public final class BlockCompute {
    public static final BlockCompute HERE = new BlockCompute();

    private static final int PIXEL_BYTES = KtxImage.BYTES_PER_PIXEL;
    private static final int BLOCK_PIXEL_BYTES = BlockCompressor.BLOCK * BlockCompressor.BLOCK * PIXEL_BYTES;
    /** {@code local_size_x}. */
    private static final int GROUP = 64;
    private static final int SLICES = 3;
    private static final int LEVEL_BYTES = 4 << 20;
    private static final int MENU_BYTES = 16 << 20;
    private static final double LEVEL_MILLIS = 2.0;
    private static final double MENU_MILLIS = 8.0;
    /** Blocks per GPU ms before the first measurement; far below any desktop GPU. */
    private static final double SLOW = 512.0;
    /**
     * Without a frame => the caller encodes on the CPU: a render thread waiting for a model may be waiting for the
     * very pixel budget this encode holds.
     */
    private static final long STALL_NANOS = 3_000_000_000L;
    private static final int CHECK = 64;
    private static final double CHECK_ERROR = 12.0;

    private enum State {UNTRIED, BUILDING, READY, UNAVAILABLE}

    private final Deque<Job> jobs = new ArrayDeque<>();
    private final AtomicInteger waiting = new AtomicInteger();
    private volatile State state = State.UNTRIED;
    private volatile long lastFrame;

    @Nullable
    private ComputeProgram.Pending pending;
    @Nullable
    private ComputeProgram program;
    private int sizeLocation;
    private final Slice[] slices = new Slice[SLICES];
    private final ComputeState saved = new ComputeState(new int[]{ComputeBindings.BLOCK_PIXELS,
            ComputeBindings.BLOCK_ENCODED}, new int[0], GL_SHADER_STORAGE_BUFFER);
    private double blocksPerMilli = SLOW;

    BlockCompute() {
    }

    /** Any thread but the render thread; {@code rgba} is read until this returns. Null => encode elsewhere. */
    @Nullable
    BlockCompressor.Blocks encode(int width, int height, ByteBuffer rgba) {
        if (state == State.UNAVAILABLE || !rgba.isDirect()) {
            return null;
        }
        Job job = new Job(width, height, rgba);
        waiting.incrementAndGet();
        synchronized (jobs) {
            jobs.add(job);
        }
        try {
            return job.await();
        } finally {
            waiting.decrementAndGet();
        }
    }

    /** Render thread, once per frame. */
    public void frame(boolean level) {
        lastFrame = System.nanoTime();
        if (waiting.get() == 0 && idle()) {
            return;
        }
        switch (state) {
            case UNTRIED -> {
                pending = ComputeProgram.begin("bc7_encode.comp", ComputeBindings.BLOCK_ENCODED,
                        "Sheets compress on the CPU");
                state = pending == null ? State.UNAVAILABLE : State.BUILDING;
            }
            case BUILDING -> {
                if (pending.ready()) {
                    ComputeProgram built = pending.finish();
                    pending = null;
                    if (built == null) {
                        state = State.UNAVAILABLE;
                    } else {
                        init(built);
                    }
                }
            }
            case READY -> advance(level);
            case UNAVAILABLE -> {
            }
        }
        if (state == State.UNAVAILABLE) {
            abandon();
        }
    }

    private boolean idle() {
        for (Slice slice : slices) {
            if (slice != null && slice.job != null) {
                return false;
            }
        }
        return true;
    }

    private void abandon() {
        synchronized (jobs) {
            for (Job job : jobs) {
                job.finish(null);
            }
            jobs.clear();
        }
    }

    /** Test seam: GL 4.3 context current. */
    void init(ComputeProgram linked) {
        program = linked;
        sizeLocation = linked.uniform("_gr_size");
        for (int i = 0; i < SLICES; i++) {
            slices[i] = new Slice();
        }
        if (check()) {
            state = State.READY;
        } else {
            GemRender.LOGGER.warn("Sheets compress on the CPU: the GPU's BC7 does not decode to the picture put in");
            delete();
            state = State.UNAVAILABLE;
        }
    }

    void delete() {
        for (int i = 0; i < SLICES; i++) {
            if (slices[i] != null) {
                slices[i].delete();
                slices[i] = null;
            }
        }
        program.delete();
        program = null;
        state = State.UNTRIED;
    }

    private void advance(boolean level) {
        for (Slice slice : slices) {
            if (slice.job != null && slice.done()) {
                slice.collect();
            }
        }
        Slice free = null;
        for (Slice slice : slices) {
            if (slice.job == null) {
                free = slice;
                break;
            }
        }
        if (free == null) {
            return;
        }
        Job job;
        synchronized (jobs) {
            job = jobs.peek();
            while (job != null && job.sent == job.height) {
                jobs.remove();
                job = jobs.peek();
            }
        }
        if (job == null) {
            return;
        }
        double blocks = Math.min(blocksPerMilli * (level ? LEVEL_MILLIS : MENU_MILLIS),
                (level ? LEVEL_BYTES : MENU_BYTES) / (double) BLOCK_PIXEL_BYTES);
        int rows = Math.max(1, (int) (blocks / job.blocksWide())) * BlockCompressor.BLOCK;
        saved.save();
        try {
            free.dispatch(job, Math.min(rows, job.height - job.sent));
        } finally {
            saved.restore();
        }
    }

    /** What is wrong here is written to disk and drawn for weeks. */
    private boolean check() {
        ByteBuffer picture = MemoryUtil.memAlloc(CHECK * CHECK * PIXEL_BYTES);
        ByteBuffer decoded = MemoryUtil.memAlloc(CHECK * CHECK * PIXEL_BYTES);
        int texture = glGenTextures();
        int bound = glGetInteger(GL_TEXTURE_BINDING_2D);
        int unpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
        int pack = glGetInteger(GL_PIXEL_PACK_BUFFER_BINDING);
        int[] stores = {GL_PACK_ROW_LENGTH, GL_PACK_SKIP_ROWS, GL_PACK_SKIP_PIXELS};
        int[] before = new int[stores.length];
        for (int i = 0; i < stores.length; i++) {
            before[i] = glGetInteger(stores[i]);
            glPixelStorei(stores[i], 0);
        }
        saved.save();
        try {
            Random random = new Random(7);
            for (int y = 0; y < CHECK; y++) {
                for (int x = 0; x < CHECK; x++) {
                    // Quadrants: smooth, flat blocks, hard edge, smooth with alpha.
                    boolean right = x >= CHECK / 2;
                    boolean low = y >= CHECK / 2;
                    int step = right == low ? 1 : 4;
                    int shade = x / step * step * 3;
                    boolean edge = low && !right && (x + y & 7) < 3;
                    picture.put((byte) (edge ? 20 : shade))
                            .put((byte) (y / step * step * 3))
                            .put((byte) (edge ? 200 : 90 + random.nextInt(2) * (step & 1)))
                            .put((byte) (right && low ? 60 + x + y : 255));
                }
            }
            picture.flip();
            Job job = new Job(CHECK, CHECK, picture);
            slices[0].dispatch(job, CHECK);
            glFinish();
            slices[0].collect();

            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            glBindBuffer(GL_PIXEL_PACK_BUFFER, 0);
            glBindTexture(GL_TEXTURE_2D, texture);
            ByteBuffer blocks = MemoryUtil.memAlloc(job.encoded.length);
            blocks.put(job.encoded)
                    .flip();
            glCompressedTexImage2D(GL_TEXTURE_2D, 0, BlockCompressor.GL_COMPRESSED_RGBA_BPTC_UNORM, CHECK, CHECK, 0,
                    blocks);
            MemoryUtil.memFree(blocks);
            glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, decoded);
            long squares = 0;
            for (int i = 0; i < decoded.capacity(); i++) {
                int off = (decoded.get(i) & 0xFF) - (picture.get(i) & 0xFF);
                squares += (long) off * off;
            }
            return squares <= CHECK_ERROR * decoded.capacity();
        } finally {
            glBindTexture(GL_TEXTURE_2D, bound);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, unpack);
            glBindBuffer(GL_PIXEL_PACK_BUFFER, pack);
            for (int i = 0; i < stores.length; i++) {
                glPixelStorei(stores[i], before[i]);
            }
            saved.restore();
            glDeleteTextures(texture);
            MemoryUtil.memFree(picture);
            MemoryUtil.memFree(decoded);
        }
    }

    private final class Slice {
        private final int pixels = glGenBuffers();
        private final int encoded = glGenBuffers();
        private final int started = glGenQueries();
        private final int ended = glGenQueries();
        private long fence;
        @Nullable
        private Job job;
        private int firstRow;
        private int rows;

        void dispatch(Job from, int count) {
            job = from;
            firstRow = from.sent;
            rows = count;
            int blocks = from.blocksWide() * blockRows();
            synchronized (from) {
                if (from.over) {
                    from.sent = from.height;
                    job = null;
                    return;
                }
                glBindBuffer(GL_SHADER_STORAGE_BUFFER, pixels);
                glBufferData(GL_SHADER_STORAGE_BUFFER, from.rows(firstRow, rows), GL_STREAM_DRAW);
            }
            glBindBuffer(GL_SHADER_STORAGE_BUFFER, encoded);
            glBufferData(GL_SHADER_STORAGE_BUFFER, (long) blocks * BlockCompressor.BYTES_PER_BLOCK, GL_STREAM_READ);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.BLOCK_PIXELS, pixels);
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.BLOCK_ENCODED, encoded);
            program.use();
            glUniform2i(sizeLocation, from.width, rows);
            glQueryCounter(started, GL_TIMESTAMP);
            glDispatchCompute((blocks + GROUP - 1) / GROUP, 1, 1);
            glQueryCounter(ended, GL_TIMESTAMP);
            glMemoryBarrier(GL_BUFFER_UPDATE_BARRIER_BIT);
            fence = glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE, 0);
            from.sent += rows;
        }

        boolean done() {
            int status = glClientWaitSync(fence, GL_SYNC_FLUSH_COMMANDS_BIT, 0L);
            return status == GL_ALREADY_SIGNALED || status == GL_CONDITION_SATISFIED;
        }

        void collect() {
            glDeleteSync(fence);
            fence = 0L;
            int blocks = job.blocksWide() * blockRows();
            ByteBuffer out = MemoryUtil.memAlloc(blocks * BlockCompressor.BYTES_PER_BLOCK);
            int previous = glGetInteger(GL_COPY_READ_BUFFER);
            glBindBuffer(GL_COPY_READ_BUFFER, encoded);
            glGetBufferSubData(GL_COPY_READ_BUFFER, 0L, out);
            glBindBuffer(GL_COPY_READ_BUFFER, previous);
            out.get(job.encoded, firstRow / BlockCompressor.BLOCK * job.blocksWide() * BlockCompressor.BYTES_PER_BLOCK,
                    out.capacity());
            MemoryUtil.memFree(out);

            long nanos = glGetQueryObjecti64(ended, GL_QUERY_RESULT) - glGetQueryObjecti64(started, GL_QUERY_RESULT);
            double measured = blocks / Math.max(nanos / 1.0e6, 0.05);
            blocksPerMilli = Math.max(1.0, Math.min(measured, blocksPerMilli * 2.0));

            job.collected += rows;
            if (job.collected == job.height) {
                job.finish(new BlockCompressor.Blocks(job.width, job.height,
                        BlockCompressor.GL_COMPRESSED_RGBA_BPTC_UNORM, job.encoded));
            }
            job = null;
        }

        private int blockRows() {
            return (rows + BlockCompressor.BLOCK - 1) / BlockCompressor.BLOCK;
        }

        void delete() {
            glDeleteBuffers(pixels);
            glDeleteBuffers(encoded);
            glDeleteQueries(started);
            glDeleteQueries(ended);
            if (fence != 0L) {
                glDeleteSync(fence);
            }
        }
    }

    private final class Job {
        private final int width;
        private final int height;
        private final ByteBuffer rgba;
        private final byte[] encoded;
        /** Pixel rows, render thread. */
        private int sent;
        private int collected;
        /** Guarded by this: the pixels belong to the caller again. */
        private boolean over;
        @Nullable
        private BlockCompressor.Blocks result;

        Job(int width, int height, ByteBuffer rgba) {
            this.width = width;
            this.height = height;
            this.rgba = rgba;
            this.encoded = new byte[BlockCompressor.blockBytes(width, height)];
        }

        int blocksWide() {
            return (width + BlockCompressor.BLOCK - 1) / BlockCompressor.BLOCK;
        }

        ByteBuffer rows(int first, int count) {
            int stride = width * PIXEL_BYTES;
            return rgba.slice(rgba.position() + first * stride, count * stride);
        }

        synchronized void finish(@Nullable BlockCompressor.Blocks blocks) {
            result = blocks;
            over = true;
            notifyAll();
        }

        @Nullable
        synchronized BlockCompressor.Blocks await() {
            long start = System.nanoTime();
            boolean interrupted = false;
            while (!over) {
                try {
                    wait(STALL_NANOS / 4_000_000L);
                } catch (InterruptedException e) {
                    interrupted = true;
                }
                long now = System.nanoTime();
                if (now - Math.max(start, lastFrame) > STALL_NANOS) {
                    over = true;
                }
            }
            if (interrupted) {
                Thread.currentThread()
                        .interrupt();
            }
            return result;
        }
    }
}
