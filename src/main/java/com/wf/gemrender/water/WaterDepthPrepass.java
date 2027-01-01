package com.wf.gemrender.water;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.wf.gemrender.render.GlAudit;
import com.wf.gemrender.render.LevelStage;
import com.wf.gemrender.render.PassState;
import com.wf.gemrender.render.Vanilla;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;

import static org.lwjgl.opengl.GL11C.GL_NEAREST;
import static org.lwjgl.opengl.GL11C.GL_TEXTURE_MAG_FILTER;
import static org.lwjgl.opengl.GL11C.GL_TEXTURE_MIN_FILTER;
import static org.lwjgl.opengl.GL11C.GL_TEXTURE_WRAP_S;
import static org.lwjgl.opengl.GL11C.GL_TEXTURE_WRAP_T;
import static org.lwjgl.opengl.GL11C.glTexParameteri;
import static org.lwjgl.opengl.GL12C.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_2D;

//? if <1.21.11 {
import static org.lwjgl.opengl.GL11C.GL_DEPTH_BUFFER_BIT;
import static org.lwjgl.opengl.GL11C.GL_DEPTH_COMPONENT;
import static org.lwjgl.opengl.GL11C.GL_FLOAT;
import static org.lwjgl.opengl.GL11C.GL_LEQUAL;
import static org.lwjgl.opengl.GL11C.GL_NONE;
import static org.lwjgl.opengl.GL11C.glDeleteTextures;
import static org.lwjgl.opengl.GL11C.glDrawBuffer;
import static org.lwjgl.opengl.GL11C.glGenTextures;
import static org.lwjgl.opengl.GL11C.glReadBuffer;
import static org.lwjgl.opengl.GL11C.glTexImage2D;
import static org.lwjgl.opengl.GL11C.GL_ALWAYS;
import static org.lwjgl.opengl.GL11C.GL_EQUAL;
import static org.lwjgl.opengl.GL11C.GL_KEEP;
import static org.lwjgl.opengl.GL11C.GL_LESS;
import static org.lwjgl.opengl.GL11C.GL_REPLACE;
import static org.lwjgl.opengl.GL11C.GL_STENCIL_BUFFER_BIT;
import static org.lwjgl.opengl.GL11C.GL_STENCIL_TEST;
import static org.lwjgl.opengl.GL11C.glDisable;
import static org.lwjgl.opengl.GL11C.glEnable;
import static org.lwjgl.opengl.GL30C.GL_DEPTH32F_STENCIL8;
import static org.lwjgl.opengl.GL30C.GL_DEPTH_ATTACHMENT;
import static org.lwjgl.opengl.GL30C.GL_DEPTH_COMPONENT32F;
import static org.lwjgl.opengl.GL30C.GL_DEPTH_STENCIL;
import static org.lwjgl.opengl.GL30C.GL_DEPTH_STENCIL_ATTACHMENT;
import static org.lwjgl.opengl.GL30C.GL_FLOAT_32_UNSIGNED_INT_24_8_REV;
import static org.lwjgl.opengl.GL30C.GL_FRAMEBUFFER;
import static org.lwjgl.opengl.GL30C.glDeleteFramebuffers;
import static org.lwjgl.opengl.GL30C.glGenFramebuffers;
import static org.lwjgl.opengl.GL32C.glFramebufferTexture;
//?}
//? if <1.21.11 {
import com.wf.gemrender.mixin.LevelRendererAccessor;
import com.wf.gemrender.render.GlState;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.AABB;
//?}
//? if >=1.21.11 {
/*import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalInt;

import com.mojang.blaze3d.buffers.GpuBuffer;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.systems.RenderPass;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.textures.FilterMode;
import com.mojang.blaze3d.vertex.VertexFormat;

import dev.engine_room.flywheel.backend.engine.uniform.Uniforms;

import net.minecraft.client.renderer.chunk.ChunkSectionLayer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;

*///?}
//? if >=1.21.11 && <26.1 {
/*import net.minecraft.client.Camera;
import net.minecraft.client.CloudStatus;
import net.minecraft.util.ARGB;
import net.minecraft.world.attribute.EnvironmentAttributes;
*///?}

