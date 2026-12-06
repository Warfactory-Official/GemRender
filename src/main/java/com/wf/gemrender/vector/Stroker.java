package com.wf.gemrender.vector;

import java.awt.BasicStroke;
import java.awt.Shape;
import java.awt.geom.FlatteningPathIterator;
import java.awt.geom.Path2D;
import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.List;

/**
 * Stroke as a union of solid pieces, every piece wound the same way (segment quads, join wedges, round
 * caps / joins): nonzero winding is then their union and nothing can cancel. Java2D's own outline
 * has overlapping loops of opposite winding at sharp joins that leave pale holes under nonzero.
 * Undashed {@link BasicStroke} only.
 */
final class Stroker {
    /** Turning angles below ~5 degrees merge into one strip. */
    private static final double SMOOTH_COS = 0.9962;

    private Stroker() {
    }

    /** Successive centreline error budgets (fractions of the half width) tried when the outline is too big. */
    static final double[] EDGE_ERRORS = {0.05, 0.15, 0.4};

    static Path2D stroke(Shape shape, BasicStroke stroke, double flatness) {
        return stroke(shape, stroke, flatness, EDGE_ERRORS[0]);
    }

    static Path2D stroke(Shape shape, BasicStroke stroke, double flatness, double edgeError) {
        Path2D.Double out = new Path2D.Double(Path2D.WIND_NON_ZERO);
        double h = stroke.getLineWidth() / 2;
        if (!(h > 0)) {
            return out;
        }
        flatness = Math.max(flatness, h * edgeError);
        List<double[]> points = new ArrayList<>();
        double[] c = new double[6];
        boolean open = false;
        for (PathIterator it = new FlatteningPathIterator(shape.getPathIterator(null), flatness, 16); !it.isDone(); it.next()) {
            switch (it.currentSegment(c)) {
                case PathIterator.SEG_MOVETO -> {
                    if (open) {
                        subpath(out, points, false, stroke, h, flatness);
                    }
                    points.clear();
                    points.add(new double[] {c[0], c[1]});
                    open = true;
                }
                case PathIterator.SEG_LINETO -> points.add(new double[] {c[0], c[1]});
                case PathIterator.SEG_CLOSE -> {
                    subpath(out, points, true, stroke, h, flatness);
                    double[] first = points.isEmpty() ? null : points.get(0);
                    points.clear();
                    if (first != null) {
                        points.add(first);
                    }
                    open = false;
                }
                default -> throw new IllegalStateException();
            }
        }
        if (open) {
            subpath(out, points, false, stroke, h, flatness);
        }
        return out;
    }

