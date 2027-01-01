package com.wf.gemrender.direct;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.particle.ParticleBuffer;
import com.wf.gemrender.volume.VolumeBuffer;

import java.util.ArrayList;
import java.util.List;

/**
 * Level content a caller draws outside {@code renderLevel}, into whatever framebuffer it binds (a sensor mask, an own
 * {@code RenderTarget}). {@link DirectPass#LEVEL} submits until {@link #close} go to this scope's own queues (body,
 * held blended, outline and glint copies), never to the enclosing level's. A nested {@code renderLevel} opens one
 * itself. Render thread.
 *
 * <pre>{@code
 * try (DirectScope scope = DirectScope.open(false)) {
 *     // entity renders, DirectRenderer.submit(..., DirectPass.LEVEL, ...)
 *     buffers.endBatch();
 *     scope.flush();
 * }
 * }</pre>
 *
 * On open, {@link ParticleBuffer} and {@link VolumeBuffer} re-bind ({@code hideWhen} re-evaluated); close restores
 * the enclosing choice.
 */
public final class DirectScope implements AutoCloseable {
    /** Index = depth - 1. */
    private static final List<DirectScope> POOL = new ArrayList<>();

    private final int depth;
    private boolean levelScope;
    private boolean particlesHidden;
    private boolean volumesHidden;

    private DirectScope(int depth) {
        this.depth = depth;
    }

    /**
     * Opens a nested scope; pooled per depth (no allocation once warm).
     *
     * @param outlines false => glowing copies dropped (never reach the main entity outline target)
     */
    public static DirectScope open(boolean outlines) {
        return push(outlines, false);
    }

    /**
     * Opaque then blended LEVEL records of this scope now: RenderSystem model-view and projection, bound draw
     * framebuffer.
     *
     * @throws IllegalStateException a scope opened inside this one is still open
     */
    public void flush() {
        requireInnermost();
        DirectRenderer.flush(DirectPass.LEVEL);
    }

    /** Flushes what is left; enclosing queues back in force. */
    @Override
    public void close() {
        requireInnermost();
        try {
            if (!levelScope && DirectRenderer.levelPending()) {
                DirectRenderer.flush(DirectPass.LEVEL);
            }
        } finally {
            DirectRenderer.popLevel();
            ParticleBuffer.getInstance()
                    .bind(particlesHidden);
            VolumeBuffer.getInstance()
                    .bind(volumesHidden);
        }
    }

    /** {@code renderLevel} HEAD. Leftovers at RETURN stay queued for that depth's next flush (matrices popped). */
    static void level() {
        push(true, true);
    }

    static void endLevel() {
        POOL.get(DirectRenderer.levelDepth() - 1)
                .close();
    }

    private static DirectScope push(boolean outlines, boolean levelScope) {
        RenderSystem.assertOnRenderThread();
        ParticleBuffer particles = ParticleBuffer.getInstance();
        VolumeBuffer volumes = VolumeBuffer.getInstance();
        boolean particlesHidden = particles.boundHidden();
        boolean volumesHidden = volumes.boundHidden();
        int depth = DirectRenderer.pushLevel(outlines, levelScope);
        if (POOL.size() < depth) {
            POOL.add(new DirectScope(depth));
        }
        DirectScope scope = POOL.get(depth - 1);
        scope.levelScope = levelScope;
        scope.particlesHidden = particlesHidden;
        scope.volumesHidden = volumesHidden;
        particles.bind();
        volumes.bind();
        return scope;
    }

    private void requireInnermost() {
        if (DirectRenderer.levelDepth() != depth) {
            throw new IllegalStateException("DirectScope at depth " + depth + " used while depth "
                    + DirectRenderer.levelDepth() + " is open");
        }
    }
}
