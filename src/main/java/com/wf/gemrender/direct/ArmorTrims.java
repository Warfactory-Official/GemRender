package com.wf.gemrender.direct;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

/** {@link ArmorAppearance#TRIM_SLOT} = the stack's vanilla trim sprite, whatever the provider's slots bind. Render thread. */
final class ArmorTrims implements TextureSlots {
    private TextureSlots delegate = TextureSlots.NONE;
    @Nullable
    private TextureAtlasSprite trim;

    /** {@code slots} with {@link ArmorAppearance#TRIM_SLOT} = {@code stack}'s trim; no trim => that slot not drawn. */
    TextureSlots wrap(TextureSlots slots, ItemStack stack, EquipmentSlot slot) {
        delegate = slots;
        trim = sprite(stack, slot);
        return this;
    }

    @Override
    @Nullable
    public ResourceLocation texture(String slot) {
        return ArmorAppearance.TRIM_SLOT.equals(slot) ? null : delegate.texture(slot);
    }

    @Override
    @Nullable
    public TextureAtlasSprite sprite(String slot) {
        return ArmorAppearance.TRIM_SLOT.equals(slot) ? trim : delegate.sprite(slot);
    }

    @Override
    public boolean emissive(String slot) {
        return delegate.emissive(slot);
    }

    @Override
    public boolean emissionMask(String slot) {
        return delegate.emissionMask(slot);
    }

    /** Legs => inner layer sprite, else outer; vanilla's material override when the item is vanilla armour. */
    @Nullable
    static TextureAtlasSprite sprite(ItemStack stack, EquipmentSlot slot) {
        //? if >=1.21.11 {
        /*net.minecraft.world.item.equipment.trim.ArmorTrim trim = stack.get(
                net.minecraft.core.component.DataComponents.TRIM);
        if (trim == null) {
            return null;
        }
        net.minecraft.world.item.equipment.Equippable equippable = stack.get(
                net.minecraft.core.component.DataComponents.EQUIPPABLE);
        net.minecraft.resources.ResourceKey<net.minecraft.world.item.equipment.EquipmentAsset> asset =
                equippable != null && equippable.assetId().isPresent() ? equippable.assetId().get() : NO_ASSET;
        net.minecraft.client.resources.model.EquipmentClientInfo.LayerType layer = slot == EquipmentSlot.LEGS
                ? net.minecraft.client.resources.model.EquipmentClientInfo.LayerType.HUMANOID_LEGGINGS
                : net.minecraft.client.resources.model.EquipmentClientInfo.LayerType.HUMANOID;
        return Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(net.minecraft.data.AtlasIds.ARMOR_TRIMS)
                .getSprite(trim.layerAssetId(layer.trimAssetPrefix(), asset));
        *///?} else if >=1.21 {
        net.minecraft.world.item.armortrim.ArmorTrim trim = stack.get(
                net.minecraft.core.component.DataComponents.TRIM);
        if (trim == null) {
            return null;
        }
        net.minecraft.core.Holder<net.minecraft.world.item.ArmorMaterial> material =
                stack.getItem() instanceof net.minecraft.world.item.ArmorItem armour ? armour.getMaterial()
                        : net.minecraft.world.item.ArmorMaterials.IRON;
        ResourceLocation id = slot == EquipmentSlot.LEGS ? trim.innerTexture(material) : trim.outerTexture(material);
        return Minecraft.getInstance().getModelManager()
                .getAtlas(net.minecraft.client.renderer.Sheets.ARMOR_TRIMS_SHEET).getSprite(id);
        //?} else {
        /*net.minecraft.client.multiplayer.ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return null;
        }
        net.minecraft.world.item.armortrim.ArmorTrim trim = net.minecraft.world.item.armortrim.ArmorTrim.getTrim(
                level.registryAccess(), stack).orElse(null);
        if (trim == null) {
            return null;
        }
        net.minecraft.world.item.ArmorMaterial material =
                stack.getItem() instanceof net.minecraft.world.item.ArmorItem armour ? armour.getMaterial()
                        : net.minecraft.world.item.ArmorMaterials.IRON;
        ResourceLocation id = slot == EquipmentSlot.LEGS ? trim.innerTexture(material) : trim.outerTexture(material);
        return Minecraft.getInstance().getModelManager()
                .getAtlas(net.minecraft.client.renderer.Sheets.ARMOR_TRIMS_SHEET).getSprite(id);
        *///?}
    }

    //? if >=1.21.11 {
    /*/^* Stack without an equipment asset: no material override. ^/
    private static final net.minecraft.resources.ResourceKey<net.minecraft.world.item.equipment.EquipmentAsset>
            NO_ASSET = net.minecraft.resources.ResourceKey.create(
            net.minecraft.world.item.equipment.EquipmentAssets.ROOT_ID, com.wf.gemrender.Ids.of("gemrender", "none"));
    *///?}
}
