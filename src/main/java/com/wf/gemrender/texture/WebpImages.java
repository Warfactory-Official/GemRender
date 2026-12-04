package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.vendor.webp.WebPException;
import com.wf.gemrender.vendor.webp.WebPFrame;
import com.wf.gemrender.vendor.webp.WebPImage;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

/** WebP bytes behind a {@code .png} resource path: {@link NativeImage#read} decodes them here instead of stb. */
public final class WebpImages {
    private WebpImages() {
    }

    public static boolean isWebp(ByteBuffer buffer) {
        int p = buffer.position();
        return buffer.remaining() >= 12 && matches(buffer, p, "RIFF") && matches(buffer, p + 8, "WEBP");
    }

    private static boolean matches(ByteBuffer buffer, int at, String tag) {
        for (int i = 0; i < 4; i++) {
            if (buffer.get(at + i) != tag.charAt(i)) {
                return false;
            }
        }
        return true;
    }

    /** First frame as {@link NativeImage.Format#RGBA}; any other requested format is refused. */
    public static NativeImage read(@Nullable NativeImage.Format format, ByteBuffer buffer) throws IOException {
        if (format != null && format != NativeImage.Format.RGBA) {
            throw new IOException("WebP resources decode to RGBA only, requested " + format);
        }
        byte[] bytes = new byte[buffer.remaining()];
        buffer.duplicate().get(bytes);
        WebPFrame frame;
        try {
            frame = WebPImage.read(new ByteArrayInputStream(bytes)).getFirstFrame();
        } catch (WebPException e) {
            throw new IOException("WebP decode failed", e);
        }
        int w = frame.getWidth();
        int h = frame.getHeight();
        int[] argb = frame.getArgbArray();
        NativeImage image = new NativeImage(NativeImage.Format.RGBA, w, h, false);
        try {
            for (int y = 0, i = 0; y < h; y++) {
                for (int x = 0; x < w; x++, i++) {
                    int c = argb[i];
                    Pixels.set(image, x, y, c & 0xFF00FF00 | (c >> 16) & 0xFF | (c & 0xFF) << 16);
                }
            }
        } catch (RuntimeException e) {
            image.close();
            throw e;
        }
        return image;
    }
}
