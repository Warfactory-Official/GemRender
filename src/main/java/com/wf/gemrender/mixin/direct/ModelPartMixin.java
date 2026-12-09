package com.wf.gemrender.mixin.direct;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.wf.gemrender.direct.PartCapture;
import com.wf.gemrender.direct.PartNames;
import net.minecraft.client.model.geom.ModelPart;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;
import java.util.Map;

/** Part names / parents ({@link PartNames}); {@link PartCapture} records part matrices, skips cube compile. */
@Mixin(ModelPart.class)
public abstract class ModelPartMixin implements PartNames.Linked {
    @Unique
    @Nullable
    private String gemrender$name;
    @Unique
    @Nullable
    private ModelPart gemrender$parent;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void gemrender$linkChildren(List<ModelPart.Cube> cubes, Map<String, ModelPart> children,
                                        CallbackInfo ci) {
        for (Map.Entry<String, ModelPart> child : children.entrySet()) {
            PartNames.link(child.getValue(), child.getKey(), (ModelPart) (Object) this);
        }
    }

    //? if >=1.21 {
    @Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/geom/ModelPart;translateAndRotate(Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                    shift = At.Shift.AFTER))
    private void gemrender$capture(PoseStack pose, VertexConsumer buffer, int light, int overlay, int color,
                                   CallbackInfo ci) {
        if (buffer instanceof PartCapture capture) {
            capture.record((ModelPart) (Object) this, pose.last()
                    .pose());
        }
    }

    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void gemrender$skipCubes(PoseStack.Pose pose, VertexConsumer buffer, int light, int overlay, int color,
                                     CallbackInfo ci) {
        if (buffer instanceof PartCapture) {
            ci.cancel();
        }
    }
    //?} else {
    /*@Inject(method = "render(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;IIFFFF)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/geom/ModelPart;translateAndRotate(Lcom/mojang/blaze3d/vertex/PoseStack;)V",
                    shift = At.Shift.AFTER))
    private void gemrender$capture(PoseStack pose, VertexConsumer buffer, int light, int overlay, float red,
                                   float green, float blue, float alpha, CallbackInfo ci) {
        if (buffer instanceof PartCapture capture) {
            capture.record((ModelPart) (Object) this, pose.last()
                    .pose());
        }
    }

    @Inject(method = "compile", at = @At("HEAD"), cancellable = true)
    private void gemrender$skipCubes(PoseStack.Pose pose, VertexConsumer buffer, int light, int overlay, float red,
                                     float green, float blue, float alpha, CallbackInfo ci) {
        if (buffer instanceof PartCapture) {
            ci.cancel();
        }
    }
    *///?}

    @Override
    @Nullable
    public String gemrender$name() {
        return gemrender$name;
    }

    @Override
    @Nullable
    public ModelPart gemrender$parent() {
        return gemrender$parent;
    }

    @Override
    public void gemrender$link(String name, ModelPart parent) {
        gemrender$name = name;
        gemrender$parent = parent;
    }
}
