# Continuous model deformation and wolf tail correction

## Rendering

With bodyMorph and hybridRender enabled, eleven shipped strains now use ContinuousMorph:
wolf, zombie, drowned, skeleton, piglin, enderman, creeper, bee, guardian, phantom and blaze.
Spider keeps its separate jointed GeckoLib appendage path. First-person hands keep their
existing rendering path; disabling hybridRender retains the previous fallback anatomy.

Each source head/torso/limb has a persistent six-quad core. Its vertex positions interpolate
from the actual player cuboid to the corresponding baked creature cuboid, including nested
child transforms. Every core retains nonzero volume. The old player renderer is hidden
because this new mesh owns all six source solids from the first visible stage; it does not
fade the player's limbs out over a second creature shell.

A per-player 288x288 texture atlas replaces individual source-skin pixels with destination pixels through the original seeded InfectionMask and per-bone infection phase.
UV corners are matched by face normal and normalized 3D corner, including mirrored arms.
Downloaded player skins are read from their loaded GPU texture once and cached; resource-pack
textures use the normal image cache. Outer skin-layer pixels are composited according to
player skin-part settings. Wide/slim models and toggled skin layers invalidate the atlas.
The atlas uses nearest filtering and opaque pixels. Material changes never require two
coincident core meshes or alpha-fading the whole body. Outer skin-layer volume is flattened
into this material during the transition.

New ears/muzzles and other secondary cubes grow outward from anchors on the current core.
Planned child parts are excluded from this traversal, so wings, tails and other independently
animated parts are not drawn twice. Drowned outer layers and emissive overlays retain their
layer types, with their appearance driven by material progress. The continuous mesh also
participates in Iris shadow passes instead of leaving the hidden player without geometry.

## Merging anatomy

Bee and guardian use six adjacent, nonoverlapping destination cells of the main creature cube.
The head becomes its forward section; torso, arms and legs become the remaining sections.
Phantom torso/legs use three adjacent cells of its body, while head/wings remain independent.
At the endpoint these cells exactly fill the original creature core and their outer UVs agree
at shared edges. They retain positive volume instead of shrinking limbs to zero. Faces that
will become internal use a neutral target material, avoiding duplicate eye/face patterns
before fusion.

Blaze maps the human torso onto rod part0 and excludes that rod from the independent grown-part
pass. Other mapped limbs become their own rods. No torso disappearance is needed.

Wolf has an authored crouch on the way to the animated quadruped stance. Its original six
solids continuously become skull, torso and four paws. The additional shoulder mass, muzzle,
ears and tail grow as secondary geometry. The tail root follows the pelvis deformation,
while its orientation and proportions are calculated separately from nonuniform body scale.

## Tail animation bug

WolfModel.setupAnim uses the third float animation argument as a tail angle. WolfRenderer
normally supplies Wolf.getTailAngle through its getBob override. MorphPlan used the player's
age instead, rotating the tail by additional radians every tick. MorphPlan now obtains this
parameter from the native entity renderer using a getBob invoker. Other creature-specific
getBob overrides are respected as well.

## Validation

Changed classes compile with Java 21 against cached Minecraft 1.21.1 / GeckoLib 4.8.2 APIs.
The standalone check now includes:

- 42,042 fixed-topology poses using actual baked vanilla wolf core geometry with seven profile
  curves, positive core dimensions, continuous vertex paths and exact scaled endpoints.
- Mirrored source UV correspondence, the native wolf model's tail-angle contract through the
  new parameter-routing helper, and final tail attachment position/orientation.
- 27,027 merge-cell poses, exact core volume and external-area coverage, no overlapping final
  cells, and equal outer UVs at shared seams for six-cell and three-cell mergers.
- The previous 72,072 profile poses, collision timing, legacy bee fallback checks and GeckoLib
  limb model parsing/baking.

