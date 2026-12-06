package com.wf.gemrender.vector;

import com.wf.gemrender.vendor.jsvg.paint.impl.TransformedPaint;
import com.wf.gemrender.vendor.jsvg.paint.impl.jdk.SVGMultipleGradientPaint;
import com.wf.gemrender.vendor.jsvg.paint.impl.jdk.SVGRadialGradientPaint;
import com.wf.gemrender.vendor.jsvg.paint.impl.MaskedPaint;
import com.wf.gemrender.vendor.jsvg.renderer.SVGRenderingHints;
import com.wf.gemrender.vendor.jsvg.renderer.output.Output;
import com.wf.gemrender.vendor.jsvg.util.ShapeUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Area;
import java.awt.geom.Path2D;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.awt.image.ImageObserver;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Records what JSVG would paint as {@link Fill}s instead of rasterising it. Filters, patterns, meshes
 * and raster images are not representable: counted in {@code skipped}.
 */
final class VectorOutput implements Output {
    static final int PALETTE = 256;

    private final List<Object> fills;
    private final double scale;
    private final double originX;
    private final double originY;
    private final Rectangle2D tile;
    private final double strokeTolerance;
    private final int[] skipped;
    private AffineTransform transform = new AffineTransform();
    private Stroke stroke = new BasicStroke();
    private Shape clip;
    private Paint paint = Color.BLACK;
    private Supplier<Paint> paintSupplier;
    private float opacity = 1;
    private final RenderingHints hints = new RenderingHints(null);

    /**
     * Recording happens in device space = document units * {@code scale}, shifted by {@code (originX, originY)};
     * output is shifted and divided back to document units. {@code tileW > 0}: only that device rectangle is wanted
     * from rasters (islands, isolated groups); shapes are recorded whole when they touch it.
     */
    VectorOutput(List<Object> fills, int[] skipped, double scale, double strokeTolerance, double originX, double originY,
                 double tileW, double tileH) {
        this.originX = originX;
        this.originY = originY;
        this.tile = tileW > 0 ? new Rectangle2D.Double(0, 0, tileW, tileH) : null;
        transform = AffineTransform.getTranslateInstance(-originX, -originY);
        this.strokeTolerance = strokeTolerance;
        this.fills = fills;
        this.skipped = skipped;
        this.scale = scale;
        hints.put(SVGRenderingHints.KEY_MASK_CLIP_RENDERING, SVGRenderingHints.VALUE_MASK_CLIP_RENDERING_ACCURACY);
    }

    private VectorOutput(VectorOutput parent) {
        fills = parent.fills;
        skipped = parent.skipped;
        scale = parent.scale;
        originX = parent.originX;
        originY = parent.originY;
        tile = parent.tile;
        strokeTolerance = parent.strokeTolerance;
        hints.putAll(parent.hints);
        transform = new AffineTransform(parent.transform);
        stroke = parent.stroke;
        clip = parent.clip != null ? new java.awt.geom.Area(parent.clip) : null;
        paint = parent.paint;
        paintSupplier = parent.paintSupplier;
        opacity = parent.opacity;
    }

    private AffineTransform deviceToDoc() {
        AffineTransform t = AffineTransform.getScaleInstance(1 / scale, 1 / scale);
        t.translate(originX, originY);
        return t;
    }

    private void emit(Shape userShape) {
        Paint p = paintSupplier != null ? paintSupplier.get() : paint;
        Fill template = resolve(p);
        Shape s = ShapeUtil.transformShape(userShape, transform);
        if (clip != null && !contains(clip, s.getBounds2D())) {
            s = ShapeUtil.intersect(clip, s, true, false);
        }
        if (template == null) {
            island(userShape, s, p);
            return;
        }
        if (tile != null && !s.getBounds2D().intersects(tile)) {
            return;
        }
        fills.add(new Fill(ShapeUtil.transformShape(s, deviceToDoc()),
                template.kind(), template.argb(), template.palette(), template.spread(), template.grad(),
                template.fx(), template.fy()));
    }

