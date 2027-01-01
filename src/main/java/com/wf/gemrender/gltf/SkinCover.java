package com.wf.gemrender.gltf;

import com.google.common.collect.MapMaker;
import com.wf.gemrender.GemRender;
import com.wf.gemrender.direct.ArmorRig;
import com.wf.gemrender.vendor.jgltf.model.AccessorDatas;
import com.wf.gemrender.vendor.jgltf.model.AccessorFloatData;
import com.wf.gemrender.vendor.jgltf.model.GltfConstants;
import com.wf.gemrender.vendor.jgltf.model.GltfModel;
import com.wf.gemrender.vendor.jgltf.model.MeshModel;
import com.wf.gemrender.vendor.jgltf.model.MeshPrimitiveModel;
import com.wf.gemrender.vendor.jgltf.model.NodeModel;
import com.wf.gemrender.vendor.jgltf.model.v2.MaterialModelV2;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Player-skin texels (64 x 64 layout, base layer, torso + limbs) under one worn model at rest, per arm width: ray from
 * the texel along the skin's normal onto the part's own opaque armour. Blended materials cover nothing. Compared by
 * identity.
 */
public final class SkinCover {
    public static final int SIZE = 64;
    /** Armour within this can be crossed by the skin in motion => texel removable, px. */
    private static final float NEAR = 1.25F;
    /** Armour within this hides the texel, px. */
    private static final float FAR = 4;
    private static final float INSIDE = 0.05F;

    private static final Map<GemRenderGltfModel, SkinCover> BY_MODEL = new MapMaker().weakKeys().makeMap();

    /** Skin box of a part: model px (y down, front -z), UV corner. */
    private record Box(String part, float x, float y, int w, int u, int v) {
        static final int H = 12, D = 4;
    }

    private static Box[] boxes(boolean slim) {
        int arm = slim ? 3 : 4;
        return new Box[]{new Box("body", -4, 0, 8, 16, 16), new Box("right_arm", -4 - arm, 0, arm, 40, 16),
                new Box("left_arm", 4, 0, arm, 32, 48), new Box("right_leg", -3.9F, 12, 4, 0, 16),
                new Box("left_leg", -0.1F, 12, 4, 16, 48)};
    }

    /** [slim][row] texel bits: armour in front; of it {@link #NEAR}. */
    private final long[][] over = new long[2][SIZE], near = new long[2][SIZE];

    private SkinCover() {
    }

    /** Null = not imported as armour. */
    @Nullable
    public static SkinCover of(GemRenderGltfModel model) {
        return BY_MODEL.get(model);
    }

    static void put(GemRenderGltfModel model, SkinCover cover) {
        BY_MODEL.put(model, cover);
    }

    /** {@code texture}: base colour location of a material; {@code image}: its pixels. */
    static SkinCover of(GltfModel gltf, Function<MaterialModelV2, ResourceLocation> texture, Images images) {
        SkinCover cover = new SkinCover();
        for (String part : List.of("body", "right_arm", "left_arm", "right_leg", "left_leg")) {
            String name = ArmorRig.DEFAULT_BONES.get(part);
            for (NodeModel node : gltf.getNodeModels()) {
                if (name.equals(node.getName())) {
                    List<float[]> triangles = new ArrayList<>();
                    List<BufferedImage> cutouts = new ArrayList<>();
                    collect(node, texture, images, triangles, cutouts);
                    cover.cast(part, triangles, cutouts);
                    break;
                }
            }
        }
        return cover;
    }

    /** Pixels of a cutout texture. */
    @FunctionalInterface
    interface Images {
        BufferedImage read(ResourceLocation location) throws IOException;
    }

