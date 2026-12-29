package com.wf.gemrender.render;

import com.wf.gemrender.particle.ParticleBuffer;
import com.wf.gemrender.texture.PaintArray;
import com.wf.gemrender.volume.VolumeBuffer;
import dev.engine_room.flywheel.backend.gl.GlStateTracker;
import org.jetbrains.annotations.Nullable;

/**
 * Flywheel's order-independent chain, held back until block entities are in the depth buffer. A level rendered in
 * between drops the enclosing one's: its uniforms and culled instances are gone.
 */
public final class LateOit {
    @Nullable
    private static Runnable held;

    private LateOit() {
    }

    public static void hold(Runnable chain) {
        held = chain;
    }

    public static void draw() {
        Runnable chain = held;
        if (chain == null) {
            return;
        }
        held = null;

        int parameterBuffer = GlState.unbindParameterBuffer();
        try (var state = GlStateTracker.getRestoreState()) {
            BoneBuffer.getInstance()
                    .bind();
            MorphBuffer.getInstance()
                    .bind();
            ParticleBuffer particles = ParticleBuffer.getInstance();
            particles.bind(particles.boundHidden());
            VolumeBuffer volumes = VolumeBuffer.getInstance();
            volumes.bind(volumes.boundHidden());
            PaintArray.bind();
            chain.run();
        } finally {
            GlState.restoreParameterBuffer(parameterBuffer);
        }
    }
}