    private static void subpath(Path2D.Double out, List<double[]> raw, boolean closed, BasicStroke stroke, double h,
                                double flatness) {
        float[] dash = stroke.getDashArray();
        if (dash == null || dash.length == 0 || dash[0] <= 0 && dash.length == 1) {
            solid(out, raw, closed, stroke, h, flatness);
            return;
        }
        List<double[]> pts = new ArrayList<>(raw);
        if (closed && pts.size() > 1) {
            pts.add(pts.get(0));
        }
        double sum = 0;
        for (float d : dash) {
            sum += d;
        }
        if (!(sum > 0)) {
            solid(out, raw, closed, stroke, h, flatness);
            return;
        }
        int index = 0;
        boolean on = true;
        double phase = stroke.getDashPhase() % (sum * (dash.length % 2 == 1 ? 2 : 1));
        if (phase < 0) {
            phase += sum * (dash.length % 2 == 1 ? 2 : 1);
        }
        double left = dash[0];
        while (phase > 0) {
            double step = Math.min(phase, left);
            phase -= step;
            left -= step;
            if (left <= 1e-12) {
                index = (index + 1) % dash.length;
                on = !on;
                left = dash[index];
            }
        }
        List<double[]> piece = new ArrayList<>();
        if (on && !pts.isEmpty()) {
            piece.add(pts.get(0));
        }
        for (int i = 0; i + 1 < pts.size(); i++) {
            double[] a = pts.get(i);
            double[] b = pts.get(i + 1);
            double length = Math.hypot(b[0] - a[0], b[1] - a[1]);
            double at = 0;
            while (length - at > left) {
                at += left;
                double t = at / length;
                double[] cut = {a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
                if (on) {
                    piece.add(cut);
                    solid(out, piece, false, stroke, h, flatness);
                    piece = new ArrayList<>();
                } else {
                    piece = new ArrayList<>();
                    piece.add(cut);
                }
                on = !on;
                index = (index + 1) % dash.length;
                left = dash[index];
                if (left <= 0) {
                    left = 1e-9;
                }
            }
            left -= length - at;
            if (on) {
                piece.add(b);
            }
        }
        if (on && piece.size() > 0) {
            solid(out, piece, false, stroke, h, flatness);
        }
    }

    private static void solid(Path2D.Double out, List<double[]> raw, boolean closed, BasicStroke stroke, double h,
                              double flatness) {
        List<double[]> simplified = simplify(raw, closed, flatness);
        List<double[]> p = new ArrayList<>();
        for (double[] q : simplified) {
            if (p.isEmpty() || Math.hypot(q[0] - p.get(p.size() - 1)[0], q[1] - p.get(p.size() - 1)[1]) > 1e-9) {
                p.add(q);
            }
        }
        if (closed && p.size() > 1 && Math.hypot(p.get(0)[0] - p.get(p.size() - 1)[0], p.get(0)[1] - p.get(p.size() - 1)[1]) <= 1e-9) {
            p.remove(p.size() - 1);
        }
        int n = p.size();
        if (n == 0) {
            return;
        }
        if (n == 1) {
            if (stroke.getEndCap() == BasicStroke.CAP_ROUND) {
                disc(out, p.get(0)[0], p.get(0)[1], h);
            } else if (stroke.getEndCap() == BasicStroke.CAP_SQUARE) {
                piece(out, p.get(0)[0] - h, p.get(0)[1] - h, p.get(0)[0] + h, p.get(0)[1] - h, p.get(0)[0] + h, p.get(0)[1] + h, p.get(0)[0] - h, p.get(0)[1] + h);
            }
            return;
        }
        int segments = closed ? n : n - 1;
        double[] dx = new double[segments];
        double[] dy = new double[segments];
        for (int i = 0; i < segments; i++) {
            double[] a = p.get(i);
            double[] b = p.get((i + 1) % n);
            double len = Math.hypot(b[0] - a[0], b[1] - a[1]);
            dx[i] = (b[0] - a[0]) / len;
            dy[i] = (b[1] - a[1]) / len;
        }
        int cap = stroke.getEndCap();
        double[] len = new double[segments];
        for (int i = 0; i < segments; i++) {
            double[] a0 = p.get(i);
            double[] b0 = p.get((i + 1) % n);
            len[i] = Math.hypot(b0[0] - a0[0], b0[1] - a0[1]);
        }
        boolean[] smooth = new boolean[n];
        for (int i = closed ? 0 : 1; i < (closed ? n : n - 1); i++) {
            int prev = (i - 1 + segments) % segments;
            int next = i % segments;
            double cos = dx[prev] * dx[next] + dy[prev] * dy[next];
            double tanHalf = Math.sqrt(Math.max(0, (1 - cos) / (1 + cos)));
            smooth[i] = cos > SMOOTH_COS && h * tanHalf <= 0.5 * Math.min(len[prev], len[next]);
        }
        if (closed && n > 2) {
            smooth[0] = false;
        }
        int i = 0;
        while (i < segments) {
            int j = i;
            while (j + 1 < segments && smooth[j + 1]) {
                j++;
            }
            run(out, p, n, dx, dy, i, j, closed, cap, segments, h, smooth);
            i = j + 1;
        }
        if (!closed && cap == BasicStroke.CAP_ROUND) {
            disc(out, p.get(0)[0], p.get(0)[1], h);
            disc(out, p.get(n - 1)[0], p.get(n - 1)[1], h);
        }
        int from = closed ? 0 : 1;
        int to = closed ? n : n - 1;
        for (int v = from; v < to; v++) {
            if (smooth[v]) {
                continue;
            }
            int prev = (v - 1 + segments) % segments;
            join(out, p.get(v), dx[prev], dy[prev], dx[v % segments], dy[v % segments], stroke, h);
        }
    }

    /** Segments {@code first..last} (joined at smooth vertices) as one strip: left chain forward, right chain back. */
    private static void run(Path2D.Double out, List<double[]> p, int n, double[] dx, double[] dy, int first, int last,
                            boolean closed, int cap, int segments, double h, boolean[] smooth) {
        int count = last - first + 2;
        double[] left = new double[count * 2];
        double[] right = new double[count * 2];
        for (int k = 0; k < count; k++) {
            int v = first + k;
            double[] pt = p.get(v % n);
            double ox;
            double oy;
            if (k == 0 || k == count - 1) {
                int seg = k == 0 ? first : last;
                ox = -dy[seg] * h;
                oy = dx[seg] * h;
                if (!closed && cap == BasicStroke.CAP_SQUARE) {
                    double ex = dx[seg] * h * (k == 0 ? -1 : 1);
                    double ey = dy[seg] * h * (k == 0 ? -1 : 1);
                    if ((k == 0 && first == 0) || (k == count - 1 && last == segments - 1)) {
                        left[k * 2] = pt[0] + ox + ex;
                        left[k * 2 + 1] = pt[1] + oy + ey;
                        right[k * 2] = pt[0] - ox + ex;
                        right[k * 2 + 1] = pt[1] - oy + ey;
                        continue;
                    }
                }
            } else {
                int prev = (v - 1 + segments) % segments;
                int next = v % segments;
                double cos = dx[prev] * dx[next] + dy[prev] * dy[next];
                double scale = h / (1 + cos);
                ox = (-dy[prev] - dy[next]) * scale;
                oy = (dx[prev] + dx[next]) * scale;
            }
            left[k * 2] = pt[0] + ox;
            left[k * 2 + 1] = pt[1] + oy;
            right[k * 2] = pt[0] - ox;
            right[k * 2 + 1] = pt[1] - oy;
        }
        double[] poly = new double[count * 4];
        for (int k = 0; k < count; k++) {
            poly[k * 2] = left[k * 2];
            poly[k * 2 + 1] = left[k * 2 + 1];
            poly[(2 * count - 1 - k) * 2] = right[k * 2];
            poly[(2 * count - 1 - k) * 2 + 1] = right[k * 2 + 1];
        }
        piece(out, poly);
    }

    /** Douglas-Peucker on the flattened centreline: flattening is uniform in t, so straight stretches carry many collinear points. */
    private static List<double[]> simplify(List<double[]> pts, boolean closed, double tolerance) {
        int n = pts.size();
        if (n < 3) {
            return new ArrayList<>(pts);
        }
        boolean[] keep = new boolean[n];
        keep[0] = true;
        keep[n - 1] = true;
        java.util.ArrayDeque<int[]> stack = new java.util.ArrayDeque<>();
        stack.push(new int[] {0, n - 1});
        while (!stack.isEmpty()) {
            int[] r = stack.pop();
            double[] a = pts.get(r[0]);
            double[] b = pts.get(r[1]);
            double worst = -1;
            int at = -1;
            for (int i = r[0] + 1; i < r[1]; i++) {
                double d = java.awt.geom.Line2D.ptSegDist(a[0], a[1], b[0], b[1], pts.get(i)[0], pts.get(i)[1]);
                if (d > worst) {
                    worst = d;
                    at = i;
                }
            }
            if (worst > tolerance) {
                keep[at] = true;
                stack.push(new int[] {r[0], at});
                stack.push(new int[] {at, r[1]});
            }
        }
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            if (keep[i]) {
                out.add(pts.get(i));
            }
        }
        return out;
    }

