package dev.djefrey.colorwheel.engine;

import dev.engine_room.flywheel.api.backend.RenderContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderBuffers;
//? if >=26.1 {
/*import net.minecraft.client.renderer.state.level.CameraRenderState;
import net.minecraft.client.renderer.state.level.LevelRenderState;
*///?} else {
import net.minecraft.client.Camera;
//?}
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

public record TranslucentRenderContext(LevelRenderer renderer, ClientLevel level, RenderBuffers buffers,
                                       Matrix4fc modelView, Matrix4fc projection, Matrix4fc viewProjection,
                                       //? if >=26.1 {
                                       /*CameraRenderState cameraRenderState, LevelRenderState levelRenderState,
                                       *///?} else {
                                       Camera camera,
                                       //?}
                                       float partialTick) implements RenderContext
{
    public static TranslucentRenderContext create(LevelRenderer renderer, ClientLevel level, RenderBuffers buffers,
                                                  Matrix4fc modelView, Matrix4fc projection,
                                                  //? if >=26.1 {
                                                  /*CameraRenderState cameraRenderState, LevelRenderState levelRenderState,
                                                  *///?} else {
                                                  Camera camera,
                                                  //?}
                                                  float partialTick)
    {
        Matrix4f viewProjection = new Matrix4f(projection);
        viewProjection.mul(modelView);

        //? if >=26.1 {
        /*return new TranslucentRenderContext(renderer, level, buffers, modelView, projection, viewProjection, cameraRenderState, levelRenderState, partialTick);
        *///?} else {
        return new TranslucentRenderContext(renderer, level, buffers, modelView, projection, viewProjection, camera, partialTick);
        //?}
    }
}
