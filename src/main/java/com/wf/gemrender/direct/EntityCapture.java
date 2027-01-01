package com.wf.gemrender.direct;

//? if <1.21.11 {
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.mixin.LevelRendererAccessor;
import com.wf.gemrender.texture.Paint;
import com.wf.gemrender.texture.VariantUv;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * {@code LivingEntityRenderer.render} -> {@link EntityAppearance}: look captured at {@code getRenderType}, vanilla's
 * buffer fetch dropped (a fetch = render type switch => batch flush per entity), body submitted at
 * {@code renderToBuffer}. Render thread.
 */
@ApiStatus.Internal
public final class EntityCapture {
    private static final Map<GemRenderGltfModel, Matrix4f[]> PALETTES = new IdentityHashMap<>();

    @Nullable
    private static EntityAppearance appearance;
    @Nullable
    private static GemRenderGltfModel gltf;
    @Nullable
    private static LivingEntity entity;
    @Nullable
    private static ResourceLocation texture;
    private static DrawLook look = DrawLook.BODY;
    @Nullable
    private static MultiBufferSource buffers;
    @Nullable
    private static RenderType type;

    private EntityCapture() {
    }

    /** {@code getRenderType} chose a type for this draw (vanilla's flags). */
    public static void begin(LivingEntity drawn, EntityModel<?> model, ResourceLocation skin, boolean body,
                             boolean translucent, boolean glowing) {
        clear();
        EntityAppearance found = EntityAppearances.find(drawn.getType(), model);
        GemRenderGltfModel replacement = found == null ? null : found.model(drawn, model);
        if (replacement == null) {
            return;
        }
        appearance = found;
        gltf = replacement;
        entity = drawn;
        texture = skin;
        boolean outlined = glowing && ((LevelRendererAccessor) Minecraft.getInstance().levelRenderer)
                .gemrender$shouldShowEntityOutlines();
        look = DrawLook.of(body || translucent, !body && translucent,
                outlined ? drawn.getTeamColor() & 0xFFFFFF : -1, found.glint(drawn));
    }

    public static boolean active() {
        return appearance != null;
    }

    /** {@link #active}: vanilla's fetch, remembered for {@link #fallback}. */
    public static VertexConsumer buffer(MultiBufferSource source, RenderType chosen) {
        buffers = source;
        type = chosen;
        return NoVertices.INSTANCE;
    }

    /** {@link #active}: body submitted; false => caller draws cubes into {@link #fallback}. */
    public static boolean draw(EntityModel<?> model, PoseStack pose, int light, int overlay, int argb) {
        EntityAppearance drawing = appearance;
        GemRenderGltfModel replacement = gltf;
        Matrix4f[] palette = PALETTES.get(replacement);
        if (palette == null) {
            palette = replacement.newPalette();
            PALETTES.put(replacement, palette);
        }
        boolean posed = drawing.pose(entity, model, replacement, palette);
        if (posed) {
            DirectRenderer.submitPalette(replacement, palette, null, pose.last()
                            .pose(), light, overlay, argb, DirectPass.LEVEL, VariantUv.NONE,
                    drawing.slots(entity, model, texture), look, Paint.NONE, 0, null);
            clear();
        }
        return posed;
    }

    /** Vanilla's buffer for the cubes after {@link #draw} declined. */
    public static VertexConsumer fallback() {
        VertexConsumer consumer = buffers.getBuffer(type);
        clear();
        return consumer;
    }

    private static void clear() {
        appearance = null;
        gltf = null;
        entity = null;
        texture = null;
        buffers = null;
        type = null;
    }

    static void invalidate() {
        PALETTES.clear();
    }
}
//?}
