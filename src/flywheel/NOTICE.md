# Vendored: Engine-Room Flywheel on Minecraft 1.21.11

Flywheel by Jozufozu (https://github.com/Engine-Room/Flywheel), taken from **Create Fly**'s 1.21.11 port
(https://github.com/ZurrTum/Create, branch `1.21.11`, commit `b875471`) and renamed back to
`dev.engine_room.flywheel`. Flywheel has no 1.21.11 release of its own.

It is built only where `flywheel_vendored=true` (`versions/1.21.11*`), ships in GemRender's jar as the `flywheel`
mod at `flywheel_vendored_version`, and is stored like the rest of `src` in 1.21.1 spellings, which Stonecutter
rewrites for 1.21.11. `src/flywheelFabric` holds the Fabric platform layer under the same class names as the
NeoForge one. Once upstream publishes 1.21.11, resolve it from maven as the other nodes do and delete both
directories.

## Divergence from Create Fly

- Vanilla's device and textures are cast through `backend/gl/RealGl`, which looks past the wrappers NeoForge puts
  around them while its Blaze3D validation is on (the default in a dev run).
- Package `com.zurrtum.create.client.flywheel` renamed to `dev.engine_room.flywheel`, and its mixins moved from
  Create Fly's mixin packages into `impl/mixin` and `backend/mixin`, with this jar's own mixin configs.
- Removed what only Create needs: catnip config, the Create model wrappers in `BakedModelBufferer` and the merged
  entrypoint. A NeoForge layer (entrypoint, events, config, commands, F3 entry, access transformer) and a Fabric
  one replace it.
- Restored from upstream: Sodium's block-entity render predicate, the Iris shadow-pass check (by reflection, so
  there is no compile dependency on Iris), `api/event`, `lib/visual/ComponentEntityVisual`.
- `lib/model/baked/BakedModelParts` is per loader. On Fabric, quads emitted through the Fabric Renderer API are
  not collected.
- `uniforms/options.glsl` keeps upstream's `flw_hideLightningFlashesOption`; Create Fly's source drops the prefix.
- `BakedModelBufferer.bufferModel` sizes its per-layer flags by layer count; sized by part count, it threw for a
  model with parts in different layers.
- `ModelManagerMixin` hooks `discoverModelDependencies*`: NeoForge moves its body into a longer overload.

## Divergence from upstream 1.0.x behaviour

- `flw_vertexId` is mesh-local (`gl_VertexID - baseVertex`), and `Material#ambientOcclusion` is backported.
- Entity culling bounds and the level's entity getter are reached by mixin (`EntityRendererAccessor`,
  `LevelMixin`), and `DrawManager`/`MeshPool` expose debug accessors.
- State vanilla's backend no longer puts back: the cached program of `GlCommandEncoder` is cleared on every
  `glUseProgram`, the backend binds its own sampler objects over its own textures, and it sets the viewport
  before drawing to the main target.
- No two-sided lighting, as upstream; Golem Core compensates for it.
- `fog/linear_fade.glsl` is Create Fly's, which follows vanilla 1.21.11.

## Licence

Flywheel is MIT-licensed. Create Fly declares its own changes CC0-1.0. GemRender is LGPL-3.0-only. Flywheel's
notice, which must be preserved in any distribution:

```
Copyright (c) 2021-2024 Jozufozu

Permission is hereby granted, free of charge, to any person obtaining
a copy of this software and associated documentation files (the
"Software"), to deal in the Software without restriction, including
without limitation the rights to use, copy, modify, merge, publish,
distribute, sublicense, and/or sell copies of the Software, and to
permit persons to whom the Software is furnished to do so, subject to
the following conditions:

The above copyright notice and this permission notice shall be
included in all copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND,
EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE
LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION
OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION
WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.
```
