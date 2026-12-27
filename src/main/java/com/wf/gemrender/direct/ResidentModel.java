package com.wf.gemrender.direct;

import com.wf.gemrender.GemRender;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.GltfMesh;
import com.wf.gemrender.gltf.MeshGeometry;
import dev.engine_room.flywheel.api.model.Mesh;
import dev.engine_room.flywheel.api.model.Model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

import static org.lwjgl.opengl.GL15C.*;
import static org.lwjgl.opengl.GL30C.GL_VERTEX_ARRAY_BINDING;
import static org.lwjgl.opengl.GL30C.glBindVertexArray;
import static org.lwjgl.opengl.GL33C.glGetInteger;

final class ResidentModel {
    private final List<Part> parts;

    private ResidentModel(List<Part> parts) {
        this.parts = parts;
    }

    /** {@code encoded}: meshes staged off-thread, the rest encoded here. */
    static ResidentModel upload(GemRenderGltfModel model, Map<MeshGeometry, ResidentMesh.Encoded> encoded) {
        int previousVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        int previousArray = glGetInteger(GL_ARRAY_BUFFER_BINDING);
        int previousIndex = glGetInteger(GL_ELEMENT_ARRAY_BUFFER_BINDING);

        try {
            List<Part> parts = new ArrayList<>();
            int skipped = 0;

            for (Model.ConfiguredMesh configured : model.model()
                    .meshes()) {
                DirectMaterial material = DirectMaterial.of(configured.material());
                if (material == null) {

                    continue;
                }

                Mesh mesh = configured.mesh();
                if (!(mesh instanceof GltfMesh gltfMesh)) {
                    skipped++;
                    continue;
                }

                parts.add(part(model, gltfMesh.geometry(), encoded, material, null));
            }

            for (GemRenderGltfModel.SlotMesh slot : model.slotMeshes()) {
                parts.add(part(model, slot.mesh().geometry(), encoded, DirectMaterial.of(slot.material()), slot.slot()));
            }

            if (skipped > 0) {
                GemRender.LOGGER.warn("{} mesh(es) of a model are not GltfMesh and were skipped by the "
                        + "direct path; it reads GemRender's own vertex encoding and cannot draw a mesh "
                        + "built some other way", skipped);
            }

            return new ResidentModel(parts);
        } finally {
            glBindVertexArray(previousVao);
            glBindBuffer(GL_ARRAY_BUFFER, previousArray);
            glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, previousIndex);
        }
    }

    /** Unmorphed => the shared mesh's boxes (merged batches outlive a reskin's part); morphed => the model's. */
    private static Part part(GemRenderGltfModel model, MeshGeometry geometry,
                             Map<MeshGeometry, ResidentMesh.Encoded> encoded, DirectMaterial material,
                             @Nullable String slot) {
        ResidentMesh mesh = ResidentMesh.upload(geometry, encoded.get(geometry));
        long boxes = !InstanceCull.available() ? 0L : mesh.morphed() ? InstanceCull.register(geometry, model.bounds())
                : mesh.boxes();
        return new Part(mesh, material, slot, (int) (boxes >>> 32), (int) boxes);
    }

    List<Part> parts() {
        return parts;
    }

    void delete() {
        for (Part part : parts) {
            part.deleted = true;
            if (part.mesh()
                    .morphed()) {
                InstanceCull.free(part.firstBox(), part.boxes());
            }
            part.mesh()
                    .delete();
        }
        parts.clear();
    }

    /**
     * {@code slot} non-null: texture from the submit's {@link TextureSlots}, unbound => not drawn. {@code boxes} = 0:
     * never culled.
     */
    static final class Part {
        private final ResidentMesh mesh;
        private final DirectMaterial material;
        @Nullable
        private final String slot;
        private final int firstBox;
        private final int boxes;
        /** {@link DirectTextures#slot} of the material texture at {@link #materialGeneration}. */
        private int materialSlot;
        private int materialGeneration = -1;
        private boolean deleted;

        Part(ResidentMesh mesh, DirectMaterial material, @Nullable String slot, int firstBox, int boxes) {
            this.mesh = mesh;
            this.material = material;
            this.slot = slot;
            this.firstBox = firstBox;
            this.boxes = boxes;
        }

        ResidentMesh mesh() {
            return mesh;
        }

        boolean deleted() {
            return deleted;
        }

        DirectMaterial material() {
            return material;
        }

        @Nullable
        String slot() {
            return slot;
        }

        int firstBox() {
            return firstBox;
        }

        int boxes() {
            return boxes;
        }

        /** {@link DirectTextures#slot} of {@link #material}'s texture, memoised per texture generation. */
        int materialSlot() {
            int generation = DirectTextures.generation();
            if (materialGeneration != generation) {
                materialSlot = DirectTextures.slot(material.texture());
                materialGeneration = generation;
            }
            return materialSlot;
        }
    }
}