    /** {@code triangles}: 3 x (model px, u, v); {@code cutouts}: image per triangle, null = opaque. */
    private static void collect(NodeModel node, Function<MaterialModelV2, ResourceLocation> texture, Images images,
                                List<float[]> triangles, List<BufferedImage> cutouts) {
        Matrix4f global = new Matrix4f().scaling(-16, -16, 16).mul(new Matrix4f().set(node.computeGlobalTransform(null)));
        Vector3f p = new Vector3f();
        for (MeshModel mesh : node.getMeshModels()) {
            for (MeshPrimitiveModel primitive : mesh.getMeshPrimitiveModels()) {
                BufferedImage cutout = null;
                if (primitive.getMaterialModel() instanceof MaterialModelV2 m) {
                    if (m.getAlphaMode() == MaterialModelV2.AlphaMode.BLEND) {
                        continue;
                    }
                    if (m.getAlphaMode() == MaterialModelV2.AlphaMode.MASK) {
                        ResourceLocation location = texture.apply(m);
                        try {
                            cutout = location == null ? null : images.read(location);
                        } catch (IOException e) {
                            GemRender.LOGGER.warn("Skin cover: {} unreadable, material covers nothing", location, e);
                        }
                        if (cutout == null) {
                            continue;
                        }
                    }
                }
                if (primitive.getMode() != GltfConstants.GL_TRIANGLES) {
                    continue;
                }
                AccessorFloatData pos = AccessorDatas.createFloat(primitive.getAttributes().get("POSITION"));
                AccessorFloatData uv = cutout == null ? null
                        : AccessorDatas.createFloat(primitive.getAttributes().get("TEXCOORD_0"));
                int[] index = RigSlicer.indices(primitive, primitive.getAttributes().get("POSITION").getCount());
                for (int t = 0; t < index.length; t += 3) {
                    float[] tri = new float[15];
                    for (int k = 0; k < 3; k++) {
                        int v = index[t + k];
                        global.transformPosition(p.set(pos.get(v, 0), pos.get(v, 1), pos.get(v, 2)));
                        tri[k * 5] = p.x;
                        tri[k * 5 + 1] = p.y;
                        tri[k * 5 + 2] = p.z;
                        if (uv != null) {
                            tri[k * 5 + 3] = uv.get(v, 0);
                            tri[k * 5 + 4] = uv.get(v, 1);
                        }
                    }
                    triangles.add(tri);
                    cutouts.add(cutout);
                }
            }
        }
        for (NodeModel child : node.getChildren()) {
            collect(child, texture, images, triangles, cutouts);
        }
    }

    private void cast(String part, List<float[]> triangles, List<BufferedImage> cutouts) {
        if (triangles.isEmpty()) {
            return;
        }
        for (int slim = 0; slim < 2; slim++) {
            for (Box b : boxes(slim == 1)) {
                if (!b.part.equals(part)) {
                    continue;
                }
                int w = b.w, h = Box.H, d = Box.D;
                float x0 = b.x, x1 = x0 + w, y0 = b.y, y1 = y0 + h, z0 = -d / 2F, z1 = d / 2F;
                // (origin texel centre), u step, v step, normal axis + sign: vanilla cube layout
                face(slim, b.u, b.v + d, d, h, x0, y0, z1, 2, -1, 1, 0, -1, triangles, cutouts);
                face(slim, b.u + d, b.v + d, w, h, x0, y0, z0, 0, 1, 1, 2, -1, triangles, cutouts);
                face(slim, b.u + d + w, b.v + d, d, h, x1, y0, z0, 2, 1, 1, 0, 1, triangles, cutouts);
                face(slim, b.u + 2 * d + w, b.v + d, w, h, x1, y0, z1, 0, -1, 1, 2, 1, triangles, cutouts);
                face(slim, b.u + d, b.v, w, d, x0, y0, z1, 0, 1, -2, 1, -1, triangles, cutouts);
                face(slim, b.u + d + w, b.v, w, d, x0, y1, z1, 0, 1, -2, 1, 1, triangles, cutouts);
            }
        }
    }