final class WaterDepthPrepass {

    // Upstream Flywheel on 26.1 composites before the split's stage events, so no front half would be drawn.
    //? if >=26.1 {
    /*static final boolean SUPPORTED = "force".equalsIgnoreCase(System.getProperty("gemrender.watersplit"));
    static final boolean CLOUDS_SUPPORTED = false;
     *///?} else {
    static final boolean SUPPORTED = true;
    static final boolean CLOUDS_SUPPORTED = true;
    //?}
    private int width = -1;
    private int height = -1;

    private boolean rendering;

    private final PassState state = new PassState();

    //? if >=1.21.11 {
    /*private TextureTarget target;
    private TextureTarget split;
    private TextureTarget clouds;
     *///?} else {
    private int fbo;
    private int depthTexture;

    private int cloudFbo;
    private int cloudDepthTexture;
    //?}

    private boolean foldedClouds;

    //? if <1.21.11 {
    private static final double CLOUD_SLAB_REACH = 1.0e6;

    private static final double CLOUD_SLAB_MARGIN = 16.0;
    //?}

    /**
     * Sodium (Embeddium) replaces the chunk pipeline: vanilla's per-section and per-layer draws stay empty, so
     * terrain has to go through its own entry points.
     */
    private static final boolean REPLACED_CHUNKS = classPresent("net.caffeinemc.mods.sodium.client.SodiumClientMod")
            || classPresent("org.embeddedt.embeddium.impl.Embeddium");

    private static void setSamplingParameters() {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    }

    int textureId() {
        //? if >=1.21.11 {
        /*return split == null ? 0 : Vanilla.depthTextureId(split);
         *///?} else {
        return depthTexture;
        //?}
    }

    int cloudTextureId() {
        //? if >=1.21.11 {
        /*return foldedClouds ? Vanilla.depthTextureId(clouds) : 0;
         *///?} else {
        return cloudDepthTexture;
        //?}
    }

    boolean foldedClouds() {
        return foldedClouds;
    }

    boolean isRendering() {
        return rendering;
    }

    //? if >=26.1 {
	
	/*private void replay(LevelStage stage) {
		ChunkSectionsToRender chunks = stage.chunkSections();
		if (chunks == null) {
			return;
		}
		if (REPLACED_CHUNKS) {
			replayReplaced(chunks);
			return;
		}

		var drawGroups = chunks.drawGroupsPerLayer()
				.get(ChunkSectionLayer.TRANSLUCENT);
		if (drawGroups == null || drawGroups.isEmpty()) {
			return;
		}

		var autoIndices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		int maxIndices = chunks.maxIndicesRequired();
		GpuBuffer indexBuffer = maxIndices == 0 ? null : autoIndices.getBuffer(maxIndices);
		VertexFormat.IndexType indexType = maxIndices == 0 ? null : autoIndices.type();

		Minecraft mc = Minecraft.getInstance();
		try (RenderPass pass = RenderSystem.getDevice()
				.createCommandEncoder()
				.createRenderPass(() -> "GemRender water depth prepass", target.getColorTextureView(),
						OptionalInt.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);

			pass.bindTexture("Sampler0", chunks.textureView(), RenderSystem.getSamplerCache()
					.getClampToEdge(FilterMode.LINEAR, true));
			pass.bindTexture("Sampler2", mc.gameRenderer.lightmap(), RenderSystem.getSamplerCache()
					.getClampToEdge(FilterMode.LINEAR));
			pass.setPipeline(ChunkSectionLayer.TRANSLUCENT.pipeline());

			for (var draws : drawGroups.values()) {
				if (!draws.isEmpty()) {
					pass.drawMultipleIndexed(draws.reversed(), indexBuffer, indexType,
							List.of("ChunkSection"), chunks.chunkSectionInfos());
				}
			}
		}
	}
*///?} elif >=1.21.11 {
	/*private void replay(LevelStage stage) {
		ChunkSectionsToRender chunks = stage.chunkSections();
		if (chunks == null) {
			return;
		}
		if (REPLACED_CHUNKS) {
			replayReplaced(chunks);
			return;
		}

		var draws = chunks.drawsPerLayer()
				.get(ChunkSectionLayer.TRANSLUCENT);
		if (draws == null || draws.isEmpty()) {
			return;
		}

		var autoIndices = RenderSystem.getSequentialBuffer(VertexFormat.Mode.QUADS);
		int maxIndices = chunks.maxIndicesRequired();
		GpuBuffer indexBuffer = maxIndices == 0 ? null : autoIndices.getBuffer(maxIndices);
		VertexFormat.IndexType indexType = maxIndices == 0 ? null : autoIndices.type();

		Minecraft mc = Minecraft.getInstance();
		try (RenderPass pass = RenderSystem.getDevice()
				.createCommandEncoder()
				.createRenderPass(() -> "GemRender water depth prepass", target.getColorTextureView(),
						OptionalInt.empty(), target.getDepthTextureView(), OptionalDouble.empty())) {
			RenderSystem.bindDefaultUniforms(pass);

			pass.bindTexture("Sampler0", chunks.textureView(), RenderSystem.getSamplerCache()
					.getClampToEdge(FilterMode.LINEAR, true));
			pass.bindTexture("Sampler2", mc.gameRenderer.lightTexture()
					.getTextureView(), RenderSystem.getSamplerCache()
					.getClampToEdge(FilterMode.LINEAR));
			pass.setPipeline(ChunkSectionLayer.TRANSLUCENT.pipeline());
			pass.drawMultipleIndexed(draws.reversed(), indexBuffer, indexType, List.of("ChunkSection"),
					chunks.chunkSectionInfos());
		}
	}
*///?}

