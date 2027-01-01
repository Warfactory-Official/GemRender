package com.wf.gemrender.direct;

import com.mojang.blaze3d.vertex.PoseStack;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.texture.VariantUv;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/** One {@link ArmorAppearance}'s worn draw; its last draw is the {@link WornPose}. Render thread. */
final class WornModel implements WornPose {
    private final ArmorAppearance appearance;
    private final Map<GemRenderGltfModel, Binding> bindings = new IdentityHashMap<>();
    private final Map<GemRenderGltfModel, float[]> childStates = new IdentityHashMap<>();
    private final Set<GemRenderGltfModel> missingSockets = Collections.newSetFromMap(new WeakHashMap<>());

    private final Matrix4f space;
    private final Matrix4f spaceInverse;
    private final Matrix4f correction = new Matrix4f();
    private final Matrix4f parent = new Matrix4f();
    private final Matrix4f local = new Matrix4f();
    private final Matrix4f node = new Matrix4f();
    private final Matrix4f socket = new Matrix4f();
    private final Quaternionf rotation = new Quaternionf();
    private int[] chain = new int[16];
    private float[] state = new float[0];

    /** Last draw: model, {@code PoseStack} matrix * space; null model => no pose. */
    @Nullable
    private GemRenderGltfModel drawn;
    private final Matrix4f posed = new Matrix4f();

    private final Attach attach = new Attach();
    private final ArmorTrims trims = new ArmorTrims();

    WornModel(ArmorAppearance appearance) {
        this.appearance = appearance;
        this.space = new Matrix4f(appearance.space());
        this.spaceInverse = new Matrix4f(space).invertAffine();
    }

    /**
     * {@code parts} = the wearer's posed humanoid parts (vanilla pivots and rotations); null result => nothing drawn.
     */
    @Nullable
    WornPose draw(@Nullable LivingEntity wearer, HumanoidModel<?> parts, ItemStack stack, EquipmentSlot slot,
                  PoseStack pose, int light, int overlay) {
        drawn = null;
        GemRenderGltfModel model = appearance.model(wearer, stack, slot);
        if (model == null) {
            return null;
        }
        NodeTable table = model.layout()
                .nodeTable();
        Binding binding = bindings.get(model);
        if (binding == null) {
            binding = Binding.resolve(table, appearance.bones(), space);
            bindings.put(model, binding);
        }
        if (state.length != table.scratchFloats()) {
            state = table.newScratch();
        } else {
            table.resetToRest(state);
        }

        for (int k = 0; k < binding.order.length; k++) {
            int part = binding.order[k];
            follow(table, binding, binding.slots[part], part(parts, part));
        }
        ArmorRig rig = ArmorAppearances.rig();
        if (rig != null) {
            rig.pose(parts, table, state, binding.slots);
        }

        posed.set(pose.last()
                        .pose())
                .mul(space);
        int tint = appearance.tint(wearer, stack, slot);
        DirectRenderer.submitState(model, state, posed, light, overlay, tint, DirectPass.LEVEL,
                appearance.variant(wearer, stack, slot), trims.wrap(appearance.slots(wearer, stack, slot), stack, slot),
                DrawLook.of(true, false, -1, appearance.glint(wearer, stack, slot)));
        drawn = model;
        attach.begin(table, light, overlay, tint);
        appearance.attachments(wearer, stack, slot, attach);
        return this;
    }

    @Override
    public boolean node(String name, Matrix4f out) {
        if (drawn == null) {
            return false;
        }
        NodeTable table = drawn.layout()
                .nodeTable();
        int slot = table.slotOfName(name);
        if (slot < 0) {
            return false;
        }
        out.set(posed)
                .mul(global(table, slot));
        return true;
    }

    /**
     * Node {@code slot} follows {@code part} as a vanilla cube would: global = {@code space^-1 W_now W_rest^-1 space}
     * * rest global. {@link ArmorAppearance#space} read once.
     */
    private void follow(NodeTable table, Binding binding, int slot, ModelPart part) {
        PartPose rest = part.getInitialPose();
        //? if >=1.21.11 {
        /*float x = rest.x(), y = rest.y(), z = rest.z(), xRot = rest.xRot(), yRot = rest.yRot(), zRot = rest.zRot();
         *///?} else {
        float x = rest.x, y = rest.y, z = rest.z, xRot = rest.xRot, yRot = rest.yRot, zRot = rest.zRot;
        //?}
        correction.set(spaceInverse)
                .translate(part.x / 16.0f, part.y / 16.0f, part.z / 16.0f)
                .rotateZYX(part.zRot, part.yRot, part.xRot);
        if (part.xScale != 1.0f || part.yScale != 1.0f || part.zScale != 1.0f) {
            correction.scale(part.xScale, part.yScale, part.zScale);
        }
        if (xRot != 0.0f || yRot != 0.0f || zRot != 0.0f) {
            correction.rotateXYZ(-xRot, -yRot, -zRot);
        }
        correction.translate(-x / 16.0f, -y / 16.0f, -z / 16.0f)
                .mul(binding.spaceRest[slot]);
        int up = table.parentSlots()[slot];
        if (up >= 0) {
            correction.mulLocal(parent.set(global(table, up))
                    .invertAffine());
        }
        table.setTranslation(state, slot, correction.m30(), correction.m31(), correction.m32());
        table.setRotation(state, slot, correction.getNormalizedRotation(rotation));
    }

