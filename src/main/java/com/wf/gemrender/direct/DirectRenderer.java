package com.wf.gemrender.direct;

import com.wf.gemrender.Ids;
import com.wf.gemrender.render.GlState;
import com.mojang.blaze3d.platform.GlStateManager;
import com.mojang.blaze3d.systems.RenderSystem;
import com.wf.gemrender.gltf.GemRenderGltfModel;
import com.wf.gemrender.gltf.GltfAnimation;
import com.wf.gemrender.gltf.GltfMaterial;
import com.wf.gemrender.gltf.GltfPose;
import com.wf.gemrender.gltf.blend.AnimationBlend;
import com.wf.gemrender.gltf.blend.BlendKey;
import com.wf.gemrender.render.PoseCache;
import com.wf.gemrender.render.BoneBuffer;
import com.wf.gemrender.render.MorphBuffer;
import com.wf.gemrender.texture.Paint;
import com.wf.gemrender.texture.PaintArray;
import com.wf.gemrender.texture.VariantUv;
import com.wf.gemrender.render.PassState;
import com.wf.gemrender.render.TextureUnits;
import com.wf.gemrender.render.Vanilla;
import com.wf.gemrender.volume.SceneDepth;
import com.wf.gemrender.mixin.texture.TextureAtlasAccessor;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

import java.nio.ByteBuffer;
import java.util.*;

import org.lwjgl.opengl.GL43C;
import com.wf.gemrender.render.ComputeBindings;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.opengl.GL20C.GL_CURRENT_PROGRAM;
import static org.lwjgl.opengl.GL30C.GL_VERTEX_ARRAY_BINDING;
import org.lwjgl.opengl.GL30;
import org.lwjgl.opengl.GL40C;
import static org.lwjgl.opengl.GL33C.*;
import static org.lwjgl.opengl.GL33C.glGetInteger;

public final class DirectRenderer {
    static final int UNIT_ATLAS = 0;
    static final int UNIT_OVERLAY = 1;
    static final int UNIT_LIGHTMAP = 2;
    static final int UNIT_GLINT = 3;

    // Armour glint.
    //? if >=1.21.11 {
    /*private static final ResourceLocation GLINT_ENTITY = Ids.vanilla("textures/misc/enchanted_glint_armor.png");
    *///?} else {
    private static final ResourceLocation GLINT_ENTITY = Ids.vanilla("textures/misc/enchanted_glint_entity.png");
    //?}
    private static final ResourceLocation GLINT_ITEM = Ids.vanilla("textures/misc/enchanted_glint_item.png");
    /**
     * Glint coordinate = mesh position (x + z, y), blocks => vanilla UV density * its texture scale. Entity: armour texture
     * 64x32, 16 px/block => (0.25, 0.5) * 0.16. Item: 16 px/block on the item atlas ({@link #itemGlintMatrix}) * 8.
     */
    private static final float GLINT_ENTITY_X = 0.16f * 16.0f / 64.0f, GLINT_ENTITY_Y = 0.16f * 16.0f / 32.0f;
    //? if >=1.21.11 {
    /*private static final ResourceLocation ITEM_ATLAS = net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_ITEMS;
    *///?} else {
    private static final ResourceLocation ITEM_ATLAS = net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS;
    //?}

    private static final float QUANTUM_SECONDS = 1.0f / 128.0f;
    /** Packed light no level produces => {@link TextureSlots#emissive}. */
    private static final int EMISSIVE = -1;
    /** Bit 15 of the packed block light (<= 240) => {@link TextureSlots#emissionMask}; instance light x biased by -4. */
    private static final int MASKED = 1 << 15;

    /** GUI and HAND queues; LEVEL and SHADOW live in the open {@link LevelFrame}. */
    private static final Map<DirectPass, PassQueue> SCREEN_QUEUES = new EnumMap<>(DirectPass.class);

    /** Index {@code max(levelDepth - 1, 0)} = open level; pooled, never shrinks. */
    private static final List<LevelFrame> FRAMES = new ArrayList<>(List.of(new LevelFrame()));
    /** Open levels (renderLevel, {@link DirectScope}); 0 => LEVEL submits go to GUI. */
    private static int levelDepth;
    /** Inside {@code ItemInHandRenderer.renderHandsWithItems}: {@link DirectPass#LEVEL} outside a level => HAND. */
    private static boolean hand;

    /** Queues one flush stages into the ring, in order; the pass's own queue last. */
    private static final PassQueue[] STAGED = new PassQueue[4];
    private static int stagedCount;

    private static final Matrix4f GLINT_MATRIX = new Matrix4f();
    private static final Matrix4f GUEST_VIEW_PROJECTION = new Matrix4f();

    private static final PassState PASS_STATE = new PassState();

    private static final GltfPose.Scratch SCRATCH = new GltfPose.Scratch();

    private static final BlendKey BLEND_PROBE = new BlendKey();
    private static int releases;

    private static final AnimationBlend BLEND_LOADED = new AnimationBlend();

    private static boolean guiQueued;

    private static boolean itemFlush;

    //? if >=1.21.11 {
	
	/*private static DirectPass sink = DirectPass.LEVEL;

	private static net.minecraft.world.item.ItemDisplayContext itemContext =
			net.minecraft.world.item.ItemDisplayContext.NONE;
    *///?}

    @Nullable
    private static DirectGuest guest;

    private static int drawsLastFlush;
    private static int instancesLastFlush;
    private static int palettesLastFlush;

    private DirectRenderer() {
    }

    /** Frees the GPU meshes {@code model} was made resident with; a run-time built model's only release. Render thread. */
    public static void release(GemRenderGltfModel model) {
        ResidentModels.free(model);
        releases++;
    }

    /**
     * {@code clip} at {@code seconds} ({@code null} => rest pose). One palette per (model, clip, instant quantised to
     * 1/128 s) per pass, shared by every submit landing on it. {@code slots} binds the model's texture slots (unbound
     * => those meshes not drawn). Render thread.
     */
    public static void submit(GemRenderGltfModel model, @Nullable GltfAnimation clip, float seconds, Matrix4f pose,
                              int light, int overlay, int argb, DirectPass pass, VariantUv variant, TextureSlots slots,
                              DrawLook look) {
        ResidentModel resident = prepare(model, pass, look);
        if (resident == null) {
            return;
        }
        DirectPass queued = prepared;
        PaletteSlot slot = stagePalette(queue(queued), model, clip, seconds, queued);
        enqueue(queued, resident, pose, slot, light, overlay, argb, variant, Paint.NONE, 0, 0, slots, look);
        DirectStats.submitEnd(queued);
    }

    /**
     * A blended pose; one evaluation per distinct quantised blend per pass, as {@link #submit(GemRenderGltfModel,
     * GltfAnimation, float, Matrix4f, int, int, int, DirectPass, VariantUv, TextureSlots, DrawLook) the clip form}
     * shares per (clip, instant). A one-clip or rest blend is that form.
     */
    public static void submit(GemRenderGltfModel model, AnimationBlend blend, Matrix4f pose, int light, int overlay,
                              int argb, DirectPass pass, VariantUv variant, TextureSlots slots, DrawLook look) {
        BLEND_PROBE.set(model, 0, blend, QUANTUM_SECONDS, PoseCache.weightSteps(0));
        if (BLEND_PROBE.isSingleClip() || BLEND_PROBE.isRest()) {
            GltfAnimation clip = BLEND_PROBE.isRest() ? null : BLEND_PROBE.clip(0);
            submit(model, clip, clip == null ? 0.0f : BLEND_PROBE.time(0), pose, light, overlay, argb, pass, variant,
                    slots, look);
            return;
        }
        ResidentModel resident = prepare(model, pass, look);
        if (resident == null) {
            return;
        }
        DirectPass queued = prepared;
        PassQueue queue = queue(queued);
        boolean shared = !BLEND_PROBE.isPrivate();
        PaletteSlot slot = shared ? queue.blendPalettes.get(BLEND_PROBE) : null;
        if (slot != null) {
            DirectStats.palette(queued, true);
        } else {
            DirectStats.palette(queued, false);
            BLEND_PROBE.load(BLEND_LOADED);
            slot = stageState(model, GltfPose.state(model.layout(), BLEND_LOADED, SCRATCH));
            if (shared) {
                queue.blendPalettes.put(BLEND_PROBE.copy(), slot);
            }
        }
        enqueue(queued, resident, pose, slot, light, overlay, argb, variant, Paint.NONE, 0, 0, slots, look);
        DirectStats.submitEnd(queued);
    }

