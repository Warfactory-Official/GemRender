package com.wf.gemrender.vector;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.wf.gemrender.Ids;
import com.wf.gemrender.vendor.jsvg.view.ViewBox;

class VectorMeshTest {
	static final String SVG = """
			<svg xmlns="http://www.w3.org/2000/svg" xmlns:xlink="http://www.w3.org/1999/xlink" width="100" height="100" viewBox="0 0 100 100">
			  <defs>
			    <linearGradient id="g" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#f00"/><stop offset="1" stop-color="#00f"/></linearGradient>
			    <clipPath id="c"><rect x="0" y="60" width="100" height="40"/></clipPath>
			  </defs>
			  <rect x="5" y="5" width="40" height="40" fill="#0f0"/>
			  <path d="M55 5 h40 v40 h-40 z M65 15 v20 h20 v-20 z" fill="#888" fill-rule="evenodd"/>
			  <circle cx="30" cy="80" r="15" fill="url(#g)"/>
			  <circle cx="75" cy="75" r="20" fill="none" stroke="#000" stroke-width="6" clip-path="url(#c)"/>
			</svg>
			""";

	private static SvgImage image() throws Exception {
		return SvgImage.parse(Ids.of("gemrender", "test.svg"),
				new ByteArrayInputStream(SVG.getBytes(StandardCharsets.UTF_8)));
	}

	/** Winding at (x, y) from the horizontal band's curve list only: proves membership and curve data. */
	private static boolean inside(SlugData d, SlugData.Item shape, double x, double y) {
		int base = shape.base();
		double unit = d.texel(base + 4, 2);
		x *= unit;
		y *= unit;
		int bandMaxX = (int) d.texel(base + 1, 0);
		int bandMaxY = (int) d.texel(base + 1, 1);
		int bandBase = d.index(base + 1, 2);
		boolean evenOdd = d.texel(base + 3, 3) > 7.5f;
		int band = (int) Math.max(0, Math.min(bandMaxY, Math.floor(y * d.texel(base, 1) + d.texel(base, 3))));
		int count = (int) d.texel(bandBase + band, 0);
		int list = bandBase + d.index(bandBase + band, 1);
		int winding = 0;
		for (int k = 0; k < count; k++) {
			int c = list + k * 2;
			double y1 = d.texel(c, 1);
			double y2 = d.texel(c, 3);
			double y3 = d.texel(c + 1, 1);
			double a = y1 - 2 * y2 + y3;
			double b = 2 * (y2 - y1);
			double cc = y1 - y;
			double[] roots;
			if (Math.abs(a) < 1e-12) {
				roots = Math.abs(b) < 1e-12 ? new double[0] : new double[] {-cc / b};
			} else {
				double disc = b * b - 4 * a * cc;
				roots = disc < 0 ? new double[0]
						: new double[] {(-b - Math.sqrt(disc)) / (2 * a), (-b + Math.sqrt(disc)) / (2 * a)};
			}
			for (double t : roots) {
				if (t < 0 || t >= 1) {
					continue;
				}
				double u = 1 - t;
				double cx = u * u * d.texel(c, 0) + 2 * t * u * d.texel(c, 2) + t * t * d.texel(c + 1, 0);
				if (cx > x) {
					winding += 2 * a * t + b > 0 ? 1 : -1;
				}
			}
		}
		return evenOdd ? (winding & 1) != 0 : winding != 0;
	}

	private static boolean covered(SlugData d, double x, double y) {
		for (SlugData.Item s : d.shapes()) {
			if (x >= s.x0() && x <= s.x1() && y >= s.y0() && y <= s.y1() && inside(d, s, x, y)) {
				return true;
			}
		}
		return false;
	}

