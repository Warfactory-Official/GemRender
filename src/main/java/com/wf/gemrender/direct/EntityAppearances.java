package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import net.minecraft.client.model.EntityModel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** {@link EntityAppearance} registry: by entity type, else by model class (subclasses included). */
public final class EntityAppearances {
    private static final Map<EntityType<?>, EntityAppearance> BY_TYPE = new ConcurrentHashMap<>();
    private static final Map<Class<?>, EntityAppearance> BY_CLASS = new ConcurrentHashMap<>();
    /** Render thread: model class -> nearest registered superclass's appearance, {@link #NONE} = none. */
    private static final Map<Class<?>, EntityAppearance> RESOLVED = new IdentityHashMap<>();
    private static final EntityAppearance NONE = new EntityAppearance() {
        @Override
        public GemRenderGltfModel model(@Nullable LivingEntity entity, EntityModel<?> model) {
            return null;
        }

        @Override
        public boolean pose(@Nullable LivingEntity entity, EntityModel<?> model, GemRenderGltfModel gltf,
                            Matrix4f[] palette) {
            return false;
        }
    };
    private static volatile int registrations;
    private static int resolvedAt;

    private EntityAppearances() {
    }

    /**
     * Every model of {@code modelClass} or a subclass; client setup. A nearer registered superclass wins.
     *
     * @throws IllegalArgumentException {@code modelClass} is not an {@link EntityModel}
     */
    public static void register(Class<?> modelClass, EntityAppearance appearance) {
        if (!EntityModel.class.isAssignableFrom(modelClass)) {
            throw new IllegalArgumentException(modelClass.getName() + " is not an EntityModel");
        }
        BY_CLASS.put(modelClass, appearance);
        registrations++;
    }

    /** Entities of {@code type}, whatever their model; takes precedence over the model class. Client setup. */
    public static void register(EntityType<?> type, EntityAppearance appearance) {
        BY_TYPE.put(type, appearance);
        registrations++;
    }

    /** Appearance for an entity of {@code type} drawn with {@code model}; null => vanilla cubes. Render thread. */
    @Nullable
    public static EntityAppearance find(@Nullable EntityType<?> type, EntityModel<?> model) {
        if (type != null && !BY_TYPE.isEmpty()) {
            EntityAppearance byType = BY_TYPE.get(type);
            if (byType != null) {
                return byType;
            }
        }
        if (BY_CLASS.isEmpty()) {
            return null;
        }
        int now = registrations;
        if (now != resolvedAt) {
            RESOLVED.clear();
            resolvedAt = now;
        }
        Class<?> modelClass = model.getClass();
        EntityAppearance resolved = RESOLVED.get(modelClass);
        if (resolved == null) {
            resolved = NONE;
            for (Class<?> c = modelClass; c != null && c != Object.class; c = c.getSuperclass()) {
                EntityAppearance registered = BY_CLASS.get(c);
                if (registered != null) {
                    resolved = registered;
                    break;
                }
            }
            RESOLVED.put(modelClass, resolved);
        }
        return resolved == NONE ? null : resolved;
    }
}