    //? if >=1.21.11 {
    /*// Sodium draws only through renderGroup, into its pass's own target, which SodiumTerrainPassMixin swaps for ours.
    private void replayReplaced(ChunkSectionsToRender chunks) {
        LevelStage.terrainCapture = target;
        try {
            chunks.renderGroup(ChunkSectionLayerGroup.TRANSLUCENT,
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, true));
        } finally {
            LevelStage.terrainCapture = null;
        }
        // Sodium applies its pipeline without a render pass, so the encoder would skip it in Sodium's real translucent
        // draw, against the state restored after this prepass. Opening any pass makes the encoder forget it.
        RenderSystem.getDevice()
                .createCommandEncoder()
                .createRenderPass(() -> "GemRender water pipeline reset", target.getColorTextureView(),
                        OptionalInt.empty())
                .close();
    }

    // Scene depth plus the replayed water and the captured clouds, whichever is nearer.
    private void merge(LevelStage stage, WaterSplitPrograms programs, RenderTarget main) {
        // Drawn, not copied: a copy needs equal formats, and a mod may give the main target a stencil.
        Vanilla.bindWrite(target);
        GlStateManager._viewport(0, 0, width, height);
        GlStateManager._disableScissorTest();
        GlStateManager._disableBlend();
        GlStateManager._enableDepthTest();
        GlStateManager._depthMask(true);
        GlStateManager._depthFunc(GL11C.GL_ALWAYS);
        programs.drawDepthCopy(Vanilla.depthTextureId(main), 0);
        replay(stage);
        // The replayed and captured passes take the uniform binding points the OIT resubmit still reads.
        Uniforms.bindAll();
        if (foldedClouds) {
            Vanilla.bindWrite(target);
            GlStateManager._disableBlend();
            GlStateManager._enableDepthTest();
            GlStateManager._depthMask(true);
            GlStateManager._depthFunc(GL11C.GL_LESS);
            programs.drawDepthCopy(Vanilla.depthTextureId(clouds), 0);
        }
        //? if >=26.1 {
        /^// No front half is drawn on 26.1: 0 where there is no water lets the behind composite take the whole stack.
        Vanilla.bindWrite(split);
        GlStateManager._disableBlend();
        GlStateManager._enableDepthTest();
        GlStateManager._depthMask(true);
        GlStateManager._depthFunc(GL11C.GL_ALWAYS);
        programs.drawNearerDepth(Vanilla.depthTextureId(main), Vanilla.depthTextureId(target));
        ^///?} else {
        // The split depth stays at the scene elsewhere: at 0 the reduced absorbance upsample leaves bright rims.
        split.copyDepthFrom(target);
        //?}
    }
    *///?}