Run `gradlew.bat :common:verifySpiderMorph :fabric:build :neoforge:build` from a normal terminal.
Full Gradle builds remain blocked here by local socket permissions in Loom's Java HttpClient;
no new release jar was produced. There was no open Minecraft client to inspect. Tests are
headless geometric checks: they do not validate OpenGL skin readback, shader output, equipment,
walking/crouching silhouettes, or every strain's actual final asset layout in game.

Review wolf with F5 at 21, 35, 50, 70, 85, 95, 99.9 and 100 progress. Let time pass at a locked
progress value to ensure the tail does not accumulate rotation. Check walking, turning and
reversal; inspect the tail root from behind and from the side. Check bee/guardian/phantom
fusion for seams and duplicate faces, blaze for a single part0, and piglin/drowned/enderman
for new features and overlays. Compare standard and slim skins with skin layers toggled.
## Render-buffer crash regression

NeoForge reports crash-2026-11-17_21.49.09-client.txt and
crash-2026-11-17_21.50.27-client.txt both report IllegalStateException: Not building!
from ContinuousMorphRenderer.emit. The renderer held the core VertexConsumer across
getBuffer calls for fur or overlay materials. A shared BufferSource may finish that
builder when another material is selected, making the saved consumer invalid on the next bone.

emit now accepts a draw-time buffer supplier and resolves it immediately before emitting
vertices. No core consumer is retained across bones or nested material draws. The strict
headless MorphBufferCheck invalidates previous consumers on material switches, reproduces
the old failure, and checks 360 production emit calls with interleaved core/overlay/fur
materials. That check and all geometry checks pass; client restart still needs verification.
## Restored pixel infection

continuousMorph now uses Infection.bonePhase for each source bone and the original UUID-seeded
InfectionMask with salt 0. Each atlas pixel selects either the source colour or the creature
colour, never a whole-body RGB interpolation. Mask coordinates are canonical 64x64 source-skin
UV pixels, so changing atlas resolution or deforming a body part does not change the pattern.
At phase 0 all pixels retain the source material, and at phase 1 all use the target material.
The output remains opaque. Secondary overlays use the existing generated pixel-mask textures
instead of a global alpha fade. Atlas updates are keyed by infection progress, including its
early per-bone phases, rather than by the previous global colour-blend factor.

PixelMorphCheck covers 413,696 texel transitions, exact source/target colour selection,
monotonic progressive patches, deterministic seeds, distinct player patterns and unchanged
choices within a source texel. The stale-buffer regression and geometry checks also pass.
This revision has not been visually verified in a running client.
Latest bee/guardian/phantom pose revision: see compact-morph-revision.md. Their final cell partitions remain, but preparation and fusion now use a shared captured skeleton.

## Datapack strains (2026-11-26)

Continuous deformation is now the default for every strain, not only the shipped ones. `ContinuousMorph.supports`
accepts any strain whose model has a `body` part (and resolvable parts for all six bones), except spider/cave spider
entities, which keep the GeckoLib path. Strains outside the `mutagen` namespace use the profile `custom`
(`Strain.profile()`), so a datapack `my_pack:zombie` never inherits the built-in zombie timeline.

- Bone timeline: `window(overall, 0.04 + 0.06 * spreadIndex, 1)` — `spread` order, common finish.
- Bones without a matching part fall back to the torso target (as if absorbed). Arms auto-map to `arms` when a model
  has crossed arms (witch, villagers, illagers).
- Bones that resolve to the same model part share it via `ContinuousMorph.share`: slots along the long axis
  (head, arms, body, legs), pairs split left/right. Only the group's carrier (body, else the first bone) draws extras.
- `MorphCuboid.core` now prefers a part's own cubes and skips inflated ones (vertices outside nominal bounds: hats,
  robes), so an illager's head and torso don't morph towards a transparent outer layer.
- Shipped strains are unchanged: `verifySpiderMorph` passes, and all twelve were compared in game at 75%.

