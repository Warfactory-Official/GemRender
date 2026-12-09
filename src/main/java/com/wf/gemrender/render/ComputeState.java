package com.wf.gemrender.render;

import org.jetbrains.annotations.ApiStatus;

import static org.lwjgl.opengl.GL43C.*;

/**
 * GL state a compute pass overwrites, saved and restored exactly: program, indexed SSBO bindings (buffer, start,
 * size), image units (full tuple), generic buffer bindings. Preallocated; {@link #save} / {@link #restore}
 * allocation-free. Render thread.
 */
@ApiStatus.Internal
public final class ComputeState {
    private final int[] storage;
    private final int[] images;
    private final int[] generic;
    private final int[] genericQuery;

    private int program;
    private final int[] storageName;
    private final long[] storageStart;
    private final long[] storageSize;
    private final int[] imageName, imageLevel, imageLayer, imageAccess, imageFormat;
    private final boolean[] imageLayered;
    private final int[] genericName;

    /**
     * @param genericTargets any of {@code GL_SHADER_STORAGE_BUFFER}, {@code GL_COPY_READ_BUFFER},
     *                       {@code GL_COPY_WRITE_BUFFER}, {@code GL_ARRAY_BUFFER}, {@code GL_DRAW_INDIRECT_BUFFER}
     */
    public ComputeState(int[] storageBindings, int[] imageUnits, int... genericTargets) {
        storage = storageBindings.clone();
        images = imageUnits.clone();
        generic = genericTargets.clone();
        genericQuery = new int[generic.length];
        for (int i = 0; i < generic.length; i++) {
            genericQuery[i] = switch (generic[i]) {
                case GL_SHADER_STORAGE_BUFFER -> GL_SHADER_STORAGE_BUFFER_BINDING;
                // GL_COPY_*_BUFFER_BINDING alias the target enums.
                case GL_COPY_READ_BUFFER, GL_COPY_WRITE_BUFFER -> generic[i];
                case GL_ARRAY_BUFFER -> GL_ARRAY_BUFFER_BINDING;
                case GL_DRAW_INDIRECT_BUFFER -> GL_DRAW_INDIRECT_BUFFER_BINDING;
                default -> throw new IllegalArgumentException("buffer target 0x" + Integer.toHexString(generic[i]));
            };
        }
        storageName = new int[storage.length];
        storageStart = new long[storage.length];
        storageSize = new long[storage.length];
        imageName = new int[images.length];
        imageLevel = new int[images.length];
        imageLayer = new int[images.length];
        imageAccess = new int[images.length];
        imageFormat = new int[images.length];
        imageLayered = new boolean[images.length];
        genericName = new int[generic.length];
    }

    public void save() {
        program = glGetInteger(GL_CURRENT_PROGRAM);
        for (int i = 0; i < storage.length; i++) {
            int index = storage[i];
            storageName[i] = glGetIntegeri(GL_SHADER_STORAGE_BUFFER_BINDING, index);
            storageStart[i] = glGetInteger64i(GL_SHADER_STORAGE_BUFFER_START, index);
            storageSize[i] = glGetInteger64i(GL_SHADER_STORAGE_BUFFER_SIZE, index);
        }
        for (int i = 0; i < images.length; i++) {
            int unit = images[i];
            imageName[i] = glGetIntegeri(GL_IMAGE_BINDING_NAME, unit);
            imageLevel[i] = glGetIntegeri(GL_IMAGE_BINDING_LEVEL, unit);
            imageLayered[i] = glGetIntegeri(GL_IMAGE_BINDING_LAYERED, unit) != 0;
            imageLayer[i] = glGetIntegeri(GL_IMAGE_BINDING_LAYER, unit);
            imageAccess[i] = glGetIntegeri(GL_IMAGE_BINDING_ACCESS, unit);
            imageFormat[i] = glGetIntegeri(GL_IMAGE_BINDING_FORMAT, unit);
        }
        for (int i = 0; i < generic.length; i++) {
            genericName[i] = glGetInteger(genericQuery[i]);
        }
    }

    /** Indexed before generic: {@code glBindBufferBase/Range} also rebind the generic SSBO target. */
    public void restore() {
        GlState.restoreProgram(program);
        for (int i = 0; i < storage.length; i++) {
            if (storageSize[i] == 0) {
                glBindBufferBase(GL_SHADER_STORAGE_BUFFER, storage[i], storageName[i]);
            } else {
                glBindBufferRange(GL_SHADER_STORAGE_BUFFER, storage[i], storageName[i], storageStart[i],
                        storageSize[i]);
            }
        }
        for (int i = 0; i < images.length; i++) {
            glBindImageTexture(images[i], imageName[i], imageLevel[i], imageLayered[i], imageLayer[i], imageAccess[i],
                    imageFormat[i]);
        }
        for (int i = 0; i < generic.length; i++) {
            glBindBuffer(generic[i], genericName[i]);
        }
    }
}
