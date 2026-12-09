package com.wf.gemrender.render;

import com.wf.gemrender.GemRender;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.opengl.GL;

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
     * {@code assets/gemrender/shaders/<resource>} linked; render thread. Null => GL &lt; 4.3, SSBO bindings not
     * above {@code minBinding}, or the build failed (warned: {@code "<what>: ..."}).
     */
    @Nullable
    public static ComputeProgram build(String resource, int minBinding, String what) {
        if (!GL.getCapabilities().OpenGL43) {
            return null;
        }
        int bindings = glGetInteger(GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS);
        if (bindings <= minBinding) {
            GemRender.LOGGER.warn("{}: {} SSBO bindings, needs {}", what, bindings, minBinding + 1);
            return null;
        }
        try {
            return compile(resource, source(resource));
        } catch (RuntimeException e) {
            GemRender.LOGGER.warn("{}: compute unavailable ({})", what, e.toString());
            return null;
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
