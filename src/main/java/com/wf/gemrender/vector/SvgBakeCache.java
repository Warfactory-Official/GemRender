package com.wf.gemrender.vector;

import com.wf.gemrender.GemRender;
import com.wf.gemrender.texture.BlockCache;
import net.minecraft.client.Minecraft;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;

/** Baked {@link SlugData} on disk, keyed by SVG bytes + bake version; a bake that took under {@link #MIN_BAKE_MILLIS} is not worth a file. */
final class SvgBakeCache {
    static final int VERSION = 8;
    static final long MIN_BAKE_MILLIS = 15;
    private static final int MAGIC = 0x53564743;

    private SvgBakeCache() {
    }

    static String key(byte[] svg) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            digest.update((byte) VERSION);
            return HexFormat.of().formatHex(digest.digest(svg));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Nullable
    private static Path file(String key) {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.gameDirectory == null || !BlockCache.instance().isEnabled()) {
            return null;
        }
        return mc.gameDirectory.toPath().resolve(BlockCache.DIRECTORY).resolve("svg").resolve(key + ".slug");
    }

    @Nullable
    static SlugData read(String key, int[] skipped) {
        return read(file(key), skipped);
    }

    static void write(String key, SlugData data, int skipped) {
        write(file(key), data, skipped);
    }

    @Nullable
    static SlugData read(@Nullable Path path, int[] skipped) {
        if (path == null || !Files.isRegularFile(path)) {
            return null;
        }
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(
                new InflaterInputStream(Files.newInputStream(path)), 1 << 16))) {
            if (in.readInt() != MAGIC || in.readInt() != VERSION) {
                return null;
            }
            skipped[0] = in.readInt();
            float islandScale = in.readFloat();
            int count = in.readInt();
            float[] texels = new float[count * 4];
            for (int i = 0; i < texels.length; i++) {
                texels[i] = in.readFloat();
            }
            SlugData.Item[] items = new SlugData.Item[in.readInt()];
            for (int i = 0; i < items.length; i++) {
                float x0 = in.readFloat();
                float y0 = in.readFloat();
                float x1 = in.readFloat();
                float y1 = in.readFloat();
                int base = in.readInt();
                int argb = in.readInt();
                int island = in.readInt();
                float[] quad = null;
                if (island >= 0) {
                    quad = new float[8];
                    for (int k = 0; k < 8; k++) {
                        quad[k] = in.readFloat();
                    }
                }
                items[i] = new SlugData.Item(x0, y0, x1, y1, base, argb, island, quad);
            }
            BufferedImage[] images = new BufferedImage[in.readInt()];
            for (int i = 0; i < images.length; i++) {
                byte[] png = new byte[in.readInt()];
                in.readFully(png);
                images[i] = ImageIO.read(new ByteArrayInputStream(png));
            }
            return new SlugData(texels, count, items, images, islandScale, null);
        } catch (IOException | RuntimeException e) {
            GemRender.LOGGER.warn("SVG bake cache {} unreadable ({}), re-baking", path.getFileName(), e.toString());
            return null;
        }
    }

    static void write(@Nullable Path path, SlugData data, int skipped) {
        if (path == null) {
            return;
        }
        Path temp = path.resolveSibling(path.getFileName() + "." + ProcessHandle.current().pid() + ".tmp");
        try {
            Files.createDirectories(path.getParent());
            try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                    new DeflaterOutputStream(Files.newOutputStream(temp), new Deflater(Deflater.BEST_SPEED)), 1 << 16))) {
                out.writeInt(MAGIC);
                out.writeInt(VERSION);
                out.writeInt(skipped);
                out.writeFloat(data.islandScale());
                out.writeInt(data.texelCount());
                for (int i = 0; i < data.texelCount(); i++) {
                    for (int c = 0; c < 4; c++) {
                        out.writeFloat(data.texel(i, c));
                    }
                }
                out.writeInt(data.items().length);
                for (SlugData.Item item : data.items()) {
                    out.writeFloat(item.x0());
                    out.writeFloat(item.y0());
                    out.writeFloat(item.x1());
                    out.writeFloat(item.y1());
                    out.writeInt(item.base());
                    out.writeInt(item.argb());
                    out.writeInt(item.island());
                    if (item.isIsland()) {
                        for (float f : item.quad()) {
                            out.writeFloat(f);
                        }
                    }
                }
                int images = data.imageCount();
                out.writeInt(images);
                for (int i = 0; i < images; i++) {
                    ByteArrayOutputStream png = new ByteArrayOutputStream();
                    ImageIO.write(data.image(i), "png", png);
                    out.writeInt(png.size());
                    out.write(png.toByteArray());
                }
            }
            Files.move(temp, path, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            GemRender.LOGGER.warn("SVG bake cache write failed ({})", e.toString());
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
            }
        }
    }
}
