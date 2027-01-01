package com.wf.gemrender.client;

//? if <1.21.11 {
import com.wf.gemrender.GemRender;
import com.wf.gemrender.Ids;
import com.wf.gemrender.ui.Canvas;
import com.wf.gemrender.vector.SvgImage;
import com.wf.gemrender.vector.SvgImages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL33C.*;

/** {@code -PsvgSpike}: Canvas.svg on a flat panel, probes read back from the main target. */
public final class SvgSpike {
	private static final boolean ENABLED = Boolean.getBoolean("gemrender.svgspike");
	private static final com.wf.gemrender.asset.ModelCache.Handle<SvgImage> HANDLE = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/spike.svg"));
	private static final com.wf.gemrender.asset.ModelCache.Handle<SvgImage> SECOND = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/spike2.svg"));
	private static final com.wf.gemrender.asset.ModelCache.Handle<SvgImage> DENSE = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/dense.svg"));
	private static final com.wf.gemrender.asset.ModelCache.Handle<SvgImage> SQUARE = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/square.svg"));
	private static final double[] ANGLES = {0, Math.toRadians(30), Math.toRadians(45), Math.toRadians(90)};
	private static final int WATCHDOG_TICKS = 2400;
	private static int wait;
	private static java.util.concurrent.CompletableFuture<com.mojang.blaze3d.platform.NativeImage> textureFuture;
	private static boolean textureReported;

