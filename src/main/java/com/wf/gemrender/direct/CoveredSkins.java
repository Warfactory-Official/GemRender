package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.SkinCover;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
//? if <26.1 {
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.Ids;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureManager;
import org.lwjgl.opengl.GL11C;
//? if >=1.21.11 {
/*import com.mojang.blaze3d.opengl.GlStateManager;
import com.wf.gemrender.render.Vanilla;
import org.lwjgl.opengl.GL21C;
*///?}

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
//?}

/**
 * Player skins with the texels under worn {@link ArmorAppearances} pieces cut out ({@link SkinCover}): armour a fraction
 * of a pixel off the body cannot be crossed by it in motion. Drawn with an alpha-tested material. Render thread.
 */
public final class CoveredSkins {
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
            EquipmentSlot.FEET};

    private CoveredSkins() {
    }

    //? if <26.1 {
    /** Skins x armour sets kept; oldest unused released. */
    private static final int KEPT = 256;

    /** Covers by identity; {@code source} = GL name. */
    private record Key(ResourceLocation skin, int source, boolean slim, SkinCover head, SkinCover chest, SkinCover legs,
                       SkinCover feet) {
    }

    private static final Map<Key, ResourceLocation> CUT = new LinkedHashMap<>(64, 0.75F, true);
    private static int created;
    //?}

    /** {@code skin} (64 x 64 layout or a multiple) as seen around {@code wearer}'s armour; itself when nothing is covered. */
    public static ResourceLocation of(LivingEntity wearer, ResourceLocation skin, boolean slim) {
        //? if <26.1 {
        SkinCover[] worn = new SkinCover[SLOTS.length];
        boolean any = false;
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack stack = wearer.getItemBySlot(SLOTS[i]);
            ArmorAppearance appearance = ArmorAppearances.get(stack);
            GemRenderGltfModel model = appearance == null ? null : appearance.model(wearer, stack, SLOTS[i]);
            worn[i] = model == null ? null : SkinCover.of(model);
            any |= worn[i] != null;
        }
        if (!any) {
            return skin;
        }
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        AbstractTexture source = textures.getTexture(skin);
        Key key = new Key(skin, glId(source), slim, worn[0], worn[1], worn[2], worn[3]);
        ResourceLocation cut = CUT.get(key);
        if (cut == null) {
            long[] hidden = SkinCover.hidden(slim, worn);
            cut = hidden == null ? skin : cut(textures, source, hidden);
            if (cut == null) {
                return skin;
            }
            CUT.put(key, cut);
            if (CUT.size() > KEPT) {
                Iterator<Map.Entry<Key, ResourceLocation>> eldest = CUT.entrySet().iterator();
                release(textures, eldest.next());
                eldest.remove();
            }
        }
        return cut;
        //?} else
        /*return skin;*/
    }

    //? if <26.1 {
    private static int glId(AbstractTexture texture) {
        //? if >=1.21.11 {
        /*return Vanilla.textureId(texture.getTexture());
        *///?} else {
        return texture.getId();
        //?}
    }

    /** Null = {@code source} not uploaded yet, or not a 64 x 64 layout. */
    private static ResourceLocation cut(TextureManager textures, AbstractTexture source, long[] hidden) {
        //? if >=1.21.11 {
        /*GlStateManager._bindTexture(glId(source));
        *///?} else {
        RenderSystem.bindTexture(glId(source));
        //?}
        int size = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_WIDTH);
        int height = GL11C.glGetTexLevelParameteri(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_TEXTURE_HEIGHT);
        if (size != height || size == 0 || size % SkinCover.SIZE != 0) {
            return null;
        }
        NativeImage image = new NativeImage(size, size, false);
        //? if >=1.21.11 {
        /*// No downloadTexture on 1.21.11; a bound pack buffer would take the read.
        int packBuffer = GL11C.glGetInteger(GL21C.GL_PIXEL_PACK_BUFFER_BINDING);
        GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, 0);
        GlStateManager._pixelStore(GL11C.GL_PACK_ALIGNMENT, 4);
        GlStateManager._pixelStore(GL11C.GL_PACK_ROW_LENGTH, 0);
        GL11C.glGetTexImage(GL11C.GL_TEXTURE_2D, 0, GL11C.GL_RGBA, GL11C.GL_UNSIGNED_BYTE, image.getPointer());
        GlStateManager._glBindBuffer(GL21C.GL_PIXEL_PACK_BUFFER, packBuffer);
        *///?} else {
        image.downloadTexture(0, false);
        //?}
        int k = size / SkinCover.SIZE;
        for (int v = 0; v < SkinCover.SIZE; v++) {
            for (long row = hidden[v]; row != 0; row &= row - 1) {
                image.fillRect(Long.numberOfTrailingZeros(row) * k, v * k, k, k, 0);
            }
        }
        ResourceLocation id = Ids.of("covered_skin/" + created++);
        //? if >=1.21.11 {
        /*textures.register(id, new DynamicTexture(id::toString, image));
        *///?} else {
        textures.register(id, new DynamicTexture(image));
        //?}
        return id;
    }

    private static void release(TextureManager textures, Map.Entry<Key, ResourceLocation> e) {
        if (!e.getValue().equals(e.getKey().skin)) {
            textures.release(e.getValue());
        }
    }

    static void clear() {
        TextureManager textures = Minecraft.getInstance().getTextureManager();
        CUT.entrySet().forEach(e -> release(textures, e));
        CUT.clear();
    }
    //?}
}
