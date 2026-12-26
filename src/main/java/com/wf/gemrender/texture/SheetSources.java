package com.wf.gemrender.texture;

import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/** Names a sheet by the files it is painted from: a cached one is found without decoding a pixel. */
final class SheetSources {
    /** Bump when the same files paint different pixels: {@link SurfaceBake}, {@link SheetPlan}, blits. */
    private static final int VERSION = 1;

    /** Images whose header names no size. */
    private static final long GUESS_TEXELS = 2048L * 2048L;

    @Nullable
    final String key;
    private final long decoded;
    private final long sheet;

    private SheetSources(@Nullable String key, long decoded, long sheet) {
        this.key = key;
        this.decoded = decoded;
        this.sheet = sheet;
    }

    /** {@code key} null: unreadable file, or an SVG (drawn by the GPU, differs between drivers). */
    static SheetSources of(List<MaterialMaps> materials, List<Map<ResourceLocation, ResourceLocation>> variants,
                           int bands, int deviceSize) {
        MessageDigest digest = sha256();
        digest.update((VERSION + "/" + bands + "/" + deviceSize).getBytes(StandardCharsets.UTF_8));
        Map<ResourceLocation, Long> read = new LinkedHashMap<>();
        boolean named = true;
        long sheet = 0;
        for (Map<ResourceLocation, ResourceLocation> swaps : variants) {
            for (MaterialMaps material : materials) {
                MaterialMaps maps = material.swapped(swaps);
                digest.update(maps.toString().getBytes(StandardCharsets.UTF_8));
                ResourceLocation[] files = {maps.baseColor(), maps.normal(), maps.metallicRoughness(),
                        maps.occlusion(), maps.emissive(), maps.paint(),
                        ModelTextures.sibling(maps.paint(), MaterialMaps.SOLID_SUFFIX)};
                for (ResourceLocation file : files) {
                    digest.update((file + "|").getBytes(StandardCharsets.UTF_8));
                    if (file == null || read.containsKey(file)) {
                        continue;
                    }
                    long texels = ModelTextures.isSvg(file) ? -1 : feed(file, digest);
                    named &= texels >= 0;
                    read.put(file, texels < 0 ? GUESS_TEXELS : texels);
                }
                sheet += Stream.of(files).filter(Objects::nonNull).limit(1).mapToLong(read::get).sum() * bands;
            }
        }
        long all = read.values().stream().mapToLong(Long::longValue).sum();
        return new SheetSources(named ? HexFormat.of().formatHex(digest.digest()) : null, all, sheet);
    }

    /** At most alive while painting: the sheet, every source decoded, every bake. */
    long paintingBytes() {
        return (decoded + 2 * sheet) * 4;
    }

    /** Texels; -1 = unreadable. */
    private static long feed(ResourceLocation file, MessageDigest digest) {
        try (InputStream in = new DigestInputStream(Minecraft.getInstance()
                .getResourceManager()
                .getResourceOrThrow(file)
                .open(), digest)) {
            byte[] head = in.readNBytes(32);
            in.transferTo(OutputStream.nullOutputStream());
            return texels(head);
        } catch (IOException | RuntimeException e) {
            return -1;
        }
    }

    static long texels(byte[] head) {
        if (head.length >= 24 && head[1] == 'P' && head[2] == 'N' && head[3] == 'G') {
            return (long) big(head, 16) * big(head, 20);
        }
        if (head.length >= 30 && head[0] == 'R' && head[8] == 'W' && head[12] == 'V' && head[13] == 'P'
                && head[14] == '8') {
            return switch (head[15]) {
                case 'X' -> (1L + little(head, 24, 3)) * (1L + little(head, 27, 3));
                case 'L' -> (1L + (little(head, 21, 4) & 0x3FFF)) * (1L + (little(head, 21, 4) >> 14 & 0x3FFF));
                default -> (little(head, 26, 2) & 0x3FFFL) * (little(head, 28, 2) & 0x3FFFL);
            };
        }
        return GUESS_TEXELS;
    }

    private static int big(byte[] from, int at) {
        return (from[at] & 0xFF) << 24 | (from[at + 1] & 0xFF) << 16 | (from[at + 2] & 0xFF) << 8 | from[at + 3] & 0xFF;
    }

    private static int little(byte[] from, int at, int bytes) {
        int value = 0;
        for (int i = 0; i < bytes; i++) {
            value |= (from[at + i] & 0xFF) << 8 * i;
        }
        return value;
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
