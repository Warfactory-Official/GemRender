package com.wf.gemrender.mixin;

//? if >=1.21 && <1.21.11 {
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
//?}
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
//? if >=1.21 && <1.21.11 {
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
//?}
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LevelRenderer.class)
public interface LevelRendererAccessor {

    //? if >=1.21 && <1.21.11 {
    @Invoker("renderSectionLayer")
    void gemrender$renderSectionLayer(RenderType renderType, double camX, double camY, double camZ,
                                      Matrix4f frustumMatrix, Matrix4f projectionMatrix);
    //?}

    //? if <1.21 {
	/*@Invoker("renderChunkLayer")
	void gemrender$renderSectionLayer(RenderType renderType, com.mojang.blaze3d.vertex.PoseStack pose,
			double camX, double camY, double camZ, Matrix4f projectionMatrix);
    *///?}

    //? if >=1.21 && <1.21.11 {
    @Accessor("visibleSections")
    ObjectArrayList<SectionRenderDispatcher.RenderSection> gemrender$visibleSections();
    //?}

    @Accessor("ticks")
    int gemrender$getTicks();

    //? if <1.21.11 {
    @Invoker("shouldShowEntityOutlines")
    boolean gemrender$shouldShowEntityOutlines();
    //?}
}