	@Test
	@DisplayName("band-limited winding matches JSVG's own raster away from edges")
	void interiorMatchesRaster() throws Exception {
		SvgImage image = image();
		SlugData data = image.bakeNow();
		assertThat(data.shapes()).hasSize(4);
		assertThat(image.skipped()).isZero();
		int base = data.shapes()[2].base();
		double u0 = data.texel(base + 2, 0) * 20 + data.texel(base + 2, 1) * 80 + data.texel(base + 2, 2);
		double u1 = data.texel(base + 2, 0) * 40 + data.texel(base + 2, 1) * 80 + data.texel(base + 2, 2);
		assertThat(u0).isCloseTo(1 / 6.0, org.assertj.core.data.Offset.offset(0.02));
		assertThat(u1).isCloseTo(5 / 6.0, org.assertj.core.data.Offset.offset(0.02));
		assertThat(data.texel(base + 2, 3)).isZero();

		BufferedImage raster = new BufferedImage(400, 400, BufferedImage.TYPE_INT_ARGB);
		var g = raster.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		image.rasteriseInto(g, 400, 400);
		g.dispose();

		int checked = 0;
		int wrong = 0;
		for (int py = 0; py < 400; py += 2) {
			for (int px = 0; px < 400; px += 2) {
				int alpha = raster.getRGB(px, py) >>> 24;
				if (alpha != 0 && alpha != 255) {
					continue;
				}
				if (alpha == 255 && neighbourDiffers(raster, px, py)) {
					continue;
				}
				boolean inside = covered(data, (px + 0.5) / 4, (py + 0.5) / 4);
				checked++;
				if (inside != (alpha == 255)) {
					wrong++;
				}
			}
		}
		assertThat(checked).isGreaterThan(5000);
		assertThat(wrong / (double) checked).isLessThan(0.01);
	}

	private static boolean neighbourDiffers(BufferedImage img, int x, int y) {
		int c = img.getRGB(x, y);
		for (int dy = -2; dy <= 2; dy++) {
			for (int dx = -2; dx <= 2; dx++) {
				int nx = x + dx;
				int ny = y + dy;
				if (nx >= 0 && ny >= 0 && nx < img.getWidth() && ny < img.getHeight() && img.getRGB(nx, ny) != c) {
					return true;
				}
			}
		}
		return false;
	}

	@Test
	@DisplayName("gradient palette runs from first to last stop")
	void gradientPalette() {
		int[] palette = VectorOutput.sample(new float[] {0, 1}, new Color[] {Color.RED, Color.BLUE});
		assertThat(palette[0]).isEqualTo(Color.RED.getRGB());
		assertThat(palette[255]).isEqualTo(Color.BLUE.getRGB());
	}