    /**
     * Face of {@code w x h} texels at (u, v), corner (x, y, z): u runs along axis {@code uAxis} by {@code uSign}, v down
     * ({@code vAxis} 1) or frontwards (-2).
     */
    private void face(int slim, int u, int v, int w, int h, float x, float y, float z, int uAxis, int uSign, int vAxis,
                      int axis, int sign, List<float[]> triangles, List<BufferedImage> cutouts) {
        float[] o = new float[3];
        for (int j = 0; j < h; j++) {
            for (int i = 0; i < w; i++) {
                o[0] = x;
                o[1] = y;
                o[2] = z;
                o[uAxis] += uSign * (i + 0.5F);
                o[Math.abs(vAxis)] += Math.signum(vAxis) * (j + 0.5F);
                float t = distance(o, axis, sign, triangles, cutouts);
                if (t <= FAR) {
                    over[slim][v + j] |= 1L << u + i;
                    if (t <= NEAR) {
                        near[slim][v + j] |= 1L << u + i;
                    }
                }
            }
        }
    }

    /** Nearest opaque hit from {@code o} along {@code sign} x {@code axis}, px; none => +inf. */
    private static float distance(float[] o, int axis, int sign, List<float[]> triangles, List<BufferedImage> cutouts) {
        int a = (axis + 1) % 3, b = (axis + 2) % 3;
        float best = Float.POSITIVE_INFINITY;
        for (int k = 0; k < triangles.size(); k++) {
            float[] t = triangles.get(k);
            float ax = t[a] - o[a], ay = t[b] - o[b], bx = t[5 + a] - o[a], by = t[5 + b] - o[b];
            float cx = t[10 + a] - o[a], cy = t[10 + b] - o[b];
            float wa = bx * cy - by * cx, wb = cx * ay - cy * ax, wc = ax * by - ay * bx;
            float area = wa + wb + wc;
            if (Math.abs(area) < 1e-6F || wa * area < 0 || wb * area < 0 || wc * area < 0) {
                continue;
            }
            wa /= area;
            wb /= area;
            wc /= area;
            float hit = sign * (wa * t[axis] + wb * t[5 + axis] + wc * t[10 + axis] - o[axis]);
            if (hit < -INSIDE || hit >= best) {
                continue;
            }
            BufferedImage image = cutouts.get(k);
            if (image == null || opaque(image, wa * t[3] + wb * t[8] + wc * t[13], wa * t[4] + wb * t[9] + wc * t[14])) {
                best = hit;
            }
        }
        return best;
    }

    private static boolean opaque(BufferedImage image, float u, float v) {
        int x = Math.floorMod((int) Math.floor(u * image.getWidth()), image.getWidth());
        int y = Math.floorMod((int) Math.floor(v * image.getHeight()), image.getHeight());
        return image.getRGB(x, y) >>> 24 >= 128;
    }

    /**
     * Texels removable under {@code worn} together (null entries skipped), bit u of row v; null = none. Kept: the
     * outermost covered texel at every opening (cuff, collar, hole), seen at an angle.
     */
    public static long @Nullable [] hidden(boolean slim, @Nullable SkinCover... worn) {
        int s = slim ? 1 : 0;
        long[] over = new long[SIZE], near = new long[SIZE], out = new long[SIZE];
        for (SkinCover c : worn) {
            for (int v = 0; c != null && v < SIZE; v++) {
                over[v] |= c.over[s][v];
                near[v] |= c.near[s][v];
            }
        }
        boolean any = false;
        for (Box b : boxes(slim)) {
            int w = b.w, d = Box.D;
            int[][] faces = {{b.u, b.v + d, d, Box.H}, {b.u + d, b.v + d, w, Box.H}, {b.u + d + w, b.v + d, d, Box.H},
                    {b.u + 2 * d + w, b.v + d, w, Box.H}, {b.u + d, b.v, w, d}, {b.u + d + w, b.v, w, d}};
            for (int[] f : faces) {
                long face = (1L << f[2]) - 1 << f[0];
                for (int v = f[1]; v < f[1] + f[3]; v++) {
                    long all = near[v] & face;
                    for (int n = Math.max(v - 1, f[1]); n <= Math.min(v + 1, f[1] + f[3] - 1); n++) {
                        long open = ~over[n] & face;
                        all &= ~(open | open << 1 | open >>> 1);
                    }
                    out[v] |= all;
                    any |= all != 0;
                }
            }
        }
        return any ? out : null;
    }
}
