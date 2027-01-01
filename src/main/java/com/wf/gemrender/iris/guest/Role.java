package com.wf.gemrender.iris.guest;

import net.irisshaders.iris.shaderpack.loading.ProgramId;

/** Pack program a direct batch draws through; Iris's own pick for the vanilla entity render types. */
enum Role {
    ENTITIES(ProgramId.Entities, false),
    ENTITIES_TRANSLUCENT(ProgramId.EntitiesTrans, false),
    HAND(ProgramId.Hand, false),
    HAND_TRANSLUCENT(ProgramId.HandWater, false),
    GLINT(ProgramId.ArmorGlint, false),
    //? if >=1.21 {
    SHADOW(ProgramId.ShadowEntities, true);
    //?} else {
    /*SHADOW(ProgramId.Shadow, true);
    *///?}

    final ProgramId programId;
    final boolean shadow;

    Role(ProgramId programId, boolean shadow) {
        this.programId = programId;
        this.shadow = shadow;
    }

    boolean translucent() {
        return this == ENTITIES_TRANSLUCENT || this == HAND_TRANSLUCENT;
    }
}
