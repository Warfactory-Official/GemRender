package com.wf.gemrender.fabric;

import com.wf.gemrender.direct.DirectPass;
import com.wf.gemrender.direct.DirectRenderer;
import com.wf.gemrender.render.LevelStage;
import com.wf.gemrender.water.WaterSplit;
//? if >=26.1 {
/*import com.wf.gemrender.render.Vanilla;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
*///?} elif >=1.21.11 {
/*import com.wf.gemrender.render.Vanilla;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.world.WorldRenderEvents;
*///?} else {
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
//?}

public final class LevelStageHooks {
    private LevelStageHooks() {
    }

    // On 26.1 the NeoForge stages map to their Fabric counterparts. AfterLevel and AfterWeather both land
    // on END_MAIN, the last hook Fabric offers, which runs before clouds and weather.
    //? if >=26.1 {
    /*public static void init() {
        LevelRenderEvents.AFTER_SOLID_FEATURES.register(LevelStageHooks::afterSolidFeatures);
        LevelRenderEvents.AFTER_TRANSLUCENT_FEATURES.register(LevelStageHooks::afterTranslucentFeatures);
        LevelRenderEvents.AFTER_TRANSLUCENT_TERRAIN.register(LevelStageHooks::afterTranslucentTerrain);
        LevelRenderEvents.END_MAIN.register(LevelStageHooks::endMain);
    }

    private static void afterSolidFeatures(LevelRenderContext context) {
        Vanilla.intoMainTarget(LevelStageHooks::directFlush);
        waterAfterEntities(new LevelStage(context.sectionsToRender()));
    }

    private static void afterTranslucentFeatures(LevelRenderContext context) {
        Vanilla.intoMainTarget(LevelStageHooks::directFlush);
    }

    private static void afterTranslucentTerrain(LevelRenderContext context) {
        waterAfterTranslucent();
    }

    private static void endMain(LevelRenderContext context) {
        Vanilla.intoMainTarget(LevelStageHooks::directFlush);
        waterAfterWeather();
    }
    *///?} elif >=1.21.11 {
    /*public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(LevelStageHooks::afterEntities);
        WorldRenderEvents.BEFORE_TRANSLUCENT.register(LevelStageHooks::beforeTranslucent);
        WorldRenderEvents.END_MAIN.register(LevelStageHooks::endMain);
    }

    private static void afterEntities(WorldRenderContext context) {
        Vanilla.intoMainTarget(LevelStageHooks::directFlushOpaque);
        waterAfterEntities(new LevelStage(context.sectionState()));
    }

    private static void beforeTranslucent(WorldRenderContext context) {
        Vanilla.intoMainTarget(LevelStageHooks::directFlushOpaque);
    }

    // After the translucent terrain, unlike 26.1's END_MAIN, which has a hook of its own for that. Still before
    // the clouds, so the split's after-weather half and the direct path's blended parts are
    // mixin.LevelRendererFrameMixin's.
    private static void endMain(WorldRenderContext context) {
        waterAfterTranslucent();
    }
    *///?} else {
    public static void init() {
        WorldRenderEvents.AFTER_ENTITIES.register(LevelStageHooks::afterEntities);
        WorldRenderEvents.BEFORE_DEBUG_RENDER.register(LevelStageHooks::beforeDebugRender);
        WorldRenderEvents.AFTER_TRANSLUCENT.register(LevelStageHooks::afterTranslucent);
        WorldRenderEvents.LAST.register(LevelStageHooks::last);
    }

    private static void afterEntities(WorldRenderContext context) {
        directFlushOpaque();
        waterAfterEntities(stageOf(context));
    }

    private static void beforeDebugRender(WorldRenderContext context) {
        directFlushOpaque();
    }

    private static void afterTranslucent(WorldRenderContext context) {
        waterAfterTranslucent();
    }

    private static void last(WorldRenderContext context) {
        waterAfterWeather();
    }
    //?}

    //? if water {
    private static void waterAfterEntities(LevelStage stage) {
        WaterSplit.getInstance()
                .onAfterEntities(stage);
    }

    private static void waterAfterTranslucent() {
        WaterSplit.getInstance()
                .onAfterTranslucent();
    }

    private static void waterAfterWeather() {
        WaterSplit.getInstance()
                .onAfterWeather();
    }
    //?} else {
    /*private static void waterAfterEntities(LevelStage stage) {
    }

    private static void waterAfterTranslucent() {
    }

    private static void waterAfterWeather() {
    }
    *///?}

    //? if direct {
    private static void directFlush() {
        DirectRenderer.flush(DirectPass.LEVEL);
    }

    private static void directFlushOpaque() {
        DirectRenderer.flushOpaque(DirectPass.LEVEL);
    }
    //?} else {
    /*private static void directFlush() {
    }

    private static void directFlushOpaque() {
    }
    *///?}

    //? if >=1.21 <1.21.11 {
    private static LevelStage stageOf(WorldRenderContext context) {
        return new LevelStage(context.worldRenderer(), context.camera(), context.frustum(),
                context.matrixStack(), context.positionMatrix(), context.projectionMatrix());
    }
    //?} elif <1.21 {
	/*private static LevelStage stageOf(WorldRenderContext context) {
		return new LevelStage(context.worldRenderer(), context.camera(), context.frustum(),
				context.matrixStack(), null, context.projectionMatrix());
	}
*///?}
}
