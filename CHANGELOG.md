# Changelog

## Unreleased

- Ropes: `RopeInstance.bow` sets the direction of the sag (default down). Rope instance layout 84 -> 96 bytes; custom
  rope shaders copy `i.bow` into `GemRenderRope.bow`.

## 0.2.2

- Minecraft 1.21.11 on NeoForge and Fabric. Flywheel has no 1.21.11 release, so Create Fly's port is built into the jar
  as `flywheel` 1.0.6-mc1.21.11 (MIT notice in `META-INF/NOTICE-flywheel.md`). Water and clouds sort against
  order-independent transparency as on 1.21.1. Not on 1.21.11, as on 26.1: scene effects, lens, camera medium, fog and
  glow outlines on the direct path. Golem Core, if installed, must be 1.0.10+.
- 1.21.11 and 26.1: Colorwheel 1.3.3 (djefrey, LGPL-3.0; 26.1/dev plus 1.3.3's fixes, backported to 1.21.11) is
  included, so Flywheel instances draw through Iris shader packs, packs without Colorwheel programs too (fallback mode,
  with a chat warning). 26.1 nests it as its own jar, so an installed or newer Colorwheel replaces it. Without Iris it
  does nothing. Needs Iris 1.10.8+; `-Dgemrender.colorwheel=false` turns it off. Notice:
  `META-INF/NOTICE-colorwheel.md`.
- Fix (26.1): light shafts ran at full strength by day and vanished at night.
- Fix (26.1): worn armour follows the wearer's pose and draws once, with its glint; volumes no longer draw black.
- Fix (26.1, forced water split): no fallback to instancing when a mod gives the main render target a stencil.
- GPU paths (sheet compression, light grid, palette compose, volume fields, direct culling and multi-draw) run on a
  3.x context that has the extensions. NVIDIA gives vanilla and NeoForge 21.11+ exactly the 3.x asked for.
- Direct blended level draws (visors, windscreens) sort against stained glass and water in Fancy and Fabulous (was: drawn
  over both). Not on 26.1.
- Shader packs whose translucent entity program does not blend (Photon): blended direct draws use the pack's hand-water /
  water program (were opaque). Blended hand draws likewise.
- `CoveredSkins.of(wearer, skin, slim)`: player skin without the texels under worn armour. 26.1: the skin unchanged.
- Order-independent transparency is drawn after block entities (was: before them), so it sorts against their depth.
- Dynamic lights work under Iris shader packs (were off): block light level + tint in the pack's own programs, Colorwheel
  included. `Lights.shading()` stays true. Voxy LOD terrain unlit under a pack.
- 26.1: Iris shader packs supported on both loaders for the direct path and lights.
- Order-independent transparency under packs with float or signed targets (Complementary, BSL).
- `SharpText` works on screens while a pack is active.
- `ShaderPacks.dropsMaterials()`: gate paint on this instead of `inUse()`; false under Colorwheel on packs that support it.
- `DirectRenderer.release(model)` frees the model's geometry and draw batches (was: kept until a resource reload).
- Supersampled gun layer: light rim on the focused front sight.
- Direct level draws take vanilla's fog, glint fades with it. 26.1: none yet.
- `DirectStaging.ready(model)`: a model's first direct draw decodes its textures and encodes its meshes off the render
  thread and uploads them 2 ms per frame. Item slots that ask first no longer stall a creative tab.
- Resource reload loads only models something asked for (was: every declared handle). First `get()` or `prefetch()`
  loads the rest.
- `ModelCache.Handle.prefetch()`: passive lane, behind everything being drawn; a `get()` moves it to the front.
- Sheet compression runs on the passive lane.
- Sheets compress on the GPU (GL 4.3 compute, ~2 ms of it per frame in a level). CPU encoder: older GL, a failed shader
  build, or a driver whose blocks do not decode to the picture.
- Atlas painting copies rows and paints a sheet's cells in parallel.
- Loader threads follow frame times while a level is open: from half the pool, down to 1 or up to all.
- Sheets being painted share an off-heap limit: `gemrender.loadPixelsMb` in `wf-hardware.properties`.
- Cached sheet found by its source files, without decoding them.
- Uncompressed sheets keep no copy in main memory.
- Finished sheets upload in 2 MB strips, 3 ms per frame in a level. Eight vehicles from a filled block cache, longest
  frame: 312-2113 -> 54-77 ms.
- Painted sheets: BC7 (was RGBA8), and no surface band where every material is metallic 0, roughness 1 without normal
  map or emission. Three 1024 px variants: 36 -> 6 MB.
- Sheet limit 8192 px per side for compressed sheets (4096 with a normal or metallic-roughness map).
- A sheet with paint or variants is never refused for its size. Past the limit: up to 16384 px and 64 MB with every
  variant at full size; else the first at full size and the others at half, up to 96 MB; else shrunk to fit.
- Paint and variants on a model whose other materials wrap: those materials ignore both.
- Texture-slot meshes ignore the instance's variant.
- A model with a paint mask and an unmasked second texture (interior sheet) is paintable.
- A paint mask that cannot be used is an ERROR naming the model.
- Texture-slot meshes ignore the instance's paint on the direct path.
- LabPBR maps for compressed sheets under Iris; 1x1 for sheets without a surface band.
- Block cache cap 512 MB -> 4 GB.
- Sheet missing from the block cache: model draws at once with an uncompressed preview (longer side ~2048 px), full
  sheet swapped in when encoded. Was invisible until then: up to minutes on a first launch.
- Gaps between atlas cells are zeroed: uninitialised memory there could change the block cache key.

## 0.2.1

- SVG assets load off the model loader pool: HUD icons no longer wait for the startup model queue.
- `Canvas.font(id)`: font of `CharSequence` text.
- Own and Flywheel indirect draws unbind `GL_PARAMETER_BUFFER`. Mesa applies a bound one to non-count draws: with
  Voxy, only the first few sub-draws of a multi-draw rendered (player preview missing torso and limbs).
- Forge 1.20.1: the entity body, render type and buffer hooks are `@WrapOperation`s, as on the other loaders, with
  MixinExtras nested in the jar. The `@Redirect`s they replace crashed at startup ("Redirector gemrender$body ...
  failed injection check") whenever another mod redirected the same `renderToBuffer` call at a higher priority.
- Direct: direct flushes restore the world bone heap afterwards (both share `TextureUnits.BONES`), so Flywheel visuals
  drawn later under a shaderpack (Colorwheel) no longer read the direct heap's matrices; the guest GPU cull runs after
  the direct heap is bound.
- Direct: `LEVEL` submits made inside `renderHandsWithItems` go to the hand pass, not the GUI pass.
- Texture compression: `BlockCompressor`, `BlockCache` and `Libktx` fixes.
- 1.21.1: built against NeoForge 21.1.268 and standalone Sodium 0.8.15 (needs NeoForge 21.1.262 or newer).

## 0.2.0

- Direct path multi-draw: resident meshes share one vertex / index arena (one VAO, no switch per draw); GL 4.6 =>
  each flush pile = `glMultiDrawElementsIndirect` runs over the GPU cull commands, per-draw material from an SSBO by
  `gl_DrawID`. Resource textures of direct models load into GemRender-owned texture arrays (vanilla
  `TextureManager` no longer loads them) so runs span textures. 1176 armour stands: 1176 draws -> ~92 calls,
  armour frame cost 4-7 -> 2.7 ms (radeonsi).
- Resident meshes deduplicated: equal geometry from separate models (reskins) shares one upload, matched by a
  content signature computed at load. 1176 armour models -> 417 meshes.
- Reskins instanced: parts sharing a mesh and material draw as one instanced batch, texture layer per instance
  (multi-draw program reads instance records from an SSBO). 1176 armour stands: 1176 -> 492 sub-draws, flush CPU
  0.27 -> 0.13 ms. Instance record 116 -> 136 bytes.
- 0.2.0, breaking (`DirectRenderer`): every older `submit` overload, `submitSlots`, `submitEntity` and `EntityLook`
  deleted. Now `submit(model, clip, seconds, ...)`, `submit(model, blend, ...)`, `submitState(model, state, ...)`,
  `submitPalette(model, palette, morphBlock, ..., paint, reference, restPalette)`, all ending
  `pass, variant, slots, look`. `DrawLook(body, translucent, outline, glint, slotsOnly)`: `BODY`, `SLOTS_ONLY`,
  `of(..)`.
  `flushGui()` / `flushHand()` for own screens / hand passes; `flush`, `flushOpaque`, `beginItemFlush`,
  `endItemFlush`, `installGuest` internal. `BoneBuffer.lastSharedHits` removed.
- 0.2.0, breaking (armour): `GemRenderArmorModel` and its `IClientItemExtensions.getHumanoidArmorModel` route
  deleted. `ArmorAppearances.register(item, appearance)` replaces the whole vanilla piece (layers, trim, glint; no
  vanilla `getBuffer`, every loader); `ArmorAppearances.draw(..)` -> `WornPose` for custom layers; `setRig` / `rig`
  and `ArmorRig.DEFAULT_BONES` / `PARTS` moved there. `ArmorAppearance`: `slots`, `glint`, `bones`, `space`. Bound
  nodes follow part pivots too (crouch).
- Enchantment glint on the direct path (`DrawLook.Glint`): armour `ArmorAppearance.glint`, items
  `ItemAppearance.glint` (default `stack.hasFoil()`). Entity glint density = vanilla armour layer (64x32: x 0.25,
  y 0.5 /block); item glint = 16 px/block over the live item atlas size, as vanilla's atlas-UV glint. Under a shaderpack: pack's `armor_glint` program.
- Trims: `ArmorAppearance.TRIM_SLOT` meshes take the stack's vanilla trim sprite (vanilla armour layer UVs; legs =>
  inner; provider's `slots` ignored there). `LayerRig.bake / supplier(layer, List<slot>, roots)`: one cube copy per
  slot. `TextureSlots.sprite(slot)`: slot UV 0..1 -> an atlas sprite.
- 26.1: `GL_INVALID_VALUE` in `glUseProgram` at pipeline precompile gone: init-time program restores skip a program
  deleted while current (`GlState.restoreProgram`).
- 26.1 `createLaunchScripts`: `data` run uses moddev's `clientData`.
- Under a shaderpack: outline copies drawn (vanilla entity target); GPU cull with the pass's own matrices (shadow
  camera in the shadow pass).
- `EntityAppearances`: a living entity's model cubes replaced by a GemRender model (type or model class), vanilla
  look kept (translucent, outline, overlay). `PartRig` (nodes follow named parts), `LayerRig` (vanilla layer as a
  model), `TextureSlots.all`, `RigBuilder.attachSlot` / `buildSlots`. <26.1.
- Bone heap frame boundary once per frame (`GameRenderer.render` head): offscreen `renderLevel` feeds and GUI upload
  bursts no longer evict and re-send resident palettes.
- `DirectScope`: own LEVEL queues (body, held, outline, glint) for an offscreen pass; nested `renderLevel` opens one
  itself, so a feed no longer drains or pollutes the main view's queues. `open(false)` drops outline copies.
  `DirectRenderer.beginLevel` / `endLevel` internal. `ParticleBuffer` / `VolumeBuffer` re-bind per scope.
- Breaking: `ParticleEmitter.spawnDecal` returns the absolute slot written (-1 = none).
  `ParticleRegion` (camera-centred emitter set, ticked + reload-aware) and `DecalRing` (decals + support sweep).
- `StaticMesh`: code-built resident one-node mesh for the direct path, per-vertex colour (`MeshGeometry` colours,
  direct vertex attribute 5 = (morph set | mesh-local vertex << 8, RGBA8)).
- Compute passes restore SSBO ranges, full image bindings and copy-read / generic SSBO bindings they touch.
  `palette_compose.comp` bitwise equal to the CPU compose (non-unit quaternions differed). Direct cull boxes of
  released models reused.

- Bloom of glow emission (`ParticleModels.glowing`, glow absorbance materials). `water/Bloom`: absorbance emission (whole stack;
  reduced frames add the 1/factor layer) -> Karis-weighted half-res prefilter -> 13-tap downsample chain (<= 6 levels, min 4 px) ->
  tent upsample accumulating back up -> added to the composite target at the behind / composite stage. No glow frame => no pass.
  `-Dgemrender.bloom=false` off, `-Dgemrender.bloomIntensity` (default 0.6). Emission glow in front of water: bloom lands before
  the water draws (dimmed there). `BloomGlTest` (glTest) runs the shipped shaders on a single texel.

## 0.1.27

- SVG. `Canvas.svg(SvgImage, x0, y0, x1, y1, tint)`: one quad per filled shape, coverage per pixel from the shape's
  quadratic Beziers (Slug algorithm, banded curve + band data in one RGBA32F texture, baked once). Resolution-independent;
  no per-frame triangle cost. `SvgImages.handle(id)` declares an asset (reload-aware like models). `.svg` as a glTF
  material texture: Slug on the render thread via `CanvasTarget` (3 s timeout, JSVG raster fallback), `name@1024.svg` = longest side px (default 512). Vendored: JSVG 2.2.0 (MIT,
  `vendor/jsvg`, package-relocated, Swing / OSGi / SPI stripped, gradient + mask accessors, `Output.isolatesClipPaths`)
  and the Slug reference shaders (MIT, ported to `canvas.frag`; credit in `vendor/slug`). GPU path: fills, strokes, text
  (AWT glyph outlines), solid / linear / radial paints incl. focal point, clip paths. Filters, masks, patterns and raster
  images become raster islands (JSVG at up to 8x / 1536 px, textured quads in z-order; re-baked at higher scale when drawn larger, as a grid of 4096 px tiles past 32 px per unit), as do
  groups with `opacity < 1`. Baked data is cached on disk. A viewport clip that holds a shape no longer goes through `Area` (it multiplied curve counts, differently on Java 17 and 21: dense outline 3.0 -> 0.8 ms). Islands re-bake at higher resolution when drawn larger. Own stroker, dashes included (no Java2D loop-cancellation ticks; Java2D's outline only when ours would exceed 4x its segments, or with `-Dgemrender.svg.fastStrokes=true`). Rotated / skewed draws use 2x2 subpixel Slug rays (45 deg coverage error 9e-4 -> 2.5e-4). Slug texture on reserved unit 7. `CanvasTarget.own(texture)` keeps a foreign texture's sampler
  state on 26.1.

## 0.1.25

- `NativeImage.read` decodes WebP bytes behind any resource path (a `.png` name stays valid): `WebpImages` + `NativeImageReadMixin`,
  pure-Java decoder vendored from jwebp 0.2.0 (MPL-2.0, `vendor/webp`; lossless + lossy, first frame, RGBA only; other
  requested formats throw). 1.20.1 / 1.21.1; 26.1 has no hook. Verified bit-exact on 395 lossless WebP textures.

## 0.1.24

- glTF `EXT_meshopt_compression` / `KHR_meshopt_compression`: glb read through `MeshoptGlb.expand` (pure-Java decoder,
  bit-identical to meshoptimizer except QUATERNION filter, <=1 LSB; views decode in parallel above 128 KB). Plain glb
  pass through untouched. Normalized-int NORMAL / TANGENT / animation outputs (gltfpack quantization) expanded to FLOAT
  at load (vendored readers and `RigSlicer` need float). gltfpack `-c`/`-cc` output loads; Draco still does not.
- 2D `Canvas` and `SharpText` on every version and loader (were 1.21.1 NeoForge only): 1.20.1 and 1.21.1 on Forge,
  NeoForge and Fabric, 26.1 on NeoForge and Fabric. Same API; the one signature difference is the vanilla GUI type
  (`GuiGraphics`, `GuiGraphicsExtractor` on 26.1).
- 26.1: GUI drawing is deferred there, so `Canvas.begin(GuiGraphicsExtractor)` records on the CPU and each
  `flush()`/`suspend()`/`end()` submits one GUI element (rendered offscreen, blitted at its bounds, ordered by overlap
  like vanilla elements). Glyphs of non-atlas providers (player heads, object sprites) are skipped.
- Fix: glyph pages of single-channel fonts (`text_intensity`) were detected by an exact name that never matched.

## 0.1.23

- Opt-in sharp text (1.21.1): a `Screen` implementing `com.wf.gemrender.ui.SharpTextScreen`, or code between
  `SharpText.begin()` and `SharpText.end()`, draws vanilla `Font` text with a sharp-bilinear sampler. Identical to
  vanilla at integer GUI scale; even stems at fractional scale. Other text is untouched; inert under an Iris pack.

## 0.1.22

- 26.1 runs on upstream Flywheel 1.0.7-mc26.1, nested like on 1.20.1 and 1.21.1, instead of GemRender's own fork.
  NeoForge 26.1.2.126 or newer is required (upstream Flywheel's floor). A Flywheel in `mods/` (Create's, for example)
  no longer clashes with GemRender's.
- Fix (26.1): Flywheel sees Iris shader packs. Its backends stand down under a pack, as on 1.20.1 and 1.21.1, instead of
  drawing outside the pack's buffers where the pack painted over them. With Colorwheel's 26.1 build installed,
  instances draw through the pack, shadows included.
- Under an Iris or Oculus shader pack a toast says GemRender's advanced lighting is disabled (the pack replaces the
  shaders the lights are drawn in). Without Colorwheel (or Iris & Oculus Flywheel Compat) a second toast and a chat line
  say instancing is off and models draw on the CPU. Shown on each world join and each time a pack is switched on.
- Fabric: `fabric-api` is now a declared dependency on every version; GemRender's Fabric code already needed it.
- 26.1: Golem Core before 1.0.6 is refused at launch with a message (it calls the old fork's Flywheel API and would
  crash on upstream Flywheel). Update Golem Core, or stay on GemRender 0.1.21.
- Light shafts (1.21.1): every shaded spot light, nearest eight, draws a visible beam in the air. After the level, one
  scissored fullscreen triangle per light clips each view ray against the cone analytically, stops it at scene depth and
  marches a few equi-angular steps through the light's own traced shadow tile (walls and pillars cut the shaft; no extra
  occlusion tracing). Rain thickens it, daylight under open sky fades it. `-Dgemrender.shafts=false` turns it off;
  `gemrender.shaftMax`, `shaftSteps`, `shaftDensity`, `shaftPhase`, `shaftDust` tune it. Other versions: not ported yet.

## 0.1.21

- Fix: a Voxy fork whose LOD shaders the dynamic-light patch cannot fit (Neo-Voxy 0.5.0) no longer crashes the game when
  joining a world. Its LOD terrain is left unlit by GemRender with one warning in the log.

## 0.1.20

- Fix: a resource pack or mod that replaces a vanilla core shader (for example Stellarity's armor shader, which puts the
  `{` of `main()` on its own line) no longer fails the shader reload and leaves the game stuck on the loading screen.
  The dynamic-light patch accepts any spacing around `main()`, and a replaced shader it still cannot patch is left
  unlit by GemRender with one warning in the log.
- Direct path, level pass: opaque parts draw after entities and block entities, blended parts after weather, so clouds
  stay behind them.
- API: `GemRenderGltfModel.slotFrame(slot)` and `DirectRenderer.submitSlots(...)` draw a glTF model's slot meshes at
  an already posed palette.
