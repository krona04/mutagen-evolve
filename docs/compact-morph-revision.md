# Connected bee, guardian and phantom intermediates

CompactMorph now supplies the continuous mesh poses for these three strains. The earlier
independent interpolation of source limbs into destination volume cells stretched the face
and let parts move toward unrelated roots during the middle stages.

The new frame captures the entire source skeleton before any bone is modified. It has two
stages, evaluated from normalized infection progress (21–100):

| Stage | Normalized phase | Approximate progress |
| --- | --- | --- |
| Connected preparation | 0.18–0.58 | 35.2–66.8 |
| Coordinated geometry fusion | 0.58–1 | 66.8–100 |

Preparation keeps the head's cuboid dimensions unchanged and its root at the neck. Arm and
leg roots follow the same torso frame, with a mild crouch and distal shortening. The authored
middle pose replaces, rather than adds to, an existing crouching/swimming torso rotation.
Its hip height is absolute in model coordinates, avoiding extra sinking when already crouched.
Only the coordinated late stage reshapes the cells into their creature endpoints. Source
faces stay opaque and retain the existing pixel-by-pixel infection mask.

- Bee: a modest forward lean, limbs fold close to the body, wings grow over phase 0.20–0.70,
  and insect leg groups grow later over 0.55–0.95. This avoids a fully grown six-leg rig on
  an otherwise unchanged human body.
- Guardian: a compact, mostly upright crouch replaces independent limb movement. The tail
  grows over 0.40–0.90; spikes/eye details are delayed by the existing core-feature policy.
- Phantom: arms spread from the shoulder, preserving their long axis through the transition.
  Destination wing vertices, normals and UV correspondences are rotated into an aligned
  frame, and the final bone rotation cancels that alignment. Wing roots and decorative
  child transforms use the same basis. The tail grows over 0.40–0.90.

All three have reduced involuntary convulsions/twitches, fading out during preparation.
Bee and guardian collision/camera dimension changes now begin at phase 0.30 (44.7 progress),
following the visible preparatory motion; phantom already used this onset. Final dimensions
at 100 are unchanged. Appendage attachment uses the same staged torso envelope as the core,
rather than a separate linear envelope.

Validation: Java 21 compilation passes. CompactMorphCheck bakes the actual vanilla bee,
guardian, phantom and player meshes and samples 18,018 core poses. It checks neck continuity,
unchanged head dimensions before fusion, finite continuous vertex paths, positive dimensions
and exact native geometry endpoints, including both aligned phantom wings. Existing buffer,
pixel-mask, volume-partition and other-strain checks also pass.

An exported orthographic diagnostic of the intermediate core solids was inspected at six
stages. It is a flat geometric preview, not an in-game screenshot, and omits secondary anatomy
and textures. In-game colour/material appearance, dynamic flight and shader output have not
been verified. Full Gradle build was attempted offline with a writable copied cache but failed
while Loom merged Minecraft jars (ReadOnlyFileSystemException); no new release jars were made.

Client review: inspect progress 35, 45, 65, 80, 92, 99.9 and 100 from front/side/rear views,
then repeat while crouching and moving. Compare head-to-neck connections, wing shoulders and
appendage roots. Confirm pixel infection and the final renderer handoff independently.