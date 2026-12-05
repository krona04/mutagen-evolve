# Guardian collision and creature motion

The guardian's preparatory folding previously started before its collision timeline. `BodyShape` now follows both parts of the compact transformation: the preparatory reduction in height and the final fusion into the mob body. Bee and phantom use the same shared preparation/fusion phases as their render geometry. Eye height follows the changing body as well.

Nonhuman forms progressively stop inheriting the player's crouching/crawling/swimming proportions. In particular, a fully transformed guardian keeps its guardian dimensions underwater instead of compressing to a fraction of its height when the player enters the human swimming pose. Humanoid forms retain normal crouching/swimming behavior. Collision remains Minecraft's axis-aligned body box; fins, spikes, wings and individual animated limbs do not have separate collision shapes.

Vanilla render models now receive the player's sampled water state, velocity, contact with the ground, swimming animation, attack animation and relative health. Creature-specific changes:

- Wolves and spiders use a movement-driven gait, with different stride lengths and bounded body turns. Legs settle when movement stops.
- Creepers use their own stride rate instead of directly inheriting the human walk cycle.
- Guardians animate their tail with a slower rhythm at rest and faster movement while swimming or on land. The orange spines remain extended while swimming. Body pitch follows the swimming trajectory.
- Bees receive ground/velocity state, allowing their vanilla model to fold wings when resting and animate flight when airborne.
- Phantoms tilt with their flight trajectory. Neither guardians nor phantoms inherit a human walking cycle.
- Humanoid swimming and attack animations are copied to the vanilla models, including drowned.

Animation state belongs to each player and advances at most once per game tick. Additional render passes, mirrors or a higher frame rate cannot accelerate the gait/tail animation. The render-only entities do not run mob AI or physics. Ordinary world mobs retain their vanilla behavior.

## Ground movement and landing correction

Guardian player forms now physically hop when moving on dry land from stage IV onward. The upward impulse grows from 0.22 to 0.42 as transformation completes. The hook runs before player travel, so the camera and collision box move with the character. It does not hop in water, in midair, while crouching, while flying, riding, climbing, or while idle. Creative and spectator players are excluded. This replaces the earlier animation-only treatment of land movement.

Phantom and bee player forms have explicit ground poses applied after vanilla model animation. A resting phantom folds its wings and stops its flight tail oscillation; a grounded bee folds its wings and loses its hovering bob even when walking. Landing/takeoff transitions blend per tick. The pose hooks recognize render proxies and leave ordinary mobs unchanged.

Phantom climb/descent pitch uses the opposite convention to guardian head pitch: its renderer rotates the whole body before the model's inverted-Y transform. The sign is corrected, and the hybrid renderer now applies the equivalent model-space rotation, so intermediate and full forms point in the same direction.

## Verification

`./gradlew -Penabled_platforms=fabric :common:verifyCreatureMotion :common:verifySpiderMorph :common:verifyGameplay`

The settings file now honors `enabled_platforms` when including loader projects, so a Fabric-only verification does not initialize NeoForge. The default remains both loaders.

Checks cover 10,001 guardian transition samples, camera bounds, early folding, exact final dimensions in standing/crouching/swimming poses at several scales, preservation of humanoid crouching, bounded turns across the 180-degree boundary, repeated render passes, stopping, swimming and teleport recovery. Existing geometry, pixel texture, renderer-buffer and gameplay checks are also retained.

The prepared collision heights approximate the visible body envelope. The tests verify continuity and timing; visual fit, movement under ceilings and actual Mixin injection still need an in-game check. Pehkui's independent dimension integration is unchanged.

Verified on 2026-11-24: the complete common source set compiled, and all three Gradle verification tasks succeeded (`BUILD SUCCESSFUL`). Motion/collision: 62,169 assertions. Gameplay: 523 assertions covering all 12 strains and 36 abilities. The geometry suite also passed its compact-body, wolf-tail, buffer-switching, pixel-texture and mesh-topology regressions. Output: `build/creature-motion-checks.log`.

Packaging was attempted separately. Fabric compilation succeeded, but the production transformation/source-remapping tasks encountered `ReadOnlyFileSystemException` while writing ZIP contents in the current environment (`build/creature-motion-fabric.log`). The existing release JAR has not been updated. No in-game verification is claimed.

The ground/flight follow-up passed all three Gradle verification tasks on 2026-11-24 (`build/ground-locomotion-checks.log`). Added 562 focused regression assertions, including simulated repeated ballistic hops, real baked bee/phantom model parts at rest and takeoff, and the direction of the rendered nose under both full and hybrid transforms. In-game movement and Mixin execution still require client validation; the release JAR remains unupdated.

## Aquatic physiology follow-up

Guardian data now uses two traits: `aquatic_body` from stage III and `water_dependence` from stage IV. The old guardian `dry_out` trait and short water-effect buffs are removed. The traits appear separately as an advantage and a weakness in the gene tree, with English and Russian descriptions.

Aquatic travel replaces the local player's ordinary water movement while the trait is active. It supplies stronger thrust and neutral buoyancy, preserves collisions, currents, jump/sneak depth control and look-directed sprint swimming, and still scales thrust with movement-speed modifiers. Land hopping remains separate. Full-form movement reaches approximately 6.4 blocks per second before sprinting under the shipped guardian attributes and continuous forward input; the actual rate depends on inputs, effects and collisions.

Gills prevent underwater drowning. Immersion restores the native air supply immediately. On land, vanilla air regeneration is suppressed and the server drains one air unit per tick; the usual 300-unit supply gives fifteen seconds before the bar empties. After the ordinary twenty-tick grace, drowning damage repeats once per second until the player returns to water. Vanilla HUD code already draws bubbles whenever air is below maximum, including on land, so no separate decorative oxygen meter is used. Creative and spectator players are exempt from suffocation. Rain alone does not refill gills.

Underwater vision retains the native biome water color and a subtle water-screen overlay at 35% of its normal opacity. A clear foreground fades into distant water haze, capped at 96 blocks or the configured render distance. Long-enough night vision avoids the previous short-effect blinking. From stage IV, land vision uses a softer haze ending at 32 blocks, with native atmospheric colors that follow the environment, weather and time of day. It no longer forces a blue-gray fog color or paints the land view with the water overlay. Blindness and darkness retain their fog restrictions. The optional guardian post-processing effect fades out while immersed; on land it only slightly reduces saturation, with no color-channel mixing or pixelation. Night vision may linger briefly after leaving water; the land haze still applies immediately.

All three Gradle verification tasks passed again (`build/guardian-aquatic-checks.log`), including 712 new air/propulsion assertions, the ground/flight and collision checks, all geometry suites, and 522 gameplay/data checks. The complete common source set compiles. These checks do not launch the game or validate shader/Mixin execution in a client. The installable release JAR has not been updated.

The 2026-11-25 visual refinement restores native fog palettes, reduces the underwater overlay instead of removing it, softens land fog, and replaces the guardian `bits` pass with `blit`. Camera FOV is not modified. Compilation and the existing movement/physiology checks are run via `:common:compileJava :common:verifyCreatureMotion` (`build/guardian-vision-checks.log`); visual comfort still requires in-game review.
