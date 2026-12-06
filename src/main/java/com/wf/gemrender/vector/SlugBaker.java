package com.wf.gemrender.vector;

import java.awt.Shape;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/** Fills -> {@link SlugData}: outlines as quadratic Beziers, banded per Lengyel's Slug layout. */
final class SlugBaker {
    private static final int MAX_BANDS = 1024;
    private static final int MAX_TEXELS = 1 << 25;

    private float[] texels = new float[4 * 4096];
    private int count;

    private SlugBaker() {
    }

    /** {@code tolerance}: cubic -> quadratic error bound in document units. */
    static SlugData bake(List<Object> items, double tolerance, double extent, float islandScale, float[] docRect) {
        SlugBaker b = new SlugBaker();
        int rows = 0;
        for (Object o : items) {
            if (o instanceof Fill f && f.kind() != Fill.SOLID) {
                rows++;
            }
        }
        b.reserve(rows * SlugData.PALETTE);
        int[] rowOf = new int[items.size()];
        int row = 0;
        for (int i = 0; i < items.size(); i++) {
            rowOf[i] = -1;
            if (!(items.get(i) instanceof Fill f) || f.kind() == Fill.SOLID) {
                continue;
            }
            rowOf[i] = row++;
            for (int argb : f.palette()) {
                b.put((argb >>> 16 & 0xFF) / 255f, (argb >>> 8 & 0xFF) / 255f, (argb & 0xFF) / 255f, (argb >>> 24) / 255f);
            }
        }
        List<SlugData.Item> out = new ArrayList<>();
        List<java.awt.image.BufferedImage> images = new ArrayList<>();
        double eps = extent / 16384;
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) instanceof Island island) {
                int w = island.image().getWidth();
                int h = island.image().getHeight();
                double[] pts = {0, 0, 0, h, w, h, w, 0};
                island.toDoc().transform(pts, 0, pts, 0, 4);
                float[] quad = new float[8];
                for (int k = 0; k < 8; k++) {
                    quad[k] = (float) pts[k];
                }
                out.add(new SlugData.Item(0, 0, 0, 0, 0, 0xFFFFFFFF, images.size(), quad));
                images.add(island.image());
                continue;
            }
            Fill f = (Fill) items.get(i);
            float[] curves = curves(f.shape(), tolerance);
            if (curves.length == 0) {
                continue;
            }
            var bounds = f.shape().getBounds2D();
            float unit = (float) (1 / extent);
            for (int k = 0; k < curves.length; k++) {
                curves[k] *= unit;
            }
            int base = b.shape(f, rowOf[i], curves, eps / extent, unit);
            if (base < 0) {
                continue;
            }
            out.add(new SlugData.Item((float) bounds.getMinX(), (float) bounds.getMinY(),
                    (float) bounds.getMaxX(), (float) bounds.getMaxY(), base, f.argb(), -1, null));
        }
        return new SlugData(b.texels, b.count, out.toArray(SlugData.Item[]::new),
                images.toArray(java.awt.image.BufferedImage[]::new), islandScale, docRect);
    }

    private void put(float a, float b, float c, float d) {
        if (count * 4 + 4 > texels.length) {
            texels = Arrays.copyOf(texels, texels.length * 2);
        }
        int at = count++ * 4;
        texels[at] = a;
        texels[at + 1] = b;
        texels[at + 2] = c;
        texels[at + 3] = d;
    }

    private void reserve(int n) {
        while (count * 4 + n * 4 > texels.length) {
            texels = Arrays.copyOf(texels, texels.length * 2);
        }
    }

    /** Appends the record; returns its base, or -1 when the texture would overflow. */
    private int shape(Fill fill, int row, float[] c, double eps, float unit) {
        int n = c.length / 6;
        double minX = Double.MAX_VALUE;
        double minY = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double maxY = -Double.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) {
                minX = Math.min(minX, c[i * 6 + k * 2]);
                maxX = Math.max(maxX, c[i * 6 + k * 2]);
                minY = Math.min(minY, c[i * 6 + k * 2 + 1]);
                maxY = Math.max(maxY, c[i * 6 + k * 2 + 1]);
            }
        }
        double w = Math.max(maxX - minX, 1e-4);
        double h = Math.max(maxY - minY, 1e-4);
        int bands = Math.max(1, Math.min(MAX_BANDS, (int) Math.ceil(n / 6.0)));
        int nv = bands;
        int nh = bands;

        Integer[] byX = new Integer[n];
        Integer[] byY = new Integer[n];
        for (int i = 0; i < n; i++) {
            byX[i] = i;
            byY[i] = i;
        }
        Arrays.sort(byX, Comparator.comparingDouble((Integer i) -> -maxOf(c, i, 0)));
        Arrays.sort(byY, Comparator.comparingDouble((Integer i) -> -maxOf(c, i, 1)));

        List<int[]> lists = new ArrayList<>();
        int listTexels = 0;
        for (int axis = 0; axis < 2; axis++) {
            int bandCount = axis == 0 ? nh : nv;
            double lo0 = axis == 0 ? minY : minX;
            double step = (axis == 0 ? h : w) / bandCount;
            Integer[] order = axis == 0 ? byX : byY;
            for (int k = 0; k < bandCount; k++) {
                double lo = lo0 + k * step - eps;
                double hi = lo0 + (k + 1) * step + eps;
                int[] members = new int[n];
                int m = 0;
                for (int idx : order) {
                    int coord = axis == 0 ? 1 : 0;
                    if (flat(c, idx, coord)) {
                        continue;
                    }
                    if (minOf(c, idx, coord) <= hi && maxOf(c, idx, coord) >= lo) {
                        members[m++] = idx;
                    }
                }
                lists.add(Arrays.copyOf(members, m));
                listTexels += m;
            }
        }
        int headers = nh + nv;
        int total = 5 + headers + listTexels * 2;
        if (count + total > MAX_TEXELS) {
            return -1;
        }
        int base = count;
        int bandBase = base + 5;
        double sx = nv / w;
        double sy = nh / h;
        double[] g = fill.grad();
        put((float) sx, (float) sy, (float) (-minX * sx), (float) (-minY * sy));
        put(nv - 1, nh - 1, bandBase >> SlugData.WIDTH_LOG, bandBase & (SlugData.WIDTH - 1));
        double[] gg = g != null ? g : new double[6];
        boolean evenOdd = fill.shape().getPathIterator(null).getWindingRule() == PathIterator.WIND_EVEN_ODD;
        put((float) gg[0], (float) gg[1], (float) gg[2], row);
        put((float) gg[3], (float) gg[4], (float) gg[5],
                fill.spread() + (fill.kind() == Fill.RADIAL ? 4 : 0) + (evenOdd ? 8 : 0));
        put((float) fill.fx(), (float) fill.fy(), unit, 0);
        int offset = headers;
        for (int[] list : lists) {
            put(list.length, offset >> SlugData.WIDTH_LOG, offset & (SlugData.WIDTH - 1), 0);
            offset += list.length * 2;
        }
        for (int[] list : lists) {
            for (int idx : list) {
                put(c[idx * 6], c[idx * 6 + 1], c[idx * 6 + 2], c[idx * 6 + 3]);
                put(c[idx * 6 + 4], c[idx * 6 + 5], 0, 0);
            }
        }
        return base;
    }

    private static double minOf(float[] c, int i, int axis) {
        return Math.min(c[i * 6 + axis], Math.min(c[i * 6 + 2 + axis], c[i * 6 + 4 + axis]));
    }

    private static double maxOf(float[] c, int i, int axis) {
        return Math.max(c[i * 6 + axis], Math.max(c[i * 6 + 2 + axis], c[i * 6 + 4 + axis]));
    }

    private static boolean flat(float[] c, int i, int axis) {
        return c[i * 6 + axis] == c[i * 6 + 2 + axis] && c[i * 6 + axis] == c[i * 6 + 4 + axis];
    }

    /** Sextuples (x1 y1 x2 y2 x3 y3); subpaths closed implicitly, lines as (p1, p2, p2), cubics split. */
    static float[] curves(Shape shape, double tolerance) {
        float[] out = new float[256];
        int n = 0;
        double[] s = new double[6];
        double sx = 0;
        double sy = 0;
        double cx = 0;
        double cy = 0;
        boolean open = false;
        for (PathIterator it = shape.getPathIterator(null); !it.isDone(); it.next()) {
            int type = it.currentSegment(s);
            if (type == PathIterator.SEG_MOVETO && open) {
                double[] l = line(new double[6], cx, cy, sx, sy);
                if (l != null) {
                    out = add(out, n, l);
                    n += 6;
                }
            }
            switch (type) {
                case PathIterator.SEG_MOVETO -> {
                    sx = cx = s[0];
                    sy = cy = s[1];
                    open = true;
                }
                case PathIterator.SEG_LINETO -> {
                    double[] l = line(new double[6], cx, cy, s[0], s[1]);
                    if (l != null) {
                        out = add(out, n, l);
                        n += 6;
                    }
                    cx = s[0];
                    cy = s[1];
                }
                case PathIterator.SEG_QUADTO -> {
                    out = add(out, n, new double[] {cx, cy, s[0], s[1], s[2], s[3]});
                    n += 6;
                    cx = s[2];
                    cy = s[3];
                }
                case PathIterator.SEG_CUBICTO -> {
                    double dx = s[4] - 3 * s[2] + 3 * s[0] - cx;
                    double dy = s[5] - 3 * s[3] + 3 * s[1] - cy;
                    double err = Math.sqrt(3) / 36 * Math.hypot(dx, dy);
                    int pieces = (int) Math.max(1, Math.min(32, Math.ceil(Math.cbrt(err / tolerance))));
                    for (int i = 0; i < pieces; i++) {
                        double t0 = i / (double) pieces;
                        double t1 = (i + 1) / (double) pieces;
                        double[] a = cubic(cx, cy, s, t0);
                        double[] b = cubic(cx, cy, s, t1);
                        double[] da = deriv(cx, cy, s, t0);
                        double[] db = deriv(cx, cy, s, t1);
                        double k = (t1 - t0) / 3;
                        double c1x = a[0] + k * da[0];
                        double c1y = a[1] + k * da[1];
                        double c2x = b[0] - k * db[0];
                        double c2y = b[1] - k * db[1];
                        out = add(out, n, new double[] {a[0], a[1], (3 * (c1x + c2x) - (a[0] + b[0])) / 4,
                                (3 * (c1y + c2y) - (a[1] + b[1])) / 4, b[0], b[1]});
                        n += 6;
                    }
                    cx = s[4];
                    cy = s[5];
                }
                case PathIterator.SEG_CLOSE -> {
                    double[] l = line(new double[6], cx, cy, sx, sy);
                    if (l != null) {
                        out = add(out, n, l);
                        n += 6;
                    }
                    cx = sx;
                    cy = sy;
                    open = false;
                }
                default -> throw new IllegalStateException();
            }
        }
        if (open) {
            double[] l = line(new double[6], cx, cy, sx, sy);
            if (l != null) {
                out = add(out, n, l);
                n += 6;
            }
        }
        return Arrays.copyOf(out, n);
    }

    private static double[] line(double[] into, double x0, double y0, double x1, double y1) {
        if (x0 == x1 && y0 == y1) {
            return null;
        }
        into[0] = x0;
        into[1] = y0;
        into[2] = x1;
        into[3] = y1;
        into[4] = x1;
        into[5] = y1;
        return into;
    }

    private static double[] cubic(double x0, double y0, double[] s, double t) {
        double u = 1 - t;
        double a = u * u * u;
        double b = 3 * u * u * t;
        double c = 3 * u * t * t;
        double d = t * t * t;
        return new double[] {a * x0 + b * s[0] + c * s[2] + d * s[4], a * y0 + b * s[1] + c * s[3] + d * s[5]};
    }

    private static double[] deriv(double x0, double y0, double[] s, double t) {
        double u = 1 - t;
        double a = 3 * u * u;
        double b = 6 * u * t;
        double c = 3 * t * t;
        return new double[] {a * (s[0] - x0) + b * (s[2] - s[0]) + c * (s[4] - s[2]),
                a * (s[1] - y0) + b * (s[3] - s[1]) + c * (s[5] - s[3])};
    }

    private static float[] add(float[] out, int n, double[] v) {
        if (n + 6 > out.length) {
            out = Arrays.copyOf(out, out.length * 2);
        }
        for (int i = 0; i < 6; i++) {
            out[n + i] = (float) v[i];
        }
        return out;
    }
}