    /** Node {@code state} ({@code GltfPose.state} layout) composed by the bone heap; same state => resident palette. */
    public static void submitState(GemRenderGltfModel model, float[] state, Matrix4f pose, int light, int overlay,
                                   int argb, DirectPass pass, VariantUv variant, TextureSlots slots, DrawLook look) {
        ResidentModel resident = prepare(model, pass, look);
        if (resident == null) {
            return;
        }
        DirectPass queued = prepared;
        PaletteSlot slot = stageState(model, state);
        DirectStats.palette(queued, false);
        enqueue(queued, resident, pose, slot, light, overlay, argb, variant, Paint.NONE, 0, 0, slots, look);
        DirectStats.submitEnd(queued);
    }

    /**
     * A palette the caller posed: final skin matrices (mesh space -> {@code pose} space),
     * {@link GemRenderGltfModel#jointCount} long; {@code morphBlock} null => no morph deltas. Painted like
     * {@link com.wf.gemrender.render.GemRenderInstance#paint}: {@code paint} only on a {@code paintable()} model,
     * {@code restPalette} = its {@code restPalette()}, required painted, ignored unpainted.
     */
    public static void submitPalette(GemRenderGltfModel model, Matrix4f[] palette, @Nullable float[] morphBlock,
                                     Matrix4f pose, int light, int overlay, int argb, DirectPass pass,
                                     VariantUv variant, TextureSlots slots, DrawLook look, Paint paint, int reference,
                                     @Nullable Matrix4f[] restPalette) {
        ResidentModel resident = prepare(model, pass, look);
        if (resident == null) {
            return;
        }
        DirectPass queued = prepared;
        PaletteSlot slot = stage(model, palette, morphBlock);
        int restBase = paint.isNone() ? 0 : BoneBuffer.direct()
                .addSharedPalette(restPalette, model.jointCount());
        DirectStats.palette(queued, false);
        enqueue(queued, resident, pose, slot, light, overlay, argb, variant, paint, reference, restBase, slots, look);
        DirectStats.submitEnd(queued);
    }

    /** Pass {@link #prepare} chose; render thread. */
    private static DirectPass prepared = DirectPass.LEVEL;

    /** Resident model to draw, {@link #prepared} set and stats begun; null => nothing to draw. */
    @Nullable
    private static ResidentModel prepare(GemRenderGltfModel model, DirectPass pass, DrawLook look) {
        RenderSystem.assertOnRenderThread();
        if (look.slotsOnly() && model.slotMeshes()
                .isEmpty() || !DirectProgram.getInstance()
                .ensureCreated()) {
            return null;
        }
        ResidentModel resident = ResidentModels.get(model);
        if (resident == null || resident.parts()
                .isEmpty()) {
            return null;
        }
        prepared = queueFor(pass);
        DirectStats.submitBegin();
        guiQueued |= prepared == DirectPass.GUI;
        return resident;
    }

    private static PassQueue queue(DirectPass pass) {
        return switch (pass) {
            case LEVEL -> frame().level;
            case SHADOW -> frame().shadow;
            default -> SCREEN_QUEUES.computeIfAbsent(pass, key -> new PassQueue());
        };
    }

    private static LevelFrame frame() {
        return FRAMES.get(Math.max(levelDepth - 1, 0));
    }

    /** New level frame on top; returns its depth. {@code rendered}: {@code renderLevel}'s, not a caller's scope. */
    static int pushLevel(boolean outlines, boolean rendered) {
        RenderSystem.assertOnRenderThread();
        levelDepth++;
        hand = false;
        if (FRAMES.size() < levelDepth) {
            FRAMES.add(new LevelFrame());
        }
        LevelFrame frame = frame();
        frame.outlines = outlines;
        frame.sceneDepthTaken = false;
        frame.translucentDepth = 0;
        frame.holdsHands = rendered;
        return levelDepth;
    }

    /** {@code renderHandsWithItems} HEAD / TAIL. */
    public static void handPass(boolean on) {
        hand = on;
    }

    static void popLevel() {
        levelDepth--;
    }

    /** Open frame keeps outline copies. */
    static boolean levelOutlines() {
        return frame().outlines;
    }

    static int levelDepth() {
        return levelDepth;
    }

    /** Open frame still holds LEVEL records (body, held, outline or glint copies). */
    static boolean levelPending() {
        LevelFrame frame = frame();
        return !frame.level.isEmptyWithGlints() || !frame.held.isEmpty() || !frame.outlineCopies.isEmpty();
    }

    private static void enqueue(DirectPass queued, ResidentModel resident, Matrix4f pose, PaletteSlot slot, int light,
                                int overlay, int argb, VariantUv variant, Paint paint, int reference, int restBase,
                                TextureSlots slots, DrawLook look) {
        boolean multi = multiReady();
        // Guest pipelines bind one texture per batch: no merged batches for a pass a pack draws.
        boolean merge = multi && (queued == DirectPass.GUI || guest == null || !guest.active());
        if (look.body()) {
            enqueue(queue(queued), resident, pose, slot, light, overlay, argb, variant, paint, reference, restBase,
                    slots, look.slotsOnly(), look.translucent(), merge, multi);
        }
        if (look.outlined() && queued == DirectPass.LEVEL && levelOutlines()) {
            enqueue(frame().outlineCopies, resident, pose, slot, light, overlay, 0xFF000000 | look.outline(), variant, paint,
                    reference, restBase, slots, look.slotsOnly(), false, merge, multi);
        }
        if (look.body() && look.glint() != DrawLook.Glint.NONE) {
            enqueue(queue(queued).glints(look.glint() == DrawLook.Glint.ITEM), resident, pose, slot, light, overlay,
                    argb, variant, paint, reference, restBase, slots, look.slotsOnly(), false, merge, multi);
        }
    }

    private static void enqueue(PassQueue queue, ResidentModel resident, Matrix4f pose, PaletteSlot slot, int light,
                                int overlay, int argb, VariantUv variant, Paint paint, int reference, int restBase,
                                TextureSlots slots, boolean slotsOnly, boolean translucent, boolean merge,
                                boolean multi) {
        for (ResidentModel.Part part : resident.parts()) {
            if (slotsOnly && part.slot() == null) {
                continue;
            }
            int partLight = light;
            TextureAtlasSprite sprite = null;
            ResourceLocation texture = null;
            if (part.slot() != null) {
                sprite = slots.sprite(part.slot());
                texture = sprite != null ? sprite.atlasLocation() : slots.texture(part.slot());
                if (texture == null) {
                    continue;
                }
                partLight = slots.emissive(part.slot()) ? EMISSIVE : slots.emissionMask(part.slot()) ? light | MASKED : light;
            }
            int textureSlot = !multi ? 0 : texture != null ? DirectTextures.slot(texture) : part.materialSlot();
            Batch batch = merge && textureSlot != 0 && !part.mesh()
                    .morphed() ? queue.merged(part, translucent) : queue.batch(part, texture, sprite, translucent);
            batch.emissionMask = partLight != EMISSIVE && (partLight & MASKED) != 0;
            VariantUv worn = part.material()
                    .bands() == GltfMaterial.OFF_SHEET ? VariantUv.NONE : variant;
            write(batch, batch.reserve(), pose, slot, partLight, overlay, argb, worn, paint, reference, restBase,
                    textureSlot, sprite);
        }
    }

    /** {@link DirectTextures#slot} when the multi program draws; 0 otherwise. */
    private static int textureSlot(ResourceLocation texture) {
        return multiReady() ? DirectTextures.slot(texture) : 0;
    }

    private static PaletteSlot stage(GemRenderGltfModel model, Matrix4f[] palette,
                                     @Nullable float[] morphBlock) {
        BoneBuffer bones = BoneBuffer.direct();
        int boneBase = bones.addPalette(palette, model.jointCount());
        int morphBase = morphBlock == null ? 0
                : bones.addMorphBlock(morphBlock, model.morphs()
                .blockFloats());
        return new PaletteSlot(boneBase, morphBase);
    }

