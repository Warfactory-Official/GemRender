package com.wf.gemrender.gltf;

import com.wf.gemrender.gltf.skin.BoneAttributeCodec;
import com.wf.gemrender.gltf.skin.VertexSkinning;
import com.wf.gemrender.texture.SpriteUv;
import java.util.Arrays;
import com.wf.gemrender.vendor.jgltf.model.*;
import org.jetbrains.annotations.Nullable;
import org.joml.Vector4f;
import org.joml.Vector4fc;

import java.util.List;

public final class MeshGeometry {
    private final int vertexCount;
    private final float[] positions;
    private final float[] normals;
    private final float[] texCoords;
    private final int[] indices;

    private final int[] packedJoints;
    private final float[] weightChannels;

    private final int[] morphSets;

    /** ARGB per vertex; null => white. */
    @Nullable
    private final int[] colors;

    private final Vector4fc boundingSphere;
    /** Content hash at construction (loader thread); equal geometry => equal signature, {@link #sameAs} decides. */
    private final long signature;

    private MeshGeometry(int vertexCount, float[] positions, float[] normals, float[] texCoords,
                         int[] indices, int[] packedJoints, float[] weightChannels, int[] morphSets,
                         @Nullable int[] colors) {
        this.vertexCount = vertexCount;
        this.positions = positions;
        this.normals = normals;
        this.texCoords = texCoords;
        this.indices = indices;
        this.packedJoints = packedJoints;
        this.weightChannels = weightChannels;
        this.morphSets = morphSets;
        this.colors = colors;
        this.boundingSphere = computeBoundingSphere(positions, vertexCount);
        this.signature = signature();
    }

    private long signature() {
        long h = vertexCount;
        for (int part : new int[]{Arrays.hashCode(positions), Arrays.hashCode(normals), Arrays.hashCode(texCoords),
                Arrays.hashCode(indices), Arrays.hashCode(packedJoints), Arrays.hashCode(weightChannels),
                Arrays.hashCode(morphSets), Arrays.hashCode(colors)}) {
            h = (h ^ part) * 0x9E3779B97F4A7C15L;
            h ^= h >>> 29;
        }
        return h;
    }

    /** {@link #sameAs} candidates share it. */
    public long contentSignature() {
        return signature;
    }

    /** Every per-vertex and index array equal: one uploaded copy serves both. */
    public boolean sameAs(MeshGeometry other) {
        return other == this || other.signature == signature && other.vertexCount == vertexCount
                && Arrays.equals(other.indices, indices) && Arrays.equals(other.positions, positions)
                && Arrays.equals(other.normals, normals) && Arrays.equals(other.texCoords, texCoords)
                && Arrays.equals(other.packedJoints, packedJoints)
                && Arrays.equals(other.weightChannels, weightChannels) && Arrays.equals(other.morphSets, morphSets)
                && Arrays.equals(other.colors, colors);
    }

    public static MeshGeometry of(MeshPrimitiveModel primitive, VertexSkinning skinning, SpriteUv uv,
                                  int morphSet) {
        AccessorModel positionAccessor = require(primitive, "POSITION");
        int vertexCount = positionAccessor.getCount();

        if (skinning.vertexCount() != vertexCount) {
            throw new IllegalArgumentException("skinning covers " + skinning.vertexCount()
                    + " vertices but the primitive has " + vertexCount);
        }

        int[] packedJoints = new int[vertexCount];
        float[] weightChannels = new float[vertexCount * BoneAttributeCodec.INFLUENCES];
        for (int v = 0; v < vertexCount; v++) {
            packedJoints[v] = skinning.packedJoints(v);
            for (int influence = 0; influence < BoneAttributeCodec.INFLUENCES; influence++) {
                weightChannels[v * BoneAttributeCodec.INFLUENCES + influence] =
                        skinning.weightChannel(v, influence);
            }
        }

        int[] morphSets = null;
        if (morphSet != 0) {
            morphSets = new int[vertexCount];
            Arrays.fill(morphSets, morphSet);
        }

        return new MeshGeometry(vertexCount,
                read(AccessorDatas.createFloat(positionAccessor), vertexCount, 3),
                readOptional(primitive, "NORMAL", vertexCount, 3),
                atlas(readOptional(primitive, "TEXCOORD_0", vertexCount, 2), vertexCount, uv),
                readIndices(primitive, vertexCount),
                packedJoints, weightChannels, morphSets, null);
    }

    public static MeshGeometry of(float[] positions, float[] normals, float[] texCoords, int[] indices,
                                  VertexSkinning skinning, SpriteUv uv, int morphSet) {
        return of(positions, normals, texCoords, indices, skinning, uv, morphSet, null);
    }

