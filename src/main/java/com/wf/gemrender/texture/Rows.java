package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.mixin.texture.NativeImageAccessor;
import org.lwjgl.system.MemoryUtil;

/** Whole rows of an RGBA image, ABGR ints as {@link Pixels}. */
final class Rows {
    private static final int BYTES = 4;
    private static final boolean ACCESSOR = accessor();

    private final NativeImage image;
    private final int width;
    /** 0 => accessor mixin not applied (unit tests) or another format: texel by texel. */
    private final long address;

    Rows(NativeImage image) {
        this.image = image;
        this.width = image.getWidth();
        this.address = address(image);
    }

    private static long address(NativeImage image) {
        if (!ACCESSOR) {
            return 0L;
        }
        NativeImageAccessor raw = (NativeImageAccessor) (Object) image;
        return raw.gemrender$size() == (long) image.getWidth() * image.getHeight() * BYTES ? raw.gemrender$pixels()
                : 0L;
    }

    private static boolean accessor() {
        try {
            return NativeImageAccessor.class.isAssignableFrom(NativeImage.class);
        } catch (Throwable e) {
            return false;
        }
    }

    void read(int x, int y, int[] to, int at, int count) {
        if (address != 0L) {
            MemoryUtil.memIntBuffer(address(x, y, count), count)
                    .get(to, at, count);
            return;
        }
        for (int i = 0; i < count; i++) {
            to[at + i] = Pixels.get(image, x + i, y);
        }
    }

    void write(int x, int y, int[] from, int at, int count) {
        if (address != 0L) {
            MemoryUtil.memIntBuffer(address(x, y, count), count)
                    .put(from, at, count);
            return;
        }
        for (int i = 0; i < count; i++) {
            Pixels.set(image, x + i, y, from[at + i]);
        }
    }

    private long address(int x, int y, int count) {
        if (x < 0 || y < 0 || count < 0 || x + count > width || y >= image.getHeight()) {
            throw new IndexOutOfBoundsException(x + "+" + count + "," + y + " in " + width + "x" + image.getHeight());
        }
        return address + ((long) y * width + x) * BYTES;
    }
}
