# Notice

Embium (mod id `embeddium`) is an unofficial modified version of Emberbium for Minecraft 1.20.1 Forge, published by
Siirio. The authors of the work it is based on do not make or support it. It was changed with heavy AI help.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

## Original work

| Project | Author | Base | License | Where the license is stated |
|---|---|---|---|---|
| [Emberbium](https://github.com/shuttheirprayer/Emberbium) | Misanthropy (GitHub: shuttheirprayer) | commit `90eb27e` | LGPL-3.0 | [COPYING](COPYING), [COPYING.LESSER](COPYING.LESSER) |

Emberbium is a fork of [Embeddium](https://github.com/FiniteReality/embeddium) by embeddedt, the Forge port of
[Sodium](https://github.com/CaffeineMC/sodium) by JellySquid and the CaffeineMC contributors. Embium also keeps the
credits of those projects to Asek3 and NanoLive. Embium keeps the license of the work it is based on.

## Changes

| Date | Change |
|---|---|
| 2026-12-08 | Works with Sleepium: jobs that both do go to it (`sleepium.takes`), and its sampler location lookup moved into `ShaderProgramMixin` (LGPL-3.0) |
| 2026-12-10 | Shown name changed to Embium. It no longer travels inside another mod |
| 2026-12-10 | Speed-ups of other open-source mods merged in, listed below |
| 2026-12-12 | Ships without the icon and logo of Emberbium |
| 2026-12-12 | Own repository, on top of the history of Emberbium (before: a folder of Sleepium Continued) |
| 2026-12-30 | Frame generation: in-between frames made by block matching in OpenGL shaders (`client/render/FrameGeneration`), 4x by default, with counters for real and generated frames |
| 2026-12-30 | Frame generation: motion from the depth buffer and the camera matrices, block matching only where they do not fit; the world is captured before the hand |
| 2026-12-30 | Frame generation: the frame rate limit covers real and generated frames together, and spaces them |
| 2026-12-30 | Sleepium Continued is now required on the client |
| 2026-12-19 | With the camera, frustum and culling inputs unchanged, the last walk of visible sections is replayed to the same visitor instead of walking again (`WalkReplay`); Hi-Z draws patches for a shader program with tessellation |

## Code from other projects

"Ported" means the code was taken and adapted. "Rewritten" means it was written anew while reading the original.

| Source | Version | License | Where the license is stated | Use and files |
|---|---|---|---|---|
| [FidelityFX FSR 1.0](https://github.com/GPUOpen-Effects/FidelityFX-FSR), Advanced Micro Devices, Inc., Copyright (c) 2021 | 1.0 | MIT | repository `license.txt`, header of `ffx_fsr1.h` | Ported to GLSL 150: EASU and RCAS passes in `client/render/RenderScale` |
| [Flerovium](https://github.com/MoePus/flerovium), MoePus | 1.2.19 for 1.20.1 | LGPL-3.0 | repository `LICENSE`, jar `mods.toml` | Ported: view-angle mask in `OcclusionCuller`, back faces of far models in `EntityRenderer`, `mixin/extras/culling` (far break particles, far sounds), distant dropped-stack copies in `ItemEntityRendererMixin` |
| [Optimized Block Entities](https://github.com/maDU59/OptimisedBlockEntities), maDU59_ | 1.2.16 for 1.20.1 | LGPL-3.0-or-later | repository `LICENSE`, jar `mods.toml` | Ported: `extras/bakedbe`, `mixin/extras/bakedbe`, with its Amendments, Framed Blocks, Lootr, Pipez, Twilight Forest and modded sign support |
| [SodiumExtras](https://github.com/txnimc/SodiumExtras), toni | 1.0.7 for 1.20.1 | LGPL, `LICENSE.md` says MIT | jar `mods.toml` says LGPL, repository `LICENSE.md` says MIT, repository `gradle.properties` says LGPL-3.0-only | Ported: `org/embeddedt/embeddium/extras`, `mixin/extras` |
| [SodiumLeafCulling](https://github.com/txnimc/SodiumLeafCulling), toni | `de9ec36`, 1.0.1 | MIT | repository `LICENSE.md` and `gradle.properties` | Rewritten: `extras/leaves`, `BlockOcclusionCache`, `BlockRenderer`, options |
| Reese's Sodium Options, FlashyReese | through Embeddium | MIT | `src/main/resources/licenses/rso.txt` | Settings screen parts, already in Emberbium |

License texts travel inside the jar, in `licenses`, beside the LGPL-3.0 and GPL-3.0 texts.
