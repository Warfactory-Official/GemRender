package com.wf.gemrender.direct;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.mixin.texture.NativeImageAccessor;
import com.wf.gemrender.mixin.texture.TextureManagerAccessor;
import com.wf.gemrender.render.TextureUnits;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.lwjgl.opengl.GL46C.*;

/**
 * Resource-backed textures of multi-draw batches in GemRender-owned {@code GL_TEXTURE_2D_ARRAY}s, one per (size,
 * blur, clamp), at {@link #unit}s: every run of the multi program samples them by (array, layer), no
 * rebinding. Vanilla's {@code TextureManager} never loads these. Not owned (registered texture, no resource, past
 * {@link #ARRAYS} arrays) => slot 0, bound per run. Gap: the Iris guest path still binds through
 * {@code TextureManager} => a second copy while a pack is on. Render thread.
 */
final class DirectTextures {
    static final int ARRAYS = 16;
    private static final int INITIAL_LAYERS = 8;

    /** Location -> {@code (array + 1) << 16 | layer}; 0 = not owned. */
    private static final Object2IntOpenHashMap<ResourceLocation> SLOTS = new Object2IntOpenHashMap<>();
    private static final List<Layers> ARRAYS_BY_KEY = new ArrayList<>();
    /** Bumped by {@link #clear}: invalidates slots memoised outside {@link #SLOTS}. */
    private static int generation;

    static {
        SLOTS.defaultReturnValue(-1);
    }

    private DirectTextures() {
    }

    /** {@code (array + 1) << 16 | layer} of {@code location}, loaded on first use; 0 => bind it instead. */
    static int slot(ResourceLocation location) {
        int slot = SLOTS.getInt(location);
        if (slot < 0) {
            slot = load(location);
            SLOTS.put(location, slot);
        }
        return slot;
    }

    /**
     * Array {@code index}'s unit: 4..11, 24..31. Free in the direct program (0..3 its own; 12..23 GemRender buffers,
     * lights; 24.. Iris guest OIT, other programs only).
     */
    static int unit(int index) {
        return index < 8 ? 4 + index : 16 + index;
    }

    /**
     * Every array at its unit, sampler objects cleared (26.1 binds its own per unit). Raw active-texture switch:
     * {@code GlStateManager} tracks units 0..11 only.
     */
    static void bind() {
        int previous = TextureUnits.activate(unit(0));
        for (int i = 0; i < ARRAYS_BY_KEY.size(); i++) {
            glActiveTexture(GL_TEXTURE0 + unit(i));
            glBindTexture(GL_TEXTURE_2D_ARRAY, ARRAYS_BY_KEY.get(i).texture);
            glBindSampler(unit(i), 0);
        }
        TextureUnits.restore(previous);
    }

    static int generation() {
        return generation;
    }

    /** Resource reload: images may have changed. */
    static void clear() {
        generation++;
        for (Layers layers : ARRAYS_BY_KEY) {
            glDeleteTextures(layers.texture);
        }
        ARRAYS_BY_KEY.clear();
        SLOTS.clear();
    }

    private static int load(ResourceLocation location) {
        Minecraft minecraft = Minecraft.getInstance();
        if (((TextureManagerAccessor) minecraft.getTextureManager()).gemrender$byPath()
                .containsKey(location)) {
            return 0;
        }
        Optional<Resource> resource = minecraft.getResourceManager()
                .getResource(location);
        if (resource.isEmpty()) {
            return 0;
        }
        boolean blur = false;
        boolean clamp = false;
        //? if <26.1 {
        try {
            net.minecraft.client.resources.metadata.texture.TextureMetadataSection meta = resource.get()
                    .metadata()
                    .getSection(net.minecraft.client.resources.metadata.texture.TextureMetadataSection.SERIALIZER)
                    .orElse(null);
            if (meta != null) {
                blur = meta.isBlur();
                clamp = meta.isClamp();
            }
        } catch (IOException | RuntimeException e) {
            GemRender.LOGGER.warn("Texture metadata of {} unreadable; nearest, repeat", location, e);
        }
        //?}
        // FIXME 26.1: .mcmeta blur / clamp not read (nearest, repeat).
        try (InputStream in = resource.get()
                .open(); NativeImage image = NativeImage.read(in)) {
            if (image.format() != NativeImage.Format.RGBA) {
                return 0;
            }
            int index = arrayFor(image.getWidth(), image.getHeight(), blur, clamp);
            if (index < 0) {
                return 0;
            }
            int layer = ARRAYS_BY_KEY.get(index)
                    .add(image);
            return (index + 1) << 16 | layer;
        } catch (IOException e) {
            GemRender.LOGGER.warn("Could not read {} for the direct path; bound instead", location, e);
            return 0;
        }
    }

