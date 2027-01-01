package com.wf.gemrender.direct;

import com.wf.gemrender.Ids;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.render.ComputeProgram;
import com.wf.gemrender.light.LightShaders;
import com.wf.gemrender.render.BoneBuffer;
import com.wf.gemrender.render.ComputeBindings;
import com.wf.gemrender.texture.PaintArray;
import com.wf.gemrender.render.MorphBuffer;
import com.wf.gemrender.render.TextureUnits;
import com.wf.gemrender.render.Vanilla;
import com.wf.gemrender.volume.SceneDepth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL43C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.opengl.GL20C.*;
import static org.lwjgl.opengl.GL11C.glGetInteger;

final class DirectProgram {
    private static final String VERSION = "#version 330 core\n";
    private static final String MULTI_HEADER = "#version 460 core\n#define GR_MULTI\n";

    //? if lights {
    private static final String LIGHTS_DEFINE = "#define GEMRENDER_LIGHTS\n";
    private static final String LIGHTS_INCLUDE = LightShaders.include();
    //?} else {
    /*private static final String LIGHTS_DEFINE = "";
    private static final String LIGHTS_INCLUDE = "";
    *///?}

    private static final DirectProgram INSTANCE = new DirectProgram(false);
    /** Per-draw data from {@link ComputeBindings#DIRECT_DRAWS} by {@code gl_DrawID}; {@link DirectTextures} arrays. */
    private static final DirectProgram MULTI = new DirectProgram(true);

    private final boolean multi;

    private int program;

    private int modelViewLoc;
    private int projectionLoc;
    private int light0Loc;
    private int light1Loc;
    private int alphaCutoffLoc;
    private int bandsLoc;
    private int sceneTestLoc;
    private int translucentPhaseLoc;
    private int znearLoc;
    private int zfarLoc;
    private int opaqueLoc;
    private int outlineLoc;
    private int glintLoc;
    private int uvRegionLoc;
    private int glintMatrixLoc;
    private int glintAlphaLoc;
    private int focusALoc;
    private int focusBLoc;
    private int focusCLoc;
    private int drawBaseLoc;
    private int fogLoc;
    private int fogColourLoc;
    private int fogUpLoc;

    private boolean created;
    private boolean failed;

    private DirectProgram(boolean multi) {
        this.multi = multi;
    }

    static DirectProgram getInstance() {
        return INSTANCE;
    }

    static DirectProgram multi() {
        return MULTI;
    }

    /**
     * GL 4.6 or its extensions, vertex-stage SSBOs at {@link ComputeBindings#DIRECT_DRAWS} / {@code DIRECT_RECORDS},
     * 32 fragment units.
     */
    static boolean multiSupported() {
        GLCapabilities caps = GL.getCapabilities();
        boolean indirect = caps.OpenGL46 || ComputeProgram.capable(caps) && caps.GL_ARB_multi_draw_indirect
                && caps.GL_ARB_shader_draw_parameters && caps.GL_ARB_copy_image && caps.GL_ARB_texture_storage
                && (caps.OpenGL33 || caps.GL_ARB_sampler_objects);
        return indirect && glGetInteger(GL_MAX_TEXTURE_IMAGE_UNITS) >= 32
                && glGetInteger(GL43C.GL_MAX_VERTEX_SHADER_STORAGE_BLOCKS) >= 2
                && glGetInteger(GL43C.GL_MAX_SHADER_STORAGE_BUFFER_BINDINGS) > ComputeBindings.DIRECT_RECORDS;
    }

    boolean isMulti() {
        return multi;
    }

    private static int link(String name, String vertexSource, String fragmentSource) {
        int vertex = compile(name + ".vert", GL_VERTEX_SHADER, vertexSource);
        int fragment = compile(name + ".frag", GL_FRAGMENT_SHADER, fragmentSource);

        int linked = glCreateProgram();
        glAttachShader(linked, vertex);
        glAttachShader(linked, fragment);
        glLinkProgram(linked);

        glDeleteShader(vertex);
        glDeleteShader(fragment);

        if (glGetProgrami(linked, GL_LINK_STATUS) == 0) {
            throw new IllegalStateException("Could not link " + name + ": " + glGetProgramInfoLog(linked));
        }
        return linked;
    }

    private static int compile(String name, int type, String source) {
        int shader = glCreateShader(type);
        glShaderSource(shader, source);
        glCompileShader(shader);

        if (glGetShaderi(shader, GL_COMPILE_STATUS) == 0) {
            throw new IllegalStateException("Could not compile " + name + ": " + glGetShaderInfoLog(shader));
        }
        return shader;
    }

    /** Flywheel resolves {@code #include}; this concatenation does not. */
    private static String include(String source) {
        return source.replaceAll("(?m)^#include .*$", "");
    }

