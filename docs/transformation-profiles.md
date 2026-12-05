Current rendering revision: see continuous-morph.md. The earlier overlay/fold paths described below are now fallbacks for strains using continuous mesh deformation.

# Transformation profiles and late-stage surface ownership

All twelve shipped strains now use anatomy-specific sequencing. Spider keeps its jointed
GeckoLib limb rig; the bee also has a dedicated fold-and-retract anatomy path; other strains use original baked mob geometry with per-bone
timelines and anticipatory postures. They do not receive duplicate spider rigs or new custom
GeckoLib meshes. Unknown datapack strain IDs retain the generic spread-order fallback.

| Strain | Sequence |
| --- | --- |
| Zombie | Arms reach first, then head and torso/legs change |
| Drowned | Head changes first, then arms and the rest of the body |
| Skeleton | Limbs thin first, then skull and ribcage |
| Piglin | Head changes first, followed by arms and torso/legs |
| Enderman | Limbs lengthen first, then torso and head |
| Creeper | Torso changes first, then rear supports and arms/front supports |
| Wolf | Head changes, tail emerges, then limbs and torso take the quadruped form |
| Phantom | Arms become wings first, tail grows, then legs retract |
| Bee | Wings emerge, then the torso turns/compresses while limbs fold into it before retracting |
| Guardian | Tail emerges before limbs retract into the new core |
| Blaze | Head changes and staggered rod groups appear before torso absorption |
| Spider | Two jointed leg pairs emerge before crouching and abdomen growth |

Paired limbs share the same phase. Anticipatory postures fade before final mob animations
take over. BodyMotion now fades out late for every strain. Local tremor/swelling follows
geometry progress and disappears before the final pose. Frame geometry is recorded even
before deformation starts, so early appendages can attach to the still-human torso.

## Ripple fixes

- Jointed and vanilla spider legs have exclusive ownership. At normalized progress 0.98
  the jointed rig is already straight and is replaced by vanilla geometry; both models are
  never crossfaded over the same depth. This may make the material switch perceptible and
  still needs visual review, but removes the coincident surfaces.
- Base creature surfaces use cutout rendering rather than sorted translucency. Genuine
  secondary overlays and emissive eyes retain their layer render types.
- Infection patches on the player skin and first-person hands use the depth-offset cutout
  render type, rather than rendering directly at the skin's depth.
- A creature shell retains 3% clearance while human skin remains visible. Clearance shrinks
  to vanilla size only after phase 0.98, when the corresponding human bone is hidden.
- At that same phase, the creature uses the original texture rather than a generated noisy
  mask with residual rim pixels. Visibility, texture ownership and clearance share one policy.
- Grown appendages on all supported strains attach to current torso bounds, retaining their
  own proportions rather than inheriting torso stretching.

## Verification and limits

The changed production classes compile on Java 21 against cached Minecraft 1.21.1 and
GeckoLib 4.8.2. The standalone regression check passes 72,072 synthetic poses across the
12 profiles, checking finite rotations, positive dimensions and scaled endpoints. It also
checks growth ordering, paired limbs, surface clearance, exclusive spider-leg ownership,
and actual GeckoLib parsing/baking of the jointed limb asset.

Run `gradlew.bat :common:verifySpiderMorph :fabric:build :neoforge:build` in a normal local
terminal. Full Gradle builds remain blocked in this environment by denied loopback sockets
in Loom's Java HttpClient. No new release jars have been produced. Numerical checks do not
establish visual quality, shader compatibility, ground contact or equipment rendering.

In-game review: compare each strain at 21, 35, 50, 70, 85, 95, 98.5, 99.9 and 100 progress
using `/mutagen set mutagen:<strain> <progress>` and F5. Rotate the camera at 95–99.9 while
standing still, then walk, crouch and reverse progress. Check first-person hands, a second
player, both skin widths, and shader packs separately.
See bee-and-dimensions.md for the dedicated bee revision and shared collision timeline.