    /** Palette composed from {@code state} by the bone heap; morph weights from it on the CPU. */
    private static PaletteSlot stageState(GemRenderGltfModel model, float[] state) {
        BoneBuffer bones = BoneBuffer.direct();
        int boneBase = bones.addState(model.layout(), state);
        int morphBase = 0;
        if (!model.morphs()
                .isEmpty()) {
            int floats = model.morphs()
                    .blockFloats();
            float[] block = SCRATCH.morphBlock(floats);
            model.morphs()
                    .writeBlock(block, state);
            morphBase = bones.addMorphBlock(block, floats);
        }
        return new PaletteSlot(boneBase, morphBase);
    }

    private static PaletteSlot stagePalette(PassQueue queue, GemRenderGltfModel model,
                                            @Nullable GltfAnimation clip, float seconds, DirectPass pass) {
        float time = clip == null ? 0.0f : clip.loop(seconds);
        int instant = clip == null ? 0 : Math.round(time / QUANTUM_SECONDS);

        PaletteKey key = new PaletteKey(model, clip, instant);
        PaletteSlot cached = queue.palettes.get(key);
        if (cached != null) {
            DirectStats.palette(pass, true);
            return cached;
        }
        DirectStats.palette(pass, false);

        PaletteSlot slot = stageState(model, GltfPose.state(model.layout(), clip, instant * QUANTUM_SECONDS, SCRATCH));
        queue.palettes.put(key, slot);
        return slot;
    }

    private static void write(Batch batch, int offset, Matrix4f pose, PaletteSlot slot, int light,
                              int overlay, int argb, VariantUv variant, Paint paint, int reference, int restBase,
                              int textureSlot, @Nullable TextureAtlasSprite sprite) {
        record(MemoryUtil.memAddress(batch.instances) + offset, pose, slot.boneBase(), slot.morphBase(), light,
                overlay, argb, variant.u(), variant.v(), paint.layer(), paint.tilesPerBlock(), reference, restBase,
                textureSlot, sprite == null ? 0.0f : sprite.getU0(), sprite == null ? 0.0f : sprite.getV0(),
                sprite == null ? 1.0f : sprite.getU1() - sprite.getU0(),
                sprite == null ? 1.0f : sprite.getV1() - sprite.getV0());
    }

    /** One {@link ResidentMesh#INSTANCE_STRIDE} record at {@code address}; {@code direct.vert} reads this layout. */
    static void record(long address, Matrix4f pose, int boneBase, int morphBase, int light, int overlay, int argb,
                       float uOffset, float vOffset, float paintLayer, float paintTiles, int reference, int restBase,
                       int textureSlot, float u0, float v0, float du, float dv) {
        pose.getToAddress(address);

        MemoryUtil.memPutInt(address + 64, boneBase);
        MemoryUtil.memPutInt(address + 68, morphBase);

        if (light == EMISSIVE) {
            MemoryUtil.memPutFloat(address + 72, -1.0f);
            MemoryUtil.memPutFloat(address + 76, -1.0f);
        } else {
            float bias = (light & MASKED) != 0 ? -4.0f : 0.0f;
            MemoryUtil.memPutFloat(address + 72, ((light & 0x7FFF) + 8.0f) / 256.0f + bias);
            MemoryUtil.memPutFloat(address + 76, ((light >>> 16 & 0xFFFF) + 8.0f) / 256.0f);
        }

        MemoryUtil.memPutByte(address + 80, (byte) (argb >> 16 & 0xFF));
        MemoryUtil.memPutByte(address + 81, (byte) (argb >> 8 & 0xFF));
        MemoryUtil.memPutByte(address + 82, (byte) (argb & 0xFF));
        MemoryUtil.memPutByte(address + 83, (byte) (argb >>> 24 & 0xFF));

        MemoryUtil.memPutFloat(address + 84, ((overlay & 0xFFFF) + 0.5f) / 16.0f);
        MemoryUtil.memPutFloat(address + 88, ((overlay >>> 16 & 0xFFFF) + 0.5f) / 16.0f);

        MemoryUtil.memPutFloat(address + 92, uOffset);
        MemoryUtil.memPutFloat(address + 96, vOffset);

        // reference, restBase < 2^24: exact as floats.
        MemoryUtil.memPutFloat(address + 100, paintLayer);
        MemoryUtil.memPutFloat(address + 104, paintTiles);
        MemoryUtil.memPutFloat(address + 108, reference);
        MemoryUtil.memPutFloat(address + 112, restBase);

        // Multi program only: texture slot, slot UV 0..1 -> sprite rectangle.
        MemoryUtil.memPutInt(address + 116, textureSlot);
        MemoryUtil.memPutFloat(address + 120, u0);
        MemoryUtil.memPutFloat(address + 124, v0);
        MemoryUtil.memPutFloat(address + 128, du);
        MemoryUtil.memPutFloat(address + 132, dv);
    }

    private static DirectPass queueFor(DirectPass pass) {
        //? if >=1.21.11 {

        /*return sink == DirectPass.LEVEL && guest != null && guest.active() && guest.shadowPass()
                ? DirectPass.SHADOW : sink;
        *///?} else {
        if (pass != DirectPass.LEVEL) {
            return pass;
        }
        if (levelDepth == 0) {
            return hand ? DirectPass.HAND : DirectPass.GUI;
        }
        return guest != null && guest.active() && guest.shadowPass() ? DirectPass.SHADOW : pass;
        //?}
    }

    @ApiStatus.Internal
    public static void installGuest(DirectGuest installed) {
        guest = installed;
    }

    static void releaseGuest() {
        if (guest != null) {
            guest.release();
        }
    }

    /** {@code renderLevel} HEAD: {@link DirectScope#level()}. */
    @ApiStatus.Internal
    public static void beginLevel() {
        DirectScope.level();
    }

    /** {@code renderLevel} RETURN. */
    @ApiStatus.Internal
    public static void endLevel() {
        DirectScope.endLevel();
    }

    @ApiStatus.Internal
    public static void beginItemFlush() {
        itemFlush = true;
    }

    @ApiStatus.Internal
    public static void endItemFlush() {
        itemFlush = false;
    }

    //? if >=1.21.11 {
	
	/*public static void beginSink(DirectPass pass) {
		sink = pass;
	}

	public static void endSink() {
		flush(sink);
		sink = DirectPass.LEVEL;
	}

	public static void beginItemContext(net.minecraft.world.item.ItemDisplayContext context) {
		itemContext = context;
	}

	public static void endItemContext() {
		itemContext = net.minecraft.world.item.ItemDisplayContext.NONE;
	}

	public static net.minecraft.world.item.ItemDisplayContext itemContext() {
		return itemContext;
	}
    *///?}

    /** GUI submits drawn now (a screen's own models, before what it draws over them). */
    public static void flushGui() {
        if (itemFlush && guiQueued) {
            return;
        }
        flush(DirectPass.GUI);
    }

    /** HAND submits drawn now, into the bound framebuffer with RenderSystem's matrices. */
    public static void flushHand() {
        flush(DirectPass.HAND);
    }

    @ApiStatus.Internal
    public static void flush(DirectPass pass) {
        RenderSystem.assertOnRenderThread();

        if (pass == DirectPass.GUI) {
            guiQueued = false;
        }

        PassQueue queue = queue(pass);
        //? if <26.1 {
        // Only flushLate draws the held ones: a scope has none, and Iris's translucent hand comes after it.
        if (pass == DirectPass.HAND && levelDepth > 0 && frame().holdsHands && guest != null && guest.active()) {
            holdHand(queue);
        }
        //?}
        if (pass == DirectPass.LEVEL) {
            copyHeld(frame().held, queue);
            frame().held.reset();
        }
        draw(pass, queue);
    }

    //? if <26.1 {
    /** A pack's forward translucent programs draw after its deferred passes; the hand is drawn before them. */
    private static void holdHand(PassQueue queue) {
        if (!hasBlended(queue)) {
            return;
        }
        LevelFrame frame = frame();
        if (frame.heldHands == frame.hands.size()) {
            frame.hands.add(new HeldHand());
        }
        HeldHand held = frame.hands.get(frame.heldHands++);
        held.modelView.set(RenderSystem.getModelViewMatrix());
        held.projection.set(DirectVanilla.projection());
        holdBlended(queue, held.queue);
    }