    //? if >=26.1 {
    /*private boolean drawCloudDepth() {
        return false;
    }
    *///?} elif >=1.21.11 {
    /*// Vanilla's clouds pass runs after the OIT composite, so its renderer draws once more into our own target.
    private boolean drawCloudDepth() {
        Minecraft mc = Minecraft.getInstance();
        CloudStatus status = mc.options.getCloudsType();
        if (mc.level == null || status == CloudStatus.OFF) {
            return false;
        }
        Camera camera = mc.gameRenderer.getMainCamera();
        //? if neoforge {
        if (net.neoforged.neoforge.client.CustomEnvironmentEffectsRendererManager
                .getCustomCloudsRenderer(mc.level, camera.position()) != null) {
            return false;
        }
        //?}
        float partialTick = Vanilla.partialTick();
        int color = camera.attributeProbe()
                .getValue(EnvironmentAttributes.CLOUD_COLOR, partialTick);
        if (ARGB.alpha(color) == 0) {
            return false;
        }
        float height = camera.attributeProbe()
                .getValue(EnvironmentAttributes.CLOUD_HEIGHT, partialTick);
        RenderSystem.getDevice()
                .createCommandEncoder()
                .clearDepthTexture(clouds.getDepthTexture(), 1.0);
        LevelStage.cloudCapture = clouds;
        try {
            mc.levelRenderer.getCloudRenderer()
                    .render(color, status, height, camera.position(), mc.level.getGameTime(), partialTick);
        } finally {
            LevelStage.cloudCapture = null;
        }
        return true;
    }
    *///?}

    //? if >=1.21.11 && <26.1 {
    /*// Drawn, not copied: a mod's stencil on the main target changes the translucent target's format.
    int keep(RenderTarget translucent, WaterSplitPrograms programs) {
        ensureSize(translucent.width, translucent.height);
        state.saveDeep();
        try {
            Vanilla.bindWrite(split);
            GlStateManager._viewport(0, 0, width, height);
            GlStateManager._disableScissorTest();
            GlStateManager._disableBlend();
            GlStateManager._enableDepthTest();
            GlStateManager._depthMask(true);
            GlStateManager._depthFunc(GL11C.GL_ALWAYS);
            programs.drawDepthCopy(Vanilla.depthTextureId(translucent), 0);
        } finally {
            Vanilla.bindWrite(Vanilla.mainTarget());
            state.restore();
        }
        return textureId();
    }
    *///?}

    /**
     * @return false => nothing translucent and no folded cloud on screen: no split this frame. Else split depth
     * = water / cloud where in front of the scene, 0 elsewhere (front resubmit depth-rejected there; behind
     * composite takes the whole stack). 1.21.11 keeps the scene depth elsewhere instead of 0.
     */
    boolean run(LevelStage stage, WaterSplitPrograms programs, boolean foldClouds) {
        Minecraft mc = Minecraft.getInstance();
        RenderTarget main = com.wf.gemrender.render.Vanilla.mainTarget();
        ensureSize(main.width, main.height);
        foldedClouds = false;

        GlAudit.Scope audit = GlAudit.open("water:prepass");

        state.saveDeep();
        rendering = true;
        try {
            //? if >=1.21.11 {
            /*foldedClouds = foldClouds && drawCloudDepth();
            if (!foldedClouds && !translucentVisible(stage)) {
                return false;
            }
            merge(stage, programs, main);
            return true;
             *///?} else {

            foldedClouds = foldClouds && drawCloudDepth(stage);
            if (!foldedClouds && !translucentVisible(stage)) {
                return false;
            }
            redraw(stage, programs, main, foldedClouds ? cloudDepthTexture : 0);
            return true;
            //?}
        } finally {
            rendering = false;

            Vanilla.bindWrite(main);
            state.restore();
            audit.close();
        }
    }

