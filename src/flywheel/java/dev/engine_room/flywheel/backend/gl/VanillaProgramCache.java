package dev.engine_room.flywheel.backend.gl;

import com.mojang.blaze3d.systems.RenderSystem;

/**
 * GlCommandEncoder remembers the last program it bound and never forgets it, so a draw whose pipeline matches skips
 * glUseProgram and writes its uniforms into whatever is bound. Every change through GlStateManager clears it.
 */
public final class VanillaProgramCache {
    private VanillaProgramCache() {
    }

    public static void invalidate() {
        var device = RenderSystem.tryGetDevice();
        if (device != null && RealGl.unwrap(device).createCommandEncoder() instanceof ProgramCacheOwner owner) {
            owner.flywheel$invalidateProgram();
        }
    }
}
