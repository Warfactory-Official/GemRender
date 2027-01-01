package com.wf.gemrender.particle;

import dev.engine_room.flywheel.api.instance.InstanceType;
import dev.engine_room.flywheel.api.model.Model;
import com.wf.gemrender.effect.Effects;
import dev.engine_room.flywheel.api.visual.Effect;
import dev.engine_room.flywheel.api.visual.EffectVisual;
import dev.engine_room.flywheel.api.visualization.VisualizationContext;
import dev.engine_room.flywheel.api.visualization.VisualizationManager;
import dev.engine_room.flywheel.lib.visual.AbstractVisual;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.Vec3i;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Camera-centred set of {@link ParticleEmitter}s, one per {@link Kind}, drawn through Flywheel. Camera more than
 * {@code recentre} blocks from the origin on any axis => new emitter set there; the old one is kept until its
 * particles die. Ticked by GemRender (client tick); {@link Kind#reloadModel} models re-resolved after a resource
 * reload. Client thread.
 */
public final class ParticleRegion implements AutoCloseable {
    private static final List<ParticleRegion> OPEN = new ArrayList<>();

    private final Kind[] kinds;
    private final int recentre;
    private final int reach;
    @Nullable
    private Space current;
    private final List<Space> retiring = new ArrayList<>();
    /** Re-added next tick: a model resolved after the visual was built without it. */
    @Nullable
    private Space readd;

    /**
     * @param style       registered {@link ParticleBuffer#registerStyle} id, asked on first emitter set
     * @param model       null => not loaded yet; asked again each tick until non-null
     * @param capacity    slots per emitter set (oldest overwritten)
     * @param reloadModel model dropped and re-resolved after a resource reload (a glTF case, not a texture sheet)
     */
    public record Kind(InstanceType<ParticleInstance> type, IntSupplier style, Supplier<@Nullable Model> model,
                       int capacity, boolean reloadModel) {
    }

    private ParticleRegion(Kind[] kinds, int recentre, int reach) {
        this.kinds = kinds;
        this.recentre = recentre;
        this.reach = reach;
    }

    /**
     * @param recentre camera offset (blocks, any axis) that opens a new emitter set
     * @param reach    {@link #emitter} answers within this many blocks of the origin; decals need
     *                 {@code <= }{@link ParticleEmitter#DECAL_REACH}
     */
    public static ParticleRegion create(List<Kind> kinds, int recentre, int reach) {
        ParticleRegion region = new ParticleRegion(kinds.toArray(new Kind[0]), recentre, reach);
        OPEN.add(region);
        return region;
    }

    /** Emitter of kind index {@code kind} around (x, y, z). Null => no level, no Flywheel, or beyond reach. */
    @Nullable
    public ParticleEmitter emitter(int kind, double x, double y, double z) {
        Space space = current;
        if (space == null || Math.abs(x - space.origin.getX()) > reach || Math.abs(y - space.origin.getY()) > reach
                || Math.abs(z - space.origin.getZ()) > reach) {
            return null;
        }
        return space.emitters[kind];
    }

    /** Level the current emitter set draws in; null => none. */
    @Nullable
    public ClientLevel level() {
        return current == null ? null : current.level;
    }

    @Override
    public void close() {
        OPEN.remove(this);
        if (current != null) {
            current.close();
            current = null;
        }
        retiring.forEach(Space::close);
        retiring.clear();
        readd = null;
    }

    @ApiStatus.Internal
    public static void tickAll() {
        for (int i = 0; i < OPEN.size(); i++) {
            OPEN.get(i)
                    .tick();
        }
    }

    @ApiStatus.Internal
    public static void reloadAll() {
        for (ParticleRegion region : OPEN) {
            region.reload();
        }
    }

    private void reload() {
        if (current != null) {
            current.dropReloaded();
            current.partial = true;
        }
        retiring.forEach(Space::dropReloaded);
    }

    private void tick() {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel level = Effects.liveLevel();
        if (readd != null) {
            if (readd == current && readd.level == level) {
                VisualizationManager.get(readd.level)
                        .effects()
                        .queueAdd(readd);
            }
            readd = null;
        }
        if (current != null && current.level != level) {
            current.close();
            current = null;
        }
        retiring.removeIf(Space::closeIfIdle);
        if (level == null || !VisualizationManager.supportsVisualization(level)) {
            return;
        }
        //? if >=1.21.11 {
        /*Vec3 cam = mc.gameRenderer.getMainCamera().position();
        *///?} else {
        Vec3 cam = mc.gameRenderer.getMainCamera().getPosition();
        //?}
        if (current != null && (Math.abs(cam.x - current.origin.getX()) > recentre
                || Math.abs(cam.y - current.origin.getY()) > recentre
                || Math.abs(cam.z - current.origin.getZ()) > recentre)) {
            retiring.add(current);
            current = null;
        }
        if (current == null) {
            current = new Space(level, mc.player != null ? mc.player.position() : cam);
            current.partial = current.resolveModels();
            VisualizationManager.get(level)
                    .effects()
                    .queueAdd(current);
        } else if (current.partial && !current.resolveModels()) {
            current.partial = false;
            VisualizationManager.get(level)
                    .effects()
                    .queueRemove(current);
            readd = current;
        }
    }

    /** One emitter set around one origin. */
    private final class Space implements Effect {
        private final ClientLevel level;
        private final Vec3i origin;
        private final ParticleEmitter[] emitters = new ParticleEmitter[kinds.length];
        /** Resolved on the client thread for the visual (built on Flywheel's executor); null = not loaded. */
        private final Model[] models = new Model[kinds.length];
        private boolean partial;

        Space(ClientLevel level, Vec3 at) {
            this.level = level;
            for (int k = 0; k < kinds.length; k++) {
                emitters[k] = ParticleEmitter.create(kinds[k].style()
                        .getAsInt(), kinds[k].capacity(), at.x, at.y, at.z);
            }
            origin = emitters[0].origin();
        }

        /** Returns true if a model is still missing. */
        boolean resolveModels() {
            boolean missing = false;
            for (int k = 0; k < kinds.length; k++) {
                if (models[k] == null) {
                    models[k] = kinds[k].model()
                            .get();
                    missing |= models[k] == null;
                }
            }
            return missing;
        }

        void dropReloaded() {
            for (int k = 0; k < kinds.length; k++) {
                if (kinds[k].reloadModel()) {
                    models[k] = null;
                }
            }
        }

        boolean closeIfIdle() {
            for (ParticleEmitter emitter : emitters) {
                if (!emitter.isIdle()) {
                    return false;
                }
            }
            close();
            return true;
        }

        void close() {
            VisualizationManager manager = level == Effects.liveLevel() ? VisualizationManager.get(level) : null;
            if (manager != null) {
                manager.effects()
                        .queueRemove(this);
            }
            for (ParticleEmitter emitter : emitters) {
                emitter.close();
            }
        }

        @Override
        public LevelAccessor level() {
            return level;
        }

        @Override
        public EffectVisual<?> visualize(VisualizationContext context, float partialTick) {
            return new Visual(context, this, partialTick);
        }
    }

    private final class Visual extends AbstractVisual implements EffectVisual<Space> {
        private final List<ParticlePool> pools = new ArrayList<>();

        Visual(VisualizationContext context, Space space, float partialTick) {
            super(context, (Level) space.level, partialTick);
            for (int k = 0; k < kinds.length; k++) {
                Model model = space.models[k];
                if (model != null) {
                    pools.add(new ParticlePool(context, space.emitters[k], kinds[k].type(), model));
                }
            }
        }

        @Override
        protected void _delete() {
            pools.forEach(ParticlePool::delete);
        }
    }
}
