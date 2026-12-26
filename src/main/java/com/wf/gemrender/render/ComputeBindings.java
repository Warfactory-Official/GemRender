package com.wf.gemrender.render;

import org.jetbrains.annotations.ApiStatus;

/** Indexed SSBO bindings and image units of GemRender's compute passes; must match each shader's layout. */
@ApiStatus.Internal
public final class ComputeBindings {
    /** SSBO 0..7: Flywheel. */
    public static final int VOLUME_BOXES = 8, VOLUME_SRC = 9, VOLUME_DST = 10;
    /** Shared with the volume pass: both save, bind and restore. */
    public static final int BLOCK_PIXELS = 9, BLOCK_ENCODED = 10;
    public static final int PALETTE_HEAP = 11, PALETTE_JOBS = 12, PALETTE_INPUTS = 13, PALETTE_RIGS = 14;
    public static final int CULL_RECORDS = 15, CULL_CULLED = 16, CULL_BOUNDS = 17, CULL_VISIBLE = 18;
    /** Direct multi-draw per-draw data, instance records; vertex stage. */
    public static final int DIRECT_DRAWS = 19, DIRECT_RECORDS = 20;

    public static final int IMAGE_VOLUME = 0, IMAGE_LIGHT_GRID = 0;

    private ComputeBindings() {
    }
}
