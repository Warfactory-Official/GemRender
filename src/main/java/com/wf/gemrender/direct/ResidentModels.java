package com.wf.gemrender.direct;

import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.MeshGeometry;
import org.jetbrains.annotations.Nullable;

import java.util.IdentityHashMap;
import java.util.Map;

final class ResidentModels {
    private static final Map<GemRenderGltfModel, ResidentModel> RESIDENT = new IdentityHashMap<>();

    private ResidentModels() {
    }

    static boolean resident(GemRenderGltfModel model) {
        return RESIDENT.containsKey(model);
    }

    @Nullable
    static ResidentModel get(GemRenderGltfModel model) {
        return get(model, Map.of());
    }

    @Nullable
    static ResidentModel get(GemRenderGltfModel model, Map<MeshGeometry, ResidentMesh.Encoded> encoded) {
        RenderSystem.assertOnRenderThread();

        ResidentModel resident = RESIDENT.get(model);
        if (resident != null) {
            return resident;
        }

        try {
            resident = ResidentModel.upload(model, encoded);
        } catch (RuntimeException e) {
            GemRender.LOGGER.error("Could not make a model resident for the direct path; it will not draw "
                    + "as an item until the next resource reload", e);
            return null;
        }

        RESIDENT.put(model, resident);
        GemRender.LOGGER.info("Direct path: model with {} mesh(es) resident; {} model(s), {} distinct mesh(es)",
                resident.parts()
                        .size(),
                RESIDENT.size(), MeshArena.direct()
                        .uniqueMeshes());
        return resident;
    }

    /** Frees one model's GPU meshes (a model built at run time, never reloaded); render thread. */
    static void free(GemRenderGltfModel model) {
        RenderSystem.assertOnRenderThread();
        DirectStaging.cancel(model);
        ResidentModel resident = RESIDENT.remove(model);
        if (resident != null) {
            resident.delete();
        }
    }

    static void freeAll() {
        if (RESIDENT.isEmpty()) {
            return;
        }

        for (ResidentModel resident : RESIDENT.values()) {
            resident.delete();
        }
        GemRender.LOGGER.info("Direct path: freed {} resident model(s)", RESIDENT.size());
        RESIDENT.clear();
    }
}
