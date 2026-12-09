package com.wf.gemrender.direct;

import com.wf.gemrender.Ids;

import com.mojang.blaze3d.platform.GlStateManager;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.light.LightShaders;
import com.wf.gemrender.render.BoneBuffer;
import com.wf.gemrender.texture.PaintArray;
import com.wf.gemrender.render.MorphBuffer;
import com.wf.gemrender.render.Vanilla;
import com.wf.gemrender.volume.SceneDepth;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryStack;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import static org.lwjgl.opengl.GL20C.*;

final class DirectProgram {
    private static final String VERSION = "#version 330 core\n";

    //? if lights {
    private static final String LIGHTS_DEFINE = "#define GEMRENDER_LIGHTS\n";
    private static final String LIGHTS_INCLUDE = LightShaders.include();
    //?} else {
    /*private static final String LIGHTS_DEFINE = "";
    private static final String LIGHTS_INCLUDE = "";
    *///?}

    private static final DirectProgram INSTANCE = new DirectProgram();

    private int program;

    private int modelViewLoc;
    private int projectionLoc;
    private int light0Loc;
    private int light1Loc;
    private int alphaCutoffLoc;
    private int bandedLoc;
    private int sceneTestLoc;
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

    private boolean created;
    private boolean failed;

    private DirectProgram() {
    }

    static DirectProgram getInstance() {
        return INSTANCE;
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

            program = link("direct",
                    VERSION + LIGHTS_DEFINE + skinning + morph + resource(GemRender.MOD_ID, "shaders/direct.vert"),
                    VERSION + LIGHTS_INCLUDE + resource(GemRender.MOD_ID, "flywheel/paint_pack.glsl")
                            + include(resource(GemRender.MOD_ID, "flywheel/paint.glsl"))
                            + resource(GemRender.MOD_ID, "shaders/direct.frag"));

            modelViewLoc = glGetUniformLocation(program, "_gr_modelView");
            projectionLoc = glGetUniformLocation(program, "_gr_projection");
            light0Loc = glGetUniformLocation(program, "_gr_light0");
            light1Loc = glGetUniformLocation(program, "_gr_light1");
            alphaCutoffLoc = glGetUniformLocation(program, "_gr_alphaCutoff");
            bandedLoc = glGetUniformLocation(program, "_gr_banded");
            sceneTestLoc = glGetUniformLocation(program, "_gr_sceneTest");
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

            GlStateManager._glUseProgram(program);
            glUniform1i(glGetUniformLocation(program, "_gr_atlas"), DirectRenderer.UNIT_ATLAS);
            glUniform1i(glGetUniformLocation(program, "_gr_lightmap"), DirectRenderer.UNIT_LIGHTMAP);
            glUniform1i(glGetUniformLocation(program, "_gr_overlayTex"), DirectRenderer.UNIT_OVERLAY);
            glUniform1i(glGetUniformLocation(program, "_gr_glintTex"), DirectRenderer.UNIT_GLINT);
            glUniform1i(glGetUniformLocation(program, "_gr_sceneDepth"),
                    SceneDepth.TEXTURE_UNIT);
            glUniform1i(glGetUniformLocation(program, "_gemrender_bones"), BoneBuffer.direct()
                    .unit());
            glUniform1i(glGetUniformLocation(program, "_gemrender_morphs"), MorphBuffer.TEXTURE_UNIT);
            glUniform1i(glGetUniformLocation(program, "_gemrender_paint"), PaintArray.TEXTURE_UNIT);
            GlStateManager._glUseProgram(0);
            //? if lights {
            LightShaders.bindProgram(program);
            //?}

            created = true;
            GemRender.LOGGER.info("Direct program linked; items, armour and held models will draw "
                    + "instanced with GPU skinning");
            return true;
        } catch (RuntimeException | IOException e) {
            failed = true;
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

    void alphaCutoff(float cutoff) {
        glUniform1f(alphaCutoffLoc, cutoff);
    }

    void banded(boolean banded) {
        glUniform1i(bandedLoc, banded ? 1 : 0);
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
