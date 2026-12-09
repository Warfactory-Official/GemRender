package com.wf.gemrender.direct;

import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.GltfMaterial;
import com.wf.gemrender.gltf.GltfMesh;
import com.wf.gemrender.gltf.GltfPaletteLayout;
import com.wf.gemrender.gltf.MeshGeometry;
import com.wf.gemrender.gltf.NodeTable;
import com.wf.gemrender.gltf.morph.GltfMorphLayout;
import com.wf.gemrender.gltf.skin.SkinnedBounds;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.texture.SpriteUv;
import com.wf.gemrender.texture.VariantUv;
import dev.engine_room.flywheel.lib.model.SimpleModel;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Geometry built in code (block quads, baked decals, paint layers) as a one-node {@link GemRenderGltfModel} for the
 * direct path: uploaded once on first submit, drawn per submit with its own light, overlay, tint and pose. Every
 * section is a texture slot ({@link TextureSlots}: block atlas, own sheet). Vertex colour multiplies the texel.
 *
 * <pre>{@code
 * StaticMesh.Builder b = StaticMesh.builder("grass");
 * b.section("blocks", StaticMesh.Alpha.CUTOUT, false);
 * int v0 = b.vertex(0, 0, 0, u0, v1, 0, 1, 0, tint); // ... v1..v3
 * b.quad(v0, v1, v2, v3);
 * GemRenderGltfModel model = b.build();
 * DirectRenderer.submit(model, null, 0, pose, light, OverlayTexture.NO_OVERLAY, -1, DirectPass.LEVEL,
 *         VariantUv.NONE, TextureSlots.all(TextureAtlas.LOCATION_BLOCKS), DrawLook.BODY);
 * }</pre>
 *
 * Rebuild = new model + {@link DirectRenderer#release} of the old one.
 */
public final class StaticMesh {
    private static final float CUTOFF = 0.1f;

    private StaticMesh() {
    }

    public enum Alpha {
        OPAQUE,
        /** Texels at or below alpha 0.1 discarded (vanilla cutout). */
        CUTOUT,
        BLENDED
    }

    public static Builder builder(String name) {
        return new Builder(name);
    }

    /** Not thread-safe; any thread. */
    public static final class Builder {
        private final String name;
        private final Map<SectionKey, List<MeshGeometry>> sections = new LinkedHashMap<>();
        private SectionKey key;
        private float[] positions = new float[64 * 3];
        private float[] normals = new float[64 * 3];
        private float[] uvs = new float[64 * 2];
        private int[] colors = new int[64];
        private int[] indices = new int[96];
        private int vertices;
        private int indexCount;

        private Builder(String name) {
            this.name = name;
        }

        /**
         * Starts a section: vertices and triangles until the next call belong to it, indices from 0. Sections with
         * equal arguments merge into one draw.
         */
        public Builder section(String textureSlot, Alpha alpha, boolean doubleSided) {
            closeSection();
            key = new SectionKey(textureSlot, alpha, doubleSided);
            return this;
        }

        /** @return index within the current section */
        public int vertex(float x, float y, float z, float u, float v, float nx, float ny, float nz, int argb) {
            if (key == null) {
                throw new IllegalStateException(name + ": vertex before section()");
            }
            if (vertices == colors.length) {
                int grown = colors.length * 2;
                positions = Arrays.copyOf(positions, grown * 3);
                normals = Arrays.copyOf(normals, grown * 3);
                uvs = Arrays.copyOf(uvs, grown * 2);
                colors = Arrays.copyOf(colors, grown);
            }
            positions[vertices * 3] = x;
            positions[vertices * 3 + 1] = y;
            positions[vertices * 3 + 2] = z;
            normals[vertices * 3] = nx;
            normals[vertices * 3 + 1] = ny;
            normals[vertices * 3 + 2] = nz;
            uvs[vertices * 2] = u;
            uvs[vertices * 2 + 1] = v;
            colors[vertices] = argb;
            return vertices++;
        }

        public Builder triangle(int a, int b, int c) {
            if (indexCount + 3 > indices.length) {
                indices = Arrays.copyOf(indices, indices.length * 2);
            }
            for (int index : new int[] {a, b, c}) {
                if (index < 0 || index >= vertices) {
                    throw new IllegalArgumentException(name + ": index " + index + " outside the section's "
                            + vertices + " vertices");
                }
            }
            indices[indexCount++] = a;
            indices[indexCount++] = b;
            indices[indexCount++] = c;
            return this;
        }

        /** {@code (a, b, c), (a, c, d)}. */
        public Builder quad(int a, int b, int c, int d) {
            return triangle(a, b, c).triangle(a, c, d);
        }

        /**
         * One rigid node at the origin, every section a texture slot.
         *
         * @throws IllegalStateException no triangles
         */
        public GemRenderGltfModel build() {
            closeSection();
            if (sections.isEmpty()) {
                throw new IllegalStateException(name + " has no triangles");
            }
            float[] trs = new float[NodeTable.TRS_STRIDE];
            trs[NodeTable.ROTATION + 3] = 1.0f;
            trs[NodeTable.SCALE] = 1.0f;
            trs[NodeTable.SCALE + 1] = 1.0f;
            trs[NodeTable.SCALE + 2] = 1.0f;
            GltfPaletteLayout layout = GltfPaletteLayout.ofNodes(NodeTable.ofNodes(new String[] {name},
                    new int[] {-1}, trs));
            SkinnedBounds.Builder bounds = new SkinnedBounds.Builder();
            List<GemRenderGltfModel.SlotMesh> slotMeshes = new ArrayList<>(sections.size());
            for (Map.Entry<SectionKey, List<MeshGeometry>> section : sections.entrySet()) {
                MeshGeometry geometry = MeshGeometry.concat(section.getValue());
                bounds.add(geometry.positions(), geometry.vertexCount(),
                        VertexSkinning.rigid(geometry.vertexCount(), 0));
                SectionKey k = section.getKey();
                GltfMaterial material = switch (k.alpha()) {
                    case OPAQUE -> new GltfMaterial(null, GltfMaterial.AlphaMode.OPAQUE, 0.0f, k.doubleSided());
                    case CUTOUT -> new GltfMaterial(null, GltfMaterial.AlphaMode.MASK, CUTOFF, k.doubleSided());
                    case BLENDED -> new GltfMaterial(null, GltfMaterial.AlphaMode.BLEND, 0.0f, k.doubleSided());
                };
                slotMeshes.add(new GemRenderGltfModel.SlotMesh(k.slot(), material, new GltfMesh(geometry)));
            }
            return new GemRenderGltfModel(new SimpleModel(List.of()), layout, bounds.build(), GltfMorphLayout.NONE,
                    Map.of(), null, List.of(), List.of(VariantUv.NONE), -1, slotMeshes);
        }

        private void closeSection() {
            if (key != null && indexCount > 0) {
                sections.computeIfAbsent(key, unused -> new ArrayList<>())
                        .add(MeshGeometry.of(Arrays.copyOf(positions, vertices * 3),
                                Arrays.copyOf(normals, vertices * 3), Arrays.copyOf(uvs, vertices * 2),
                                Arrays.copyOf(indices, indexCount), VertexSkinning.rigid(vertices, 0),
                                SpriteUv.IDENTITY, 0, Arrays.copyOf(colors, vertices)));
            }
            vertices = 0;
            indexCount = 0;
        }
    }

    private record SectionKey(String slot, Alpha alpha, boolean doubleSided) {
    }
}