    private static void flushHeldHands(LevelFrame frame) {
        for (int i = 0; i < frame.heldHands; i++) {
            HeldHand held = frame.hands.get(i);
            DirectVanilla.withMatrices(held.modelView, held.projection, () -> draw(DirectPass.HAND, held.queue));
        }
        frame.heldHands = 0;
    }

    private static boolean fabulous() {
        return Vanilla.shaderTransparency() && net.minecraft.client.Minecraft.getInstance().levelRenderer
                .getTranslucentTarget() != null;
    }

    /**
     * Right before translucent terrain. Held blended records: the part a translucent surface covers now, the rest at
     * {@link #flushLate}. Under a pack everything, as it draws translucent entities.
     */
    @ApiStatus.Internal
    public static void beforeTranslucent() {
        LevelFrame frame = frame();
        holdBlended(frame.level, frame.held);
        if (frame.held.isEmpty()) {
            return;
        }
        if (guest != null && guest.active()) {
            flush(DirectPass.LEVEL);
            return;
        }
        if (!frame.sceneDepthTaken) {
            SceneDepth.getInstance()
                    .capture();
            frame.sceneDepthTaken = true;
        }
        //? if water {
        if (!fabulous()) {
            drawCovered(frame, com.wf.gemrender.water.WaterSplit.getInstance()
                    .translucentDepth());
        }
        //?}
    }

    /** Fabulous: terrain went to its own target, composited over the main one later. */
    @ApiStatus.Internal
    public static void afterTranslucent() {
        LevelFrame frame = frame();
        if (frame.held.isEmpty() || !fabulous()) {
            return;
        }
        //? if >=1.21.11 {
        /*// The translucent target is a frame-graph resource, free for reuse once composited: flushLate reads a copy.
        //? if water {
        int depth = com.wf.gemrender.water.WaterSplit.getInstance()
                .keepDepth(net.minecraft.client.Minecraft.getInstance().levelRenderer.getTranslucentTarget());
        Vanilla.intoMainTarget(() -> drawCovered(frame, depth));
        //?}
        *///?} else {
        int previousFramebuffer = glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        Vanilla.bindWrite(Vanilla.mainTarget());
        drawCovered(frame, net.minecraft.client.Minecraft.getInstance().levelRenderer.getTranslucentTarget()
                .getDepthTextureId());
        GlStateManager._glBindFramebuffer(GL30.GL_FRAMEBUFFER, previousFramebuffer);
        //?}
    }

    private static void drawCovered(LevelFrame frame, int translucentDepth) {
        if (translucentDepth == 0) {
            return;
        }
        frame.translucentDepth = translucentDepth;
        copyHeld(frame.held, frame.level);
        frame.covered = true;
        try {
            draw(DirectPass.LEVEL, frame.level);
        } finally {
            frame.covered = false;
        }
    }

    /** After weather and Fabulous's composite: before {@code renderDebug}; 1.21.11, after the frame graph. */
    @ApiStatus.Internal
    public static void flushLate() {
        flush(DirectPass.LEVEL);
        flushHeldHands(frame());
        frame().holdsHands = false;
    }
    //?}

    private static void draw(DirectPass pass, PassQueue queue) {
        PassQueue outlineCopies = frame().outlineCopies;
        boolean outlines = pass == DirectPass.LEVEL && !outlineCopies.isEmpty();
        PassQueue entityGlints = nonEmpty(queue.entityGlints);
        PassQueue itemGlints = nonEmpty(queue.itemGlints);
        if (!outlines && entityGlints == null && itemGlints == null && queue.isEmpty()) {
            queue.reset();
            return;
        }

        if (pass != DirectPass.GUI && guest != null && guest.active()) {
            flushGuest(pass, queue, entityGlints, itemGlints);
            if (!outlines) {
                return;
            }
            // Outline target is vanilla's under a pack too => outline copies take the direct program below.
            entityGlints = null;
            itemGlints = null;
        }

        DirectProgram program = program();
        if (!program.ensureCreated()) {
            queue.reset();
            outlineCopies.reset();
            queue.resetGlints();
            return;
        }

        int previousProgram = glGetInteger(GL_CURRENT_PROGRAM);
        int previousVao = glGetInteger(GL_VERTEX_ARRAY_BINDING);
        boolean previousCull = glGetInteger(GL_CULL_FACE) != 0;
        int previousIndirect = -1;
        int previousParameter = GlState.unbindParameterBuffer();
        PASS_STATE.save();

        DirectStats.flushBegin(pass);

        try {
            BoneBuffer.direct()
                    .uploadAndBind();
            MorphBuffer.getInstance()
                    .bind();
            PaintArray.bind();

            if (pass == DirectPass.HAND) {
                HandLayer.begin();
            }
            Matrix4f modelView = new Matrix4f(Vanilla.modelViewMatrix());
            Matrix4f projection = new Matrix4f(DirectVanilla.projection());
            InstanceRing ring = InstanceRing.direct();
            if (ring.cull()) {
                previousIndirect = glGetInteger(GL40C.GL_DRAW_INDIRECT_BUFFER_BINDING);
            }
            stagedCount = 0;
            if (outlines) {
                STAGED[stagedCount++] = outlineCopies;
            }
            if (entityGlints != null) {
                STAGED[stagedCount++] = entityGlints;
            }
            if (itemGlints != null) {
                STAGED[stagedCount++] = itemGlints;
            }
            STAGED[stagedCount++] = queue;
            stageInstances(projection.mul(modelView, new Matrix4f()), program.isMulti());
            if (program.isMulti()) {
                DirectTextures.bind();
                GL43C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, ComputeBindings.DIRECT_DRAWS, ring.buffer());
                GL43C.glBindBufferBase(GL43C.GL_SHADER_STORAGE_BUFFER, ComputeBindings.DIRECT_RECORDS, ring.mirror());
            }
            if (ring.cull()) {
                glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, ring.mirror());
            }

            program.use();
            program.matrices(modelView, projection);

            Vector3f[] lights = DirectVanilla.lightDirections();
            program.lightDirections(lights[0], lights[1]);
            SightFocus.apply(program, pass == DirectPass.HAND);
            if (pass == DirectPass.LEVEL) {
                program.fog();
            } else {
                program.fogOff();
            }

            GlStateManager._enableDepthTest();
            GlStateManager._depthFunc(GL_LEQUAL);
            // Inherited mask may drop alpha (26.1 GUI pipelines): an atlas slot cleared to alpha 0 stays invisible.
            GlState.colorMask(true, true, true, true);

            DirectVanilla.bindLightAndOverlay(UNIT_OVERLAY, UNIT_LIGHTMAP);