    /** @param colors ARGB per vertex, multiplied into the texel (direct path only); null => white */
    public static MeshGeometry of(float[] positions, float[] normals, float[] texCoords, int[] indices,
                                  VertexSkinning skinning, SpriteUv uv, int morphSet, @Nullable int[] colors) {
        int vertexCount = positions.length / 3;
        if (skinning.vertexCount() != vertexCount) {
            throw new IllegalArgumentException("skinning covers " + skinning.vertexCount()
                    + " vertices but the mesh has " + vertexCount);
        }

        int[] packedJoints = new int[vertexCount];
        float[] weightChannels = new float[vertexCount * BoneAttributeCodec.INFLUENCES];
        for (int v = 0; v < vertexCount; v++) {
            packedJoints[v] = skinning.packedJoints(v);
            for (int influence = 0; influence < BoneAttributeCodec.INFLUENCES; influence++) {
                weightChannels[v * BoneAttributeCodec.INFLUENCES + influence] =
                        skinning.weightChannel(v, influence);
            }
        }

        int[] morphSets = null;
        if (morphSet != 0) {
            morphSets = new int[vertexCount];
            Arrays.fill(morphSets, morphSet);
        }

        if (colors != null && colors.length != vertexCount) {
            throw new IllegalArgumentException("mesh has " + vertexCount + " vertices but " + colors.length
                    + " colours");
        }
        return new MeshGeometry(vertexCount, positions, normals, atlas(texCoords, vertexCount, uv), indices,
                packedJoints, weightChannels, morphSets, colors);
    }

    public static MeshGeometry concat(List<MeshGeometry> parts) {
        return concat(parts, null);
    }

    public static MeshGeometry concat(List<MeshGeometry> parts, PartOffsets offsets) {
        if (parts.size() == 1) {
            if (offsets != null) {
                offsets.moved(parts.get(0), 0);
            }
            return parts.get(0);
        }

        int vertices = 0;
        int indexCount = 0;
        boolean anyNormals = false;
        boolean anyMorphs = false;
        boolean anyColors = false;
        for (MeshGeometry part : parts) {
            vertices += part.vertexCount;
            indexCount += part.indices.length;
            anyNormals |= part.normals != null;
            anyMorphs |= part.morphSets != null;
            anyColors |= part.colors != null;
        }

        float[] positions = new float[vertices * 3];
        float[] normals = anyNormals ? new float[vertices * 3] : null;
        float[] texCoords = new float[vertices * 2];
        int[] indices = new int[indexCount];
        int[] packedJoints = new int[vertices];
        float[] weightChannels = new float[vertices * BoneAttributeCodec.INFLUENCES];
        int[] morphSets = anyMorphs ? new int[vertices] : null;
        int[] colors = anyColors ? new int[vertices] : null;

        int vertexBase = 0;
        int indexBase = 0;
        for (MeshGeometry part : parts) {
            int count = part.vertexCount;

            System.arraycopy(part.positions, 0, positions, vertexBase * 3, count * 3);
            System.arraycopy(part.texCoords, 0, texCoords, vertexBase * 2, count * 2);
            System.arraycopy(part.packedJoints, 0, packedJoints, vertexBase, count);
            System.arraycopy(part.weightChannels, 0, weightChannels,
                    vertexBase * BoneAttributeCodec.INFLUENCES, count * BoneAttributeCodec.INFLUENCES);

            if (normals != null) {
                if (part.normals != null) {
                    System.arraycopy(part.normals, 0, normals, vertexBase * 3, count * 3);
                } else {
                    for (int v = 0; v < count; v++) {
                        normals[(vertexBase + v) * 3 + 1] = 1.0f;
                    }
                }
            }

            if (morphSets != null && part.morphSets != null) {
                System.arraycopy(part.morphSets, 0, morphSets, vertexBase, count);
            }

            if (colors != null) {
                if (part.colors != null) {
                    System.arraycopy(part.colors, 0, colors, vertexBase, count);
                } else {
                    Arrays.fill(colors, vertexBase, vertexBase + count, -1);
                }
            }

            for (int i = 0; i < part.indices.length; i++) {
                indices[indexBase + i] = part.indices[i] + vertexBase;
            }

            if (offsets != null) {
                offsets.moved(part, vertexBase);
            }

            vertexBase += count;
            indexBase += part.indices.length;
        }

        return new MeshGeometry(vertices, positions, normals, texCoords, indices, packedJoints,
                weightChannels, morphSets, colors);
    }

    private static AccessorModel require(MeshPrimitiveModel primitive, String attribute) {
        AccessorModel accessor = primitive.getAttributes()
                .get(attribute);
        if (accessor == null) {
            throw new IllegalArgumentException("glTF primitive has no " + attribute + " attribute");
        }
        return accessor;
    }

    private static float[] read(AccessorFloatData data, int count, int components) {
        float[] out = new float[count * components];
        for (int i = 0; i < count; i++) {
            for (int c = 0; c < components; c++) {
                out[i * components + c] = data.get(i, c);
            }
        }
        return out;
    }

