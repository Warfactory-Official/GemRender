package com.wf.gemrender.direct;

//? if <1.21.11 {
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.NodeTable;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * glTF nodes posed from the vanilla {@link ModelPart}s they name, as the cubes would be: for a node bound to part
 * {@code p}, {@code palette = W_now(p) * W_rest(p)^-1 * space * G_rest(node)}. {@code W} = the part's matrix in
 * model space ({@code W_now}: drawn by the model's own {@code renderToBuffer}, baby scaling included; {@code W_rest}:
 * initial poses root to part). Unbound nodes follow their nearest bound ancestor, else stay at rest.
 *
 * <p>Hidden or {@code skipDraw} part => its nodes collapse (zero matrix). Names: {@code getChild} names; a root part is
 * {@code "root"}; a name used twice resolves by the longest matching ancestor chain.
 *
 * <p>Holds per-model bindings: keep one instance per use ({@link #space} returns a new one). Render thread.
 */
public final class PartRig {
    /** Node name == part name. */
    public static final PartRig BY_NAME = new PartRig(null, new Matrix4f());

    /** glTF y-up, 1 unit = 1 block, feet at 0, front +z -> vanilla model space. */
    public static final Matrix4fc Y_UP = new Matrix4f().translation(0.0f, 1.5f, 0.0f)
            .scale(1.0f, -1.0f, -1.0f);

    private static final PartCapture CAPTURE = new PartCapture();
    private static final PoseStack POSE = new PoseStack();

    @Nullable
    private final Map<String, String> nodeToPart;
    private final Matrix4f space;
    private final Map<Object, Binding> bindings = new WeakHashMap<>();
    private Matrix4f[] deform = new Matrix4f[0];

    private PartRig(@Nullable Map<String, String> nodeToPart, Matrix4fc space) {
        this.nodeToPart = nodeToPart;
        this.space = new Matrix4f(space);
    }

    /** {@code nodeToPart}: node name -> part name; unlisted nodes unbound. */
    public static PartRig of(Map<String, String> nodeToPart) {
        return new PartRig(Map.copyOf(nodeToPart), new Matrix4f());
    }

    /** Same names, glTF frame {@code gltfToModel} (e.g. {@link #Y_UP}); default identity ({@link LayerRig} models). */
    public PartRig space(Matrix4fc gltfToModel) {
        return new PartRig(nodeToPart, gltfToModel);
    }

    /**
     * Runs {@code model.renderToBuffer} into a capture (cubes skipped) and fills {@code palette} ({@code
     * gltf.jointCount()} long). False => no bound part drawn: caller draws vanilla cubes.
     */
    public boolean pose(EntityModel<?> model, GemRenderGltfModel gltf, Matrix4f[] palette) {
        RenderSystem.assertOnRenderThread();
        CAPTURE.begin();
        POSE.setIdentity();
        //? if >=1.21 {
        model.renderToBuffer(POSE, CAPTURE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
        //?} else {
        /*model.renderToBuffer(POSE, CAPTURE, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0f, 1.0f, 1.0f,
                1.0f);
        *///?}
        return pose(CAPTURE, model, gltf, palette);
    }

    /** {@link #pose(EntityModel, GemRenderGltfModel, Matrix4f[])} from a filled capture; {@code key} = binding owner. */
    boolean pose(PartCapture capture, Object key, GemRenderGltfModel gltf, Matrix4f[] palette) {
        if (capture.count() == 0) {
            return false;
        }
        Binding binding = bindings.get(key);
        if (binding == null || binding.gltf != gltf) {
            binding = bind(capture.part(0), gltf);
            bindings.put(key, binding);
        }
        if (binding.parts.length == 0) {
            return false;
        }

        if (deform.length < binding.parts.length) {
            deform = Arrays.copyOf(deform, binding.parts.length);
            for (int k = 0; k < deform.length; k++) {
                if (deform[k] == null) {
                    deform[k] = new Matrix4f();
                }
            }
        }
        boolean any = false;
        for (int k = 0; k < binding.parts.length; k++) {
            ModelPart part = binding.parts[k];
            Matrix4f now = capture.matrix(part);
            if (now == null || part.skipDraw) {
                deform[k].zero();
            } else {
                deform[k].set(now)
                        .mul(binding.restInverse[k]);
                any = true;
            }
        }
        if (!any) {
            return false;
        }
        for (int i = 0; i < palette.length; i++) {
            int k = binding.owner[i];
            Matrix4f by = k >= 0 ? deform[k] : space;
            palette[i].set(by)
                    .mul(binding.rest[i]);
        }
        return true;
    }

    /** Binding from the whole part tree of {@code drawn}'s root (hidden parts included). */
    private Binding bind(ModelPart drawn, GemRenderGltfModel gltf) {
        ModelPart root = drawn;
        for (ModelPart up = PartNames.parent(root); up != null; up = PartNames.parent(up)) {
            root = up;
        }
        Map<String, List<ModelPart>> byName = new HashMap<>();
        root.getAllParts()
                .forEach(part -> byName.computeIfAbsent(PartNames.name(part), unused -> new ArrayList<>())
                        .add(part));

        GltfPaletteLayout layout = gltf.layout();
        NodeTable table = layout.nodeTable();
        int nodes = table.nodeCount();
        int[] nodePart = new int[nodes];
        Arrays.fill(nodePart, -1);
        List<ModelPart> bound = new ArrayList<>();
        for (int slot = 0; slot < nodes; slot++) {
            String nodeName = table.nodeName(slot);
            String partName = nodeName == null ? null : nodeToPart == null ? nodeName : nodeToPart.get(nodeName);
            List<ModelPart> candidates = partName == null ? null : byName.get(partName);
            if (candidates == null) {
                continue;
            }
            ModelPart part = candidates.size() == 1 ? candidates.get(0) : nearest(table, slot, candidates);
            int k = bound.indexOf(part);
            if (k < 0) {
                k = bound.size();
                bound.add(part);
            }
            nodePart[slot] = k;
        }
        if (bound.isEmpty()) {
            GemRender.LOGGER.warn("PartRig: no node of a {}-node model names a part of {}; it draws as vanilla cubes",
                    nodes, drawn.getClass()
                            .getSimpleName());
        }
        // Unbound nodes follow the nearest bound ancestor.
        int[] parents = table.parentSlots();
        int[] owner = new int[layout.size()];
        for (int slot : table.evaluationOrder()) {
            owner[slot] = nodePart[slot] >= 0 ? nodePart[slot] : parents[slot] >= 0 ? owner[parents[slot]] : -1;
        }
        for (GltfPaletteLayout.SkinBlock block : layout.skins()) {
            for (int j = 0; j < block.jointCount(); j++) {
                owner[block.base() + j] = owner[block.jointSlots()[j]];
            }
        }

        Matrix4f[] restInverse = new Matrix4f[bound.size()];
        for (int k = 0; k < restInverse.length; k++) {
            restInverse[k] = rest(bound.get(k)).invertAffine()
                    .mul(space);
        }
        return new Binding(gltf, bound.toArray(ModelPart[]::new), restInverse, owner, gltf.restPalette());
    }

    /** {@code W_rest}: initial poses, root to {@code part}. */
    static Matrix4f rest(ModelPart part) {
        ModelPart parent = PartNames.parent(part);
        Matrix4f matrix = parent == null ? new Matrix4f() : rest(parent);
        PartPose pose = part.getInitialPose();
        matrix.translate(pose.x / 16.0f, pose.y / 16.0f, pose.z / 16.0f);
        if (pose.xRot != 0.0f || pose.yRot != 0.0f || pose.zRot != 0.0f) {
            matrix.rotateZYX(pose.zRot, pose.yRot, pose.xRot);
        }
        return matrix;
    }

    /** Candidate whose ancestor names match {@code slot}'s ancestor node names the furthest. */
    private ModelPart nearest(NodeTable table, int slot, List<ModelPart> candidates) {
        int[] parents = table.parentSlots();
        ModelPart best = candidates.get(0);
        int bestDepth = -1;
        for (ModelPart candidate : candidates) {
            int depth = 0;
            ModelPart up = PartNames.parent(candidate);
            for (int node = parents[slot]; node >= 0 && up != null; node = parents[node]) {
                String nodeName = table.nodeName(node);
                String partName = nodeName == null ? null : nodeToPart == null ? nodeName : nodeToPart.get(nodeName);
                if (!PartNames.name(up).equals(partName)) {
                    break;
                }
                depth++;
                up = PartNames.parent(up);
            }
            if (depth > bestDepth) {
                best = candidate;
                bestDepth = depth;
            }
        }
        return best;
    }

    /**
     * {@code owner[i]}: bound part index of palette entry {@code i} (node or skin joint), -1 = none ({@code space *
     * rest}); {@code restInverse[k] = W_rest(k)^-1 * space}; {@code rest} = the model's rest palette.
     */
    private record Binding(GemRenderGltfModel gltf, ModelPart[] parts, Matrix4f[] restInverse, int[] owner,
                           Matrix4f[] rest) {
    }
}
//?}
