package com.wf.gemrender.gltf.meshopt;

import com.wf.gemrender.vendor.jgltf.model.AccessorFloatData;
import com.wf.gemrender.vendor.jgltf.model.GltfModel;
import com.wf.gemrender.vendor.jgltf.model.io.GltfModelReader;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeshoptGlbTest {
    /** gltfpack -cc output (OCTAHEDRAL, EXPONENTIAL, NONE, TRIANGLES). */
    private static final String FIXTURE = "/meshopt/atacr.glb";
    /** BIN chunk from meshoptimizer's wasm decoder. */
    /** Decoded views only; dequantized normals / animation outputs are appended after. */
    private static final int REFERENCE_LENGTH = 84032;
    private static final String BIN_SHA256 = "d8a91b349d3fcd433a8799d2077e28b5e4422ff5bac1790cd9ef9e20ca440ce8";

    private static byte[] fixture() throws IOException {
        try (InputStream in = MeshoptGlbTest.class.getResourceAsStream(FIXTURE)) {
            return in.readAllBytes();
        }
    }

    private static byte[] bin(byte[] glb) {
        ByteBuffer b = ByteBuffer.wrap(glb).order(ByteOrder.LITTLE_ENDIAN);
        int jsonLength = b.getInt(12);
        int binLength = b.getInt(20 + jsonLength);
        return Arrays.copyOfRange(glb, 28 + jsonLength, 28 + jsonLength + binLength);
    }

    @Test
    void expandedBinMatchesReferenceDecoder() throws Exception {
        byte[] out = MeshoptGlb.expand(fixture());
        assertEquals(BIN_SHA256, HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Arrays.copyOf(bin(out), REFERENCE_LENGTH))));
    }

    @Test
    void expandedGlbParsesWithoutExtension() throws Exception {
        byte[] out = MeshoptGlb.expand(fixture());
        assertFalse(new String(out, 20, ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN).getInt(12)).contains("meshopt"));
        GltfModel model = new GltfModelReader().readWithoutReferences(new ByteArrayInputStream(out));
        assertTrue(model.getMeshModels().size() > 0);
    }

    @Test
    void quantizedAnimationOutputsBecomeFloat() throws Exception {
        byte[] packed;
        try (InputStream in = MeshoptGlbTest.class.getResourceAsStream("/meshopt/charge_motion.glb")) {
            packed = in.readAllBytes();
        }
        GltfModel model = new GltfModelReader().readWithoutReferences(new ByteArrayInputStream(MeshoptGlb.expand(packed)));
        assertTrue(model.getAnimationModels().size() > 0);
        for (var animation : model.getAnimationModels()) {
            for (var channel : animation.getChannels()) {
                assertTrue(channel.sampler().output().getAccessorData() instanceof AccessorFloatData);
            }
        }
    }

    @Test
    void plainGlbPassesThroughUntouched() throws Exception {
        byte[] out = MeshoptGlb.expand(fixture());
        assertArrayEquals(out, MeshoptGlb.expand(out));
    }
}
