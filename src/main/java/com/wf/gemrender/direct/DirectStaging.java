package com.wf.gemrender.direct;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.Hardware;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.GltfMesh;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.render.RenderThread;
import dev.engine_room.flywheel.api.model.Model;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayDeque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * First direct draw of a model without its stall: textures decoded and meshes encoded on the stager threads, uploaded
 * over the next frames within {@link #BUDGET_NANOS} each. A model drawn without {@link #ready} loads in that draw.
 */
public final class DirectStaging {
    /** Per frame; a single texture or model may overrun it. */
    private static final long BUDGET_NANOS = 2_000_000L;

    private static final ExecutorService STAGERS = Executors.newFixedThreadPool(
            Hardware.HERE.workers("gemrender.directStagers", 0.25, 4), new ThreadFactoryNamed());

    private static final Map<GemRenderGltfModel, Staged> PENDING = new IdentityHashMap<>();
    private static final ArrayDeque<Staged> DECODED = new ArrayDeque<>();

    private DirectStaging() {
    }

    /**
     * True => the next draw of {@code model} loads nothing. False => requested, ask again next frame; a failed stage
     * answers true and leaves the load to the draw. Render thread.
     */
    public static boolean ready(GemRenderGltfModel model) {
        RenderSystem.assertOnRenderThread();
        if (ResidentModels.resident(model)) {
            return true;
        }
        Staged known = PENDING.get(model);
        if (known != null) {
            return known.failed;
        }
        Staged staged = new Staged(model);
        PENDING.put(model, staged);
        STAGERS.execute(() -> {
            try {
                staged.decode();
            } catch (RuntimeException | LinkageError | OutOfMemoryError e) {
                GemRender.LOGGER.error("Could not stage a model off the render thread; it loads in its first draw", e);
                staged.close();
                staged.failed = true;
            }
            RenderThread.later(() -> {
                if (PENDING.get(model) != staged) {
                    staged.close();
                } else if (!staged.failed) {
                    DECODED.add(staged);
                }
            });
        });
        return false;
    }

    /** Before anything of the frame draws. */
    public static void frame() {
        if (DECODED.isEmpty()) {
            return;
        }
        long end = System.nanoTime() + BUDGET_NANOS;
        do {
            Staged next = DECODED.peek();
            if (next.upload()) {
                DECODED.remove();
                next.failed = !ResidentModels.resident(next.model);
                if (!next.failed) {
                    PENDING.remove(next.model);
                }
            }
        } while (!DECODED.isEmpty() && System.nanoTime() < end);
    }

    /** {@code model} is going away. */
    static void cancel(GemRenderGltfModel model) {
        Staged staged = PENDING.remove(model);
        if (staged != null && DECODED.remove(staged)) {
            staged.close();
        }
    }

    /** Resource reload. Stages still decoding close themselves. */
    static void clear() {
        DECODED.forEach(Staged::close);
        DECODED.clear();
        PENDING.clear();
    }

    private static final class Staged {
        private final GemRenderGltfModel model;
        private final Set<ResourceLocation> wanted = new LinkedHashSet<>();
        private final Map<ResourceLocation, DirectTextures.Decoded> textures = new LinkedHashMap<>();
        private final Map<MeshGeometry, ResidentMesh.Encoded> meshes = new IdentityHashMap<>();
        private volatile boolean failed;

        /** Render thread: which textures are missing. */
        Staged(GemRenderGltfModel model) {
            this.model = model;
            for (Model.ConfiguredMesh configured : model.model()
                    .meshes()) {
                DirectMaterial material = DirectMaterial.of(configured.material());
                if (material != null && configured.mesh() instanceof GltfMesh && DirectRenderer.multiReady()
                        && !DirectTextures.known(material.texture())) {
                    wanted.add(material.texture());
                }
            }
        }

        /** Stager thread. */
        void decode() {
            for (ResourceLocation texture : wanted) {
                DirectTextures.Decoded decoded = DirectTextures.decode(texture);
                if (decoded != null) {
                    textures.put(texture, decoded);
                }
            }
            for (Model.ConfiguredMesh configured : model.model()
                    .meshes()) {
                if (configured.mesh() instanceof GltfMesh mesh && DirectMaterial.of(configured.material()) != null) {
                    encode(mesh.geometry());
                }
            }
            for (GemRenderGltfModel.SlotMesh slot : model.slotMeshes()) {
                encode(slot.mesh()
                        .geometry());
            }
        }

        private void encode(MeshGeometry geometry) {
            if (!meshes.containsKey(geometry)) {
                meshes.put(geometry, ResidentMesh.encode(geometry));
            }
        }

        /** One texture, or all meshes after the last; true => done. */
        boolean upload() {
            var next = textures.entrySet()
                    .iterator();
            if (next.hasNext()) {
                Map.Entry<ResourceLocation, DirectTextures.Decoded> texture = next.next();
                next.remove();
                DirectTextures.put(texture.getKey(), texture.getValue());
                return false;
            }
            ResidentModels.get(model, meshes);
            close();
            return true;
        }

        void close() {
            textures.values()
                    .forEach(DirectTextures.Decoded::close);
            textures.clear();
            meshes.values()
                    .forEach(ResidentMesh.Encoded::close);
            meshes.clear();
        }
    }

    private static final class ThreadFactoryNamed implements java.util.concurrent.ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger();

        @Override
        public Thread newThread(Runnable work) {
            Thread thread = new Thread(work, "GemRender direct stager #" + counter.incrementAndGet());
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        }
    }
}
