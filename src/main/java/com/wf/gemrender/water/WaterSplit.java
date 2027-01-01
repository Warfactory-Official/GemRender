package com.wf.gemrender.water;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.platform.GlStateManager;
import com.wf.gemrender.render.GlAudit;
import com.wf.gemrender.render.LevelStage;
import com.wf.gemrender.render.PassState;
import com.wf.gemrender.render.GlState;
import com.wf.gemrender.render.Vanilla;
import dev.engine_room.flywheel.backend.engine.indirect.OitFramebuffer;
import java.nio.ByteBuffer;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL14C;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL12C.GL_CLAMP_TO_EDGE;
import static org.lwjgl.opengl.GL30C.*;
import static org.lwjgl.opengl.GL32C.glFramebufferTexture;
import static org.lwjgl.opengl.GL33C.GL_TEXTURE_2D;
import static org.lwjgl.opengl.GL33C.glTexImage2D;

public final class WaterSplit {
    private static final boolean ENABLED = !"false".equalsIgnoreCase(System.getProperty("gemrender.watersplit"));

    private static final boolean CLOUDS = !"false".equalsIgnoreCase(System.getProperty("gemrender.cloudsplit"));

    private static final float CLOUD_PHASE_ALL = -1.0f;

    private static final float CLOUD_PHASE_CLEAR = 0.0f;

    private static final float CLOUD_PHASE_CLOUDED = 1.0f;

    private static final WaterSplit INSTANCE = new WaterSplit();

    private final WaterSplitPrograms programs = new WaterSplitPrograms();
    private final WaterDepthPrepass prepass = new WaterDepthPrepass();

    private final PassState compositeState = new PassState();
    private final PassState frontState = new PassState();
    private final PassState cloudFrontState = new PassState();

    private final GpuPassTimer prepassTimer = new GpuPassTimer();
    private final GpuPassTimer midTimer = new GpuPassTimer();
    private final GpuPassTimer lateTimer = new GpuPassTimer();
    private final GpuPassTimer cloudTimer = new GpuPassTimer();

    private int frontTexture;
    private int frontWidth = -1;
    private int frontHeight = -1;

    private LevelStage pendingStage;

    private LevelStage stage;

    private boolean prepassValid;

    private boolean armedComposite;

    private boolean pendingFront;

    private boolean pendingLateFront;

    private boolean cloudFrame;

    private boolean absorbanceFrame;

    private final Bloom bloom = new Bloom();

    private boolean waveletFrame;

    private boolean oitDrawsThisFrame;
    private boolean oitDrawsLastFrame;

    private int stashedAccumulate;
    private int stashedDepthBounds;
    private int stashedCoefficients;

    private long framesSplit;

    private WaterSplit() {
    }

    public static WaterSplit getInstance() {
        return INSTANCE;
    }

    private static boolean modeActive() {
        return ENABLED && !Minecraft.useShaderTransparency();
    }

    static boolean supported() {
        return WaterDepthPrepass.SUPPORTED;
    }

    private static boolean cloudsFolded() {
        return CLOUDS && WaterDepthPrepass.CLOUDS_SUPPORTED;
    }

    /** Drops the held stages, whose chunk draws belong to the level they were taken from. */
    public void forgetLevel() {
        stage = null;
        pendingStage = null;
    }

    public void onAfterEntities(LevelStage stage) {
        this.stage = stage;
        oitDrawsLastFrame = oitDrawsThisFrame;
        oitDrawsThisFrame = false;
        prepassValid = false;
        armedComposite = false;
        pendingFront = false;
        pendingLateFront = false;
        cloudFrame = false;

        pendingStage = !modeActive() || !supported() || !oitDrawsLastFrame
                || !programs.ensureCreated() ? null : stage;
    }

    /**
     * Before translucent terrain, not under Fabulous: depth of the nearest translucent surface in front of the scene,
     * 0 elsewhere; this frame's prepass when one ran. 0 => nothing translucent on screen.
     */
    public int translucentDepth() {
        if (!WaterDepthPrepass.SUPPORTED || stage == null || !programs.ensureCreated()) {
            return 0;
        }
        if (!prepassValid) {
            prepassTimer.begin();
            prepassValid = prepass.run(stage, programs, false);
            prepassTimer.end();
        }
        return prepassValid ? prepass.textureId() : 0;
    }

    //? if >=1.21.11 && <26.1 {
    /*/^* {@code translucent}'s depth in a texture of GemRender's own (Fabulous, no prepass running), 0 if unbuilt. ^/
    public int keepDepth(RenderTarget translucent) {
        return programs.ensureCreated() ? prepass.keep(translucent, programs) : 0;
    }
    *///?}

