# Embium

A chunk renderer for Minecraft 1.20.1 Forge, Java 17, client only. Built on
[Emberbium](https://github.com/shuttheirprayer/Emberbium) by Misanthropy (a fork of Embeddium, the Forge port of
Sodium), with features combined from other open-source mods. I made it because keeping many performance mods updated and
not clashing was tiring. Made with heavy AI help.

The authors of those projects do not make or support it. Report problems [here](../../issues), not to them.

Not an official Minecraft product. Not approved by or associated with Mojang or Microsoft.

## You don't have to install these mods if you installed Embium:

- Optimized Block Entities (see the note below)
- Sodium Extras
- Sodium Leaf Culling

Only partly inside (the original does more, and using both together was not tested):

- Flerovium

Note: the block entity part of Embium switches itself off next to Amendments, BCLib, Biomes O' Plenty, Carved Wood,
Clayworks, Ecologics, Every Compat, Framed Blocks, Iron Chests, Lootr, Pipez, Twilight Forest, Vanillin or the mod with
the id `lolmcv`. If you use one of these, keep Optimized Block Entities.

## What to install

- The mod id stays `embeddium`, so that add-ons keep working. Do not install Embeddium, Rubidium or Emberbium beside it
- Do not install OptiFine
- For shaders use Emberlens in place of Oculus. Both have the mod id `oculus`, so only one of them fits
- [Sleepium Continued](https://github.com/Siirio/sleepium-continued), required: Embium and it are installed together

## Build

```
./gradlew build
```

The jar is in `build/libs`. Some mods are compiled against and never shipped, so their jars are not in this repository.
Put them in `libs/`: Entity Model Features, Entity Texture Features, Entity Culling, Blueprint, Vanilla Backport, Fancy
World Animations and Emberlens.

## License

LGPL-3.0 ([COPYING](COPYING), [COPYING.LESSER](COPYING.LESSER)). Code taken from other projects keeps its own notices,
listed in [NOTICE.md](NOTICE.md).
