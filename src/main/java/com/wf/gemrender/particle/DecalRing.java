package com.wf.gemrender.particle;

import com.wf.gemrender.Ids;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import org.jetbrains.annotations.ApiStatus;

import java.util.ArrayList;
import java.util.List;

/**
 * Resident {@link GemRenderParticleTypes#DECAL} marks (tread marks, scorch, footprints) in a camera-centred
 * {@link ParticleRegion}: written once, faded on the GPU, no per-frame CPU. Each mark's support cell is checked once
 * per second; support gone => slot cleared. Client thread.
 *
 * <pre>{@code
 * DecalRing marks = DecalRing.create("minecraft:textures/particle/generic_0.png", ParticleStyle.builder().build(),
 *         4096, DecalRing.Support.NOT_AIR, 512, 1024);
 * marks.spawn(level, x, y, z, 0, 1, 0, 60, 0.5f, 0, ParticleLook.lit(level, x, y + 0.5, z, ParticleLook.WHITE));
 * }</pre>
 */
public final class DecalRing implements AutoCloseable {
    private static final List<DecalRing> OPEN = new ArrayList<>();

    private final ParticleRegion region;
    private final DecalTracker tracker;
    private final Support support;
    private ClientLevel level;
    private long sweepNanos;

    /** Holds a mark whose support cell is {@code under}. */
    @FunctionalInterface
    public interface Support {
        Support NOT_AIR = (level, under) -> !level.getBlockState(under)
                .isAir();
        Support ANY = (level, under) -> true;

        boolean holds(BlockGetter level, BlockPos under);
    }

    private DecalRing(ParticleRegion region, int capacity, Support support) {
        this.region = region;
        this.tracker = new DecalTracker(capacity);
        this.support = support;
    }

    /**
     * @param texture  decal sheet, {@code namespace:path.png}
     * @param capacity marks per region (oldest overwritten)
     * @param recentre see {@link ParticleRegion#create}
     * @param reach    see {@link ParticleRegion#create}; {@code <= }{@link ParticleEmitter#DECAL_REACH}
     */
    public static DecalRing create(String texture, ParticleStyle style, int capacity, Support support, int recentre,
                                   int reach) {
        if (reach > ParticleEmitter.DECAL_REACH) {
            throw new IllegalArgumentException("reach " + reach + " > DECAL_REACH " + ParticleEmitter.DECAL_REACH);
        }
        ResourceLocation sheet = Ids.parse(texture);
        int styleId = ParticleBuffer.getInstance()
                .registerStyle(style);
        ParticleRegion region = ParticleRegion.create(List.of(new ParticleRegion.Kind(GemRenderParticleTypes.DECAL,
                () -> styleId, () -> ParticleModels.decal(sheet), capacity, false)), recentre, reach);
        DecalRing ring = new DecalRing(region, capacity, support);
        OPEN.add(ring);
        return ring;
    }

    /**
     * Flat mark on the plane through (x, y, z) facing (nx, ny, nz), rolled by {@code roll}, {@code size} = sprite scale.
     * Support cell = {@code floor(position - normal * 0.01)}.
     *
     * @param look {@link ParticleLook} packing
     * @return false => not spawned (no region here, emitter declined)
     */
    public boolean spawn(ClientLevel level, double x, double y, double z, float nx, float ny, float nz,
                         float lifeSeconds, float size, float roll, int look) {
        ParticleEmitter emitter = region.emitter(0, x, y, z);
        if (emitter == null) {
            return false;
        }
        int slot = emitter.spawnDecal(x, y, z, nx, ny, nz, lifeSeconds, size, roll, look);
        if (slot < 0) {
            return false;
        }
        if (level != this.level) {
            this.level = level;
            tracker.reset();
        }
        tracker.track(slot, BlockPos.asLong(Mth.floor(x - nx * 0.01), Mth.floor(y - ny * 0.01),
                Mth.floor(z - nz * 0.01)), Mth.ceil(lifeSeconds * 20.0f));
        return true;
    }

    /** Harness: total support-sweep time. */
    public long sweepNanos() {
        return sweepNanos;
    }

    /** Harness: marks cleared for lost support. */
    public int cleared() {
        return tracker.cleared();
    }

    @Override
    public void close() {
        OPEN.remove(this);
        region.close();
    }

    @ApiStatus.Internal
    public static void tickAll() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || mc.isPaused()) {
            return;
        }
        for (DecalRing ring : OPEN) {
            ring.tick(mc.level);
        }
    }

    private void tick(ClientLevel current) {
        long start = System.nanoTime();
        if (current != level) {
            tracker.reset();
        } else {
            tracker.sweep(level, support, ParticleBuffer.getInstance()::clearSlot);
        }
        sweepNanos += System.nanoTime() - start;
    }
}