            drawsLastFlush = 0;
            instancesLastFlush = 0;
            LevelFrame frame = frame();
            boolean behindWater = pass == DirectPass.LEVEL && frame.sceneDepthTaken;
            int phase = !behindWater || frame.translucentDepth == 0 ? 0 : frame.covered ? 1 : 2;
            if (phase != 0) {
                int unit = TextureUnits.activate(TextureUnits.TRANSLUCENT_DEPTH);
                glBindTexture(GL_TEXTURE_2D, frame.translucentDepth);
                TextureUnits.restore(unit);
            }
            if (pass == DirectPass.LEVEL && !frame.covered) {
                frame.sceneDepthTaken = false;
                frame.translucentDepth = 0;
            }
            if (outlines) {
                drawOutlines(program, outlineCopies);
            }
            if (pass == DirectPass.LEVEL) {
                DepthRefresh.beforeLevel();
            }
            drawPile(queue, program, false, false);
            program.translucentPhase(phase);
            drawPile(queue, program, true, behindWater);
            program.translucentPhase(0);
            if (entityGlints != null) {
                drawGlint(entityGlints, program, GLINT_ENTITY, glintMatrix(GLINT_ENTITY_X, GLINT_ENTITY_Y));
            }
            if (itemGlints != null) {
                drawGlint(itemGlints, program, GLINT_ITEM, itemGlintMatrix());
            }
            palettesLastFlush = queue.palettes.size() + queue.blendPalettes.size();
        } finally {
            HandLayer.end();
            restoreWorldBones();
            DirectVanilla.unbindTextures(UNIT_ATLAS, UNIT_OVERLAY, UNIT_LIGHTMAP);

            glBindVertexArray(previousVao);
            if (previousIndirect >= 0) {
                glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, previousIndirect);
            }
            GlStateManager._glUseProgram(previousProgram);
            PASS_STATE.restore();
            GlState.restoreParameterBuffer(previousParameter);
            if (previousCull) {
                GlStateManager._enableCull();
            } else {
                GlStateManager._disableCull();
            }
            GlStateManager._activeTexture(GL_TEXTURE0 + UNIT_ATLAS);

            DirectStats.flushEnd(pass, drawsLastFlush, instancesLastFlush);

            queue.reset();
            queue.resetGlints();
        }
    }

    /**
     * Direct and world heaps share {@link BoneBuffer#TEXTURE_UNIT}. Colorwheel binds the world heap at its prepareFrame
     * and draws after direct flushes => direct heap left bound = parts read foreign matrices.
     */
    private static void restoreWorldBones() {
        BoneBuffer.getInstance()
                .bind();
    }

    @Nullable
    private static PassQueue nonEmpty(@Nullable PassQueue queue) {
        return queue == null || queue.isEmpty() ? null : queue;
    }

    /**
     * {@link #flush} of the opaque parts only: blended ones wait for the next {@link #flush} of {@code pass}, so what
     * vanilla draws in between (clouds) goes behind them, not over.
     */
    @ApiStatus.Internal
    public static void flushOpaque(DirectPass pass) {
        RenderSystem.assertOnRenderThread();
        PassQueue queue = queue(pass);
        LevelFrame frame = frame();
        holdBlended(queue, frame.held);
        draw(pass, queue);
        if (pass == DirectPass.LEVEL && !frame.held.isEmpty() && (guest == null || !guest.active())) {
            SceneDepth.getInstance()
                    .capture();
            frame.sceneDepthTaken = true;
        }
    }

    private static boolean hasBlended(PassQueue queue) {
        for (Batch batch : queue.order) {
            if (batch.count > 0 && batch.blended()) {
                return true;
            }
        }
        return false;
    }

    private static void holdBlended(PassQueue queue, PassQueue held) {
        for (Batch batch : queue.order) {
            if (batch.count > 0 && batch.blended()) {
                append(held.like(batch), batch);
                batch.reset();
            }
        }
    }

    private static void copyHeld(PassQueue held, PassQueue queue) {
        for (Batch batch : held.order) {
            if (batch.count > 0) {
                append(queue.like(batch), batch);
            }
        }
    }

    private static void append(Batch to, Batch from) {
        to.emissionMask = from.emissionMask;
        for (int i = 0; i < from.count; i++) {
            int offset = to.reserve();
            MemoryUtil.memCopy(MemoryUtil.memAddress(from.instances) + (long) i * ResidentMesh.INSTANCE_STRIDE,
                    MemoryUtil.memAddress(to.instances) + offset, ResidentMesh.INSTANCE_STRIDE);
        }
    }

    private static List<Batch> live(PassQueue queue) {
        List<Batch> batches = new ArrayList<>(queue.order.size());
        for (Batch batch : queue.order) {
            if (batch.count > 0) {
                batches.add(batch);
            }
        }
        return batches;
    }

    /** Glint copies through the pack's glint program; none in its shadow pass. */
    private static void flushGuest(DirectPass pass, PassQueue queue, @Nullable PassQueue entityGlints,
                                   @Nullable PassQueue itemGlints) {
        DirectStats.flushBegin(pass);
        List<Batch> batches = live(queue);
        int instances = queue.instances();
        if (pass == DirectPass.SHADOW) {
            entityGlints = null;
            itemGlints = null;
        }
        InstanceRing ring = InstanceRing.direct();
        int previousIndirect = ring.cull() ? glGetInteger(GL40C.GL_DRAW_INDIRECT_BUFFER_BINDING) : -1;
        int previousParameter = GlState.unbindParameterBuffer();
        try {
            // Cull samples bones: heap bound + composed before staging.
            BoneBuffer.direct()
                    .uploadAndBind();
            MorphBuffer.getInstance()
                    .bind();
            stagedCount = 0;
            STAGED[stagedCount++] = queue;
            if (entityGlints != null) {
                STAGED[stagedCount++] = entityGlints;
            }
            if (itemGlints != null) {
                STAGED[stagedCount++] = itemGlints;
            }
            stageInstances(guest.viewProjection(GUEST_VIEW_PROJECTION), false);
            if (ring.cull()) {
                glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, ring.mirror());
            }
            if (!batches.isEmpty()) {
                if (pass == DirectPass.LEVEL) {
                    DepthRefresh.beforeLevel();
                }
                guest.flush(pass, batches);
            }
            if (entityGlints != null) {
                guest.flushGlint(pass, live(entityGlints), GLINT_ENTITY,
                        glintMatrix(GLINT_ENTITY_X, GLINT_ENTITY_Y));
            }
            if (itemGlints != null) {
                guest.flushGlint(pass, live(itemGlints), GLINT_ITEM, itemGlintMatrix());
            }
        } finally {
            GlState.restoreParameterBuffer(previousParameter);
            restoreWorldBones();
            queue.resetGlints();
            if (previousIndirect >= 0) {
                glBindBuffer(GL40C.GL_DRAW_INDIRECT_BUFFER, previousIndirect);
            }
            drawsLastFlush = batches.size();
            instancesLastFlush = instances;
            palettesLastFlush = queue.palettes.size() + queue.blendPalettes.size();
            DirectStats.flushEnd(pass, batches.size(), instances);
            queue.reset();
        }
    }

    /**
     * Every non-empty batch of {@link #STAGED} into one ring reservation; guest batches may draw several times from
     * it. {@code viewProjection} non-null on a culling ring: batch table after the records, culled into the mirror.
     */
    private static void stageInstances(@Nullable Matrix4f viewProjection, boolean multi) {
        int instances = 0;
        int batches = 0;
        for (int i = 0; i < stagedCount; i++) {
            instances += STAGED[i].instances();
            batches += STAGED[i].batches();
        }
        int bytes = instances * ResidentMesh.INSTANCE_STRIDE;
        InstanceRing ring = InstanceRing.direct();
        boolean cull = viewProjection != null && ring.cull();
        if (cull) {
            bytes += tableBytes(batches);
        }
        multi &= cull;
        if (multi) {
            bytes += recordBytes(batches * DRAW_BYTES);
        }
        ring.begin(bytes);
        for (int i = 0; i < stagedCount; i++) {
            STAGED[i].stage(ring);
        }
        if (cull) {
            int tableBytes = tableBytes(batches);
            if (TABLE.capacity() < tableBytes) {
                MemoryUtil.memFree(TABLE);
                TABLE = MemoryUtil.memAlloc(Math.max(tableBytes, TABLE.capacity() * 2));
            }
            long table = MemoryUtil.memAddress(TABLE);
            int entry = 0;
            for (int i = 0; i < stagedCount; i++) {
                entry = STAGED[i].table(table, entry, multi);
            }
            long tableByte = (long) ring.write(table, tableBytes) * ResidentMesh.INSTANCE_STRIDE;
            for (int i = 0; i < stagedCount; i++) {
                STAGED[i].commands(tableByte);
            }
            if (multi) {
                int dataBytes = recordBytes(batches * DRAW_BYTES);
                if (DRAWS.capacity() < dataBytes) {
                    MemoryUtil.memFree(DRAWS);
                    DRAWS = MemoryUtil.memAlloc(Math.max(dataBytes, DRAWS.capacity() * 2));
                }
                long draws = MemoryUtil.memAddress(DRAWS);
                for (int i = 0; i < stagedCount; i++) {
                    STAGED[i].drawData(draws);
                }
                drawWord = (int) ((long) ring.write(draws, dataBytes) * ResidentMesh.INSTANCE_STRIDE / 4L);
            }
            ring.commit();
            InstanceCull.dispatch(ring, (int) tableByte, batches, instances, viewProjection);
        } else {
            ring.commit();
        }
    }

    /** Whole records: the next flush's records stay stride-aligned. */
    private static int tableBytes(int batches) {
        return recordBytes(batches * InstanceCull.ENTRY_BYTES);
    }

    private static int recordBytes(int bytes) {
        int stride = ResidentMesh.INSTANCE_STRIDE;
        return (bytes + stride - 1) / stride * stride;
    }

    /** Per-draw entry of the multi program, parallel to the cull table: alpha cutoff, sheet bands. */
    private static final int DRAW_BYTES = 8;
    private static ByteBuffer DRAWS = MemoryUtil.memAlloc(64 * DRAW_BYTES);
    /** This flush's per-draw entries: first word in the ring buffer. */
    private static int drawWord;
    /** 0 unknown, 1 supported, -1 not. */
    private static int multiSupport;

    /** Multi-draw program on a culling ring (indirect commands for every batch) when it builds, else the instanced one. */
    private static DirectProgram program() {
        return multiReady() ? DirectProgram.multi() : DirectProgram.getInstance();
    }

    static boolean multiReady() {
        if (multiSupport == 0) {
            multiSupport = DirectProgram.multiSupported() ? 1 : -1;
        }
        return multiSupport > 0 && InstanceRing.direct()
                .cull() && DirectProgram.multi()
                .ensureCreated();
    }

    private static ByteBuffer TABLE = MemoryUtil.memAlloc(64 * InstanceCull.ENTRY_BYTES);

    private static void drawBatch(Batch batch) {
        InstanceRing ring = InstanceRing.direct();
        if (ring.cull() && batch.indirect) {
            batch.part.mesh()
                    .drawCulled(ring, batch.command);
        } else if (ring.cull()) {
            batch.part.mesh()
                    .drawMirror(ring, batch.first, batch.count);
        } else {
            batch.part.mesh()
                    .draw(ring, batch.first, batch.count);
        }
    }

    /** {@code outlines} as vanilla's outline type draws: entity target, no depth test, no blend, team colour. */
    private static void drawOutlines(DirectProgram program, PassQueue outlines) {
        //? if <1.21.11 {
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        com.mojang.blaze3d.pipeline.RenderTarget target = minecraft.levelRenderer.entityTarget();
        if (target == null) {
            outlines.reset();
            return;
        }
        // Flushed inside another pass => its target, not the main one, comes back.
        int previousFramebuffer = glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        target.bindWrite(false);
        GlStateManager._disableDepthTest();
        GlState.disableBlend();
        program.outline(true);
        program.sceneTest(false);
        program.opaquePass(false);
        try {
            for (Batch batch : outlines.order) {
                if (batch.count == 0) {
                    continue;
                }
                DirectMaterial material = batch.part.material();
                if (material.doubleSided()) {
                    GlStateManager._disableCull();
                } else {
                    GlStateManager._enableCull();
                }
                program.alphaCutoff(Math.max(material.alphaCutoff(), 0.0f));
                program.bands(material.bands());
                bindTexture(program, batch);
                program.uvRegion(batch.sprite);
                drawBatch(batch);
            }
        } finally {
            program.outline(false);
            GlStateManager._enableDepthTest();
            GlStateManager._glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, previousFramebuffer);
            outlines.reset();
        }
        //?} else {
        /*outlines.reset();
        *///?}
    }

    /** Vanilla item glint density follows the atlas size (UV scale 8 over atlas UVs). */
    private static Matrix4f itemGlintMatrix() {
        TextureAtlasAccessor atlas = (TextureAtlasAccessor) net.minecraft.client.Minecraft.getInstance()
                .getTextureManager()
                .getTexture(ITEM_ATLAS);
        return glintMatrix(8.0f * 16.0f / atlas.gemrender$width(), 8.0f * 16.0f / atlas.gemrender$height());
    }

    /** Vanilla's glint texture matrix (scroll, tilt, scale) over the glint coordinate. */
    private static Matrix4f glintMatrix(float scaleX, float scaleY) {
        long scroll = (long) (System.nanoTime() / 1_000_000L * net.minecraft.client.Minecraft.getInstance().options
                .glintSpeed()
                .get() * 8.0);
        return GLINT_MATRIX.translation(-(scroll % 110000L) / 110000.0f, (scroll % 30000L) / 30000.0f, 0.0f)
                .rotateZ((float) (Math.PI / 18.0))
                .scale(scaleX, scaleY, 1.0f);
    }

    /**
     * {@code glints} as vanilla's glint types draw: glint texture scrolled by the texture matrix, added
     * ({@code SRC_COLOR, ONE}), depth tested, no depth write. Divergence: coordinates from mesh position, not UV
     * (slot and atlas UVs span a sub-rectangle).
     */
    private static void drawGlint(PassQueue glints, DirectProgram program, ResourceLocation texture, Matrix4f matrix) {
        net.minecraft.client.Minecraft minecraft = net.minecraft.client.Minecraft.getInstance();
        DirectVanilla.bindTexture(UNIT_GLINT, texture);
        program.glint(matrix, minecraft.options.glintStrength()
                .get()
                .floatValue());
        program.sceneTest(false);
        program.opaquePass(false);
        GlState.enableBlend();
        GlStateManager._blendFuncSeparate(GL_SRC_COLOR, GL_ONE, GL_ZERO, GL_ONE);
        GlStateManager._depthMask(false);
        try {
            for (Batch batch : glints.order) {
                if (batch.count == 0) {
                    continue;
                }
                DirectMaterial material = batch.part.material();
                if (material.doubleSided()) {
                    GlStateManager._disableCull();
                } else {
                    GlStateManager._enableCull();
                }
                program.alphaCutoff(Math.max(material.alphaCutoff(), 0.0f));
                program.bands(material.bands());
                bindTexture(program, batch);
                program.uvRegion(batch.sprite);
                drawBatch(batch);
                drawsLastFlush++;
            }
        } finally {
            program.glintOff();
            DirectVanilla.releaseUnit(UNIT_GLINT);
            glints.reset();
        }
    }

    private static void drawPile(PassQueue queue, DirectProgram program, boolean blended, boolean sceneTest) {
        if (blended && sceneTest) {
            SceneDepth.getInstance()
                    .bind();
        }
        program.sceneTest(blended && sceneTest);
        program.opaquePass(HandLayer.active() && !blended);
        if (program.isMulti()) {
            multiPile(queue, program, blended, sceneTest);
            return;
        }
        for (Batch batch : queue.order) {
            if (batch.count == 0 || batch.blended() != blended) {
                continue;
            }

            DirectMaterial material = batch.part.material();

            if (blended) {
                GlState.enableBlend();

                GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE,
                        GL_ONE_MINUS_SRC_ALPHA);
                GlStateManager._depthMask(false);
                if (sceneTest) {
                    GlStateManager._disableDepthTest();
                }
            } else {
                GlState.disableBlend();
                GlStateManager._depthMask(true);
            }

            if (material.doubleSided()) {
                GlStateManager._disableCull();
            } else {
                GlStateManager._enableCull();
            }

            program.alphaCutoff(material.alphaCutoff());
            program.bands(material.bands());
            DirectVanilla.bindTexture(UNIT_ATLAS, batch.texture != null ? batch.texture : material.texture());
            program.uvRegion(batch.sprite);

            drawBatch(batch);

            drawsLastFlush++;
            instancesLastFlush += batch.count;
        }
    }

    /**
     * {@link #drawPile} as {@code glMultiDrawElementsIndirect} runs over the cull table's commands: a run = table-adjacent
     * batches of one face-cull state, all in {@link DirectTextures} arrays or all one bound texture. Per-draw slot /
     * cutoff / bands / region from {@link #drawWord}.
     */
    private static void multiPile(PassQueue queue, DirectProgram program, boolean blended, boolean sceneTest) {
        if (blended) {
            GlState.enableBlend();
            GlStateManager._blendFuncSeparate(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA, GL_ONE, GL_ONE_MINUS_SRC_ALPHA);
            GlStateManager._depthMask(false);
            if (sceneTest) {
                GlStateManager._disableDepthTest();
            }
        } else {
            GlState.disableBlend();
            GlStateManager._depthMask(true);
        }
        InstanceRing ring = InstanceRing.direct();
        MeshArena.direct()
                .bind(true, ring.mirror(), ring.generation(), 0L);
        Batch head = null;
        int run = 0;
        for (Batch batch : queue.drawOrder) {
            if (batch.blended() != blended) {
                multiRun(program, head, run);
                head = null;
                run = 0;
                continue;
            }
            if (head != null && (batch.command != head.command + (long) run * InstanceCull.ENTRY_BYTES
                    || batch.part.material()
                    .doubleSided() != head.part.material()
                    .doubleSided() || batch.bound() != head.bound() || batch.bound() && !batch.texture()
                    .equals(head.texture()))) {
                multiRun(program, head, run);
                head = null;
                run = 0;
            }
            if (head == null) {
                head = batch;
            }
            run++;
            instancesLastFlush += batch.count;
        }
        multiRun(program, head, run);
        program.drawBase(-1);
    }

    /** Per-batch draw's texture: multi program samples array textures by the instance record. */
    private static void bindTexture(DirectProgram program, Batch batch) {
        if (!program.isMulti() || batch.bound()) {
            DirectVanilla.bindTexture(UNIT_ATLAS, batch.texture());
        }
    }

    private static void multiRun(DirectProgram program, @Nullable Batch head, int run) {
        if (head == null) {
            return;
        }
        if (head.part.material()
                .doubleSided()) {
            GlStateManager._disableCull();
        } else {
            GlStateManager._enableCull();
        }
        if (head.bound()) {
            DirectVanilla.bindTexture(UNIT_ATLAS, head.texture());
        }
        program.drawBase(drawWord + head.entry * (DRAW_BYTES / 4));
        GL43C.glMultiDrawElementsIndirect(GL_TRIANGLES, GL_UNSIGNED_INT, head.command, run, InstanceCull.ENTRY_BYTES);
        drawsLastFlush += run;
        DirectStats.multiDraw();
    }

    static void freeAll() {
        for (PassQueue queue : SCREEN_QUEUES.values()) {
            queue.free();
        }
        SCREEN_QUEUES.clear();
        for (LevelFrame frame : FRAMES) {
            frame.free();
        }
    }

    public static int drawsLastFlush() {
        return drawsLastFlush;
    }

    public static int palettesLastFlush() {
        return palettesLastFlush;
    }

    public static int instancesLastFlush() {
        return instancesLastFlush;
    }

    private static final class Batch implements DirectGuest.Batch {
        private final ResidentModel.Part part;
        @Nullable
        private final ResourceLocation texture;
        /** {@link TextureSlots#sprite}: slot UV spans it in {@link #texture}. */
        @Nullable
        private final TextureAtlasSprite sprite;
        /** Blended whatever the material says: {@link DrawLook#translucent()}. */
        private final boolean translucent;

        private ByteBuffer instances;
        private int count;
        /** Ring index of the records {@link #stage} wrote. */
        private int first;
        /** Culling ring: byte offset of this flush's indirect command in the mirror. */
        private long command;
        /** {@link InstanceCull#worth}: culled, count from {@link #command}; else copied whole. */
        private boolean indirect;
        /** Cull table entry index this flush. */
        private int entry;
        /**
         * Multi program: {@link DirectTextures#slot} of {@link #texture()} (in every record); 0 => bound per run.
         * {@link #merged}: per record.
         */
        private final int slot;
        /** Reskins: every part of this mesh + material, texture per record; {@link #part} = the first. */
        private final boolean merged;
        private boolean emissionMask;

        Batch(ResidentModel.Part part, @Nullable ResourceLocation texture, @Nullable TextureAtlasSprite sprite,
              boolean translucent, int slot, boolean merged) {
            this.part = part;
            this.texture = texture;
            this.sprite = sprite;
            this.translucent = translucent;
            this.slot = slot;
            this.merged = merged;
            this.instances = MemoryUtil.memAlloc(16 * ResidentMesh.INSTANCE_STRIDE);
        }

        @Override
        public boolean emissionMask() {
            return emissionMask;
        }

        /** Multi program: texture bound per run (not in a {@link DirectTextures} array). */
        boolean bound() {
            return !merged && slot == 0;
        }

        int reserve() {
            int offset = count * ResidentMesh.INSTANCE_STRIDE;
            if (offset + ResidentMesh.INSTANCE_STRIDE > instances.capacity()) {
                ByteBuffer grown = MemoryUtil.memAlloc(instances.capacity() * 2);
                MemoryUtil.memCopy(MemoryUtil.memAddress(instances), MemoryUtil.memAddress(grown), offset);
                MemoryUtil.memFree(instances);
                instances = grown;
            }
            count++;
            return offset;
        }

        void reset() {
            count = 0;
        }

        boolean dead() {
            return merged ? !part.mesh()
                    .resident() : part.deleted();
        }

        @Override
        public DirectMaterial material() {
            return part.material();
        }

        @Override
        public boolean blended() {
            return translucent || part.material()
                    .blended();
        }

        @Override
        public ResourceLocation texture() {
            return texture != null ? texture : part.material()
                    .texture();
        }

        @Override
        @Nullable
        public TextureAtlasSprite sprite() {
            return sprite;
        }

        @Override
        public int instances() {
            return count;
        }

        @Override
        public void draw() {
            InstanceRing ring = InstanceRing.direct();
            if (ring.cull() && indirect) {
                part.mesh()
                        .drawGuestCulled(ring, command);
            } else if (ring.cull()) {
                part.mesh()
                        .drawGuestMirror(ring, first, count);
            } else {
                part.mesh()
                        .drawGuest(ring, first, count);
            }
        }

        void free() {
            MemoryUtil.memFree(instances);
            instances = null;
        }
    }

    private static final class PassQueue {
        private final Map<ResidentModel.Part, Batch> batches = new IdentityHashMap<>();
        private final Map<ResidentModel.Part, Batch> translucentBatches = new IdentityHashMap<>();
        private final Map<SlotKey, Batch> slotBatches = new HashMap<>();
        private final SlotKey probe = new SlotKey();
        private final Map<MergeKey, Batch> mergedBatches = new HashMap<>();
        private final MergeKey mergeProbe = new MergeKey();
        private final List<Batch> order = new ArrayList<>();
        /** This flush's cull table order: {@link #arrange}. */
        private final List<Batch> drawOrder = new ArrayList<>();

        private final Map<PaletteKey, PaletteSlot> palettes = new HashMap<>();

        private final Map<BlendKey, PaletteSlot> blendPalettes = new HashMap<>();
        /** {@link #releases} at the last {@link #sweep}. */
        private int swept;

        /** {@link DrawLook#glint()} copies, drawn after this queue's own records; null until first glint. */
        @Nullable
        private PassQueue entityGlints;
        @Nullable
        private PassQueue itemGlints;

        PassQueue glints(boolean item) {
            if (item) {
                return itemGlints == null ? itemGlints = new PassQueue() : itemGlints;
            }
            return entityGlints == null ? entityGlints = new PassQueue() : entityGlints;
        }

        void resetGlints() {
            if (entityGlints != null) {
                entityGlints.reset();
            }
            if (itemGlints != null) {
                itemGlints.reset();
            }
        }

        boolean isEmptyWithGlints() {
            return isEmpty() && (entityGlints == null || entityGlints.isEmpty())
                    && (itemGlints == null || itemGlints.isEmpty());
        }

        /** {@code texture} null => the material's own. */
        Batch batch(ResidentModel.Part part, @Nullable ResourceLocation texture, @Nullable TextureAtlasSprite sprite,
                    boolean translucent) {
            if (texture == null) {
                Map<ResidentModel.Part, Batch> byPart = translucent ? translucentBatches : batches;
                Batch batch = byPart.get(part);
                if (batch == null) {
                    batch = new Batch(part, null, null, translucent, textureSlot(part.material()
                            .texture()), false);
                    byPart.put(part, batch);
                    order.add(batch);
                }
                return batch;
            }
            Batch batch = slotBatches.get(probe.set(part, texture, sprite, translucent));
            if (batch == null) {
                batch = new Batch(part, texture, sprite, translucent, textureSlot(texture), false);
                slotBatches.put(new SlotKey().set(part, texture, sprite, translucent), batch);
                order.add(batch);
            }
            return batch;
        }

        /** Batch of every part sharing {@code part}'s mesh and material (texture aside): one instanced draw. */
        Batch merged(ResidentModel.Part part, boolean translucent) {
            Batch batch = mergedBatches.get(mergeProbe.set(part, translucent));
            if (batch == null) {
                batch = new Batch(part, null, null, translucent, 0, true);
                mergedBatches.put(new MergeKey().set(part, translucent), batch);
                order.add(batch);
            }
            return batch;
        }

        /** {@code queue}'s batch with {@code other}'s key. */
        Batch like(Batch other) {
            return other.merged ? merged(other.part, other.translucent)
                    : batch(other.part, other.texture, other.sprite, other.translucent);
        }

        int instances() {
            int instances = 0;
            for (Batch batch : order) {
                instances += batch.count;
            }
            return instances;
        }

        void stage(InstanceRing ring) {
            for (Batch batch : order) {
                if (batch.count > 0) {
                    batch.first = ring.write(MemoryUtil.memAddress(batch.instances),
                            batch.count * ResidentMesh.INSTANCE_STRIDE);
                }
            }
        }

        int batches() {
            int batches = 0;
            for (Batch batch : order) {
                if (batch.count > 0) {
                    batches++;
                }
            }
            return batches;
        }

        /** Table entries of the staged batches from {@code entry}; returns the next entry. */
        int table(long table, int entry, boolean multi) {
            arrange(multi);
            for (Batch batch : drawOrder) {
                long at = table + (long) entry * InstanceCull.ENTRY_BYTES;
                int indexCount = batch.part.mesh()
                        .indexCount();
                batch.indirect = InstanceCull.worth(batch.count, indexCount, batch.part.boxes());
                MemoryUtil.memPutInt(at, batch.first);
                MemoryUtil.memPutInt(at + 4, batch.count);
                MemoryUtil.memPutInt(at + 8, batch.part.firstBox());
                MemoryUtil.memPutInt(at + 12, batch.indirect ? batch.part.boxes() : 0);
                MemoryUtil.memPutInt(at + 16, indexCount);
                batch.entry = entry;
                MemoryUtil.memPutInt(at + 20, batch.part.mesh()
                        .firstIndex());
                MemoryUtil.memPutInt(at + 24, batch.part.mesh()
                        .firstVertex());
                batch.command = entry++;
            }
            return entry;
        }

        /**
         * {@link #drawOrder}: staged batches; multi => opaque ones grouped (single-sided in arrays, double-sided in
         * arrays, bound textures) for long multi-draw runs, blended ones in submit order (blend order).
         */
        private void arrange(boolean multi) {
            drawOrder.clear();
            if (!multi) {
                for (Batch batch : order) {
                    if (batch.count > 0) {
                        drawOrder.add(batch);
                    }
                }
                return;
            }
            for (int group = 0; group < 4; group++) {
                for (Batch batch : order) {
                    if (batch.count > 0 && group(batch) == group) {
                        drawOrder.add(batch);
                    }
                }
            }
        }

        private static int group(Batch batch) {
            if (batch.blended()) {
                return 3;
            }
            if (batch.bound()) {
                return 2;
            }
            return batch.part.material()
                    .doubleSided() ? 1 : 0;
        }

        /** {@link #DRAW_BYTES} per staged batch at its {@link Batch#entry} of {@code draws}. */
        void drawData(long draws) {
            for (Batch batch : drawOrder) {
                long at = draws + (long) batch.entry * DRAW_BYTES;
                DirectMaterial material = batch.part.material();
                MemoryUtil.memPutFloat(at, material.alphaCutoff());
                MemoryUtil.memPutInt(at + 4, material.bands());
            }
        }

        /** Entry indices from {@link #table} -> byte offsets once the table is placed at {@code tableByte}. */
        void commands(long tableByte) {
            for (Batch batch : order) {
                if (batch.count > 0) {
                    batch.command = tableByte + batch.command * InstanceCull.ENTRY_BYTES;
                }
            }
        }

        boolean isEmpty() {
            for (Batch batch : order) {
                if (batch.count > 0) {
                    return false;
                }
            }
            return true;
        }

        void reset() {
            for (Batch batch : order) {
                batch.reset();
            }
            palettes.clear();
            blendPalettes.clear();
            if (swept != releases) {
                swept = releases;
                sweep();
            }
        }

        private void sweep() {
            drawOrder.clear();
            batches.values()
                    .removeIf(Batch::dead);
            translucentBatches.values()
                    .removeIf(Batch::dead);
            slotBatches.values()
                    .removeIf(Batch::dead);
            mergedBatches.values()
                    .removeIf(Batch::dead);
            order.removeIf(batch -> {
                if (!batch.dead()) {
                    return false;
                }
                batch.free();
                return true;
            });
        }

        /** Batches dropped with their buffers: their parts' meshes are gone. */
        void free() {
            for (Batch batch : order) {
                batch.free();
            }
            order.clear();
            batches.clear();
            translucentBatches.clear();
            slotBatches.clear();
            mergedBatches.clear();
            palettes.clear();
            blendPalettes.clear();
            if (entityGlints != null) {
                entityGlints.free();
            }
            if (itemGlints != null) {
                itemGlints.free();
            }
        }
    }

    /** One open level's LEVEL / SHADOW queues and their side queues. */
    private static final class LevelFrame {
        private final PassQueue level = new PassQueue();
        private final PassQueue shadow = new PassQueue();
        /** {@link DrawLook#outline()} copies: vanilla's entity outline target, inside the LEVEL flush. */
        private final PassQueue outlineCopies = new PassQueue();
        /** Blended records {@link #flushOpaque} held back to the next full LEVEL flush. */
        private final PassQueue held = new PassQueue();
        /** false => outline copies dropped at submit. */
        private boolean outlines = true;
        /** Depth before translucent terrain taken: {@link #held} tests against it, not against water's. */
        private boolean sceneDepthTaken;
        /** Nearest translucent surface, 0 => {@link #held} draws in one piece. */
        private int translucentDepth;
        /** Drawing the part of {@link #held} that surface covers. */
        private boolean covered;
        /** A {@code renderLevel} frame whose {@link #flushLate} is still to come. */
        private boolean holdsHands;
        /** First {@link #heldHands} in use. */
        private final List<HeldHand> hands = new ArrayList<>();
        private int heldHands;

        void free() {
            for (HeldHand held : hands) {
                held.queue.free();
            }
            level.free();
            shadow.free();
            outlineCopies.free();
            held.free();
        }
    }

    private static final class HeldHand {
        private final PassQueue queue = new PassQueue();
        private final Matrix4f modelView = new Matrix4f();
        private final Matrix4f projection = new Matrix4f();
    }

    private record PaletteKey(GemRenderGltfModel model, @Nullable GltfAnimation clip, int instant) {
        @Override
        public boolean equals(Object other) {
            return other instanceof PaletteKey key && key.model == model && key.instant == instant
                    && Objects.equals(key.clip, clip);
        }

        @Override
        public int hashCode() {
            return System.identityHashCode(model) * 31 + instant * 31 + Objects.hashCode(clip);
        }
    }

    private record PaletteSlot(int boneBase, int morphBase) {
    }

    /** Shared mesh + material without its texture; mutable like {@link SlotKey}. */
    private static final class MergeKey {
        private ResidentMesh mesh;
        private DirectMaterial.Mode mode;
        private float cutoff;
        private boolean doubleSided;
        private int bands;
        private boolean translucent;

        MergeKey set(ResidentModel.Part part, boolean translucent) {
            DirectMaterial material = part.material();
            this.mesh = part.mesh();
            this.mode = material.mode();
            this.cutoff = material.alphaCutoff();
            this.doubleSided = material.doubleSided();
            this.bands = material.bands();
            this.translucent = translucent;
            return this;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof MergeKey key && key.mesh == mesh && key.mode == mode && key.cutoff == cutoff
                    && key.doubleSided == doubleSided && key.bands == bands && key.translucent == translucent;
        }

        @Override
        public int hashCode() {
            return ((System.identityHashCode(mesh) * 31 + mode.ordinal()) * 31 + Float.floatToIntBits(cutoff)) * 16
                    + bands * 4 + (doubleSided ? 2 : 0) + (translucent ? 1 : 0);
        }
    }

    /** Mutable for an allocation-free lookup ({@code PassQueue.probe}); stored keys never change. */
    private static final class SlotKey {
        private ResidentModel.Part part;
        private ResourceLocation texture;
        @Nullable
        private TextureAtlasSprite sprite;
        private boolean translucent;

        SlotKey set(ResidentModel.Part part, ResourceLocation texture, @Nullable TextureAtlasSprite sprite,
                    boolean translucent) {
            this.part = part;
            this.texture = texture;
            this.sprite = sprite;
            this.translucent = translucent;
            return this;
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof SlotKey key && key.part == part && key.translucent == translucent
                    && key.sprite == sprite && key.texture.equals(texture);
        }

        @Override
        public int hashCode() {
            return (System.identityHashCode(part) * 31 + texture.hashCode()) * 2 + (translucent ? 1 : 0);
        }
    }
}
