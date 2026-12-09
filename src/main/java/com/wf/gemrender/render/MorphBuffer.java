package com.wf.gemrender.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import org.lwjgl.system.MemoryUtil;

import java.nio.FloatBuffer;
import java.util.Arrays;

import static org.lwjgl.opengl.GL33C.*;

public final class MorphBuffer {
    public static final int TEXTURE_UNIT = TextureUnits.MORPHS;

    public static final int MAX_FLOATS = 1 << 24;

    private static final MorphBuffer INSTANCE = new MorphBuffer();

    private float[] deltas = new float[0];
    private int floatCount;
    /** Floats already on the GPU: later uploads send only {@code [uploadedFloats, floatCount)}. */
    private int uploadedFloats;
    private int capacityFloats;

    private int bufferId;
    private int textureId;

    private MorphBuffer() {
    }

    public static MorphBuffer getInstance() {
        return INSTANCE;
    }

    public int textureId() {
        return textureId;
    }

    public synchronized int register(float[] block) {
        if ((long) floatCount + block.length > MAX_FLOATS) {
            throw new IllegalStateException("Morph buffer would exceed " + MAX_FLOATS
                    + " floats, past which a set's base index is no longer exact as a float. "
                    + "Reduce the number or size of morph targets.");
        }

        if (floatCount + block.length > deltas.length) {
            deltas = Arrays.copyOf(deltas, Math.max(floatCount + block.length, Math.max(4096, deltas.length * 2)));
        }

        int base = floatCount;
        System.arraycopy(block, 0, deltas, base, block.length);
        floatCount += block.length;
        return base;
    }

    public synchronized void reset() {
        floatCount = 0;
        uploadedFloats = 0;
    }

    public synchronized int floatCount() {
        return floatCount;
    }

    public boolean isInitialized() {
        return textureId != 0;
    }

    public synchronized void uploadAndBind() {
        RenderSystem.assertOnRenderThread();

        if (floatCount == 0) {
            return;
        }

        if (textureId == 0) {
            textureId = glGenTextures();
        }

        if (floatCount > uploadedFloats) {
            int previousBuffer = glGetInteger(GL_ARRAY_BUFFER_BINDING);
            FloatBuffer staging = MemoryUtil.memAllocFloat(floatCount - uploadedFloats);
            try {
                if (floatCount > capacityFloats) {
                    grow();
                }
                staging.put(deltas, uploadedFloats, floatCount - uploadedFloats)
                        .flip();
                glBindBuffer(GL_ARRAY_BUFFER, bufferId);
                glBufferSubData(GL_ARRAY_BUFFER, (long) uploadedFloats * Float.BYTES, staging);
            } finally {
                glBindBuffer(GL_ARRAY_BUFFER, previousBuffer);
                MemoryUtil.memFree(staging);
            }
            GemRender.LOGGER.info("Morph buffer: appended {} floats, {} KB resident on texture unit {}",
                    floatCount - uploadedFloats, floatCount * 4 / 1024, TEXTURE_UNIT);
            uploadedFloats = floatCount;
        }

        bind();
    }

    /** Doubles the GPU buffer; uploaded floats copied GPU-side, the texture re-pointed. */
    private void grow() {
        int capacity = Math.min(MAX_FLOATS, Math.max(4096, Integer.highestOneBit(floatCount - 1) * 2));
        int next = glGenBuffers();
        int previousRead = glGetInteger(GL_COPY_READ_BUFFER);
        int previousWrite = glGetInteger(GL_COPY_WRITE_BUFFER);
        try {
            glBindBuffer(GL_COPY_WRITE_BUFFER, next);
            glBufferData(GL_COPY_WRITE_BUFFER, (long) capacity * Float.BYTES, GL_STATIC_DRAW);
            if (bufferId != 0) {
                if (uploadedFloats > 0) {
                    glBindBuffer(GL_COPY_READ_BUFFER, bufferId);
                    glCopyBufferSubData(GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER, 0L, 0L,
                            (long) uploadedFloats * Float.BYTES);
                }
                glDeleteBuffers(bufferId);
            }
        } finally {
            glBindBuffer(GL_COPY_READ_BUFFER, previousRead);
            glBindBuffer(GL_COPY_WRITE_BUFFER, previousWrite);
        }
        bufferId = next;
        capacityFloats = capacity;

        int previousUnit = TextureUnits.activate(TEXTURE_UNIT);
        try {
            glBindTexture(GL_TEXTURE_BUFFER, textureId);
            glTexBuffer(GL_TEXTURE_BUFFER, GL_R32F, bufferId);
        } finally {
            TextureUnits.restore(previousUnit);
        }
    }

    public void bind() {
        int previousUnit = TextureUnits.activate(TEXTURE_UNIT);
        try {
            glBindTexture(GL_TEXTURE_BUFFER, textureId);
        } finally {
            TextureUnits.restore(previousUnit);
        }
    }

    public synchronized void delete() {
        if (textureId != 0) {
            glDeleteTextures(textureId);
            textureId = 0;
        }
        if (bufferId != 0) {
            glDeleteBuffers(bufferId);
            bufferId = 0;
        }
        deltas = new float[0];
        floatCount = 0;
        uploadedFloats = 0;
        capacityFloats = 0;
    }
}