    private static String resource(String namespace, String path) throws IOException {
        ResourceLocation id = Ids.of(namespace, path);
        try (InputStream in = Minecraft.getInstance()
                .getResourceManager()
                .open(id)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8) + "\n";
        }
    }

    boolean ensureCreated() {
        if (created) {
            return true;
        }
        if (failed) {
            return false;
        }

        try {
            String skinning = resource(GemRender.MOD_ID, "flywheel/skin_lbs.glsl");
            String morph = resource(GemRender.MOD_ID, "flywheel/morph.glsl");

            String header = multi ? MULTI_HEADER : VERSION;
            program = link(multi ? "direct_multi" : "direct",
                    header + LIGHTS_DEFINE + skinning + morph + resource(GemRender.MOD_ID, "shaders/direct.vert"),
                    header + LIGHTS_INCLUDE + resource(GemRender.MOD_ID, "flywheel/paint_pack.glsl")
                            + include(resource(GemRender.MOD_ID, "flywheel/paint.glsl"))
                            + resource(GemRender.MOD_ID, "shaders/direct.frag"));

            modelViewLoc = glGetUniformLocation(program, "_gr_modelView");
            projectionLoc = glGetUniformLocation(program, "_gr_projection");
            light0Loc = glGetUniformLocation(program, "_gr_light0");
            light1Loc = glGetUniformLocation(program, "_gr_light1");
            alphaCutoffLoc = glGetUniformLocation(program, "_gr_alphaCutoff");
            bandsLoc = glGetUniformLocation(program, "_gr_bands");
            sceneTestLoc = glGetUniformLocation(program, "_gr_sceneTest");
            translucentPhaseLoc = glGetUniformLocation(program, "_gr_translucentPhase");
            znearLoc = glGetUniformLocation(program, "_gr_znear");
            zfarLoc = glGetUniformLocation(program, "_gr_zfar");
            opaqueLoc = glGetUniformLocation(program, "_gr_opaquePass");
            outlineLoc = glGetUniformLocation(program, "_gr_outline");
            glintLoc = glGetUniformLocation(program, "_gr_glint");
            uvRegionLoc = glGetUniformLocation(program, "_gr_uvRegion");
            glintMatrixLoc = glGetUniformLocation(program, "_gr_glintMatrix");
            glintAlphaLoc = glGetUniformLocation(program, "_gr_glintAlpha");
            focusALoc = glGetUniformLocation(program, "_gr_focusA");
            focusBLoc = glGetUniformLocation(program, "_gr_focusB");
            focusCLoc = glGetUniformLocation(program, "_gr_focusC");
            drawBaseLoc = glGetUniformLocation(program, "_gr_drawBase");
            fogLoc = glGetUniformLocation(program, "_gr_fog");
            fogColourLoc = glGetUniformLocation(program, "_gr_fogColour");
            fogUpLoc = glGetUniformLocation(program, "_gr_fogUp");

            GlStateManager._glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "_gr_atlas"), DirectRenderer.UNIT_ATLAS);
            glUniform1i(glGetUniformLocation(program, "_gr_lightmap"), DirectRenderer.UNIT_LIGHTMAP);
            glUniform1i(glGetUniformLocation(program, "_gr_overlayTex"), DirectRenderer.UNIT_OVERLAY);
            glUniform1i(glGetUniformLocation(program, "_gr_glintTex"), DirectRenderer.UNIT_GLINT);
            glUniform1i(glGetUniformLocation(program, "_gr_sceneDepth"),
                    SceneDepth.TEXTURE_UNIT);
            glUniform1i(glGetUniformLocation(program, "_gr_translucentDepth"), TextureUnits.TRANSLUCENT_DEPTH);
            glUniform1i(glGetUniformLocation(program, "_gemrender_bones"), BoneBuffer.direct()
                    .unit());
            glUniform1i(glGetUniformLocation(program, "_gemrender_morphs"), MorphBuffer.TEXTURE_UNIT);
            glUniform1i(glGetUniformLocation(program, "_gemrender_paint"), PaintArray.TEXTURE_UNIT);
            if (multi) {
                glUniform1i(drawBaseLoc, -1);
                for (int i = 0; i < DirectTextures.ARRAYS; i++) {
                    glUniform1i(glGetUniformLocation(program, "_gr_arrays[" + i + "]"), DirectTextures.unit(i));
                }
            }
            GlStateManager._glUseProgram(0);
            //? if lights {
            LightShaders.bindProgram(program);
            //?}

            created = true;
            GemRender.LOGGER.info(multi ? "Direct multi-draw program linked; runs of direct batches draw as one "
                    + "indirect multi-draw" : "Direct program linked; items, armour and held "
                    + "models will draw instanced with GPU skinning");
            return true;
        } catch (RuntimeException | IOException e) {
            failed = true;
            if (multi) {
                GemRender.LOGGER.error("Direct multi-draw program failed to build; one draw per batch instead", e);
                return false;
            }
            GemRender.LOGGER.error("Direct path disabled: its shaders failed to build. GemRender models "
                    + "will not draw as items, armour or in hand.", e);
            return false;
        }
    }

    int id() {
        return program;
    }

    void use() {
        GlStateManager._glUseProgram(program);
    }

    void matrices(Matrix4f modelView, Matrix4f projection) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            glUniformMatrix4fv(modelViewLoc, false, modelView.get(stack.mallocFloat(16)));
            glUniformMatrix4fv(projectionLoc, false, projection.get(stack.mallocFloat(16)));
        }
    }

    void lightDirections(Vector3f light0, Vector3f light1) {
        glUniform3f(light0Loc, light0.x(), light0.y(), light0.z());
        glUniform3f(light1Loc, light1.x(), light1.y(), light1.z());
    }

    /** Vanilla's fog as the level's entities get it. */
    void fog() {
        //? if <1.21.11 {
        float[] colour = RenderSystem.getShaderFogColor();
        glUniform4f(fogLoc, RenderSystem.getShaderFogStart(), RenderSystem.getShaderFogEnd(),
                RenderSystem.getShaderFogShape().getIndex(), 1);
        glUniform4f(fogColourLoc, colour[0], colour[1], colour[2], colour[3]);
        //?}
        // TODO 26.1: fog lives in a uniform buffer.
        //? if <1.21 {
        /*Vector3f up = RenderSystem.getInverseViewRotationMatrix().getRow(1, new Vector3f());
        glUniform3f(fogUpLoc, up.x(), up.y(), up.z());
        *///?} else {
        glUniform3f(fogUpLoc, 0, 1, 0);
        //?}
    }

    void fogOff() {
        glUniform4f(fogLoc, 0, 0, 0, 0);
    }

    void alphaCutoff(float cutoff) {
        glUniform1f(alphaCutoffLoc, cutoff);
    }

    void bands(int bands) {
        glUniform1i(bandsLoc, bands);
    }

    /** 0 everything, 1 only what a translucent surface covers, 2 the rest. */
    void translucentPhase(int phase) {
        glUniform1i(translucentPhaseLoc, phase);
    }

    void sceneTest(boolean on) {
        glUniform1i(sceneTestLoc, on ? 1 : 0);
        if (on) {
            glUniform1f(znearLoc, Vanilla.zNear());
            glUniform1f(zfarLoc, Vanilla.depthFar());
        }
    }

    void sightFocus(Vector3f front, Vector3f rear, float weight, float frontRadius, float frontLift, float rearKeep,
                    float rearReach, float rearRadius) {
        glUniform4f(focusALoc, front.x(), front.y(), front.z(), weight);
        glUniform4f(focusBLoc, rear.x(), rear.y(), rear.z(), frontRadius);
        glUniform4f(focusCLoc, rearKeep, rearReach, rearRadius, frontLift);
    }

    /** Flat tint where the texel survives the cutoff: vanilla's entity outline target. */
    void outline(boolean on) {
        glUniform1i(outlineLoc, on ? 1 : 0);
    }

    /** Glint over the base texel's coverage: {@code matrix} = vanilla's glint texture matrix, {@code alpha} its strength. */
    void glint(Matrix4f matrix, float alpha) {
        glUniform1i(glintLoc, 1);
        try (MemoryStack stack = MemoryStack.stackPush()) {
            glUniformMatrix4fv(glintMatrixLoc, false, matrix.get(stack.mallocFloat(16)));
        }
        glUniform1f(glintAlphaLoc, alpha);
    }

    /** Slot UV 0..1 -> {@code sprite}'s rectangle; null => whole texture. */
    void uvRegion(@Nullable TextureAtlasSprite sprite) {
        if (sprite == null) {
            glUniform4f(uvRegionLoc, 0.0f, 0.0f, 1.0f, 1.0f);
        } else {
            glUniform4f(uvRegionLoc, sprite.getU0(), sprite.getV0(), sprite.getU1() - sprite.getU0(),
                    sprite.getV1() - sprite.getV0());
        }
    }

    /**
     * Multi-draw: per-draw data from word {@code word} + 8 * {@code gl_DrawID} of {@link ComputeBindings#DIRECT_DRAWS};
     * -1 => the {@link #alphaCutoff} / {@link #bands} uniforms. Texture slot and uv region: instance record.
     */
    void drawBase(int word) {
        glUniform1i(drawBaseLoc, word);
    }

    void glintOff() {
        glUniform1i(glintLoc, 0);
    }

    /** Opaque draws write alpha 1: the hand layer is composited by alpha. */
    void opaquePass(boolean on) {
        glUniform1i(opaqueLoc, on ? 1 : 0);
    }

    void sightFocusOff() {
        glUniform4f(focusALoc, 0, 0, 0, 0);
    }

    void delete() {
        if (program != 0) {
            glDeleteProgram(program);
            program = 0;
        }
        created = false;
        failed = false;
    }
}
