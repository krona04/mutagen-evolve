Current rendering revision: see continuous-morph.md. The earlier overlay/fold paths described below are now fallbacks for strains using continuous mesh deformation.

# Bee anatomy and collision timing

The former collision timeline interpolated directly from progress / 100. Body visuals
start at infection progress 21, and the authored core shapes start later still. This
changed hitbox width, height and eye height while the player continued to look human.

BodyShape now obtains its dimension phase from TransformationProgress, a common server/client
class with no renderer imports. Width, height, eye height and render scale retain their human
values until the strain's visible core-body phase starts. Both the vanilla scaler and Pehkui
receive this shape. The existing reach progression is preserved separately.

| Core shape | First possible dimension change (infection progress) |
| --- | --- |
| Creeper | 30.48 |
| Bee, guardian | 36.8 |
| Enderman, wolf | 39.96 |
| Skeleton | 40.75 |
| Phantom | 44.7 |
| Drowned | 46.28 |
| Spider, zombie | 47.86 |
| Piglin | 49.44 |
| Blaze | 58.92 |

The curves are continuous smoothsteps and all finish at the existing final dimensions at
100. Unknown datapack strain names start at 21 instead of 0. Decorative wings or tails can
emerge before collision changes. This synchronizes onset, not a per-frame tight fit around
all animated extremities; Minecraft's final mob hitboxes also include their own margins.

BeeMorph replaces generic shrinking for the bee's torso and absorbed human bones. The body
interpolates its centre, orientation and bounds with the same beeBody phase used for collision.
Head/limbs follow the changing torso in local coordinates, tuck toward anchors within it,
then retract. The bee face is part of the vanilla body mesh: its texture reveal is delayed
until the human head starts retracting, and the head is fully hidden before complete shell
coverage. Bee wings grow over normalized phase 0.08–0.55; leg groups over 0.38–0.80.

The original mob geometry, animation and final renderer are retained. First-person hands
continue using their separate existing path. No additional GeckoLib rig is introduced for
the bee in this revision.

Verification: changed production classes compile with Java 21. BeeGeometryCheck tests all
12 collision timelines, 1001 bee torso poses and 5005 folded-limb poses, including unchanged
early anatomy, continuous limb movement and scaled final endpoints. The existing 72,072-pose
suite and GeckoLib asset checks also pass. Tests use synthetic cached bounds and do not
replace client review. Full Gradle/client launch remains restricted by loopback socket access;
no new release jar has been produced here.

In-game review: hold bee progress at 0, 10, 21, 30, 36.8, 45, 60, 75, 90, 98 and 100. Enable
F3+B and compare the core body against its hitbox in F5; repeat while crouching, walking and
flying, then reverse progress. Check vanilla scaling and Pehkui separately, and verify camera
height in first person. Repeat early stages for spider and enderman to check that collision
no longer leads their visible core-body change.