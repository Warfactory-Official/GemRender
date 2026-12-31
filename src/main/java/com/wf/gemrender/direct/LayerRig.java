package com.wf.gemrender.direct;

//? if <1.21.11 {
import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.rig.RigBuilder;
import com.wf.gemrender.rig.RigGeometry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.OverlayTexture;
import org.jetbrains.annotations.Nullable;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * A vanilla model layer as a GemRender model: one rigid node per {@link ModelPart} (named by its {@code getChild}
 * name, the layer root {@code "root"}), the cubes at rest in vanilla model space, every primitive in texture slot
 * {@code slot} (several slots => one copy per slot, drawn in list order), alpha cutoff 0.1, double sided (vanilla's
 * entity cutout). Pairs with {@link PartRig#BY_NAME}.
 */
public final class LayerRig {
    private static final List<Baked> BAKED = new CopyOnWriteArrayList<>();

    private LayerRig() {
    }

    /** Main or render thread, after the entity model set loaded. */
    public static GemRenderGltfModel bake(ModelLayerLocation layer, String slot) {
        return bake(layer, slot, Set.of());
    }

    /**
     * Cubes under the top-level parts named in {@code roots} only (empty => all): one armour slot of an armour layer
     * (vanilla shows HEAD {@code head, hat}; CHEST {@code body, right_arm, left_arm}; LEGS {@code body, right_leg,
     * left_leg}; FEET {@code right_leg, left_leg}).
     */
    public static GemRenderGltfModel bake(ModelLayerLocation layer, String slot, Set<String> roots) {
        return bake(layer, List.of(slot), roots);
    }

    /** E.g. {@code List.of("armor", ArmorAppearance.TRIM_SLOT)}: the trim drawn over the same cubes. */
    public static GemRenderGltfModel bake(ModelLayerLocation layer, List<String> slots, Set<String> roots) {
        return bake(Minecraft.getInstance()
                .getEntityModels()
                .bakeLayer(layer), layer.toString(), slots, roots);
    }

    /** {@code root} at its initial pose; {@code name} for the log. */
    static GemRenderGltfModel bake(ModelPart root, String name, List<String> slots, Set<String> roots) {
        Map<String, List<RigGeometry>> cubes = new LinkedHashMap<>();
        root.visit(new PoseStack(), (pose, path, index, cube) -> {
            if (!roots.isEmpty() && (path.isEmpty() || !roots.contains(path.split("/")[1]))) {
                return;
            }
            Recorder recorder = new Recorder();
            //? if >=1.21 {
            cube.compile(pose, recorder, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, -1);
            //?} else {
            /*cube.compile(pose, recorder, LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY, 1.0f, 1.0f, 1.0f, 1.0f);
            *///?}
            cubes.computeIfAbsent(path, unused -> new ArrayList<>())
                    .add(recorder.geometry());
        });

        RigBuilder rig = new RigBuilder(name);
        Map<String, Integer> bones = new LinkedHashMap<>();
        for (String path : cubes.keySet()) {
            bone(rig, bones, root, path);
        }
        for (String slot : slots) {
            for (Map.Entry<String, List<RigGeometry>> part : cubes.entrySet()) {
                int bone = bones.get(part.getKey());
                for (RigGeometry geometry : part.getValue()) {
                    rig.attachSlot(bone, geometry, slot, 0.1f, true);
                }
            }
        }
        return rig.buildSlots(Map.of());
    }

    /**
     * Lazily baked; rebaked after a resource reload. Null while the entity models are not loaded or the bake failed
     * (logged once).
     */
    public static Supplier<@Nullable GemRenderGltfModel> supplier(ModelLayerLocation layer, String slot) {
        return supplier(layer, slot, Set.of());
    }

    /** {@link #supplier(ModelLayerLocation, String)} of {@link #bake(ModelLayerLocation, String, Set)}. */
    public static Supplier<@Nullable GemRenderGltfModel> supplier(ModelLayerLocation layer, String slot,
                                                                Set<String> roots) {
        return supplier(layer, List.of(slot), roots);
    }

    /** {@link #supplier(ModelLayerLocation, String)} of {@link #bake(ModelLayerLocation, List, Set)}. */
    public static Supplier<@Nullable GemRenderGltfModel> supplier(ModelLayerLocation layer, List<String> slots,
                                                                Set<String> roots) {
        Baked baked = new Baked(layer, List.copyOf(slots), Set.copyOf(roots));
        BAKED.add(baked);
        return baked;
    }

    static void invalidate() {
        for (Baked baked : BAKED) {
            baked.model = null;
        }
    }

    /** Bone of {@code path} ({@code ModelPart.visit} form: "" root, "/a/b"), parents first. */
    private static int bone(RigBuilder rig, Map<String, Integer> bones, ModelPart root, String path) {
        Integer known = bones.get(path);
        if (known != null) {
            return known;
        }
        int cut = path.lastIndexOf('/');
        int parent = path.isEmpty() ? RigBuilder.ROOT : bone(rig, bones, root, path.substring(0, cut));
        ModelPart part = root;
        if (!path.isEmpty()) {
            for (String name : path.substring(1)
                    .split("/")) {
                part = part.getChild(name);
            }
        }
        PartPose rest = part.getInitialPose();
        int bone = rig.bone(path.isEmpty() ? "root" : path.substring(cut + 1), parent, rest.x / 16.0f,
                rest.y / 16.0f, rest.z / 16.0f, new Quaternionf().rotationZYX(rest.zRot, rest.yRot, rest.xRot));
        bones.put(path, bone);
        return bone;
    }

    private static final class Baked implements Supplier<@Nullable GemRenderGltfModel> {
        private final ModelLayerLocation layer;
        private final List<String> slots;
        private final Set<String> roots;
        @Nullable
        private volatile GemRenderGltfModel model;
        private boolean warned;

        Baked(ModelLayerLocation layer, List<String> slots, Set<String> roots) {
            this.layer = layer;
            this.slots = slots;
            this.roots = roots;
        }

        @Nullable
        @Override
        public GemRenderGltfModel get() {
            GemRenderGltfModel baked = model;
            if (baked == null) {
                try {
                    baked = bake(layer, slots, roots);
                    model = baked;
                } catch (RuntimeException e) {
                    if (!warned) {
                        warned = true;
                        GemRender.LOGGER.warn("LayerRig: could not bake {}", layer, e);
                    }
                }
            }
            return baked;
        }
    }

    /** One cube's quads, as compiled. */
    private static final class Recorder extends NoVertices {
        private float[] positions = new float[24 * 3];
        private float[] normals = new float[24 * 3];
        private float[] uvs = new float[24 * 2];
        private int vertices;

        //? if >=1.21 {
        @Override
        public void addVertex(float x, float y, float z, int color, float u, float v, int overlay, int light,
                              float nx, float ny, float nz) {
            record(x, y, z, u, v, nx, ny, nz);
        }
        //?} else {
        /*@Override
        public void vertex(float x, float y, float z, float red, float green, float blue, float alpha, float u,
                           float v, int overlay, int light, float nx, float ny, float nz) {
            record(x, y, z, u, v, nx, ny, nz);
        }
        *///?}

        private void record(float x, float y, float z, float u, float v, float nx, float ny, float nz) {
            if (vertices * 3 == positions.length) {
                positions = Arrays.copyOf(positions, positions.length * 2);
                normals = Arrays.copyOf(normals, normals.length * 2);
                uvs = Arrays.copyOf(uvs, uvs.length * 2);
            }
            positions[vertices * 3] = x;
            positions[vertices * 3 + 1] = y;
            positions[vertices * 3 + 2] = z;
            normals[vertices * 3] = nx;
            normals[vertices * 3 + 1] = ny;
            normals[vertices * 3 + 2] = nz;
            uvs[vertices * 2] = u;
            uvs[vertices * 2 + 1] = v;
            vertices++;
        }

        /** Quads (vanilla's polygon order) -> triangles {@code (0, 1, 2), (0, 2, 3)}. */
        RigGeometry geometry() {
            int[] indices = new int[vertices / 4 * 6];
            for (int q = 0; q < vertices / 4; q++) {
                int base = q * 4;
                indices[q * 6] = base;
                indices[q * 6 + 1] = base + 1;
                indices[q * 6 + 2] = base + 2;
                indices[q * 6 + 3] = base;
                indices[q * 6 + 4] = base + 2;
                indices[q * 6 + 5] = base + 3;
            }
            return new RigGeometry(Arrays.copyOf(positions, vertices * 3), Arrays.copyOf(normals, vertices * 3),
                    Arrays.copyOf(uvs, vertices * 2), indices);
        }
    }
}
//?}
