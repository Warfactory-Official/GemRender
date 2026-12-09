package com.wf.gemrender.volume;

import com.wf.gemrender.render.ComputeBindings;
import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.render.ComputeState;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;

import static org.lwjgl.opengl.GL43C.*;

/**
 * {@link VolumeField} rasterised on the GPU ({@code shaders/volume_field.comp}): only the box list is uploaded, the tile
 * is written in place. GL &lt; 4.3 => {@link #available} stays false and fields keep the CPU raster.
 */
final class VolumeCompute {
    private static final int VOXELS = VolumeAtlas.TILE * VolumeAtlas.TILE * VolumeAtlas.TILE;
    private static final int GROUPS = VolumeAtlas.TILE / 8;

    private static final ComputeState STATE = new ComputeState(new int[]{ComputeBindings.VOLUME_BOXES,
            ComputeBindings.VOLUME_SRC, ComputeBindings.VOLUME_DST}, new int[]{ComputeBindings.IMAGE_VOLUME},
            GL_SHADER_STORAGE_BUFFER);

    private static volatile boolean available;
    private static boolean probed;

    @Nullable
    private static ComputeProgram program;
    private static int passLoc, boxCountLoc, strideLoc, originLoc;
    private static int boxBuffer, ping, pong;
    private static int boxCapacity;
    @Nullable
    private static FloatBuffer upload;

    private VolumeCompute() {
    }

    /** Fields committed while false rasterise on the CPU. */
    static boolean available() {
        return available;
    }

    /** Render thread, before the first upload of a frame. */
    static void probe() {
        if (probed) {
            return;
        }
        probed = true;
        ComputeProgram built = ComputeProgram.build("volume_field.comp", ComputeBindings.VOLUME_DST,
                "Volume fields rasterise on the CPU");
        if (built != null) {
            init(built);
        }
    }

    /** Test seam: buffers for {@code linked}; GL 4.3 context current. */
    static void init(ComputeProgram linked) {
        program = linked;
        passLoc = linked.uniform("_gr_pass");
        boxCountLoc = linked.uniform("_gr_boxCount");
        strideLoc = linked.uniform("_gr_stride");
        originLoc = linked.uniform("_gr_origin");
        int previous = glGetInteger(GL_SHADER_STORAGE_BUFFER_BINDING);
        ping = scratch();
        pong = scratch();
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, previous);
        boxBuffer = glGenBuffers();
        probed = true;
        available = true;
    }

    private static int scratch() {
        int buffer = glGenBuffers();
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, buffer);
        glBufferData(GL_SHADER_STORAGE_BUFFER, (long) VOXELS * Float.BYTES, GL_DYNAMIC_COPY);
        return buffer;
    }

    /**
     * Tile {@code tile} of the atlas texture {@code atlas} from {@code count} boxes, voxel space, 6 floats each
     * {@code (ax, ay, az, bx, by, bz)}.
     */
    static void build(int atlas, int tile, float[] boxes, int count) {
        STATE.save();
        try {
            uploadBoxes(boxes, count);
            program.use();
            glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.VOLUME_BOXES, boxBuffer);
            glBindImageTexture(ComputeBindings.IMAGE_VOLUME, atlas, 0, true, 0, GL_WRITE_ONLY, GL_R8);
            glUniform1i(boxCountLoc, count);
            glUniform3i(originLoc, VolumeAtlas.tileX(tile) * VolumeAtlas.TILE, VolumeAtlas.tileY(tile) * VolumeAtlas.TILE,
                    VolumeAtlas.tileZ(tile) * VolumeAtlas.TILE);
            pass(0, 0, pong, ping);
            pass(1, 1, ping, pong);
            pass(2, VolumeAtlas.TILE, pong, ping);
            pass(3, VolumeAtlas.TILE * VolumeAtlas.TILE, ping, pong);
            glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT | GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
        } finally {
            STATE.restore();
        }
    }

    private static void pass(int pass, int stride, int src, int dst) {
        glUniform1i(passLoc, pass);
        glUniform1i(strideLoc, stride);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.VOLUME_SRC, src);
        glBindBufferBase(GL_SHADER_STORAGE_BUFFER, ComputeBindings.VOLUME_DST, dst);
        glDispatchCompute(GROUPS, GROUPS, GROUPS);
        glMemoryBarrier(GL_SHADER_STORAGE_BARRIER_BIT);
    }

    /** Boxes as vec4 pairs; the buffer only grows. Generic SSBO binding clobbered. */
    private static void uploadBoxes(float[] boxes, int count) {
        int floats = Math.max(count, 1) * 8;
        if (upload == null || upload.capacity() < floats) {
            upload = upload == null ? MemoryUtil.memAllocFloat(floats) : MemoryUtil.memRealloc(upload, floats);
        }
        FloatBuffer data = upload.clear();
        for (int i = 0; i < count; i++) {
            data.put(boxes, i * 6, 3).put(0.0f).put(boxes, i * 6 + 3, 3).put(0.0f);
        }
        data.flip();
        glBindBuffer(GL_SHADER_STORAGE_BUFFER, boxBuffer);
        if (floats > boxCapacity) {
            boxCapacity = Integer.highestOneBit(floats - 1) * 2;
            glBufferData(GL_SHADER_STORAGE_BUFFER, (long) boxCapacity * Float.BYTES, GL_DYNAMIC_DRAW);
        }
        if (count > 0) {
            glBufferSubData(GL_SHADER_STORAGE_BUFFER, 0L, data);
        }
    }

    static void delete() {
        if (program != null) {
            program.delete();
            glDeleteBuffers(boxBuffer);
            glDeleteBuffers(ping);
            glDeleteBuffers(pong);
            program = null;
        }
        if (upload != null) {
            MemoryUtil.memFree(upload);
            upload = null;
        }
        boxCapacity = 0;
        available = false;
        probed = false;
    }
}