	private static SvgImage parse(String body) throws Exception {
		String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"100\" height=\"100\" viewBox=\"0 0 100 100\">" + body + "</svg>";
		return SvgImage.parse(Ids.of("gemrender", "t.svg"), new ByteArrayInputStream(svg.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	@DisplayName("SVG text bakes as outline fills")
	void textIsFilled() throws Exception {
		SvgImage image = parse("<text x=\"5\" y=\"50\" font-size=\"40\" fill=\"#fff\">Hi</text>");
		SlugData data = image.bakeNow();
		System.out.println("text shapes=" + data.shapes().length + " skipped=" + image.skipped());
		assertThat(data.shapes()).isNotEmpty();
	}

	@Test
	@DisplayName("filter, mask and pattern become raster islands that match JSVG")
	void islands() throws Exception {
		SvgImage image = parse("<defs><filter id=\"f\"><feGaussianBlur stdDeviation=\"2\"/></filter>"
				+ "<mask id=\"m\"><rect width=\"50\" height=\"100\" fill=\"#fff\"/></mask>"
				+ "<pattern id=\"p\" width=\"10\" height=\"10\" patternUnits=\"userSpaceOnUse\"><rect width=\"5\" height=\"5\"/></pattern></defs>"
				+ "<rect x=\"10\" y=\"5\" width=\"80\" height=\"20\" filter=\"url(#f)\"/><rect y=\"35\" width=\"90\" height=\"20\" mask=\"url(#m)\"/>"
				+ "<rect y=\"70\" width=\"90\" height=\"20\" fill=\"url(#p)\"/>");
		SlugData data = image.bakeNow();
		assertThat(image.skipped()).isZero();
		var islands = java.util.Arrays.stream(data.items()).filter(SlugData.Item::isIsland).toList();
		assertThat(islands).hasSize(3);
		assertThat(alphaAt(data, islands.get(0), 50, 15)).isGreaterThan(200);
		assertThat(alphaAt(data, islands.get(0), 50, 2)).isLessThan(60);
		assertThat(alphaAt(data, islands.get(1), 25, 45)).isGreaterThan(200);
		assertThat(alphaAt(data, islands.get(1), 75, 45)).isZero();
		assertThat(alphaAt(data, islands.get(2), 2, 72)).isGreaterThan(200);
		assertThat(alphaAt(data, islands.get(2), 7, 72)).isZero();
	}

	/** Alpha of the island at a document-space point, via its quad (axis-aligned). */
	private static int alphaAt(SlugData data, SlugData.Item item, double x, double y) {
		float[] q = item.quad();
		var image = data.image(item.island());
		double u = (x - q[0]) / (q[4] - q[0]);
		double v = (y - q[1]) / (q[5] - q[1]);
		int px = (int) Math.floor(u * image.getWidth());
		int py = (int) Math.floor(v * image.getHeight());
		if (px < 0 || py < 0 || px >= image.getWidth() || py >= image.getHeight()) {
			return 0;
		}
		return image.getRGB(px, py) >>> 24;
	}

	@Test
	@DisplayName("group opacity is applied once to the group, not per child")
	void groupOpacity() throws Exception {
		SvgImage image = parse("<g opacity=\"0.5\"><rect width=\"60\" height=\"60\" fill=\"#f00\"/><rect x=\"30\" y=\"30\" width=\"60\" height=\"60\" fill=\"#00f\"/></g>");
		SlugData data = image.bakeNow();
		assertThat(data.items()).hasSize(1);
		var island = data.items()[0];
		assertThat(island.isIsland()).isTrue();
		assertThat(alphaAt(data, island, 15, 15)).isBetween(120, 136);
		assertThat(alphaAt(data, island, 45, 45)).isBetween(120, 136);
		assertThat(alphaAt(data, island, 75, 75)).isBetween(120, 136);
	}

	@Test
	@DisplayName("bake cache round-trips shapes, islands and palettes")
	void cacheRoundTrip() throws Exception {
		SvgImage image = parse("<defs><linearGradient id=\"g\"><stop offset=\"0\" stop-color=\"#f00\"/><stop offset=\"1\" stop-color=\"#00f\"/></linearGradient>"
				+ "<filter id=\"f\"><feGaussianBlur stdDeviation=\"1\"/></filter></defs>"
				+ "<circle cx=\"30\" cy=\"30\" r=\"20\" fill=\"url(#g)\"/><rect x=\"50\" y=\"50\" width=\"40\" height=\"40\" filter=\"url(#f)\"/>");
		SlugData data = image.bakeNow();
		java.nio.file.Path file = java.nio.file.Files.createTempFile("svgcache", ".slug");
		SvgBakeCache.write(file, data, 3);
		int[] skipped = new int[1];
		SlugData back = SvgBakeCache.read(file, skipped);
		java.nio.file.Files.delete(file);
		assertThat(back).isNotNull();
		assertThat(skipped[0]).isEqualTo(3);
		assertThat(back.texelCount()).isEqualTo(data.texelCount());
		for (int i = 0; i < data.texelCount(); i++) {
			for (int c = 0; c < 4; c++) {
				assertThat(back.texel(i, c)).isEqualTo(data.texel(i, c));
			}
		}
		assertThat(back.items()).hasSameSizeAs(data.items());
		for (int i = 0; i < data.items().length; i++) {
			assertThat(back.items()[i].island()).isEqualTo(data.items()[i].island());
			assertThat(back.items()[i].base()).isEqualTo(data.items()[i].base());
		}
		assertThat(back.imageCount()).isEqualTo(data.imageCount());
		assertThat(back.image(0).getRGB(5, 5)).isEqualTo(data.image(0).getRGB(5, 5));
	}

	static String denseSvg() {
		StringBuilder d = new StringBuilder();
		int n = 1500;
		for (int i = 0; i < n; i++) {
			double a = 2 * Math.PI * i / n;
			double r = 40 + 6 * Math.sin(a * 37) + 3 * Math.sin(a * 113);
			double x = 50 + r * Math.cos(a);
			double y = 50 + r * Math.sin(a);
			if (i == 0) {
				d.append(String.format(java.util.Locale.ROOT, "M%.3f %.3f", x, y));
			} else {
				double a2 = 2 * Math.PI * (i - 0.5) / n;
				double r2 = 40 + 6 * Math.sin(a2 * 37) + 3 * Math.sin(a2 * 113) + 1;
				d.append(String.format(java.util.Locale.ROOT, " Q%.3f %.3f %.3f %.3f", 50 + r2 * Math.cos(a2), 50 + r2 * Math.sin(a2), x, y));
			}
		}
		return "<path d=\"" + d + " Z\" fill=\"#c8a040\" stroke=\"#402000\" stroke-width=\"0.5\"/>";
	}

	@Test
	@DisplayName("dense outline + stroke: band-limited winding matches JSVG raster")
	void denseMatchesRaster() throws Exception {
		SvgImage image = parse(denseSvg());
		SlugData data = image.bakeNow();
		BufferedImage raster = new BufferedImage(800, 800, BufferedImage.TYPE_INT_ARGB);
		var g = raster.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		image.rasteriseInto(g, 800, 800);
		g.dispose();
		int checked = 0;
		int wrong = 0;
		StringBuilder first = new StringBuilder();
		SlugData.Item stroke = data.shapes()[data.shapes().length - 1];
		for (int py = 0; py < 800; py += 1) {
			for (int px = 0; px < 800; px += 1) {
				int argb = raster.getRGB(px, py);
				boolean darkStroke = (argb >>> 24) == 255 && (argb >> 16 & 0xFF) < 100;
				boolean fill = (argb >>> 24) == 255 && (argb >> 16 & 0xFF) > 180;
				if (!darkStroke && !fill || neighbourDiffers(raster, px, py)) {
					continue;
				}
				boolean inStroke = inside(data, stroke, (px + 0.5) / 8, (py + 0.5) / 8);
				checked++;
				if (darkStroke != inStroke && darkStroke) {
					wrong++;
					if (first.length() < 200) {
						first.append(px).append(',').append(py).append(' ');
					}
				}
			}
		}
		assertThat(wrong / (double) Math.max(1, checked)).isLessThan(0.01);
	}

	@Test
	@DisplayName("a viewport clip that holds the shape leaves its curves alone (no Area re-segmentation)")
	void viewportClipKeepsCurves() throws Exception {
		StringBuilder d = new StringBuilder("M10 10");
		for (int i = 0; i < 200; i++) {
			d.append(" Q").append(10 + i * 0.4).append(' ').append(20).append(' ').append(10 + i * 0.4 + 0.2).append(' ').append(10 + (i % 7));
		}
		SvgImage image = parse("<path d=\"" + d + " Z\" fill=\"#fff\"/>");
		SlugData data = image.bakeNow();
		int base = data.items()[0].base();
		int bandMaxX = (int) data.texel(base + 1, 0);
		int bandMaxY = (int) data.texel(base + 1, 1);
		int bandBase = data.index(base + 1, 2);
		java.util.Set<java.util.List<Float>> distinct = new java.util.HashSet<>();
		for (int h = 0; h <= bandMaxX + bandMaxY + 1; h++) {
			int count = (int) data.texel(bandBase + h, 0);
			int list = bandBase + data.index(bandBase + h, 1);
			for (int k = 0; k < count; k++) {
				int c = list + k * 2;
				distinct.add(java.util.List.of(data.texel(c, 0), data.texel(c, 1), data.texel(c, 2), data.texel(c, 3), data.texel(c + 1, 0), data.texel(c + 1, 1)));
			}
		}
		int curves = distinct.size();
		assertThat(data.items()).hasSize(1);
		assertThat(curves).isBetween(195, 205);
	}

	@Test
	@DisplayName("island resolution follows the baked scale")
	void islandScale() throws Exception {
		SvgImage image = parse("<defs><filter id=\"f\"><feGaussianBlur stdDeviation=\"1\"/></filter></defs><rect x=\"10\" y=\"10\" width=\"80\" height=\"80\" filter=\"url(#f)\"/>");
		SlugData low = image.bakeNow(2);
		SlugData high = image.bakeNow(16);
		assertThat(low.islandScale()).isEqualTo(2f);
		assertThat(high.image(0).getWidth()).isGreaterThan(low.image(0).getWidth() * 6);
		SlugData.Item a = low.items()[0];
		SlugData.Item b = high.items()[0];
		assertThat(b.quad()[0]).isCloseTo(a.quad()[0], org.assertj.core.data.Offset.offset(1.5f));
		assertThat(b.quad()[4]).isCloseTo(a.quad()[4], org.assertj.core.data.Offset.offset(1.5f));
	}

	@Test
	@DisplayName("an island larger than the pixel cap is downscaled, not dropped")
	void islandDownscaled() throws Exception {
		SvgImage image = parse("<defs><pattern id=\"p\" width=\"10\" height=\"10\" patternUnits=\"userSpaceOnUse\"><rect width=\"5\" height=\"5\"/></pattern></defs><rect width=\"100\" height=\"100\" fill=\"url(#p)\"/>");
		SlugData data = image.bakeNow(80);
		assertThat(image.skipped()).isZero();
		assertThat(data.imageCount()).isEqualTo(1);
		assertThat(data.image(0).getWidth()).isLessThanOrEqualTo(4096);
		float[] q = data.items()[0].quad();
		assertThat(q[4] - q[0]).isCloseTo(100f, org.assertj.core.data.Offset.offset(1.5f));
	}

	@Test
	@DisplayName("own stroker covers what BasicStroke covers, minus its cancelled loops")
	void strokerMatchesJava2d() {
		java.awt.geom.Path2D.Double zig = new java.awt.geom.Path2D.Double();
		zig.moveTo(10, 10);
		for (int i = 1; i < 40; i++) {
			zig.lineTo(10 + i * 2, 10 + (i % 2 == 0 ? 0 : 30 + (i % 5) * 8));
		}
		zig.quadTo(120, 90, 30, 70);
		zig.closePath();
		for (int join : new int[] {java.awt.BasicStroke.JOIN_MITER, java.awt.BasicStroke.JOIN_ROUND, java.awt.BasicStroke.JOIN_BEVEL}) {
			for (int cap : new int[] {java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.CAP_SQUARE}) {
				java.awt.BasicStroke stroke = new java.awt.BasicStroke(3f, cap, join, 4f);
				var ours = new java.awt.geom.Area(Stroker.stroke(zig, stroke, 0.01));
				var java2d = new java.awt.geom.Area(stroke.createStrokedShape(zig));
				var diff = new java.awt.geom.Area(ours);
				diff.exclusiveOr(java2d);
				double ratio = area(diff) / area(ours);
				assertThat(ratio).as("join %d cap %d", join, cap).isLessThan(0.02);
			}
		}
	}

	@Test
	@DisplayName("round-joined zigzag stroke: every point within the half width is covered")
	void strokerHasNoHoles() {
		java.awt.geom.Path2D.Double zig = new java.awt.geom.Path2D.Double();
		zig.moveTo(10, 50);
		for (int i = 1; i < 30; i++) {
			zig.lineTo(10 + i * 3, 50 + (i % 2 == 0 ? -20 : 20));
		}
		java.awt.BasicStroke stroke = new java.awt.BasicStroke(8f, java.awt.BasicStroke.CAP_ROUND, java.awt.BasicStroke.JOIN_ROUND, 1.5f);
		var ours = new java.awt.geom.Area(Stroker.stroke(zig, stroke, 0.01));
		java.util.List<double[]> pts = new java.util.ArrayList<>();
		double[] c = new double[6];
		for (var it = zig.getPathIterator(null); !it.isDone(); it.next()) {
			it.currentSegment(c);
			pts.add(new double[] {c[0], c[1]});
		}
		java.util.Random random = new java.util.Random(7);
		int checked = 0;
		for (int i = 0; i < 40000; i++) {
			double x = 5 + random.nextDouble() * 110;
			double y = 20 + random.nextDouble() * 60;
			double dist = Double.MAX_VALUE;
			for (int k = 0; k + 1 < pts.size(); k++) {
				dist = Math.min(dist, java.awt.geom.Line2D.ptSegDist(pts.get(k)[0], pts.get(k)[1], pts.get(k + 1)[0], pts.get(k + 1)[1], x, y));
			}
			if (dist <= 3.8) {
				checked++;
				assertThat(ours.contains(x, y)).as("(%f, %f) dist %f", x, y, dist).isTrue();
			}
		}
		assertThat(checked).isGreaterThan(5000);
	}

	private static double area(java.awt.geom.Area a) {
		double sum = 0;
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double(a);
		double[] c = new double[6];
		double sx = 0;
		double sy = 0;
		double px = 0;
		double py = 0;
		for (var it = path.getPathIterator(null, 0.01); !it.isDone(); it.next()) {
			switch (it.currentSegment(c)) {
				case java.awt.geom.PathIterator.SEG_MOVETO -> {
					sx = px = c[0];
					sy = py = c[1];
				}
				case java.awt.geom.PathIterator.SEG_LINETO -> {
					sum += px * c[1] - c[0] * py;
					px = c[0];
					py = c[1];
				}
				case java.awt.geom.PathIterator.SEG_CLOSE -> {
					sum += px * sy - sx * py;
					px = sx;
					py = sy;
				}
				default -> {
				}
			}
		}
		return Math.abs(sum) / 2;
	}

	private static double[] point(double a, double bump) {
		double r = 40 + 6 * Math.sin(a * 37) + 3 * Math.sin(a * 113) + bump;
		return new double[] {50 + r * Math.cos(a), 50 + r * Math.sin(a)};
	}

	@Test
	@DisplayName("own stroker covers the pale ticks JSVG's raster leaves on a dense stroke")
	void ticksCovered() throws Exception {
		SvgImage image = parse(denseSvg());
		BufferedImage raster = new BufferedImage(1600, 1600, BufferedImage.TYPE_INT_ARGB);
		var g = raster.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		image.rasteriseInto(g, 1600, 1600);
		g.dispose();
		int n = 1500;
		java.awt.geom.Path2D.Double path = new java.awt.geom.Path2D.Double();
		for (int i = 0; i < n; i++) {
			double[] p = point(2 * Math.PI * i / n, 0);
			if (i == 0) {
				path.moveTo(p[0], p[1]);
			} else {
				double[] c = point(2 * Math.PI * (i - 0.5) / n, 1);
				path.quadTo(c[0], c[1], p[0], p[1]);
			}
		}
		path.closePath();
		var ours = new java.awt.geom.Area(Stroker.stroke(path, new java.awt.BasicStroke(0.5f), 100 / 16000.0));
		int rasterTicks = 0;
		int oursMissing = 0;
		for (int i = 1; i < n; i++) {
			double[] p0 = point(2 * Math.PI * (i - 1) / n, 0);
			double[] p1 = point(2 * Math.PI * (i - 0.5) / n, 1);
			double[] p2 = point(2 * Math.PI * i / n, 0);
			for (int k = 1; k < 8; k++) {
				double t = k / 8.0;
				double u = 1 - t;
				double x = u * u * p0[0] + 2 * u * t * p1[0] + t * t * p2[0];
				double y = u * u * p0[1] + 2 * u * t * p1[1] + t * t * p2[1];
				if ((raster.getRGB((int) (x * 16), (int) (y * 16)) >> 16 & 0xFF) > 150) {
					rasterTicks++;
					if (!ours.contains(x, y)) {
						oursMissing++;
					}
				}
			}
		}
		assertThat(rasterTicks).isGreaterThan(100);
		assertThat(oursMissing).isLessThan(rasterTicks / 50);
	}

	@Test
	@DisplayName("smooth strokes merge into strips: far fewer pieces than one quad per segment")
	void smoothStrokeMerges() {
		java.awt.geom.Path2D.Double circle = new java.awt.geom.Path2D.Double(new java.awt.geom.Ellipse2D.Double(10, 10, 80, 80));
		var stroked = Stroker.stroke(circle, new java.awt.BasicStroke(3f), 0.01);
		int segments = 0;
		for (var it = stroked.getPathIterator(null); !it.isDone(); it.next()) {
			segments++;
		}
		var flat = new java.awt.geom.FlatteningPathIterator(circle.getPathIterator(null), 0.01, 16);
		int pieces = 0;
		while (!flat.isDone()) {
			pieces++;
			flat.next();
		}
		assertThat(segments).isLessThan(pieces * 3);
	}

	@Test
	@DisplayName("dashed own stroke has the dash lengths and gaps")
	void dashedStroke() {
		java.awt.geom.Path2D.Double line = new java.awt.geom.Path2D.Double();
		line.moveTo(0, 50);
		line.lineTo(100, 50);
		java.awt.BasicStroke stroke = new java.awt.BasicStroke(4f, java.awt.BasicStroke.CAP_BUTT, java.awt.BasicStroke.JOIN_MITER, 4f, new float[] {10, 5}, 3f);
		var ours = new java.awt.geom.Area(Stroker.stroke(line, stroke, 0.01));
		var java2d = new java.awt.geom.Area(stroke.createStrokedShape(line));
		var diff = new java.awt.geom.Area(ours);
		diff.exclusiveOr(java2d);
		assertThat(area(diff)).isLessThan(area(java2d) * 0.01);
		assertThat(ours.contains(5, 50)).isTrue();
		assertThat(ours.contains(9.5, 50)).isFalse();
	}

	@Test
	@DisplayName("dense stroke bake: the whole centreline is inside the stroke (no ticks)")
	void denseStrokeHasNoTicks() throws Exception {
		SvgImage image = parse(denseSvg());
		SlugData data = image.bakeNow();
		SlugData.Item stroke = data.shapes()[data.shapes().length - 1];
		int n = 1500;
		int bad = 0;
		for (int i = 1; i < n; i++) {
			double[] p0 = point(2 * Math.PI * (i - 1) / n, 0);
			double[] p1 = point(2 * Math.PI * (i - 0.5) / n, 1);
			double[] p2 = point(2 * Math.PI * i / n, 0);
			for (int k = 1; k < 4; k++) {
				double t = k / 4.0;
				double u = 1 - t;
				double x = u * u * p0[0] + 2 * u * t * p1[0] + t * t * p2[0];
				double y = u * u * p0[1] + 2 * u * t * p1[1] + t * t * p2[1];
				if (!inside(data, stroke, x, y) && !inside(data, stroke, x + 1e-4, y) && !inside(data, stroke, x, y + 1e-4)) {
					bad++;
				}
			}
		}
		assertThat(bad).isZero();
	}

	@Test
	@DisplayName("warm() bakes and upgrades islands before any draw")
	void warmUpgrades() throws Exception {
		SvgImage image = parse("<defs><filter id=\"f\"><feGaussianBlur stdDeviation=\"1\"/></filter></defs><rect x=\"10\" y=\"10\" width=\"80\" height=\"80\" filter=\"url(#f)\"/>");
		image.warm(16);
		long deadline = System.currentTimeMillis() + 20000;
		while ((image.data() == null || image.data().islandScale() < 16) && System.currentTimeMillis() < deadline) {
			Thread.sleep(20);
		}
		assertThat(image.data()).isNotNull();
		assertThat(image.data().islandScale()).isGreaterThanOrEqualTo(16f);
	}

	@Test
	@DisplayName("tiles at a scale past the single-image cap cover the document without gaps")
	void tiledIslands() throws Exception {
		SvgImage image = parse("<defs><filter id=\"f\"><feGaussianBlur stdDeviation=\"1\"/></filter></defs>"
				+ "<rect x=\"10\" y=\"10\" width=\"80\" height=\"80\" fill=\"#f00\" filter=\"url(#f)\"/>"
				+ "<circle cx=\"50\" cy=\"50\" r=\"20\" fill=\"#00f\"/>");
		double scale = 80;
		double tileDoc = SvgImage.TILE_PIXELS / scale;
		int tiles = (int) Math.ceil(100 / tileDoc);
		assertThat(tiles).isEqualTo(2);
		double[][] probes = {{30, 30}, {70, 30}, {30, 70}, {70, 70}, {tileDoc - 0.01, 30}, {tileDoc + 0.01, 30}, {30, tileDoc - 0.01}, {30, tileDoc + 0.01}};
		for (double[] p : probes) {
			int tx = (int) Math.floor(p[0] / tileDoc);
			int ty = (int) Math.floor(p[1] / tileDoc);
			SlugData tile = image.bakeTile(scale, tx, ty);
			assertThat(tile.docRect()).isNotNull();
			assertThat(tile.islandScale()).isEqualTo(80f);
			SlugData.Item island = java.util.Arrays.stream(tile.items()).filter(SlugData.Item::isIsland).findFirst().orElseThrow();
			assertThat(tile.image(island.island()).getWidth()).isLessThanOrEqualTo(SvgImage.TILE_PIXELS + 8);
			assertThat(alphaAt(tile, island, p[0], p[1])).as("tile %d,%d at %f,%f", tx, ty, p[0], p[1]).isGreaterThan(200);
		}
		SlugData corner = image.bakeTile(scale, 1, 1);
		boolean circleHere = java.util.Arrays.stream(corner.items()).anyMatch(it -> !it.isIsland());
		assertThat(circleHere).isTrue();
		SlugData far = image.bakeTile(scale, 0, 0);
		assertThat(far.items().length).isGreaterThan(0);
	}
}