    private static ModelPart part(HumanoidModel<?> parts, int index) {
        return switch (index) {
            case 0 -> parts.head;
            case 1 -> parts.body;
            case 2 -> parts.leftArm;
            case 3 -> parts.rightArm;
            case 4 -> parts.leftLeg;
            default -> parts.rightLeg;
        };
    }

    /** Model-space transform of {@code slot} in {@link #state}: root-to-node product of local transforms. */
    private Matrix4f global(NodeTable table, int slot) {
        int[] parents = table.parentSlots();
        int depth = 0;
        for (int s = slot; s >= 0; s = parents[s]) {
            if (depth == chain.length) {
                chain = Arrays.copyOf(chain, depth * 2);
            }
            chain[depth++] = s;
        }
        node.identity();
        for (int i = depth - 1; i >= 0; i--) {
            table.localTransform(state, chain[i], local);
            node.mul(local);
        }
        return node;
    }

    /** Per model: node slot per {@link ArmorRig#PARTS} entry, bound parts in evaluation order, {@code space * rest global}. */
    private record Binding(int[] slots, int[] order, Matrix4f[] spaceRest) {
        static Binding resolve(NodeTable table, Map<String, String> bones, Matrix4f space) {
            int[] slots = new int[ArmorRig.PARTS.size()];
            Arrays.fill(slots, -1);
            for (int i = 0; i < slots.length; i++) {
                String name = bones.get(ArmorRig.PARTS.get(i));
                int slot = name == null ? -1 : table.slotOfName(name);
                slots[i] = table.isPosable(slot) ? slot : -1;
            }
            int[] position = new int[table.nodeCount()];
            int[] evaluation = table.evaluationOrder();
            for (int k = 0; k < evaluation.length; k++) {
                position[evaluation[k]] = k;
            }
            int[] order = java.util.stream.IntStream.range(0, slots.length)
                    .filter(i -> slots[i] >= 0)
                    .boxed()
                    .sorted((a, b) -> Integer.compare(position[slots[a]], position[slots[b]]))
                    .mapToInt(Integer::intValue)
                    .toArray();
            if (order.length == 0) {
                GemRender.LOGGER.warn("A GemRender armour model has none of the nodes {}, so it draws at rest and "
                        + "does not follow the wearer. Name the asset's own nodes in ArmorAppearance.bones().",
                        bones.values());
            }

            Matrix4f[] rest = new Matrix4f[table.nodeCount()];
            float[] state = table.newScratch();
            int[] parents = table.parentSlots();
            Matrix4f local = new Matrix4f();
            for (int slot : evaluation) {
                table.localTransform(state, slot, local);
                rest[slot] = parents[slot] < 0 ? new Matrix4f(local) : new Matrix4f(rest[parents[slot]]).mul(local);
            }
            for (Matrix4f global : rest) {
                global.mulLocal(space);
            }
            return new Binding(slots, order, rest);
        }
    }

    /** {@link ArmorAppearance.Attachments} of the current draw; children at the posed socket. */
    private final class Attach implements ArmorAppearance.Attachments {
        private NodeTable table;
        private int light;
        private int overlay;
        private int tint;

        void begin(NodeTable table, int light, int overlay, int tint) {
            this.table = table;
            this.light = light;
            this.overlay = overlay;
            this.tint = tint;
        }

        @Override
        public void attach(GemRenderGltfModel child, String socketName, @Nullable ArmorAppearance.ChildPose pose) {
            int at = table.slotOfName(socketName);
            if (at < 0) {
                if (missingSockets.add(drawn)) {
                    GemRender.LOGGER.warn("GemRender armour model has no socket node '{}'; attachment skipped",
                            socketName);
                }
                return;
            }
            NodeTable childTable = child.layout()
                    .nodeTable();
            float[] childState = childStates.get(child);
            if (childState == null || childState.length != childTable.scratchFloats()) {
                childState = childTable.newScratch();
                childStates.put(child, childState);
            } else {
                childTable.resetToRest(childState);
            }
            if (pose != null) {
                pose.pose(childTable, childState);
            }
            socket.set(posed)
                    .mul(global(table, at));
            DirectRenderer.submitState(child, childState, socket, light, overlay, tint, DirectPass.LEVEL,
                    VariantUv.NONE, TextureSlots.NONE, DrawLook.BODY);
        }
    }
}
