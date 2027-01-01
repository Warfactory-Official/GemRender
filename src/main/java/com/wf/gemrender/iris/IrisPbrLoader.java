package com.wf.gemrender.iris;

import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.platform.NativeImage;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.texture.AtlasTexture;
import com.wf.gemrender.texture.CompressedTexture;
import com.wf.gemrender.texture.LabPbr;
import com.wf.gemrender.texture.Pixels;
import com.wf.gemrender.texture.SurfaceBake;
//? if >=1.21 {
import net.irisshaders.iris.pbr.loader.PBRTextureLoader.PBRTextureConsumer;
import net.irisshaders.iris.pbr.loader.PBRTextureLoaderRegistry;
//?} else {
/*import net.irisshaders.iris.texture.pbr.loader.PBRTextureLoader.PBRTextureConsumer;
import net.irisshaders.iris.texture.pbr.loader.PBRTextureLoaderRegistry;
*///?}
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.server.packs.resources.ResourceManager;

//? if >=1.21.11 {
/*import org.lwjgl.opengl.GL11C;
*///?}

import java.io.File;
import java.io.IOException;

final class IrisPbrLoader {
    private static final boolean DUMP = Boolean.getBoolean("gemrender.dumpatlas");

    static void register() {
        PBRTextureLoaderRegistry.INSTANCE.register(AtlasTexture.class, IrisPbrLoader::loadAtlas);
        PBRTextureLoaderRegistry.INSTANCE.register(CompressedTexture.class, IrisPbrLoader::loadCompressed);

        GemRender.LOGGER.info("Registered a LabPBR loader for GemRender atlases; a shaderpack that "
                + "reads normals and specular will get GemRender's material data rather than Iris's "
                + "flat default");
    }

    private static void dump(NativeImage map, String name) {
        if (!DUMP) {
            return;
        }
        try {
            File out = new File(Minecraft.getInstance().gameDirectory, "gemrender_atlases/" + name + ".png");
            out.getParentFile()
                    .mkdirs();
            map.writeToFile(out);
            GemRender.LOGGER.info("Dumped {} to {}", name, out);
        } catch (IOException e) {
            GemRender.LOGGER.warn("Could not dump {}", name, e);
        }
    }

    private static NativeImage normalMap(NativeImage sheet, int band) {
        NativeImage out = new NativeImage(sheet.getWidth(), sheet.getHeight(), false);
        for (int y = 0; y < out.getHeight(); y++) {
            for (int x = 0; x < out.getWidth(); x++) {
                Pixels.set(out, x, y, y < band ? LabPbr.normal(Pixels.get(sheet, x, band + y))
                        : LabPbr.FLAT_NORMAL);
            }
        }
        return out;
    }

    private static NativeImage specularMap(NativeImage sheet, int band) {
        NativeImage out = new NativeImage(sheet.getWidth(), sheet.getHeight(), false);
        for (int y = 0; y < out.getHeight(); y++) {
            for (int x = 0; x < out.getWidth(); x++) {
                Pixels.set(out, x, y, y < band
                        ? LabPbr.specular(Pixels.get(sheet, x, band + y),
                        Pixels.get(sheet, x, 2 * band + y))
                        : LabPbr.INERT_SPECULAR);
            }
        }
        return out;
    }

    private static void accept(NativeImage sheet, int bands, PBRTextureConsumer consumer) {
        GemRender.LOGGER.info("Building LabPBR normal and specular maps for a {}x{} atlas",
                sheet.getWidth(), sheet.getHeight());

        int band = sheet.getHeight() / bands;
        NativeImage normal = normalMap(sheet, band);
        NativeImage specular = specularMap(sheet, band);
        dump(normal, "labpbr_n");
        dump(specular, "labpbr_s");

        consumer.acceptNormalTexture(texture(normal));
        consumer.acceptSpecularTexture(texture(specular));
    }

    /** {@link SurfaceBake#PAINTED_BANDS}: one surface for the whole sheet. */
    private static void acceptInert(PBRTextureConsumer consumer) {
        consumer.acceptNormalTexture(texel(LabPbr.FLAT_NORMAL));
        consumer.acceptSpecularTexture(texel(LabPbr.specular(SurfaceBake.INERT_SURFACE, 0)));
    }

    private static DynamicTexture texel(int colour) {
        NativeImage image = new NativeImage(1, 1, false);
        Pixels.set(image, 0, 0, colour);
        return texture(image);
    }

    private static DynamicTexture texture(NativeImage image) {
        //? if >=1.21.11 {
        /*return new DynamicTexture(() -> "GemRender LabPBR", image);
        *///?} else {
        return new DynamicTexture(image);
        //?}
    }

    private static int id(AbstractTexture texture) {
        //? if >=1.21.11 {
        /*return com.wf.gemrender.render.Vanilla.textureId(texture.getTexture());
        *///?} else {
        return texture.getId();
        //?}
    }

    private static void loadAtlas(AtlasTexture atlas, ResourceManager resources, PBRTextureConsumer consumer) {
        if (atlas.bands() == SurfaceBake.PAINTED_BANDS) {
            acceptInert(consumer);
        } else if (atlas.bands() == SurfaceBake.BANDS) {
            acceptUploaded(id(atlas), atlas.width(), atlas.height(), consumer);
        }
    }

    private static void acceptUploaded(int id, int width, int height, PBRTextureConsumer consumer) {
        try (NativeImage sheet = new NativeImage(width, height, false)) {
            GlStateManager._bindTexture(id);
            //? if >=1.21.11 {
            /*GL11C.glPixelStorei(GL11C.GL_PACK_ROW_LENGTH, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_PIXELS, 0);
            GL11C.glPixelStorei(GL11C.GL_PACK_SKIP_ROWS, 0);
            GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, sheet.getPointer());
            *///?} else {
            sheet.downloadTexture(0, false);
            //?}
            accept(sheet, SurfaceBake.BANDS, consumer);
        }
    }

    private static void loadCompressed(CompressedTexture atlas, ResourceManager resources,
                                       PBRTextureConsumer consumer) {
        if (atlas.bands() == SurfaceBake.PAINTED_BANDS) {
            acceptInert(consumer);
        } else if (atlas.bands() == SurfaceBake.BANDS) {
            acceptUploaded(id(atlas), atlas.width(), atlas.height(), consumer);
        }
    }
}
