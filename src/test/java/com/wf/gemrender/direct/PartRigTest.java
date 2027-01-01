package com.wf.gemrender.direct;

//? if >=1.21 && <1.21.11 {
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.gltf.skin.BoneAttributeCodec;
import net.minecraft.SharedConstants;
import net.minecraft.client.model.PigModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.animal.Pig;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * {@link LayerRig} + {@link PartRig#BY_NAME} on the vanilla pig against vanilla's own cube compile. Unit tests run as
 * dedicated server (client mixins off): links and capture filled as {@code ModelPartMixin} does; mixin path and baby
 * scaling in game.
 */
class PartRigTest {
    private static final float EPSILON = 2.0e-5f;

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        if (!RenderSystem.isOnRenderThread()) {
            RenderSystem.initRenderThread();
        }
    }

    private static final List<String> PARTS = List.of("head", "body", "right_hind_leg", "left_hind_leg",
            "right_front_leg", "left_front_leg");

    private static ModelPart pigRoot() {
        ModelPart root = PigModel.createBodyLayer(CubeDeformation.NONE)
                .bakeRoot();
        PartNames.linkTree(root);
        return root;
    }

    /** {@code ModelPart.render} of the pig's parts into a capture (adult: no renderToBuffer scaling). */
    private static boolean pose(ModelPart root, PigModel<Pig> pig, GemRenderGltfModel gltf, Matrix4f[] palette) {
        PartCapture capture = new PartCapture();
        capture.begin();
        PoseStack stack = new PoseStack();
        for (String name : PARTS) {
            ModelPart part = root.getChild(name);
            if (part.visible) {
                stack.pushPose();
                part.translateAndRotate(stack);
                capture.record(part, stack.last()
                        .pose());
                stack.popPose();
            }
        }
        return PartRig.BY_NAME.space(new Matrix4f())
                .pose(capture, pig, gltf, palette);
    }

    @Test
    void restPaletteDrawsVanillaRestVertices() {
        ModelPart root = pigRoot();
        PigModel<Pig> pig = new PigModel<>(root);
        GemRenderGltfModel gltf = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        Matrix4f[] palette = gltf.newPalette();
        assertThat(pose(root, pig, gltf, palette)).isTrue();
        assertSameVertices(gltf, palette, vanilla(pig));
    }

    @Test
    void posedPaletteFollowsVanillaParts() {
        ModelPart root = pigRoot();
        PigModel<Pig> pig = new PigModel<>(root);
        root.getChild("head").xRot = 0.4f;
        root.getChild("head").yRot = -0.3f;
        root.getChild("head").y += 2.0f;
        root.getChild("right_hind_leg").xRot = 0.7f;
        root.getChild("left_front_leg").zRot = -0.2f;
        GemRenderGltfModel gltf = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        Matrix4f[] palette = gltf.newPalette();
        assertThat(pose(root, pig, gltf, palette)).isTrue();
        assertSameVertices(gltf, palette, vanilla(pig));
    }

    @Test
    void hiddenPartCollapses() {
        ModelPart root = pigRoot();
        PigModel<Pig> pig = new PigModel<>(root);
        root.getChild("head").visible = false;
        GemRenderGltfModel gltf = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        Matrix4f[] palette = gltf.newPalette();
        assertThat(pose(root, pig, gltf, palette)).isTrue();
        int head = gltf.layout()
                .nodeTable()
                .slotOfName("head");
        assertThat(palette[head].equals(new Matrix4f().zero(), 0.0f)).isTrue();
        int body = gltf.layout()
                .nodeTable()
                .slotOfName("body");
        assertThat(palette[body].equals(new Matrix4f().zero(), 0.0f)).isFalse();
    }

    @Test
    void nothingDrawnDeclines() {
        ModelPart root = pigRoot();
        PigModel<Pig> pig = new PigModel<>(root);
        for (String part : PARTS) {
            root.getChild(part).visible = false;
        }
        GemRenderGltfModel gltf = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        assertThat(pose(root, pig, gltf, gltf.newPalette())).isFalse();
    }

    @Test
    void eachSlotGetsItsOwnCopyInListOrder() {
        GemRenderGltfModel one = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        GemRenderGltfModel two = LayerRig.bake(pigRoot(), "pig", List.of("skin", ArmorAppearance.TRIM_SLOT), Set.of());
        int vertices = one.slotMeshes()
                .stream()
                .mapToInt(m -> m.mesh()
                        .geometry()
                        .vertexCount())
                .sum();
        assertThat(two.slotMeshes()).extracting(m -> m.slot())
                .containsOnly("skin", ArmorAppearance.TRIM_SLOT)
                .startsWith("skin")
                .endsWith(ArmorAppearance.TRIM_SLOT);
        assertThat(two.slotMeshes()
                .stream()
                .filter(m -> m.slot()
                        .equals(ArmorAppearance.TRIM_SLOT))
                .mapToInt(m -> m.mesh()
                        .geometry()
                        .vertexCount())
                .sum()).isEqualTo(vertices);
    }

    @Test
    void rootsFilterKeepsNamedSubtrees() {
        GemRenderGltfModel head = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of("head"));
        GemRenderGltfModel all = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        int headVertices = head.slotMeshes()
                .getFirst()
                .mesh()
                .geometry()
                .vertexCount();
        assertThat(headVertices).isPositive()
                .isLessThan(all.slotMeshes()
                        .getFirst()
                        .mesh()
                        .geometry()
                        .vertexCount());
    }

    /** Vanilla's compiled positions in draw order; adult ({@code young} defaults true). */
    private static List<Vector3f> vanilla(PigModel<Pig> pig) {
        pig.young = false;
        List<Vector3f> out = new ArrayList<>();
        NoVertices sink = new NoVertices() {
            @Override
            public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light,
                                  float nx, float ny, float nz) {
                out.add(new Vector3f(x, y, z));
            }
        };
        pig.renderToBuffer(new PoseStack(), sink, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
        return out;
    }

    /** palette[joint] * mesh vertex == vanilla vertex, same multiset (draw order differs: by part path). */
    private static void assertSameVertices(GemRenderGltfModel gltf, Matrix4f[] palette, List<Vector3f> vanilla) {
        MeshGeometry geometry = gltf.slotMeshes()
                .getFirst()
                .mesh()
                .geometry();
        List<Vector3f> posed = new ArrayList<>();
        for (int v = 0; v < geometry.vertexCount(); v++) {
            int joint = BoneAttributeCodec.unpackJoint(geometry.packedJoints(v), 0);
            posed.add(palette[joint].transformPosition(new Vector3f(geometry.position(v, 0),
                    geometry.position(v, 1), geometry.position(v, 2))));
        }
        assertThat(posed).hasSameSizeAs(vanilla);
        List<Vector3f> remaining = new ArrayList<>(vanilla);
        for (Vector3f p : posed) {
            Vector3f match = remaining.stream()
                    .filter(q -> q.distance(p) < EPSILON)
                    .findFirst()
                    .orElse(null);
            assertThat(match).as("posed vertex %s has no vanilla counterpart", p)
                    .isNotNull();
            remaining.remove(match);
        }
    }

    @Test
    void nodeNamesArePartNames() {
        GemRenderGltfModel gltf = LayerRig.bake(pigRoot(), "pig", List.of("skin"), Set.of());
        NodeTable table = gltf.layout()
                .nodeTable();
        for (String name : List.of("root", "head", "body", "right_hind_leg", "left_hind_leg", "right_front_leg",
                "left_front_leg")) {
            assertThat(table.slotOfName(name)).as(name)
                    .isNotNegative();
        }
    }
}
//?}