    private static float[] readOptional(MeshPrimitiveModel primitive, String attribute, int count, int components) {
        AccessorModel accessor = primitive.getAttributes()
                .get(attribute);
        if (accessor == null) {
            return null;
        }
        return read(AccessorDatas.createFloat(accessor), count, components);
    }

    private static float[] atlas(float[] texCoords, int vertexCount, SpriteUv uv) {
        if (texCoords == null) {
            float[] corner = new float[vertexCount * 2];
            for (int v = 0; v < vertexCount; v++) {
                corner[v * 2] = uv.u(0.0f);
                corner[v * 2 + 1] = uv.v(0.0f);
            }
            return corner;
        }

        if (uv.isIdentity()) {
            return texCoords;
        }

        for (int v = 0; v < vertexCount; v++) {
            texCoords[v * 2] = uv.u(texCoords[v * 2]);
            texCoords[v * 2 + 1] = uv.v(texCoords[v * 2 + 1]);
        }
        return texCoords;
    }

    private static int[] readIndices(MeshPrimitiveModel primitive, int vertexCount) {
        AccessorModel accessor = primitive.getIndices();
        if (accessor == null) {
            int[] sequential = new int[vertexCount];
            for (int i = 0; i < vertexCount; i++) {
                sequential[i] = i;
            }
            return sequential;
        }

        AccessorData data = accessor.getAccessorData();
        int count = accessor.getCount();
        int[] out = new int[count];

        if (data instanceof AccessorIntData intData) {
            for (int i = 0; i < count; i++) {
                out[i] = intData.get(i, 0);
            }
        } else if (data instanceof AccessorShortData shortData) {
            for (int i = 0; i < count; i++) {
                out[i] = shortData.get(i, 0) & 0xFFFF;
            }
        } else if (data instanceof AccessorByteData byteData) {
            for (int i = 0; i < count; i++) {
                out[i] = byteData.get(i, 0) & 0xFF;
            }
        } else {
            throw new IllegalArgumentException("Unsupported glTF index component type: " + data.getClass());
        }
        return out;
    }

    private static Vector4fc computeBoundingSphere(float[] positions, int vertexCount) {
        if (vertexCount == 0) {
            return new Vector4f(0, 0, 0, 0);
        }

        float minX = Float.MAX_VALUE, minY = Float.MAX_VALUE, minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE, maxY = -Float.MAX_VALUE, maxZ = -Float.MAX_VALUE;
        for (int i = 0; i < vertexCount; i++) {
            minX = Math.min(minX, positions[i * 3]);
            minY = Math.min(minY, positions[i * 3 + 1]);
            minZ = Math.min(minZ, positions[i * 3 + 2]);
            maxX = Math.max(maxX, positions[i * 3]);
            maxY = Math.max(maxY, positions[i * 3 + 1]);
            maxZ = Math.max(maxZ, positions[i * 3 + 2]);
        }

        float cx = (minX + maxX) * 0.5f;
        float cy = (minY + maxY) * 0.5f;
        float cz = (minZ + maxZ) * 0.5f;

        float radiusSq = 0.0f;
        for (int i = 0; i < vertexCount; i++) {
            float dx = positions[i * 3] - cx;
            float dy = positions[i * 3 + 1] - cy;
            float dz = positions[i * 3 + 2] - cz;
            radiusSq = Math.max(radiusSq, dx * dx + dy * dy + dz * dz);
        }

        return new Vector4f(cx, cy, cz, (float) Math.sqrt(radiusSq));
    }

    public int vertexCount() {
        return vertexCount;
    }

    public int indexCount() {
        return indices.length;
    }

    public int index(int i) {
        return indices[i];
    }

    public float position(int vertex, int axis) {
        return positions[vertex * 3 + axis];
    }

    public boolean hasNormals() {
        return normals != null;
    }

    public float normal(int vertex, int axis) {
        return normals == null ? (axis == 1 ? 1.0f : 0.0f) : normals[vertex * 3 + axis];
    }

    public float texCoord(int vertex, int axis) {
        return texCoords[vertex * 2 + axis];
    }

    public int packedJoints(int vertex) {
        return packedJoints[vertex];
    }

    public float weightChannel(int vertex, int influence) {
        return weightChannels[vertex * BoneAttributeCodec.INFLUENCES + influence];
    }

    public int morphSet(int vertex) {
        return morphSets == null ? 0 : morphSets[vertex];
    }

    /** ARGB; white when the mesh has no colours. */
    public int color(int vertex) {
        return colors == null ? -1 : colors[vertex];
    }

    public float[] positions() {
        return positions;
    }

    public Vector4fc boundingSphere() {
        return boundingSphere;
    }

    @FunctionalInterface
    public interface PartOffsets {
        void moved(MeshGeometry part, int vertexBase);
    }
}