    /** Prepass here, not at AFTER_ENTITIES: Flywheel instances draw after that event => scene depth lacked them. */
    public void beforeOitComposite(OitFramebuffer oit, Runnable resubmit) {
        oitDrawsThisFrame = true;
        Absorbance.getInstance()
                .suspendRoute();
        Absorbance.getInstance()
                .resubmitFull(resubmit, false);

        if (pendingStage != null) {
            prepassTimer.begin();
            prepassValid = prepass.run(pendingStage, programs, cloudsFolded());
            prepassTimer.end();
            cloudFrame = prepass.foldedClouds();
            pendingStage = null;
        }

        if (!prepassValid || !modeActive()) {
            return;
        }

        midTimer.begin();

        RenderTarget main = Minecraft.getInstance()
                .getMainRenderTarget();
        ensureFrontTexture(main.width, main.height);

        GlStateManager._glBindFramebuffer(GL_FRAMEBUFFER, oit.fbo);
        glFramebufferTexture(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + 5, frontTexture, 0);
        glFramebufferTexture(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, prepass.textureId(), 0);
        GlState.clearColor(0f, 0f, 0f, 0f);
        GlState.clear(GL_COLOR_BUFFER_BIT);

        Absorbance.getInstance()
                .beginFrontResubmit(prepass.textureId());

        GlAudit.Scope audit = GlAudit.open("water:oit-front");
        try {
            resubmit.run();
            Absorbance.getInstance()
                    .resubmitFull(resubmit, true);
        } finally {
            Absorbance.getInstance()
                    .endFrontResubmit();
            audit.close();
            glFramebufferTexture(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0 + 5, oit.accumulate, 0);
            glFramebufferTexture(GL_FRAMEBUFFER, GL_DEPTH_ATTACHMENT, Vanilla.depthTextureId(main), 0);
        }

        stashedAccumulate = oit.accumulate;
        stashedDepthBounds = oit.depthBounds;
        stashedCoefficients = oit.coefficients;
        armedComposite = true;
    }

    public boolean compositeInstead(OitFramebuffer oit) {
        Absorbance absorbance = Absorbance.getInstance();

        if (!armedComposite) {
            if (!absorbance.present() || !programs.ensureCreated()) {
                return false;
            }
            compositeAbsorbance(absorbance, oit);
            return absorbance.exclusive();
        }
        armedComposite = false;
        absorbanceFrame = absorbance.present();
        waveletFrame = !absorbance.exclusive();

        GlAudit.Scope audit = GlAudit.open("water:composite")
                .changes(GlAudit.DRAW_FRAMEBUFFER, GlAudit.READ_FRAMEBUFFER);
        compositeState.save();
        try {
            Vanilla.bindWrite(Minecraft.getInstance()
                    .getMainRenderTarget());

            GlStateManager._depthMask(false);
            GlState.colorMask(true, true, true, true);
            GlState.enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE,
                    GL_ONE_MINUS_SRC_ALPHA);
            GlState.blendEquation(GL14C.GL_FUNC_ADD);
            GlStateManager._depthFunc(GL_ALWAYS);

            if (absorbanceFrame) {
                programs.drawAbsorbanceBehind(absorbance);
                bloom.apply(absorbance);
            }
            if (waveletFrame) {
                programs.drawBehind(oit.accumulate, frontTexture, oit.depthBounds, oit.coefficients,
                        prepass.textureId(), prepass.cloudTextureId());
                GlStateManager._depthMask(true);
                GlStateManager._enableDepthTest();
                GlState.colorMask(false, false, false, false);
                programs.drawSplitDepth(oit.depthBounds, prepass.textureId());
                GlState.colorMask(true, true, true, true);
            }
        } finally {
            compositeState.restore();
            Vanilla.bindWrite(Minecraft.getInstance()
                    .getMainRenderTarget());
            audit.close();
        }
        midTimer.end();

