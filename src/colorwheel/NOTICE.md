# Vendored: Colorwheel

Colorwheel by djefrey (https://github.com/djefrey/Colorwheel), licensed LGPL-3.0, taken from branch `26.1/dev`, commit
`322321b`, plus `7c75dc4` (bind the matrix buffer for the indirect bounding spheres), `b508de6` (fallback mode always on)
and `afc5405` (mixin conflict with Emberlens) from `1.21.1/dev`. With those it matches release 1.3.3. It lets Flywheel
instancing draw through Iris shader packs. Neither Colorwheel 26.1 nor a 1.21.11 version is released.

Built only where `colorwheel_vendored_version` is set (`versions/1.21.11*`, `versions/26.1*`):

- **26.1**: built against upstream Flywheel 1.0.7 into its own jar, mod `colorwheel`, nested in GemRender's jar as
  Flywheel is, so an installed or newer Colorwheel takes its place.
- **1.21.11**: compiled into GemRender's jar beside the vendored Flywheel, as the `colorwheel` mod.

Stored like the rest of `src` in 1.21.1 spellings, which Stonecutter rewrites (glsl-transformer's `Identifier` reads
`ResourceLocation` here). `src/colorwheel` holds upstream's `common` and `neoforge` sources and `src/colorwheelFabric`
its `fabric` sources. Delete both once upstream releases these versions.

## Divergence from upstream

On every version:

- Iris is optional instead of required, so GemRender runs without it. `ClrwlPresence` turns every mixin and
  entrypoint off unless the game is a client with Iris 1.10.8 or newer (the oldest tested; upstream declares 1.10.7)
  and without Iris Flywheel Compat, which upstream declares incompatible instead. `ClrwlMixinPlugin` is on every mixin
  config.
- `-Dgemrender.colorwheel=false` turns it off the same way. The mixins are required ones, so an Iris whose internals
  changed stops the game at startup without it.
- Pack vertex shaders get `gl_MultiTexCoord1/2` as raw light (0..240) with a 1/256 lightmap matrix, as from Iris.
  Upstream scales both by 240, which leaves a pack that applies its own 1/256 (Mellow) too dark.
- The 26.1 meshing mixins and `FogUniformMixin` moved from `mixin/flw` to `mixin/meshing26`, with their own config.
- The Sable mod compat is left out: upstream's sources are commented out whole, and selecting them when Sable was
  installed would fail to load the class.
- `FlwCompat` carries the calls that differ by version, and `ClrwlSamplers` picks texture units by number.
- `AccumulateTimer` runs its task on the client thread: upstream adds the incompatible pack alert to chat from the
  timer thread, which throws after the first line once a new glyph has to be baked.
- NeoForge reads mod versions per mod, not per file, which on 1.21.11 would report GemRender's version.
- Metadata is written from templates (`templates/`); Flywheel and Iris are declared optional.

On 1.21.11, against the vendored 1.0.6-shaped Flywheel:

- Render contexts carry the `Camera`; the engine uses `afterEntities` and `updateRenderOrigin(Camera)`; uniforms read
  the camera as the engine's own uniforms do.
- Translucent geometry is submitted in the main pass after the translucent terrain (its `string` section), where 26.1
  uses the translucent particles call, which 1.21.11 lacks.
- The model bufferer mixins are replaced (`mixin/vendored`, `vendored/`): the engine has one package-private mesh
  emitter and no per-loader emitter managers. Block and fluid ids, emission and mid-block data reach the buffers the
  same way; `FLYWHEEL_BLOCK` stands in for upstream Flywheel's mesh vertex format.
- Fog comes from vanilla `FogRenderer`, as the vendored engine's fog uniform drops the sky and cloud ends.
- Level light directions come from vanilla `Lighting`'s level entry, as upstream Flywheel keeps them.
- Smaller API differences: `RenderSystem.initRenderer`'s arguments, the client chat call, Fabric's command builders.

## Licence

Colorwheel is LGPL-3.0; its licence text is `LICENSE` here and `META-INF/LICENSE-colorwheel` in the jars, which extends
the GPL-3.0 (GemRender's `LICENSE`, `META-INF/LICENSE-GPL-3.0` in the nested jar). This source directory is the
corresponding source. Parts derive from Flywheel (MIT, see `src/flywheel/NOTICE.md` for its notice), from Iris
(shadow culling and uniforms) and, in `downsample.glsl`, FidelityFX SPD and Bevy; their comments are kept.

Colorwheel uses glsl-transformer, which is AGPL-3.0. It is not in these jars: Iris ships it. Upstream's README warns
all the same that this dependency "may affect your ability to distribute Colorwheel", which applies to these jars too.
