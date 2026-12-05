# Spider transformation (0.2 visual revision)

GeckoLib 4.8.2 is a required dependency on Fabric and NeoForge for Minecraft 1.21.1.
Install the appropriate loader's GeckoLib jar separately; Mutagen does not bundle it.

SpiderMorph describes intermediate anatomy. SpiderLegRenderer uses a three-segment
GeckoLib skeleton for each extra limb, an authored geo asset and a chitin texture.
Joint rotations are driven by synced infection progress using custom GeckoLib skeletal
animation, rather than a timed JSON playback clip. The animation resource is deliberately
empty. All three joints are explicitly overwritten per draw; no per-player playback
state accumulates. Progress reversal reverses the animation.

## Sequence

Progress is normalized from 21 to 100. The additional limbs unfold before the human
starts to crouch. Left and right legs in each pair share their growth curve.

| Action | Normalized interval | Approximate infection progress |
| --- | --- | --- |
| Additional front pair unfolds | 0.04–0.27 | 24–42 |
| Additional rear pair unfolds | 0.13–0.36 | 31–49 |
| Human lowers onto supports | 0.34–0.64 | 48–72 |
| Body changes anatomy | 0.48–0.98 | 59–98 |
| Abdomen grows | 0.50–0.84 | 61–87 |
| Human motion fades | 0.60–0.95 | 68–96 |
| Crouch pose settles into animated spider | 0.64–1 | 72–100 |
| Jointed limbs switch exclusively to vanilla limbs | 0.98 | 98.4 |

Limb roots map from the creature's torso bounds to the current intermediate torso bounds.
This moves the attachment points with the changing body, while keeping individual limb
geometry uniformly scaled. The jointed limb straightens before exclusively handing off to the vanilla
geometry. GeoObjectRenderer's default half-block translation is overridden for attachments.
First-person arms retain the existing hand path. Other strains keep their existing
transformation. bodyMorph=false disables the authored spider sequence.

## Verification

`gradlew.bat :common:verifySpiderMorph :fabric:build :neoforge:build`

The standalone regression check seeds the baked bounds cache (accessor mixins require a
Minecraft runtime), evaluates all six bones at 1001 progress values, and checks finite
poses, positive geometry, human endpoints and scaled mob endpoints. It also checks paired
monotonic growth, limbs appearing before abdomen/crouch, and parses and bakes the geo asset
through GeckoLib's actual Gson adapters and model factory, checking its joint hierarchy.

In this environment the changed classes compiled on Java 21 against cached Minecraft
1.21.1 and GeckoLib 4.8.2 APIs; all standalone checks passed. A writable Gradle cache and
in-process Gradle launch got as far as Architectury/Loom configuration. Full builds remain
blocked because the sandbox denies the local socket required by Java HttpClient inside
Loom (Unable to establish loopback connection / Permission denied: connect). No new release
jar was produced. In-game visuals, contact with the ground, equipment, shader compatibility,
slim/wide skins, reversal and rendering remote players still require client validation.

## Client review

In a development world with cheats, enable bodyMorph and hybridRender, use
`/mutagen set mutagen:spider 28`, then inspect 35, 45, 60, 75, 90, 99.9 and 100 with F5.
Use `/mutagen lock` to hold progress (toggle). Repeat while walking, looking around and
crouching; inspect front, side and rear views. Compare 99.9 to 100. Then reverse progress,
check another player's transformation and first-person hands, and verify a non-spider strain.
Cave spider entity types also use this path when supplied by a strain.
See transformation-profiles.md for the shared surface fix and sequencing of all strains.