        pendingFront = true;
        framesSplit++;
        return true;
    }

    public void onAfterTranslucent() {
        if (prepass.isRendering() || !pendingFront) {
            return;
        }
        pendingFront = false;

        pendingLateFront = cloudFrame;

        lateTimer.begin();
        drawFrontHalf(frontState, "water:front", absorbanceFrame, waveletFrame,
                cloudFrame ? CLOUD_PHASE_CLEAR : CLOUD_PHASE_ALL);
        lateTimer.end();
    }

    public void onAfterWeather() {
        if (prepass.isRendering() || !pendingLateFront) {
            return;
        }
        pendingLateFront = false;

        cloudTimer.begin();
        drawFrontHalf(cloudFrontState, "water:front-clouds", absorbanceFrame, waveletFrame, CLOUD_PHASE_CLOUDED);
        cloudTimer.end();
    }

    private void drawFrontHalf(PassState passState, String auditName, boolean absorbance, boolean wavelet,
                               float cloudPhase) {
        GlAudit.Scope audit = GlAudit.open(auditName);
        int entryTextureUnit = GlState.activeTexture();
        passState.save();
        try {
            Vanilla.bindWrite(Minecraft.getInstance()
                    .getMainRenderTarget());

            GlStateManager._depthMask(true);
            GlState.colorMask(true, true, true, true);
            GlState.enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE,
                    GL_ONE_MINUS_SRC_ALPHA);
            GlState.blendEquation(GL14C.GL_FUNC_ADD);
            GlStateManager._enableDepthTest();
            GlStateManager._depthFunc(GL_LEQUAL);

            if (absorbance) {
                GlStateManager._depthMask(false);
                programs.drawAbsorbanceFront(Absorbance.getInstance(), prepass.textureId(),
                        prepass.cloudTextureId(), cloudPhase);
            }
            if (wavelet) {
                GlStateManager._depthMask(true);
                programs.drawFront(stashedAccumulate, frontTexture, stashedDepthBounds, stashedCoefficients,
                        prepass.textureId(), prepass.cloudTextureId(), cloudPhase);
            }
        } finally {
            passState.restore();
            GlStateManager._activeTexture(entryTextureUnit);
            audit.close();
        }
    }

    private void compositeAbsorbance(Absorbance absorbance, OitFramebuffer oit) {

        GlAudit.Scope audit = GlAudit.open("absorbance:composite")
                .changes(GlAudit.DRAW_FRAMEBUFFER, GlAudit.READ_FRAMEBUFFER);
        compositeState.save();
        try {
            Minecraft mc = Minecraft.getInstance();
            boolean fabulous = Minecraft.useShaderTransparency();
            Vanilla.bindWrite(fabulous ? mc.levelRenderer.getItemEntityTarget() : Vanilla.mainTarget());

            GlStateManager._depthMask(fabulous);
            GlStateManager._enableDepthTest();
            GlState.colorMask(true, true, true, true);
            GlState.enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE,
                    GL_ONE_MINUS_SRC_ALPHA);
            GlState.blendEquation(GL14C.GL_FUNC_ADD);
            GlStateManager._depthFunc(GL_ALWAYS);

            programs.drawAbsorbanceComposite(absorbance, oit.depthBounds);
            bloom.apply(absorbance);
        } finally {
            compositeState.restore();
            Vanilla.bindWrite(Minecraft.getInstance()
                    .getMainRenderTarget());
            audit.close();
        }
    }

    private void ensureFrontTexture(int width, int height) {
        if (frontWidth == width && frontHeight == height) {
            return;
        }
        frontWidth = width;
        frontHeight = height;

        if (frontTexture != 0) {
            glDeleteTextures(frontTexture);
        }
        frontTexture = glGenTextures();

        int previousTexture = GL11C.glGetInteger(
                GL11C.GL_TEXTURE_BINDING_2D);
        try {
            GlStateManager._bindTexture(frontTexture);
            glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA16F, width, height, 0,
                    GL11C.GL_RGBA, GL11C.GL_FLOAT,
                    (ByteBuffer) null);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
            glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        } finally {
            GlStateManager._bindTexture(previousTexture);
        }
    }

    public void resetRun() {
        prepassTimer.reset();
        midTimer.reset();
        lateTimer.reset();
        cloudTimer.reset();
        framesSplit = 0;
    }

    public String report() {
        if (!ENABLED) {
            return "off";
        }
        if (!supported()) {
            return "unsupported";
        }
        if (framesSplit == 0) {
            return "idle";
        }
        return String.format(Locale.ROOT,
                "active(frames=%d,prepassGpu=%dus,extraOitGpu=%dus,frontGpu=%dus,clouds=%s,cpu=%dus)",
                framesSplit,
                prepassTimer.meanGpuMicros(),
                midTimer.meanGpuMicros(),
                lateTimer.meanGpuMicros(),
                cloudsFolded() ? cloudTimer.meanGpuMicros() + "us" : CLOUDS ? "unsupported" : "off",
                prepassTimer.meanCpuMicros() + midTimer.meanCpuMicros() + lateTimer.meanCpuMicros()
                        + cloudTimer.meanCpuMicros());
    }
}
