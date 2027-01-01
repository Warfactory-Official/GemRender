package com.wf.gemrender.gltf;

import com.wf.gemrender.vendor.jgltf.model.io.GltfModelReader;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class SkinCoverTest {
    private static final int TOP = 20, CUFF = 9;

    /** Open right sleeve 0.1 px off a wide arm, texel rows from..to. */
    private static SkinCover sleeve(float from, float to, String alphaMode) throws Exception {
        float[] xs = {-8.1F, -3.9F, -3.9F, -8.1F}, zs = {-2.1F, -2.1F, 2.1F, 2.1F};
        ByteBuffer b = ByteBuffer.allocate(6 * 4 * 12).order(ByteOrder.LITTLE_ENDIAN);
        for (int s = 0; s < 4; s++) {
            int n = (s + 1) % 4;
            float[][] quad = {{xs[s], from, zs[s]}, {xs[n], from, zs[n]}, {xs[n], to, zs[n]}, {xs[s], to, zs[s]}};
            for (int k : new int[]{0, 1, 2, 0, 2, 3}) {
                // node at the arm pivot (-5, 2)
                b.putFloat(-(quad[k][0] + 5) / 16).putFloat(-(quad[k][1] - 2) / 16).putFloat(quad[k][2] / 16);
            }
        }
        String json = """
                {"asset":{"version":"2.0"},"scene":0,"scenes":[{"nodes":[0]}],
                "nodes":[{"name":"right_arm","translation":[0.3125,-0.125,0],"mesh":0}],
                "meshes":[{"primitives":[{"attributes":{"POSITION":0},"material":0}]}],
                "materials":[{"alphaMode":"%s"}],
                "accessors":[{"bufferView":0,"componentType":5126,"count":24,"type":"VEC3"}],
                "bufferViews":[{"buffer":0,"byteLength":288}],
                "buffers":[{"byteLength":288,"uri":"data:application/octet-stream;base64,%s"}]}
                """.formatted(alphaMode, Base64.getEncoder().encodeToString(b.array()));
        return SkinCover.of(new GltfModelReader().readWithoutReferences(
                new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8))), m -> null, location -> null);
    }

    private static void assertRows(long[] hidden, int width, int rows) {
        long sides = (1L << 8 + 2 * width) - 1 << 40;
        for (int v = 0; v < SkinCover.SIZE; v++) {
            assertEquals(v >= TOP && v < TOP + rows ? sides : 0, hidden[v], "row " + v);
        }
    }

    @Test
    void sleeveHidesTheArmUpToItsCuffRim() throws Exception {
        SkinCover cover = sleeve(-0.1F, CUFF + 0.2F, "OPAQUE");
        assertRows(SkinCover.hidden(false, cover), 4, CUFF - 1);
        assertRows(SkinCover.hidden(true, null, cover), 3, CUFF - 1);
    }

    @Test
    void overlappingPiecesHaveNoRimBetweenThem() throws Exception {
        assertRows(SkinCover.hidden(false, sleeve(-0.1F, 6, "OPAQUE"), sleeve(5, 12.1F, "OPAQUE")), 4, 12);
    }

    @Test
    void blendedArmourCoversNothing() throws Exception {
        assertNull(SkinCover.hidden(false, sleeve(-0.1F, 12.1F, "BLEND")));
    }
}
