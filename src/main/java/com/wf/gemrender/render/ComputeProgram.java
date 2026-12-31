package com.wf.gemrender.render;

import com.wf.gemrender.GemRender;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.opengl.KHRParallelShaderCompile;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.opengl.GL43C.*;

/** One linked compute shader. */
@ApiStatus.Internal
public final class ComputeProgram {
    private final int id;

    private ComputeProgram(int id) {
        this.id = id;
    }

    /**
     * {@code assets/gemrender/shaders/<resource>} linked; render thread. Null => not {@link #capable}, SSBO
     * bindings not above {@code minBinding}, or the build failed (warned: {@code "<what>: ..."}).
     */
    @Nullable
    public static ComputeProgram build(String resource, int minBinding, String what) {
        if (!supported(minBinding, what)) {
            return null;
        }
        try {
            return compile(resource, source(resource));
        } catch (RuntimeException e) {
            GemRender.LOGGER.warn("{}: compute unavailable ({})", what, e.toString());
            return null;
        }
    }

    /** {@link #build} without waiting for the driver's compiler; {@link Pending#ready} each frame. Render thread. */
    @Nullable
    public static Pending begin(String resource, int minBinding, String what) {
        if (!supported(minBinding, what)) {
            return null;
        }
        int shader = glCreateShader(GL_COMPUTE_SHADER);
        glShaderSource(shader, source(resource));
        glCompileShader(shader);
        int linking = glCreateProgram();
        glAttachShader(linking, shader);
        glLinkProgram(linking);
        return new Pending(shader, linking, what);
    }

    public static final class Pending {
        private final int shader;
        private final int linking;
        private final String what;
        private final boolean observable = GL.getCapabilities().GL_KHR_parallel_shader_compile
                || GL.getCapabilities().GL_ARB_parallel_shader_compile;

        private Pending(int shader, int linking, String what) {
            this.shader = shader;
            this.linking = linking;
            this.what = what;
        }

        public boolean ready() {
            return !observable || glGetProgrami(linking, KHRParallelShaderCompile.GL_COMPLETION_STATUS_KHR) != 0;
        }

        /** Null => the build failed (warned). Waits unless {@link #ready}. */
        @Nullable
        public ComputeProgram finish() {
            String log = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            if (glGetProgrami(linking, GL_LINK_STATUS) == 0) {
                GemRender.LOGGER.warn("{}: compute unavailable ({} {})", what, log, glGetProgramInfoLog(linking));
                glDeleteProgram(linking);
                return null;
            }
            return new ComputeProgram(linking);
        }
    }

    /** GL 4.3 context current. Throws {@link IllegalStateException} with the info log. */
    public static ComputeProgram compile(String name, String source) {
        int shader = glCreateShader(GL_COMPUTE_SHADER);
        glShaderSource(shader, source);
        glCompileShader(shader);
        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            String log = glGetShaderInfoLog(shader);
            glDeleteShader(shader);
            throw new IllegalStateException(name + ": " + log);
        }
        int linked = glCreateProgram();
        glAttachShader(linked, shader);
        glLinkProgram(linked);
        glDeleteShader(shader);
        if (glGetProgrami(linked, GL_LINK_STATUS) == 0) {
            String log = glGetProgramInfoLog(linked);
            glDeleteProgram(linked);
            throw new IllegalStateException(name + ": " + log);
        }
        return new ComputeProgram(linked);
    }

    /**
     * GL 4.3, or the extensions that carry it. Vanilla (and NeoForge 21.11+'s early window) asks for a 3.x core
     * context and NVIDIA returns exactly that version, so the version alone would leave every compute path on the CPU.
     */
    public static boolean capable(GLCapabilities caps) {
        // Also what the compute users call next to it: culled draws are indirect with a base instance, and the sheet
        // encoder times its dispatches.
        return caps.OpenGL43 || caps.GL_ARB_compute_shader && caps.GL_ARB_shader_storage_buffer_object
                && caps.GL_ARB_shader_image_load_store && caps.GL_ARB_shader_image_size
                && caps.GL_ARB_shading_language_420pack && caps.GL_ARB_clear_buffer_object
                && caps.GL_ARB_draw_indirect && caps.GL_ARB_base_instance
                && (caps.OpenGL33 || caps.GL_ARB_timer_query);
    }

    private static boolean supported(int minBinding, String what) {
        if (!capable(GL.getCapabilities())) {
            return false;
        }
        int bindings = glGetInteger(GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS);
        if (bindings <= minBinding) {
            GemRender.LOGGER.warn("{}: {} SSBO bindings, needs {}", what, bindings, minBinding + 1);
            return false;
        }
        return true;
    }

    private static String source(String resource) {
        String path = "/assets/" + GemRender.MOD_ID + "/shaders/" + resource;
        try (InputStream in = ComputeProgram.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException(path + " missing");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public int id() {
        return id;
    }

    public int uniform(String name) {
        return glGetUniformLocation(id, name);
    }

    public void use() {
        glUseProgram(id);
    }

    public void delete() {
        glDeleteProgram(id);
    }
}
