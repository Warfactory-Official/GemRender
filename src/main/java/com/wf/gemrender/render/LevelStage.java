package com.wf.gemrender.render;

//? if >=1.21.11 {
/*import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
*///?} else {
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.culling.Frustum;
import org.joml.Matrix4f;
//?}

public final class LevelStage {

    //? if >=1.21.11 {
    /*private final ChunkSectionsToRender chunkSections;

    /^* Where Sodium's translucent terrain pass draws while the split's prepass replays it; null otherwise. ^/
    @org.jetbrains.annotations.Nullable
    public static com.mojang.blaze3d.pipeline.RenderTarget terrainCapture;

    //? if <26.1 {
    /^* This frame's translucent draws, captured by {@code mixin.LevelRendererFrameMixin}: no event carries them. ^/
    @org.jetbrains.annotations.Nullable
    public static ChunkSectionsToRender prepared;

    /^* Where the vanilla cloud renderer draws while the split captures cloud depth; null otherwise. ^/
    @org.jetbrains.annotations.Nullable
    public static com.mojang.blaze3d.pipeline.RenderTarget cloudCapture;
    //?}

    public LevelStage(ChunkSectionsToRender chunkSections) {
        this.chunkSections = chunkSections;
    }

    public ChunkSectionsToRender chunkSections() {
        return chunkSections;
    }
    *///?} else {
    private final LevelRenderer levelRenderer;

    private final Camera camera;

    private final Frustum frustum;

    private final PoseStack poseStack;

    private final Matrix4f modelViewMatrix;

    private final Matrix4f projectionMatrix;

    public LevelStage(LevelRenderer levelRenderer, Camera camera, Frustum frustum, PoseStack poseStack,
                      Matrix4f modelViewMatrix, Matrix4f projectionMatrix) {
        this.levelRenderer = levelRenderer;
        this.camera = camera;
        this.frustum = frustum;
        this.poseStack = poseStack;
        this.modelViewMatrix = modelViewMatrix;
        this.projectionMatrix = projectionMatrix;
    }

    public LevelRenderer levelRenderer() {
        return levelRenderer;
    }

    public Camera camera() {
        return camera;
    }

    public Frustum frustum() {
        return frustum;
    }

    public PoseStack poseStack() {
        return poseStack;
    }

    public Matrix4f modelViewMatrix() {
        return modelViewMatrix;
    }

    public Matrix4f projectionMatrix() {
        return projectionMatrix;
    }
    //?}
}