    //? if <1.21.11 {
    private void redraw(LevelStage stage, WaterSplitPrograms programs, RenderTarget main,
                        int cloudDepth) {
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, fbo);

        GlState.disableBlend();
        GlStateManager._enableDepthTest();
        GlStateManager._depthMask(true);
        GlStateManager._stencilMask(0xFF);
        GlStateManager._clearStencil(0);
        GlState.clear(GL_STENCIL_BUFFER_BIT);
        GlStateManager._depthFunc(GL_ALWAYS);
        int scene = Vanilla.depthTextureId(main);
        programs.drawDepthCopy(scene, 0);

        // Stencil 1 = cloud / translucent in front of the scene.
        glEnable(GL_STENCIL_TEST);
        try {
            GlStateManager._stencilFunc(GL_ALWAYS, 1, 0xFF);
            GlStateManager._stencilOp(GL_KEEP, GL_KEEP, GL_REPLACE);
            if (cloudDepth != 0) {
                GlStateManager._depthFunc(GL_LESS);
                programs.drawDepthCopy(scene, cloudDepth);
            }
            GlStateManager._depthFunc(GL_LEQUAL);

            //? if >=1.21 {
            var camera = stage.camera()
                    .getPosition();
            ((LevelRendererAccessor) stage.levelRenderer()).gemrender$renderSectionLayer(
                    RenderType.translucent(), camera.x, camera.y, camera.z, stage.modelViewMatrix(),
                    stage.projectionMatrix());
            //?} else {
		/*var camera = stage.camera()
				.getPosition();
		((LevelRendererAccessor) stage.levelRenderer()).gemrender$renderSectionLayer(
				RenderType.translucent(), stage.poseStack(), camera.x, camera.y, camera.z,
				stage.projectionMatrix());
*///?}

            GlStateManager._stencilFunc(GL_EQUAL, 0, 0xFF);
            GlStateManager._stencilOp(GL_KEEP, GL_KEEP, GL_KEEP);
            GlStateManager._depthMask(true);
            GlStateManager._depthFunc(GL_ALWAYS);
            programs.drawDepthFill();
        } finally {
            GlStateManager._stencilFunc(GL_ALWAYS, 0, 0xFF);
            GlStateManager._stencilOp(GL_KEEP, GL_KEEP, GL_KEEP);
            glDisable(GL_STENCIL_TEST);
        }
    }

    private static boolean translucentVisible(LevelStage stage) {
        if (REPLACED_CHUNKS) {
            return true;
        }
        //? if >=1.21 {
        RenderType translucent = RenderType.translucent();
        for (var section : ((LevelRendererAccessor) stage.levelRenderer()).gemrender$visibleSections()) {
            if (!section.getCompiled()
                    .isEmpty(translucent)) {
                return true;
            }
        }
        return false;
        //?} else {
        /*// TODO 1.20.1: LevelRenderer.RenderChunkInfo package-private; gate needs an accessor on it.
        return true;
        *///?}
    }

    private boolean drawCloudDepth(LevelStage stage) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.options.getCloudsType() == CloudStatus.OFF) {
            return false;
        }
        float cloudHeight = mc.level.effects()
                .getCloudHeight();
        if (Float.isNaN(cloudHeight) || !stage.frustum()
                .isVisible(new AABB(-CLOUD_SLAB_REACH, cloudHeight - CLOUD_SLAB_MARGIN, -CLOUD_SLAB_REACH,
                        CLOUD_SLAB_REACH, cloudHeight + CLOUD_SLAB_MARGIN, CLOUD_SLAB_REACH))) {
            return false;
        }
        ensureCloudTarget();

        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, cloudFbo);
        GlState.disableBlend();
        GlStateManager._enableDepthTest();
        GlStateManager._depthFunc(GL_LEQUAL);

        GlStateManager._depthMask(true);
        GlStateManager._clearDepth(1.0);
        GlState.clear(GL_DEPTH_BUFFER_BIT);

        var camera = stage.camera()
                .getPosition();

        //? if >=1.21 {
        mc.levelRenderer.renderClouds(stage.poseStack(), stage.modelViewMatrix(),
                stage.projectionMatrix(), Vanilla.partialTick(), camera.x, camera.y, camera.z);
        //?} else {
		/*mc.levelRenderer.renderClouds(stage.poseStack(), stage.projectionMatrix(),
				Vanilla.partialTick(), camera.x, camera.y, camera.z);
*///?}
        return true;
    }

    private void ensureCloudTarget() {
        if (cloudDepthTexture != 0) {
            return;
        }
        cloudDepthTexture = glGenTextures();

        int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(cloudDepthTexture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH_COMPONENT32F, width, height, 0, GL_DEPTH_COMPONENT,
                    GL_FLOAT, (java.nio.ByteBuffer) null);
            setSamplingParameters();
        } finally {
            GlStateManager._bindTexture(previousTexture);
        }

        cloudFbo = glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, cloudFbo);
        glFramebufferTexture(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, cloudDepthTexture, 0);

        glDrawBuffer(GL_NONE);
        glReadBuffer(GL_NONE);
    }
    //?}

    private static boolean classPresent(String name) {
        try {
            Class.forName(name, false, WaterDepthPrepass.class.getClassLoader());
            return true;
        } catch (ClassNotFoundException | LinkageError e) {
            return false;
        }
    }

    //? if >=1.21.11 {
    /*// Sodium keeps its visible translucent sections to itself, so with it every frame counts.
    private static boolean translucentVisible(LevelStage stage) {
        if (REPLACED_CHUNKS) {
            return true;
        }
        ChunkSectionsToRender chunks = stage.chunkSections();
        if (chunks == null) {
            return false;
        }
        //? if >=26.1 {
        /^var groups = chunks.drawGroupsPerLayer()
                .get(ChunkSectionLayer.TRANSLUCENT);
        return groups != null && groups.values()
                .stream()
                .anyMatch(draws -> !draws.isEmpty());
        ^///?} else {
        var draws = chunks.drawsPerLayer()
                .get(ChunkSectionLayer.TRANSLUCENT);
        return draws != null && !draws.isEmpty();
        //?}
    }
    *///?}

    private void ensureSize(int newWidth, int newHeight) {
        if (width == newWidth && height == newHeight) {
            return;
        }
        width = newWidth;
        height = newHeight;

        //? if >=1.21.11 {
		/*if (target != null) {
			target.destroyBuffers();
			split.destroyBuffers();
			clouds.destroyBuffers();
		}
		target = new TextureTarget("GemRender water prepass", width, height, true);
		split = new TextureTarget("GemRender water split depth", width, height, true);
		clouds = new TextureTarget("GemRender cloud depth", width, height, true);

		int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
		try {
			GlStateManager._bindTexture(Vanilla.depthTextureId(target));
			setSamplingParameters();
			GlStateManager._bindTexture(Vanilla.depthTextureId(split));
			setSamplingParameters();
			GlStateManager._bindTexture(Vanilla.depthTextureId(clouds));
			setSamplingParameters();
		} finally {
			GlStateManager._bindTexture(previousTexture);
		}
*///?} else {
        if (depthTexture != 0) {
            glDeleteTextures(depthTexture);
            glDeleteFramebuffers(fbo);
        }

        if (cloudDepthTexture != 0) {
            glDeleteTextures(cloudDepthTexture);
            glDeleteFramebuffers(cloudFbo);
            cloudDepthTexture = 0;
            cloudFbo = 0;
        }

        depthTexture = glGenTextures();

        int previousTexture = GL11C.glGetInteger(GL11C.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(depthTexture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_DEPTH32F_STENCIL8, width, height, 0, GL_DEPTH_STENCIL,
                    GL_FLOAT_32_UNSIGNED_INT_24_8_REV, (java.nio.ByteBuffer) null);
            setSamplingParameters();
        } finally {
            GlStateManager._bindTexture(previousTexture);
        }

        fbo = glGenFramebuffers();
        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, fbo);
        glFramebufferTexture(GL_FRAMEBUFFER, GL_DEPTH_STENCIL_ATTACHMENT, depthTexture, 0);

        glDrawBuffer(GL_NONE);
        glReadBuffer(GL_NONE);
        //?}
    }
}