	private static void startTexture() {
		net.minecraft.resources.ResourceLocation id = Ids.of(GemRender.MOD_ID, "vector/spike.svg");
		textureFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> com.wf.gemrender.texture.ModelTextures.read(id));
	}

	private static void reportTexture() {
		if (textureFuture == null || textureReported || !textureFuture.isDone()) {
			return;
		}
		textureReported = true;
		com.mojang.blaze3d.platform.NativeImage inline = com.wf.gemrender.texture.ModelTextures.read(Ids.of(GemRender.MOD_ID, "vector/spike.svg"));
		GemRender.LOGGER.info("svgTextureInline {} path={}", inline != null && "gpu".equals(com.wf.gemrender.texture.ModelTextures.lastSvgPath()) ? "ok" : "FAIL", com.wf.gemrender.texture.ModelTextures.lastSvgPath());
		com.mojang.blaze3d.platform.NativeImage image = textureFuture.join();
		if (image == null) {
			GemRender.LOGGER.info("svgTexture FAIL (null)");
			return;
		}
		int size = image.getWidth();
		int[] green = argbAt(image, size * 25 / 100, size * 25 / 100);
		int[] corner = argbAt(image, 2, 2);
		boolean greenOk = green[0] == 255 && green[1] < 12 && green[2] > 243 && green[3] < 12;
		boolean cornerOk = corner[0] == 0;
		GemRender.LOGGER.info("svgTexture {} path={} size={} green={} corner alpha={}", greenOk && cornerOk ? "ok" : "FAIL",
				com.wf.gemrender.texture.ModelTextures.lastSvgPath(), size, java.util.Arrays.toString(green), corner[0]);
		image.close();
	}

	private static int[] argbAt(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
		int abgr = com.wf.gemrender.texture.Pixels.get(image, x, y);
		return new int[] {abgr >>> 24, abgr & 0xFF, abgr >> 8 & 0xFF, abgr >> 16 & 0xFF};
	}

	private static boolean opened;

	private SvgSpike() {
	}

	private static int ticks;

	public static void tick() {
		if (!ENABLED) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		reportTexture();
		if (++ticks > WATCHDOG_TICKS) {
			GemRender.LOGGER.error("svgSpike TIMEOUT FAIL after {} ticks (opened={} screen={} overlay={})", ticks, opened, mc.screen, mc.getOverlay());
			mc.stop();
			return;
		}
		if (mc.getOverlay() == null && !opened && mc.screen != null && ++wait > 20) {
			opened = true;
			mc.setScreen(new SpikeScreen());
		}
	}

	private static final class SpikeScreen extends Screen {
		private int frames;
		private boolean done;

		SpikeScreen() {
			super(Component.literal("svg spike"));
		}

		@Override
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
			if (done) {
				if (rotation < ANGLES.length) {
					rotate(graphics);
				} else if (!upgradeDone) {
					upgrade(graphics);
				} else if (!tileDone) {
					tile(graphics);
				} else if (timing) {
					SvgImage a = HANDLE.get();
					SvgImage d = DENSE.get();
					if (a != null && d != null && d.data() != null) {
						time(Canvas.shared(), graphics, a, d);
					}
				}
				return;
			}
			frames++;
			SvgImage image = HANDLE.get();
			Canvas canvas = Canvas.shared();
			canvas.begin(graphics);
			canvas.fill(0, 0, width, height, 0xFF203040);
			if (image != null) {
				canvas.svg(image, 20, 20, 220, 220, 0xFFFFFFFF);
				canvas.push().translate(260, 20).scale(0.5f);
				canvas.svg(image, 0, 0, 200, 200, 0xFFFFFFFF);
				canvas.pop();
			}
			SvgImage second = SECOND.get();
			if (second != null) {
				canvas.svg(second, 260, 120, 360, 220, 0xFFFFFFFF);
			}
			canvas.fill(300, 20, 340, 60, 0xFFFF0000);
			canvas.end();
			if (frames < 90 || image == null || second == null) {
				return;
			}
			done = true;
			Minecraft mc = Minecraft.getInstance();
			double scale = mc.getWindow().getGuiScale();
			int h = mc.getMainRenderTarget().height;
			int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, mc.getMainRenderTarget().frameBufferId);
			StringBuilder out = new StringBuilder("svgSpike skipped=").append(image.skipped());
			out.append(probe("greenRect", scale, h, 20 + 25 * 2.0, 20 + 25 * 2.0, 0, 255, 0));
			out.append(probe("grayFrame", scale, h, 20 + 60 * 2.0, 20 + 10 * 2.0, 136, 136, 136));
			out.append(probe("evenOddHole", scale, h, 20 + 75 * 2.0, 20 + 25 * 2.0, 32, 48, 64));
			out.append(probe("gradLeft", scale, h, 20 + 20 * 2.0, 20 + 80 * 2.0, 211, 0, 43));
			out.append(probe("gradRight", scale, h, 20 + 40 * 2.0, 20 + 80 * 2.0, 43, 0, 211));
			out.append(probe("ringBlack", scale, h, 20 + 95 * 2.0, 20 + 75 * 2.0, 0, 0, 0));
			out.append(probe("clippedTop", scale, h, 20 + 75 * 2.0, 20 + 55 * 2.0, 32, 48, 64));
			out.append(probe("small", scale, h, 260 + 25 * 1.0, 20 + 25 * 1.0, 0, 255, 0));
			out.append(probe("radialFocus", scale, h, 260 + 16, 120 + 16, 238, 0, 18, 30));
			out.append(probe("radialFar", scale, h, 260 + 43, 120 + 25, 30, 0, 225, 40));
			out.append(probe("maskKept", scale, h, 260 + 25, 120 + 75, 0, 255, 0));
			out.append(probe("maskCut", scale, h, 260 + 75, 120 + 75, 32, 48, 64));
			glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
			com.wf.gemrender.ui.CanvasTarget target = new com.wf.gemrender.ui.CanvasTarget(256, 256);
			canvas.begin(target, 100, 100, 0xFF203040);
			canvas.svg(image, 0, 0, 100, 100, 0xFFFFFFFF);
			canvas.end();
			ByteBuffer texels = BufferUtils.createByteBuffer(256 * 256 * 4);
			int previousTexture = glGetInteger(GL_TEXTURE_BINDING_2D);
			glBindTexture(GL_TEXTURE_2D, target.texture());
			glGetTexImage(GL_TEXTURE_2D, 0, GL_RGBA, GL_UNSIGNED_BYTE, texels);
			glBindTexture(GL_TEXTURE_2D, previousTexture);
			int at = (64 * 256 + 64) * 4;
			boolean targetOk = (texels.get(at) & 0xFF) < 12 && (texels.get(at + 1) & 0xFF) > 243 && (texels.get(at + 2) & 0xFF) < 12;
			target.close();
			out.append(" canvasTarget=").append(targetOk ? "ok" : "FAIL(" + (texels.get(at) & 0xFF) + "," + (texels.get(at + 1) & 0xFF) + "," + (texels.get(at + 2) & 0xFF) + ")");
			GemRender.LOGGER.info(out.toString());
			startTexture();
			timing = true;
		}

		private boolean tileDone;
		private long tileDeadline;

		/** Drawn so large that islands need tiles: probes the mask edge of spike2 through the tile path. */
		private void tile(GuiGraphics graphics) {
			SvgImage second = SECOND.get();
			if (second == null || second.data() == null) {
				return;
			}
			if (tileDeadline == 0) {
				tileDeadline = System.nanoTime() + 100_000_000_000L;
			}
			Canvas canvas = Canvas.shared();
			canvas.begin(graphics);
			canvas.fill(0, 0, width, height, 0xFF203040);
			canvas.svg(second, -946, -1475, 1154, 625, 0xFFFFFFFF);
			canvas.end();
			SvgImage.TileSet tiles = second.tiles(42f);
			boolean ready = tiles != null && tiles.readyCount() > 0;
			if (!ready && System.nanoTime() < tileDeadline) {
				return;
			}
			if (ready && ++tileWait < 5) {
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			double scale = mc.getWindow().getGuiScale();
			int h = mc.getMainRenderTarget().height;
			int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, mc.getMainRenderTarget().frameBufferId);
			String kept = probe("kept", scale, h, 20, 100, 0, 255, 0);
			String cut = probe("cut", scale, h, 188, 100, 32, 48, 64);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
			GemRender.LOGGER.info("svgTiles {} tileScale={} ready={}{}{}", ready && kept.contains("=ok") && cut.contains("=ok") ? "ok" : "FAIL",
					tiles == null ? 0 : tiles.scale(), tiles == null ? 0 : tiles.readyCount(), kept, cut);
			tileDone = true;
		}

		private int tileWait;
		private boolean upgradeDone;
		private int upgradeFrames;

		/** Large draw of an SVG with islands: the islands must be re-baked at a higher scale. */
		private void upgrade(GuiGraphics graphics) {
			SvgImage second = SECOND.get();
			if (second == null || second.data() == null) {
				return;
			}
			Canvas canvas = Canvas.shared();
			float before = second.data().islandScale();
			canvas.begin(graphics);
			canvas.svg(second, 0, 0, 800, 800, 0xFFFFFFFF);
			canvas.end();
			if (++upgradeFrames == 1) {
				upgradeBefore = before;
			}
			if (second.data().islandScale() > upgradeBefore || upgradeFrames > 600) {
				float after = second.data().islandScale();
				GemRender.LOGGER.info("svgIslandUpgrade {} scale {} -> {}", after >= 16 ? "ok" : "FAIL", upgradeBefore, after);
				upgradeDone = true;
			}
		}

		private float upgradeBefore;
		private int rotation;
		private int rotWait;

		/** Rotated draw vs JSVG's own raster under the same transform: mean |coverage error|. */
		private void rotate(GuiGraphics graphics) {
			SvgImage square = SQUARE.get();
			if (square == null || square.data() == null) {
				return;
			}
			Minecraft mc = Minecraft.getInstance();
			double scale = mc.getWindow().getGuiScale();
			int px = (int) Math.round(200 * scale);
			double angle = ANGLES[rotation];
			Canvas canvas = Canvas.shared();
			canvas.begin(graphics);
			canvas.fill(20, 20, 220, 220, 0xFF203040);
			canvas.push().translate(120, 120).rotate((float) angle).translate(-100, -100);
			canvas.svg(square, 0, 0, 200, 200, 0xFFFFFFFF);
			canvas.pop();
			canvas.end();
			if (++rotWait < 3) {
				return;
			}
			rotWait = 0;
			int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, mc.getMainRenderTarget().frameBufferId);
			ByteBuffer buffer = BufferUtils.createByteBuffer(px * px * 4);
			int x0 = (int) Math.round(20 * scale);
			int y0 = mc.getMainRenderTarget().height - (int) Math.round(220 * scale);
			glReadPixels(x0, y0, px, px, GL_RGBA, GL_UNSIGNED_BYTE, buffer);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
			java.awt.image.BufferedImage ref = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g = ref.createGraphics();
			g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
			g.rotate(angle, px / 2.0, px / 2.0);
			square.rasteriseInto(g, px, px);
			g.dispose();
			double error = 0;
			double worst = 0;
			int counted = 0;
			for (int y = 0; y < px; y++) {
				for (int x = 0; x < px; x++) {
					int at = ((px - 1 - y) * px + x) * 4;
					int r = buffer.get(at) & 0xFF;
					int gr = buffer.get(at + 1) & 0xFF;
					int argb = ref.getRGB(x, y);
					double a = (argb >>> 24) / 255.0;
					double green = a * ((argb >>> 8 & 0xFF) / 255.0) + (1 - a) * (48 / 255.0);
					double red = a * ((argb >>> 16 & 0xFF) / 255.0) + (1 - a) * (32 / 255.0);
					double d = Math.max(Math.abs(gr / 255.0 - green), Math.abs(r / 255.0 - red));
					error += d;
					worst = Math.max(worst, d);
					counted++;
				}
			}
			GemRender.LOGGER.info("svgRotation angle={}deg {} meanErr={} maxErr={}", Math.round(Math.toDegrees(angle)),
					error / counted < 0.003 ? "ok" : "FAIL", String.format("%.5f", error / counted), String.format("%.3f", worst));
			rotation++;
		}

		private boolean timing;
		private int timed;
		private final long[] samples = new long[360];
		private int query;

		private void time(Canvas canvas, GuiGraphics graphics, SvgImage image, SvgImage dense) {
			if (query == 0) {
				query = glGenQueries();
			}
			int phase = timed / 60;
			float size = switch (phase) {
				case 0 -> 40;
				case 1 -> 400;
				case 2 -> 40;
				case 3 -> 700;
				case 4 -> 350;
				default -> 100;
			};
			SvgImage use = phase < 2 ? image : dense;
			int copies = phase == 0 || phase == 2 ? 100 : 1;
			glBeginQuery(GL_TIME_ELAPSED, query);
			canvas.begin(graphics);
			for (int i = 0; i < copies; i++) {
				canvas.svg(use, (i % 10) * 42, (i / 10) * 42, (i % 10) * 42 + size, (i / 10) * 42 + size, 0xFFFFFFFF);
			}
			canvas.end();
			glEndQuery(GL_TIME_ELAPSED);
			samples[timed] = glGetQueryObjecti64(query, GL_QUERY_RESULT);
			if (++timed == samples.length) {
				Minecraft mcT = Minecraft.getInstance();
				StringBuilder sb = new StringBuilder("svgTiming fb=" + mcT.getMainRenderTarget().width + "x" + mcT.getMainRenderTarget().height + " guiScale=" + mcT.getWindow().getGuiScale() + " us/frame (median of 60):");
				String[] names = {"100x spike@40px", "1x spike@400px", "100x dense1500curves@40px", "1x dense@700px", "1x dense@350px", "1x dense@100px"};
				for (int i = 0; i < 6; i++) {
					long[] part = java.util.Arrays.copyOfRange(samples, i * 60 + 10, i * 60 + 60);
					java.util.Arrays.sort(part);
					sb.append(' ').append(names[i]).append('=').append(part[part.length / 2] / 1000);
				}
				GemRender.LOGGER.info(sb.toString());
				Minecraft mc = Minecraft.getInstance();
				double scale = mc.getWindow().getGuiScale();
				int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
				glBindFramebuffer(GL_READ_FRAMEBUFFER, mc.getMainRenderTarget().frameBufferId);
				ByteBuffer pixel = BufferUtils.createByteBuffer(4);
				glReadPixels((int) (300 * scale), mc.getMainRenderTarget().height - 1 - (int) (200 * scale), 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
				glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
				int r = pixel.get(0) & 0xFF;
				int g = pixel.get(1) & 0xFF;
				int b = pixel.get(2) & 0xFF;
				GemRender.LOGGER.info("svgDense {} ({},{},{} want 200,160,64)", Math.abs(r - 200) < 14 && Math.abs(g - 160) < 14 && Math.abs(b - 64) < 14 ? "ok" : "FAIL", r, g, b);
				mc.stop();
			}
		}

		private static String probe(String name, double scale, int height, double x, double y, int r, int g, int b) {
			return probe(name, scale, height, x, y, r, g, b, 12);
		}

		private static String probe(String name, double scale, int height, double x, double y, int r, int g, int b, int tol) {
			ByteBuffer buffer = BufferUtils.createByteBuffer(4);
			glReadPixels((int) (x * scale), height - 1 - (int) (y * scale), 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, buffer);
			int pr = buffer.get(0) & 0xFF;
			int pg = buffer.get(1) & 0xFF;
			int pb = buffer.get(2) & 0xFF;
			boolean ok = Math.abs(pr - r) < tol && Math.abs(pg - g) < tol && Math.abs(pb - b) < tol;
			return " " + name + "=" + (ok ? "ok" : "FAIL") + "(" + pr + "," + pg + "," + pb + " want " + r + "," + g + "," + b + ")";
		}
	}
}
//?} else {
/*import com.wf.gemrender.GemRender;
import com.wf.gemrender.Ids;
import com.wf.gemrender.asset.ModelCache;
import com.wf.gemrender.render.Vanilla;
import com.wf.gemrender.ui.Canvas;
import com.wf.gemrender.vector.SvgImage;
import com.wf.gemrender.vector.SvgImages;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.lwjgl.BufferUtils;

import java.nio.ByteBuffer;

import static org.lwjgl.opengl.GL33C.*;

public final class SvgSpike {
	private static final boolean ENABLED = Boolean.getBoolean("gemrender.svgspike");
	private static final ModelCache.Handle<SvgImage> FIRST = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/spike.svg"));
	private static final ModelCache.Handle<SvgImage> SECOND = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/spike2.svg"));
	private static final ModelCache.Handle<SvgImage> DENSE = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/dense.svg"));
	private static final int WATCHDOG_TICKS = 2400;
	private static final ModelCache.Handle<SvgImage> SQUARE = SvgImages.handle(Ids.of(GemRender.MOD_ID, "vector/square.svg"));
	private static final double[] ANGLES = {0, Math.toRadians(30), Math.toRadians(45), Math.toRadians(90)};
	private static int rotation = -1;
	private static int rotWait;
	private static boolean tileStage;
	private static boolean tileDone;
	private static int tileWait;
	private static long tileDeadline;
	private static boolean upgradeStage;
	private static float upgradeBefore;
	private static int upgradeTicks;
	private static final int SAMPLES = 60;
	private static final int PHASES = 8;
	private static final long[] samples = new long[SAMPLES * PHASES];
	private static int timedFrames;
	private static long lastReplay;
	private static boolean timingStage;
	private static boolean probed;
	private static boolean denseStage;
	private static int ticks;
	private static int wait;
	private static java.util.concurrent.CompletableFuture<com.mojang.blaze3d.platform.NativeImage> textureFuture;
	private static boolean textureReported;

	private static void startTexture() {
		net.minecraft.resources.ResourceLocation id = Ids.of(GemRender.MOD_ID, "vector/spike.svg");
		textureFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> com.wf.gemrender.texture.ModelTextures.read(id));
	}

	private static void reportTexture() {
		if (textureFuture == null || textureReported || !textureFuture.isDone()) {
			return;
		}
		textureReported = true;
		com.mojang.blaze3d.platform.NativeImage inline = com.wf.gemrender.texture.ModelTextures.read(Ids.of(GemRender.MOD_ID, "vector/spike.svg"));
		GemRender.LOGGER.info("svgTextureInline {} path={}", inline != null && "gpu".equals(com.wf.gemrender.texture.ModelTextures.lastSvgPath()) ? "ok" : "FAIL", com.wf.gemrender.texture.ModelTextures.lastSvgPath());
		com.mojang.blaze3d.platform.NativeImage image = textureFuture.join();
		if (image == null) {
			GemRender.LOGGER.info("svgTexture FAIL (null)");
			return;
		}
		int size = image.getWidth();
		int[] green = argbAt(image, size * 25 / 100, size * 25 / 100);
		int[] corner = argbAt(image, 2, 2);
		boolean greenOk = green[0] == 255 && green[1] < 12 && green[2] > 243 && green[3] < 12;
		boolean cornerOk = corner[0] == 0;
		GemRender.LOGGER.info("svgTexture {} path={} size={} green={} corner alpha={}", greenOk && cornerOk ? "ok" : "FAIL",
				com.wf.gemrender.texture.ModelTextures.lastSvgPath(), size, java.util.Arrays.toString(green), corner[0]);
		image.close();
	}

	private static int[] argbAt(com.mojang.blaze3d.platform.NativeImage image, int x, int y) {
		int abgr = com.wf.gemrender.texture.Pixels.get(image, x, y);
		return new int[] {abgr >>> 24, abgr & 0xFF, abgr >> 8 & 0xFF, abgr >> 16 & 0xFF};
	}

	private static int ready;
	private static boolean opened;

	private SvgSpike() {
	}

	public static void tick() {
		if (!ENABLED) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		reportTexture();
		if (++ticks > WATCHDOG_TICKS) {
			GemRender.LOGGER.error("svgSpike TIMEOUT FAIL after {} ticks", ticks);
			mc.stop();
			return;
		}
		if (mc.getOverlay() != null) {
			return;
		}
		if (!opened && mc.screen != null && ++wait > 20) {
			opened = true;
			mc.setScreen(new SpikeScreen());
			return;
		}
		if (opened && !probed && FIRST.get() != null && SECOND.get() != null && FIRST.get().data() != null
				&& SECOND.get().data() != null && ++ready > 60) {
			double scale = mc.getWindow().getGuiScale();
			int h = mc.getMainRenderTarget().height;
			int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, Vanilla.fboOf(mc.getMainRenderTarget()));
			StringBuilder out = new StringBuilder("svgSpike skipped=").append(FIRST.get().skipped());
			GemRender.LOGGER.info("svgSpike guiScale={} fb={}x{}", scale, mc.getMainRenderTarget().width, h);
			out.append(probe("redFill", scale, h, 320, 40, 255, 0, 0, 12));
			out.append(probe("greenRect", scale, h, 20 + 25 * 2.0, 20 + 25 * 2.0, 0, 255, 0, 12));
			out.append(probe("grayFrame", scale, h, 20 + 60 * 2.0, 20 + 10 * 2.0, 136, 136, 136, 12));
			out.append(probe("evenOddHole", scale, h, 20 + 75 * 2.0, 20 + 25 * 2.0, 32, 48, 64, 12));
			out.append(probe("gradLeft", scale, h, 20 + 20 * 2.0, 20 + 80 * 2.0, 211, 0, 43, 12));
			out.append(probe("gradRight", scale, h, 20 + 40 * 2.0, 20 + 80 * 2.0, 43, 0, 211, 12));
			out.append(probe("ringBlack", scale, h, 20 + 95 * 2.0, 20 + 75 * 2.0, 0, 0, 0, 12));
			out.append(probe("clippedTop", scale, h, 20 + 75 * 2.0, 20 + 55 * 2.0, 32, 48, 64, 12));
			out.append(probe("small", scale, h, 260 + 25 * 1.0, 20 + 25 * 1.0, 0, 255, 0, 12));
			out.append(probe("radialFocus", scale, h, 260 + 16, 120 + 16, 238, 0, 18, 30));
			out.append(probe("radialFar", scale, h, 260 + 43, 120 + 25, 30, 0, 225, 40));
			out.append(probe("maskKept", scale, h, 260 + 25, 120 + 75, 0, 255, 0, 12));
			out.append(probe("maskCut", scale, h, 260 + 75, 120 + 75, 32, 48, 64, 12));
			glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
			GemRender.LOGGER.info(out.toString());
			probed = true;
			startTexture();
			denseStage = true;
			ready = 0;
			return;
		}
		if (denseStage && DENSE.get() != null && DENSE.get().data() != null && ++ready > 30) {
			double scale = mc.getWindow().getGuiScale();
			int h = mc.getMainRenderTarget().height;
			int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
			glBindFramebuffer(GL_READ_FRAMEBUFFER, Vanilla.fboOf(mc.getMainRenderTarget()));
			GemRender.LOGGER.info("svgDense{}", probe("", scale, h, 300, 200, 200, 160, 64, 14));
			glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
			denseStage = false;
			rotation = 0;
			return;
		}
		if (rotation >= 0 && rotation < ANGLES.length && SQUARE.get() != null && SQUARE.get().data() != null && ++rotWait > 8) {
			rotWait = 0;
			compareRotation(mc, SQUARE.get(), ANGLES[rotation]);
			if (++rotation == ANGLES.length) {
				upgradeStage = true;
				upgradeBefore = SECOND.get().data().islandScale();
			}
			return;
		}
		if (tileStage && !tileDone) {
			if (tileDeadline == 0) {
				tileDeadline = System.nanoTime() + 100_000_000_000L;
			}
			SvgImage.TileSet tiles = SECOND.get().tiles(42f);
			boolean ready = tiles != null && tiles.readyCount() > 0;
			if (ready ? ++tileWait >= 8 : System.nanoTime() >= tileDeadline) {
				double scale = mc.getWindow().getGuiScale();
				int h = mc.getMainRenderTarget().height;
				int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
				glBindFramebuffer(GL_READ_FRAMEBUFFER, Vanilla.fboOf(mc.getMainRenderTarget()));
				String kept = probe("kept", scale, h, 20, 100, 0, 255, 0, 12);
				String cut = probe("cut", scale, h, 188, 100, 32, 48, 64, 12);
				glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
				GemRender.LOGGER.info("svgTiles {} tileScale={} ready={}{}{}", ready && kept.contains("=ok") && cut.contains("=ok") ? "ok" : "FAIL",
						tiles == null ? 0 : tiles.scale(), tiles == null ? 0 : tiles.readyCount(), kept, cut);
				tileDone = true;
				tileStage = false;
				timingStage = true;
			}
			return;
		}
		if (timingStage && timedFrames >= SAMPLES * PHASES) {
			StringBuilder sb = new StringBuilder("svgTiming deferred-replay us/frame (median):");
			String[] names = {"100x spike@40px", "1x spike@400px", "100x dense@40px", "1x dense@700px", "100x fill@40px(baseline)", "1x fill@400px(baseline)", "1x dense@350px", "1x dense@100px"};
			for (int i = 0; i < PHASES; i++) {
				long[] part = java.util.Arrays.copyOfRange(samples, i * SAMPLES + 10, (i + 1) * SAMPLES);
				java.util.Arrays.sort(part);
				sb.append(' ').append(names[i]).append('=').append(part[part.length / 2] / 1000);
			}
			GemRender.LOGGER.info(sb.toString());
			mc.stop();
			return;
		}
		if (upgradeStage) {
			float scale = SECOND.get().data().islandScale();
			if (scale > upgradeBefore || ++upgradeTicks > 600) {
				GemRender.LOGGER.info("svgIslandUpgrade {} scale {} -> {}", scale >= 16 ? "ok" : "FAIL", upgradeBefore, scale);
				upgradeStage = false;
				tileStage = true;
			}
		}
	}

	private static void compareRotation(Minecraft mc, SvgImage square, double angle) {
		double scale = mc.getWindow().getGuiScale();
		int px = (int) Math.round(200 * scale);
		int previousRead = glGetInteger(GL_READ_FRAMEBUFFER_BINDING);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, Vanilla.fboOf(mc.getMainRenderTarget()));
		ByteBuffer buffer = BufferUtils.createByteBuffer(px * px * 4);
		glReadPixels((int) Math.round(20 * scale), mc.getMainRenderTarget().height - (int) Math.round(220 * scale), px, px, GL_RGBA, GL_UNSIGNED_BYTE, buffer);
		glBindFramebuffer(GL_READ_FRAMEBUFFER, previousRead);
		java.awt.image.BufferedImage ref = new java.awt.image.BufferedImage(px, px, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = ref.createGraphics();
		g.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
		g.rotate(angle, px / 2.0, px / 2.0);
		square.rasteriseInto(g, px, px);
		g.dispose();
		double error = 0;
		double worst = 0;
		for (int y = 0; y < px; y++) {
			for (int x = 0; x < px; x++) {
				int at = ((px - 1 - y) * px + x) * 4;
				int argb = ref.getRGB(x, y);
				double a = (argb >>> 24) / 255.0;
				double green = a * ((argb >>> 8 & 0xFF) / 255.0) + (1 - a) * (48 / 255.0);
				double red = a * ((argb >>> 16 & 0xFF) / 255.0) + (1 - a) * (32 / 255.0);
				double d = Math.max(Math.abs((buffer.get(at + 1) & 0xFF) / 255.0 - green), Math.abs((buffer.get(at) & 0xFF) / 255.0 - red));
				error += d;
				worst = Math.max(worst, d);
			}
		}
		GemRender.LOGGER.info("svgRotation angle={}deg {} meanErr={} maxErr={}", Math.round(Math.toDegrees(angle)),
				error / (px * px) < 0.003 ? "ok" : "FAIL", String.format("%.5f", error / (px * px)), String.format("%.3f", worst));
	}

	private static String probe(String name, double scale, int height, double x, double y, int r, int g, int b, int tol) {
		ByteBuffer buffer = BufferUtils.createByteBuffer(4);
		glReadPixels((int) (x * scale), height - 1 - (int) (y * scale), 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, buffer);
		int pr = buffer.get(0) & 0xFF;
		int pg = buffer.get(1) & 0xFF;
		int pb = buffer.get(2) & 0xFF;
		boolean ok = Math.abs(pr - r) < tol && Math.abs(pg - g) < tol && Math.abs(pb - b) < tol;
		return " " + name + "=" + (ok ? "ok" : "FAIL") + "(" + pr + "," + pg + "," + pb + " want " + r + "," + g + "," + b + ")";
	}

	private static final class SpikeScreen extends Screen {
		SpikeScreen() {
			super(Component.literal("svg spike"));
		}

		@Override
		//? if >=26.1 {
		/^public void extractRenderState(GuiGraphics graphics, int mouseX, int mouseY, float a) {
		^///?} else {
		public void render(GuiGraphics graphics, int mouseX, int mouseY, float a) {
		//?}
			Canvas canvas = Canvas.shared();
			canvas.begin(graphics);
			canvas.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0xFF203040);
			SvgImage first = FIRST.get();
			SvgImage second = SECOND.get();
			if (first != null) {
				canvas.svg(first, 20, 20, 220, 220, 0xFFFFFFFF);
				canvas.push().translate(260, 20).scale(0.5f);
				canvas.svg(first, 0, 0, 200, 200, 0xFFFFFFFF);
				canvas.pop();
			}
			if (second != null) {
				canvas.svg(second, 260, 120, 360, 220, 0xFFFFFFFF);
			}
			canvas.fill(300, 20, 340, 60, 0xFFFF0000);
			if (denseStage && DENSE.get() != null) {
				canvas.svg(DENSE.get(), 0, 0, 700, 700, 0xFFFFFFFF);
			}
			if (rotation >= 0 && rotation < ANGLES.length && SQUARE.get() != null) {
				canvas.fill(20, 20, 220, 220, 0xFF203040);
				canvas.push().translate(120, 120).rotate((float) ANGLES[rotation]).translate(-100, -100);
				canvas.svg(SQUARE.get(), 0, 0, 200, 200, 0xFFFFFFFF);
				canvas.pop();
			}
			if (upgradeStage && SECOND.get() != null) {
				canvas.svg(SECOND.get(), 0, 0, 800, 800, 0xFFFFFFFF);
			}
			if (tileStage && SECOND.get() != null) {
				canvas.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), 0xFF203040);
				canvas.svg(SECOND.get(), -946, -1475, 1154, 625, 0xFFFFFFFF);
			}
			if (timingStage && FIRST.get() != null && DENSE.get() != null && timedFrames < SAMPLES * PHASES) {
				long now = Canvas.replayNanos();
				if (timedFrames > 0) {
					samples[timedFrames - 1] = now - lastReplay;
				}
				lastReplay = now;
				int phase = timedFrames / SAMPLES;
				SvgImage use = phase < 2 ? FIRST.get() : DENSE.get();
				float size = new float[] {40, 400, 40, 700, 40, 400, 350, 100}[phase];
				int copies = phase == 0 || phase == 2 || phase == 4 ? 100 : 1;
				for (int i = 0; i < copies; i++) {
					if (phase == 4 || phase == 5) {
						canvas.fill((i % 10) * 42, (i / 10) * 42, (i % 10) * 42 + size, (i / 10) * 42 + size, 0xFF00FF00);
					} else {
						canvas.svg(use, (i % 10) * 42, (i / 10) * 42, (i % 10) * 42 + size, (i / 10) * 42 + size, 0xFFFFFFFF);
					}
				}
				timedFrames++;
			}
			canvas.end();
		}
	}
}
*///?}
