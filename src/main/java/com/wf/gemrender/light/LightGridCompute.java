package com.wf.gemrender.light;

import com.wf.gemrender.render.ComputeBindings;
import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.render.GlState;
import com.wf.gemrender.render.ComputeState;
import org.jetbrains.annotations.Nullable;

import static org.lwjgl.opengl.GL43C.*;

/**
 * {@link LightGrid} cells written in place by {@code shaders/light_grid.comp} from the light UBO already bound for
 * shading: nothing uploaded. GL &lt; 4.3 => {@link #probe} false, grid built on the CPU.
 */
final class LightGridCompute {
    private static final int GROUP = 4;

    private static final ComputeState STATE = new ComputeState(new int[0],
            new int[]{ComputeBindings.IMAGE_LIGHT_GRID});

    private static boolean probed;
    @Nullable
    private static ComputeProgram program;
    private static int boxMinLoc, boxSizeLoc, clearLoc;

    private LightGridCompute() {
    }

    /** Render thread, GL context current. */
    static boolean probe() {
        if (!probed) {
            probed = true;
            ComputeProgram built = ComputeProgram.build("light_grid.comp", 0, "Light grid stays on the CPU");
            if (built != null) {
                init(built);
            }
        }
        return program != null;
    }

    /** Test seam; throws when the shader's light block disagrees with {@link LightFrame#UBO_BYTES}. */
    static void init(ComputeProgram linked) {
        int block = glGetUniformBlockIndex(linked.id(), "GemRenderLights");
        int size = glGetActiveUniformBlocki(linked.id(), block, GL_UNIFORM_BLOCK_DATA_SIZE);
        if (size != LightFrame.UBO_BYTES) {
            throw new AssertionError("light_grid.comp GemRenderLights " + size + " B != LightFrame.UBO_BYTES "
                    + LightFrame.UBO_BYTES);
        }
        glUniformBlockBinding(linked.id(), block, LightFrame.UBO_BINDING);
        boxMinLoc = linked.uniform("_gr_boxMin");
        boxSizeLoc = linked.uniform("_gr_boxSize");
        clearLoc = linked.uniform("_gr_clear");
        int previous = glGetInteger(GL_CURRENT_PROGRAM);
        linked.use();
        glUniform1i(linked.uniform("_gr_grid"), ComputeBindings.IMAGE_LIGHT_GRID);
        GlState.restoreProgram(previous);
        program = linked;
        probed = true;
    }

    /**
     * {@code previous} box zeroed unless inside {@code current}, then {@code current} built; boxes absolute
     * sections {min xyz, max xyz}, empty = min > max.
     */
    static void build(int texture, int[] previous, int[] current) {
        boolean lit = current[0] <= current[3];
        boolean clear = previous[0] <= previous[3] && !(lit && contains(current, previous));
        if (!lit && !clear) {
            return;
        }
        STATE.save();
        try {
            program.use();
            glBindImageTexture(ComputeBindings.IMAGE_LIGHT_GRID, texture, 0, true, 0, GL_WRITE_ONLY, GL_RG32UI);
            if (clear) {
                dispatch(previous, true);
                if (lit) {
                    glMemoryBarrier(GL_SHADER_IMAGE_ACCESS_BARRIER_BIT);
                }
            }
            if (lit) {
                dispatch(current, false);
            }
            glMemoryBarrier(GL_TEXTURE_FETCH_BARRIER_BIT);
        } finally {
            STATE.restore();
        }
    }

    private static boolean contains(int[] outer, int[] inner) {
        return outer[0] <= inner[0] && outer[1] <= inner[1] && outer[2] <= inner[2] && inner[3] <= outer[3]
                && inner[4] <= outer[4] && inner[5] <= outer[5];
    }

    private static void dispatch(int[] box, boolean clear) {
        int sx = box[3] - box[0] + 1, sy = box[4] - box[1] + 1, sz = box[5] - box[2] + 1;
        glUniform3i(boxMinLoc, box[0], box[1], box[2]);
        glUniform3i(boxSizeLoc, sx, sy, sz);
        glUniform1i(clearLoc, clear ? 1 : 0);
        glDispatchCompute((sx + GROUP - 1) / GROUP, (sy + GROUP - 1) / GROUP, (sz + GROUP - 1) / GROUP);
    }
}