    private static void join(Path2D.Double out, double[] v, double d0x, double d0y, double d1x, double d1y,
                             BasicStroke stroke, double h) {
        double cross = d0x * d1y - d0y * d1x;
        double dot = d0x * d1x + d0y * d1y;
        if (Math.abs(cross) < 1e-12 && dot > 0) {
            return;
        }
        int type = stroke.getLineJoin();
        if (type == BasicStroke.JOIN_ROUND) {
            disc(out, v[0], v[1], h);
            return;
        }
        double side = cross > 0 ? -1 : 1;
        double n0x = -d0y * side * h;
        double n0y = d0x * side * h;
        double n1x = -d1y * side * h;
        double n1y = d1x * side * h;
        double x0 = v[0] + n0x;
        double y0 = v[1] + n0y;
        double x1 = v[0] + n1x;
        double y1 = v[1] + n1y;
        if (type == BasicStroke.JOIN_MITER) {
            double cosTurn = dot;
            double ratio = Math.sqrt(2 / (1 + cosTurn));
            if (1 + cosTurn > 1e-9 && ratio <= stroke.getMiterLimit()) {
                double k = 1 / (1 + cosTurn);
                piece(out, v[0], v[1], x0, y0, v[0] + (n0x + n1x) * k, v[1] + (n0y + n1y) * k, x1, y1);
                return;
            }
        }
        piece(out, v[0], v[1], x0, y0, x1, y1, x1, y1);
    }

    /** Closed polygon wound with positive shoelace area whichever way the points arrive. */
    private static void piece(Path2D.Double out, double... xy) {
        int n = xy.length / 2;
        double area = 0;
        for (int i = 0; i < n; i++) {
            int j = (i + 1) % n;
            area += xy[i * 2] * xy[j * 2 + 1] - xy[j * 2] * xy[i * 2 + 1];
        }
        if (Math.abs(area) < 1e-14) {
            return;
        }
        boolean flip = area < 0;
        for (int k = 0; k < n; k++) {
            int i = flip ? n - 1 - k : k;
            if (k == 0) {
                out.moveTo(xy[i * 2], xy[i * 2 + 1]);
            } else {
                out.lineTo(xy[i * 2], xy[i * 2 + 1]);
            }
        }
        out.closePath();
    }

    /** Circle as four cubics, increasing angle: positive shoelace area like {@link #piece}. */
    private static void disc(Path2D.Double out, double cx, double cy, double r) {
        double k = 0.5522847498307936 * r;
        out.moveTo(cx + r, cy);
        out.curveTo(cx + r, cy + k, cx + k, cy + r, cx, cy + r);
        out.curveTo(cx - k, cy + r, cx - r, cy + k, cx - r, cy);
        out.curveTo(cx - r, cy - k, cx - k, cy - r, cx, cy - r);
        out.curveTo(cx + k, cy - r, cx + r, cy - k, cx + r, cy);
        out.closePath();
    }
}
