package com.wf.gemrender.texture;

import com.mojang.blaze3d.platform.NativeImage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.lwjgl.system.MemoryUtil;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebpImagesTest {
    private static ByteBuffer load(String name) throws IOException {
        try (InputStream in = WebpImagesTest.class.getResourceAsStream("/webp/" + name)) {
            byte[] bytes = in.readAllBytes();
            ByteBuffer buffer = MemoryUtil.memAlloc(bytes.length);
            buffer.put(bytes).flip();
            return buffer;
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"artifact__sap_star_of_ph_bloom", "models__doors__airlock_door_clean"})
    void decodesBitIdenticalToPng(String name) throws IOException {
        ByteBuffer webp = load(name + ".webp");
        ByteBuffer png = load(name + ".png");
        try (NativeImage got = WebpImages.read(null, webp); NativeImage want = NativeImage.read(png)) {
            assertEquals(want.getWidth(), got.getWidth());
            assertEquals(want.getHeight(), got.getHeight());
            for (int y = 0; y < want.getHeight(); y++) {
                for (int x = 0; x < want.getWidth(); x++) {
                    assertEquals(Pixels.get(want, x, y), Pixels.get(got, x, y), "pixel " + x + "," + y);
                }
            }
        } finally {
            MemoryUtil.memFree(webp);
            MemoryUtil.memFree(png);
        }
    }

    @Test
    void sniffsOnlyRiffWebp() throws IOException {
        ByteBuffer webp = load("artifact__sap_star_of_ph_bloom.webp");
        ByteBuffer png = load("artifact__sap_star_of_ph_bloom.png");
        try {
            assertTrue(WebpImages.isWebp(webp));
            assertFalse(WebpImages.isWebp(png));
            assertThrows(IOException.class, () -> WebpImages.read(NativeImage.Format.LUMINANCE, webp));
        } finally {
            MemoryUtil.memFree(webp);
            MemoryUtil.memFree(png);
        }
    }
}