    /** A rectangular clip (the root viewport above all) that holds the shape needs no Area op, which also re-segments every curve. */
    private static boolean contains(Shape clip, Rectangle2D bounds) {
        if (clip instanceof Rectangle2D r) {
            return r.contains(bounds);
        }
        Area area = clip instanceof Area a ? a : clip instanceof Path2D ? new Area(clip) : null;
        return area != null && area.isRectangular() && area.getBounds2D().contains(bounds);
    }

    private static int segments(Shape shape) {
        int count = 0;
        for (var it = shape.getPathIterator(null); !it.isDone(); it.next()) {
            count++;
        }
        return count;
    }

    /** {@code -Dgemrender.svg.fastStrokes=true}: Java2D's outline always (cheaper on spiky strokes, leaves pale ticks at sharp joins). */
    private static final boolean FAST_STROKES = Boolean.getBoolean("gemrender.svg.fastStrokes");
    /** Own stroke up to this many times the segments of Java2D's outline; past it the outline's ticks cost less than the data. */
    private static final int OWN_STROKE_LIMIT = 4;

    private static final int MAX_ISLAND = 4096;

    /** Paint the GPU path cannot express: rasterise the filled shape at device resolution. */
    private void island(Shape userShape, Shape deviceShape, Paint p) {
        var b = deviceShape.getBounds();
        if (tile != null) {
            b = b.intersection(tile.getBounds());
        }
        if (b.isEmpty()) {
            return;
        }
        b.grow(1, 1);
        double k = Math.min(1, MAX_ISLAND / (double) Math.max(b.width, b.height));
        int w = Math.max(1, (int) Math.ceil(b.width * k));
        int h = Math.max(1, (int) Math.ceil(b.height * k));
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.scale(k, k);
            g.translate(-b.x, -b.y);
            if (clip != null) {
                g.setClip(clip);
            }
            if (tile != null) {
                g.clip(tile);
            }
            g.transform(transform);
            g.setPaint(p);
            g.fill(userShape);
        } finally {
            g.dispose();
        }
        AffineTransform toDoc = deviceToDoc();
        toDoc.translate(b.x, b.y);
        toDoc.scale(1 / k, 1 / k);
        fills.add(new Island(image, toDoc));
    }

    private void blit(Image image, AffineTransform at) {
        BufferedImage source = image instanceof BufferedImage bi ? bi : null;
        if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
            skipped[0]++;
            return;
        }
        BufferedImage copy = new BufferedImage(source.getWidth(), source.getHeight(), BufferedImage.TYPE_INT_ARGB);
        Paint p = paintSupplier != null ? paintSupplier.get() : paint;
        AffineTransform place = new AffineTransform(transform);
        place.concatenate(at);
        float alpha = Math.min(1, Math.max(0, opacity));
        MaskedPaint mask = p instanceof MaskedPaint m ? m : null;
        for (int y = 0; y < copy.getHeight(); y++) {
            for (int x = 0; x < copy.getWidth(); x++) {
                int argb = source.getRGB(x, y);
                float a = (argb >>> 24) * alpha;
                if (mask != null) {
                    int rx = x + (int) Math.round(place.getTranslateX()) - mask.maskOffset().x;
                    int ry = y + (int) Math.round(place.getTranslateY()) - mask.maskOffset().y;
                    var r = mask.maskRaster();
                    boolean in = rx >= r.getMinX() && rx < r.getMinX() + r.getWidth() && ry >= r.getMinY()
                            && ry < r.getMinY() + r.getHeight();
                    a = in ? a * r.getSample(rx, ry, mask.maskBand()) / 255f : 0;
                }
                copy.setRGB(x, y, Math.round(a) << 24 | argb & 0xFFFFFF);
            }
        }
        if (clip != null) {
            Graphics2D g = copy.createGraphics();
            g.setComposite(AlphaComposite.DstIn);
            g.setPaint(Color.WHITE);
            AffineTransform inverse;
            try {
                inverse = place.createInverse();
            } catch (NoninvertibleTransformException e) {
                g.dispose();
                return;
            }
            g.fill(inverse.createTransformedShape(clip));
            g.dispose();
        }
        if (tile != null && place.getType() <= AffineTransform.TYPE_TRANSLATION) {
            java.awt.Rectangle img = new java.awt.Rectangle((int) Math.round(place.getTranslateX()),
                    (int) Math.round(place.getTranslateY()), copy.getWidth(), copy.getHeight());
            java.awt.Rectangle want = tile.getBounds();
            want.grow(2, 2);
            java.awt.Rectangle inter = img.intersection(want);
            if (inter.isEmpty()) {
                return;
            }
            if (!inter.equals(img)) {
                BufferedImage cut = new BufferedImage(inter.width, inter.height, BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg = cut.createGraphics();
                cg.drawImage(copy, img.x - inter.x, img.y - inter.y, null);
                cg.dispose();
                copy = cut;
                place = AffineTransform.getTranslateInstance(inter.x, inter.y);
            }
        }
        AffineTransform toDoc = deviceToDoc();
        toDoc.concatenate(place);
        fills.add(new Island(copy, toDoc));
    }

    @Override
    public void fillShape(@NotNull Shape shape) {
        emit(shape);
    }

    @Override
    public void drawShape(@NotNull Shape shape) {
        Stroke s = stroke;
        if (s instanceof BasicStroke b) {
            double docPerUser = Math.sqrt(Math.abs(transform.getDeterminant())) / scale;
            double tolerance = strokeTolerance / Math.max(docPerUser, 1e-9);
            Shape java2d = null;
            Path2D own = null;
            int limit = 0;
            for (double edgeError : Stroker.EDGE_ERRORS) {
                own = Stroker.stroke(shape, b, tolerance, edgeError);
                if (java2d == null) {
                    java2d = s.createStrokedShape(shape);
                    limit = OWN_STROKE_LIMIT * segments(java2d);
                }
                if (FAST_STROKES || segments(own) <= limit) {
                    break;
                }
            }
            emit(!FAST_STROKES && segments(own) <= limit ? own : java2d);
        } else {
            emit(s.createStrokedShape(shape));
        }
    }

    private @Nullable Fill resolve(Paint p) {
        int alpha = Math.round(255 * Math.min(1, Math.max(0, opacity)));
        if (p instanceof Color c) {
            return new Fill(null, Fill.SOLID, scaleAlpha(c.getRGB(), alpha), null, 0, null, 0, 0);
        }
        AffineTransform toDoc = deviceToDoc();
        toDoc.concatenate(transform);
        while (p instanceof TransformedPaint t) {
            toDoc.concatenate(t.transform());
            p = t.paint();
        }
        Point2D origin;
        double radius = 1;
        Point2D focus;
        float[] fractions;
        Color[] colors;
        MultipleGradientPaint.CycleMethod cycle;
        if (p instanceof LinearGradientPaint l) {
            toDoc.concatenate(l.getTransform());
            origin = l.getStartPoint();
            fractions = l.getFractions();
            colors = l.getColors();
            cycle = l.getCycleMethod();
            Point2D end = l.getEndPoint();
            double dx = end.getX() - origin.getX();
            double dy = end.getY() - origin.getY();
            double len2 = dx * dx + dy * dy;
            if (len2 == 0) {
                return null;
            }
            return gradient(toDoc, fractions, colors, cycle, alpha, Fill.LINEAR, origin, dx / len2, dy / len2, origin);
        } else if (p instanceof RadialGradientPaint r) {
            toDoc.concatenate(r.getTransform());
            origin = r.getCenterPoint();
            radius = r.getRadius();
            fractions = r.getFractions();
            colors = r.getColors();
            cycle = r.getCycleMethod();
            focus = r.getFocusPoint();
        } else if (p instanceof SVGRadialGradientPaint r) {
            toDoc.concatenate(r.gradientTransform());
            origin = r.center();
            radius = r.radius();
            fractions = r.fractions();
            colors = r.colors();
            cycle = r.cycleMethod();
            focus = r.focus();
        } else {
            return null;
        }
        if (!(radius > 0)) {
            return null;
        }
        return gradient(toDoc, fractions, colors, cycle, alpha, Fill.RADIAL, origin, 1 / radius, 0, focus);
    }

    /**
     * Linear: {@code u = ((p - origin) . (a, b))} with (a,b) = d / |d|^2. Radial: {@code u = (p.x -
     * origin.x) * a}, {@code v = (p.y - origin.y) * a}, {@code a = 1 / radius}.
     */
    private static @Nullable Fill gradient(AffineTransform toDoc, float[] fractions, Color[] colors,
                                           MultipleGradientPaint.CycleMethod cycle, int alpha, int kind,
                                           Point2D origin, double a, double b, Point2D focus) {
        AffineTransform inverse;
        try {
            inverse = toDoc.createInverse();
        } catch (NoninvertibleTransformException e) {
            return null;
        }
        double[] m = new double[6];
        inverse.getMatrix(m);
        double m00 = m[0];
        double m10 = m[1];
        double m01 = m[2];
        double m11 = m[3];
        double m02 = m[4];
        double m12 = m[5];
        double ox = origin.getX();
        double oy = origin.getY();
        double[] grad = new double[6];
        if (kind == Fill.LINEAR) {
            grad[0] = a * m00 + b * m10;
            grad[1] = a * m01 + b * m11;
            grad[2] = a * (m02 - ox) + b * (m12 - oy);
        } else {
            grad[0] = a * m00;
            grad[1] = a * m01;
            grad[2] = a * (m02 - ox);
            grad[3] = a * m10;
            grad[4] = a * m11;
            grad[5] = a * (m12 - oy);
        }
        int spread = switch (cycle) {
            case NO_CYCLE -> 0;
            case REFLECT -> 1;
            case REPEAT -> 2;
        };
        return new Fill(null, kind, alpha << 24 | 0xFFFFFF, sample(fractions, colors), spread, grad,
                (focus.getX() - ox) * a, (focus.getY() - oy) * a);
    }

    static int[] sample(float[] fractions, Color[] colors) {
        int[] out = new int[PALETTE];
        int stop = 0;
        for (int i = 0; i < PALETTE; i++) {
            float t = i / (float) (PALETTE - 1);
            while (stop + 1 < fractions.length - 1 && t > fractions[stop + 1]) {
                stop++;
            }
            int next = Math.min(stop + 1, colors.length - 1);
            float span = fractions[next] - fractions[stop];
            float f = span <= 0 ? (t >= fractions[next] ? 1 : 0) : Math.min(1, Math.max(0, (t - fractions[stop]) / span));
            if (t <= fractions[0]) {
                out[i] = colors[0].getRGB();
            } else if (t >= fractions[fractions.length - 1]) {
                out[i] = colors[colors.length - 1].getRGB();
            } else {
                out[i] = lerp(colors[stop].getRGB(), colors[next].getRGB(), f);
            }
        }
        return out;
    }

    private static int lerp(int c0, int c1, float f) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = c0 >>> shift & 0xFF;
            int b = c1 >>> shift & 0xFF;
            out |= Math.round(a + (b - a) * f) << shift;
        }
        return out;
    }

    static int scaleAlpha(int argb, int alpha) {
        return (argb >>> 24) * alpha / 255 << 24 | argb & 0xFFFFFF;
    }

    @Override
    public void drawImage(@NotNull BufferedImage image) {
        blit(image, new AffineTransform());
    }

    @Override
    public void drawImage(@NotNull Image image, @Nullable ImageObserver observer) {
        blit(image, new AffineTransform());
    }

    @Override
    public void drawImage(@NotNull Image image, @NotNull AffineTransform at, @Nullable ImageObserver observer) {
        blit(image, at);
    }

    @Override
    public void setPaint(@NotNull Paint paint) {
        this.paint = paint;
        this.paintSupplier = null;
    }

    @Override
    public void setPaint(@NotNull Supplier<Paint> paintProvider) {
        this.paintSupplier = paintProvider;
    }

    @Override
    public void setStroke(@NotNull Stroke stroke) {
        this.stroke = stroke;
    }

    @Override
    public @NotNull Stroke stroke() {
        return stroke;
    }

    @Override
    public void applyClip(@NotNull Shape clipShape) {
        Shape s = ShapeUtil.transformShape(clipShape, transform);
        clip = clip != null ? ShapeUtil.intersect(clip, s, true, false) : s;
    }

    @Override
    public void setClip(@Nullable Shape shape) {
        clip = shape != null ? ShapeUtil.transformShape(shape, transform) : null;
    }

    @Override
    public Optional<Float> contextFontSize() {
        return Optional.empty();
    }

    @Override
    public @NotNull Output createChild() {
        return new VectorOutput(this);
    }

    @Override
    public void dispose() {
    }

    @Override
    public void debugPaint(@NotNull Consumer<Graphics2D> painter) {
    }

    @Override
    public @NotNull Rectangle2D clipBounds() {
        float big = Float.MAX_VALUE / 4;
        Rectangle2D device = clip != null ? clip.getBounds2D() : new Rectangle2D.Float(-big, -big, 2 * big, 2 * big);
        if (tile != null) {
            device = device.createIntersection(tile);
            if (device.isEmpty()) {
                return new Rectangle2D.Float();
            }
        }
        try {
            return transform.createInverse().createTransformedShape(device).getBounds2D();
        } catch (NoninvertibleTransformException e) {
            return device;
        }
    }

    @Override
    public @Nullable RenderingHints renderingHints() {
        return hints;
    }

    @Override
    public @Nullable Object renderingHint(RenderingHints.@NotNull Key key) {
        return hints.get(key);
    }

    @Override
    public void setRenderingHint(RenderingHints.@NotNull Key key, @Nullable Object value) {
        hints.put(key, value);
    }

    @Override
    public @NotNull AffineTransform transform() {
        return new AffineTransform(transform);
    }

    @Override
    public void setTransform(@NotNull AffineTransform t) {
        transform = new AffineTransform(t);
    }

    @Override
    public void applyTransform(@NotNull AffineTransform t) {
        transform.concatenate(t);
    }

    @Override
    public void rotate(double angle) {
        transform.rotate(angle);
    }

    @Override
    public void scale(double sx, double sy) {
        transform.scale(sx, sy);
    }

    @Override
    public void translate(double dx, double dy) {
        transform.translate(dx, dy);
    }

    @Override
    public float currentOpacity() {
        return opacity;
    }

    @Override
    public void applyOpacity(float o) {
        opacity *= o;
    }

    @Override
    public @NotNull SafeState safeState() {
        Stroke oldStroke = stroke;
        AffineTransform oldTransform = new AffineTransform(transform);
        Shape oldClip = clip != null ? new java.awt.geom.Area(clip) : null;
        Paint oldPaint = paint;
        Supplier<Paint> oldSupplier = paintSupplier;
        float oldOpacity = opacity;
        return () -> {
            stroke = oldStroke;
            transform = oldTransform;
            clip = oldClip;
            paint = oldPaint;
            paintSupplier = oldSupplier;
            opacity = oldOpacity;
        };
    }

    @Override
    public boolean isolatesOpacityGroups() {
        return true;
    }

    @Override
    public boolean isolatesClipPaths() {
        return false;
    }

    @Override
    public boolean supportsFilters() {
        return true;
    }

    @Override
    public boolean supportsColors() {
        return false;
    }

    @Override
    public boolean isSoftClippingEnabled() {
        return false;
    }
}