    private static int arrayFor(int width, int height, boolean blur, boolean clamp) {
        for (int i = 0; i < ARRAYS_BY_KEY.size(); i++) {
            Layers layers = ARRAYS_BY_KEY.get(i);
            if (layers.width == width && layers.height == height && layers.blur == blur && layers.clamp == clamp) {
                return layers.count < glGetInteger(GL_MAX_ARRAY_TEXTURE_LAYERS) ? i : -1;
            }
        }
        if (ARRAYS_BY_KEY.size() == ARRAYS) {
            return -1;
        }
        ARRAYS_BY_KEY.add(new Layers(width, height, blur, clamp));
        return ARRAYS_BY_KEY.size() - 1;
    }

    /** One immutable RGBA8 array; grows 1.25x by GPU copy (1024^2 layer = 4 MiB: doubling wastes up to half). */
    private static final class Layers {
        private final int width;
        private final int height;
        private final boolean blur;
        private final boolean clamp;
        private int texture;
        private int capacity;
        private int count;

        Layers(int width, int height, boolean blur, boolean clamp) {
            this.width = width;
            this.height = height;
            this.blur = blur;
            this.clamp = clamp;
            texture = allocate(INITIAL_LAYERS);
            capacity = INITIAL_LAYERS;
        }

        int add(NativeImage image) {
            if (count == capacity) {
                int grown = Math.min(capacity + Math.max(INITIAL_LAYERS, capacity / 4),
                        glGetInteger(GL_MAX_ARRAY_TEXTURE_LAYERS));
                int next = allocate(grown);
                glCopyImageSubData(texture, GL_TEXTURE_2D_ARRAY, 0, 0, 0, 0, next, GL_TEXTURE_2D_ARRAY, 0, 0, 0, 0,
                        width, height, count);
                glDeleteTextures(texture);
                texture = next;
                capacity = grown;
            }
            int previousUnpack = glGetInteger(GL_PIXEL_UNPACK_BUFFER_BINDING);
            int previousUnit = TextureUnits.activate(unit(0));
            int previousArray = bindScratch(texture);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, 0);
            GlStateManager._pixelStore(GL_UNPACK_ROW_LENGTH, 0);
            GlStateManager._pixelStore(GL_UNPACK_SKIP_PIXELS, 0);
            GlStateManager._pixelStore(GL_UNPACK_SKIP_ROWS, 0);
            GlStateManager._pixelStore(GL_UNPACK_ALIGNMENT, 4);
            nglTexSubImage3D(GL_TEXTURE_2D_ARRAY, 0, 0, 0, count, width, height, 1, GL_RGBA, GL_UNSIGNED_BYTE,
                    ((NativeImageAccessor) (Object) image).gemrender$pixels());
            glBindTexture(GL_TEXTURE_2D_ARRAY, previousArray);
            TextureUnits.restore(previousUnit);
            glBindBuffer(GL_PIXEL_UNPACK_BUFFER, previousUnpack);
            return count++;
        }

        private int allocate(int layers) {
            int created = glGenTextures();
            int previousUnit = TextureUnits.activate(unit(0));
            int previous = bindScratch(created);
            glTexStorage3D(GL_TEXTURE_2D_ARRAY, 1, GL_RGBA8, width, height, layers);
            int filter = blur ? GL_LINEAR : GL_NEAREST;
            int wrap = clamp ? GL_CLAMP_TO_EDGE : GL_REPEAT;
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MIN_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_MAG_FILTER, filter);
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_S, wrap);
            glTexParameteri(GL_TEXTURE_2D_ARRAY, GL_TEXTURE_WRAP_T, wrap);
            glBindTexture(GL_TEXTURE_2D_ARRAY, previous);
            TextureUnits.restore(previousUnit);
            return created;
        }

        /** {@code texture} on the active unit's 2D-array target; returns what was there. */
        private static int bindScratch(int texture) {
            int previous = glGetInteger(GL_TEXTURE_BINDING_2D_ARRAY);
            glBindTexture(GL_TEXTURE_2D_ARRAY, texture);
            return previous;
        }
    }
}
