package com.wf.gemrender.direct;

/**
 * How one submit draws. {@code body}: the model drawn; {@code translucent}: blended whatever the material says;
 * {@code outline}: glowing copy in team colour {@code 0xRRGGBB} into the entity outline target (LEVEL only), {@code -1}
 * none; {@code glint}: enchantment glint over the drawn meshes; {@code slotsOnly}: only meshes with a texture slot (the
 * body is drawn elsewhere). Vanilla's per-entity choice maps from {@code LivingEntityRenderer.getRenderType}.
 */
public record DrawLook(boolean body, boolean translucent, int outline, Glint glint, boolean slotsOnly) {
    public static final DrawLook BODY = new DrawLook(true, false, -1, Glint.NONE, false);
    public static final DrawLook SLOTS_ONLY = new DrawLook(true, false, -1, Glint.NONE, true);

    /** Interned {@code outline < 0} looks: index {@code glint * 4 + body * 2 + translucent}. */
    private static final DrawLook[] INTERNED = new DrawLook[Glint.values().length * 4];

    static {
        for (Glint glint : Glint.values()) {
            for (int i = 0; i < 4; i++) {
                boolean body = (i & 2) != 0;
                boolean translucent = (i & 1) != 0;
                INTERNED[glint.ordinal() * 4 + i] = body && !translucent && glint == Glint.NONE ? BODY
                        : new DrawLook(body, translucent, -1, glint, false);
            }
        }
    }

    /** Vanilla's glint textures; which one is drawn follows what is submitted, not the pass. */
    public enum Glint {
        NONE,
        /** {@code enchanted_glint_entity}: armour, entities. */
        ENTITY,
        /** {@code enchanted_glint_item}: items. */
        ITEM
    }

    /** {@code glint} => {@link Glint#ENTITY}. {@code outline < 0} => interned, no allocation. */
    public static DrawLook of(boolean body, boolean translucent, int outline, boolean glint) {
        return of(body, translucent, outline, glint ? Glint.ENTITY : Glint.NONE);
    }

    /** {@code outline < 0} => interned, no allocation. */
    public static DrawLook of(boolean body, boolean translucent, int outline, Glint glint) {
        if (outline >= 0) {
            return new DrawLook(body, translucent, outline, glint, false);
        }
        return INTERNED[glint.ordinal() * 4 + (body ? 2 : 0) + (translucent ? 1 : 0)];
    }

    public boolean outlined() {
        return outline >= 0;
    }
}
