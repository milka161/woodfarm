<h1 align="center">Wood Farm</h1>

<p align="center">
  <img src="https://img.shields.io/badge/Minecraft-26.2-62B47A?style=for-the-badge">
  <img src="https://img.shields.io/badge/Fabric-client--side-DBB18C?style=for-the-badge">
  <img src="https://img.shields.io/github/v/release/milka161/woodfarm?style=for-the-badge&color=8b5cf6&label=release">
  <img src="https://img.shields.io/github/license/milka161/woodfarm?style=for-the-badge&color=blue">
</p>

An AFK spruce farm for Minecraft 26.2 (Fabric). Mark an area, press start, and your player fells the spruces in it, collects the saplings, replants them 2x2 and starts over.

It is client side only. The server does not need the mod.

<p align="center">
  <img src="docs/demo.gif" width="90%" alt="The farm at work: felling, unloading, replanting and going to bed">
</p>

*A recorded test run at about 8x speed. The small picture is what the player sees. The axe has Efficiency V.*

## Install

1. Install [Fabric Loader](https://fabricmc.net/use/) and [Fabric API](https://modrinth.com/mod/fabric-api) for Minecraft 26.2.
2. Put the jar from the [latest release](../../releases/latest) into your `mods` folder.

## Use

| Key | What it does |
| --- | --- |
| Numpad 7 | Look at one corner of the area and press it, then do the same at the opposite corner |
| Numpad 7 on a chest or barrel | Logs are brought here when the inventory is nearly full or there is nothing else to do. One stack stays with you. Press again to forget it |
| Numpad 8 | Start and stop |

Both keys can be changed in the controls menu. Walking with your own movement keys also stops the mod.

Bring at least one axe and some food. A sword helps at night.

## What it does

- Finds big 2x2 spruces and small ones in the area. Only trunks on soil with naturally grown leaves count, so log cabins are left alone. Still, draw the area around the trees and not around your house.
- Climbs big trees by cutting a spiral staircase into the trunk, then cuts the rest from the top down.
- Finishes trees that somebody left half cut.
- Waits until the leaves have dropped enough saplings and replants 2x2. Spare saplings open up new places on free ground in the area.
- Uses bone meal on the saplings if there is some in the hotbar.
- Eats when hungry, and puts tools away before they break.
- Goes to the nearest free bed within 48 blocks at night and shuts doors behind it. This sets your spawn point.
- Fights monsters that come close. At 5 hearts or less it disconnects from the server.

None of this makes your player immortal. A creeper or a long fall can still kill you, so do not leave valuables on you.

Some servers forbid automation. Check the rules before you use it.

## Control from outside

The mod writes `woodfarm/status.txt` in the game folder once a second and reads commands from `woodfarm/command.txt`: `start`, `stop` or `goto x y z`.

## Build

Needs Java 25 and Gradle 9.6.

```
gradle build
```

`python tools/playtest.py small broken setup stops chest danger fell night regrow hole fall` plays the test scenes in the real game. `python tools/playtest.py film` followed by `python tools/film.py` makes the video.

## License

MIT
