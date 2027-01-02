<div align="center">

<img src="branding/banner.gif" alt="Shadow Lamp: a figure walks through its own shadow in a wall, and the wall closes behind it" width="100%">

### Shadows are holes. Walk through your own.

[![Build](https://github.com/ISenseHostility/Shadow-Lamp/actions/workflows/build.yml/badge.svg)](https://github.com/ISenseHostility/Shadow-Lamp/actions/workflows/build.yml)
[![License: MIT](https://img.shields.io/badge/license-MIT-ffd36e?labelColor=1a1526)](LICENSE)
![Works on Fabric, Forge and NeoForge](https://img.shields.io/badge/loaders-Fabric_%7C_Forge_%7C_NeoForge-8250b4?labelColor=1a1526)
![Needed on both client and server](https://img.shields.io/badge/side-client_%2B_server-5f5476?labelColor=1a1526)

![Minecraft 1.20.1 LTS](https://img.shields.io/badge/1.20.1-LTS-4fa35a?labelColor=1a1526)
![Minecraft 1.21.1 LTS](https://img.shields.io/badge/1.21.1-LTS-4fa35a?labelColor=1a1526)
![Minecraft 26.x LTS](https://img.shields.io/badge/26.x-LTS-4fa35a?labelColor=1a1526)

[**How it works**](#how-it-works) · [**Ideas**](#things-to-build) · [**Rules**](#the-rules) · [**Download**](#versions) · [**Build it**](#building-from-source)

</div>

<img src="branding/divider.gif" alt="" width="100%">

Shine the lamp at a wall and step into the light. Your shadow falls on the wall, and wherever it falls you can walk through. Step out of the light, and the wall is solid again.

One block, one rule, no menus.

## How it works

1. **Craft** a Shadow Lamp from a redstone lamp, an ender pearl and glass, in any arrangement.
2. **Place** it. Like a dispenser, the lens faces you.
3. **Switch it on** with a right-click or a redstone signal. A short ring of sparks shows how far the light reaches.
4. **Put something in the light.** You, a cow, a block: if it casts a shadow, it opens the wall.

The lamp remembers what it lit at the moment you switched it on. If you rebuild the wall or the room, switch it off and on again.

## Things to build

<table>
<tr>
<td width="50%"><img src="branding/secret-door.gif" alt="A figure walks up to a plain wall, its shadow opens it, and the wall closes behind it" width="100%"></td>
<td><h3>Secret door</h3>Point a lamp at a plain wall. It opens when you walk up to it and seals behind you. Put a second lamp on the far side to get back out.</td>
</tr>
<tr>
<td><img src="branding/mob-trap.gif" alt="A slime walks under a lamp, falls through its own shadow into a pit, and the floor closes above it" width="100%"></td>
<td><h3>Mob trap</h3>Hang a lamp above a floor with a pit under it. Anything that walks there falls through its own shadow. That includes you.</td>
</tr>
<tr>
<td><img src="branding/lock-and-key.gif" alt="A block in the light opens a hole in the wall, and the hole grows as the block moves closer to the lamp" width="100%"></td>
<td><h3>Lock and key</h3>Place a block in the light to open a hole, and take it away to close it. The closer the block is to the lamp, the bigger the hole.</td>
</tr>
</table>

And this is what it looks like in the game:

![A villager's shadow opening a wall, a player's own shadow as a doorway, and a pig falling through a trap that closes above it](docs/preview.png)

## The rules

| | |
|---|---|
| **Reach** | A cone up to 16 blocks long, and about 1.5 blocks wide for every block of distance |
| **Depth** | One block. A wall two blocks thick stays shut |
| **Casts a shadow** | Players, mobs, armor stands, boats, minecarts and solid blocks |
| **Doesn't** | Glass, leaves, torches, dropped items, arrows, paintings, item frames, spectators |
| **Can open** | Full, solid blocks |
| **Never opens** | Obsidian, crying obsidian, reinforced deepslate, bedrock, and anything with contents, such as chests and furnaces |

- Only surfaces that face the lamp open, so a lamp aimed at a wall won't open the floor in front of it.
- A hole never closes while someone is standing in it. If you log out inside one, you come back next to it.
- What is attached to a wall or stands on a floor stays there while the block behind it is a hole: torches, rails, redstone, flowers, a fire on netherrack. Trees keep their leaves.
- Redstone that goes through a wall keeps working while there is a hole in it, and a comparator keeps reading the blocks that are hidden.
- A comparator next to the lamp gives a signal of 1 for every block that is in shadow, up to 15.
- If the lamp is switched off or broken, every hole closes and the same blocks come back.

Data packs can protect more blocks with the block tag `shadowlamp:shadow_proof`.

## Versions

**LTS** means long-term support: these are the Minecraft versions that keep getting updates.

| Minecraft | | Fabric | Forge | NeoForge | Java |
|---|---|:---:|:---:|:---:|:---:|
| **1.20.1** | ![LTS](https://img.shields.io/badge/-LTS-4fa35a) | ✅ | ✅ | ✅ use the Forge file | 17 |
| **1.21.1** | ![LTS](https://img.shields.io/badge/-LTS-4fa35a) | ✅ | ✅ | ✅ | 21 |
| **26.x** (26.1 to 26.4.1) | ![LTS](https://img.shields.io/badge/-LTS-4fa35a) | ✅ | ✅ | ✅ | 25 |

Put the file for your loader and Minecraft version in your `mods` folder. In multiplayer, the server and every player need it. On Fabric you also need [Fabric API](https://www.curseforge.com/minecraft/mc-mods/fabric-api).

## Building from source

Needs JDK 25 to start. Gradle downloads JDK 17 and 21 itself if you don't have them.

```bash
./gradlew build
```

That builds all eight jars and puts them in `dist/`. To build or play just one:

```bash
./gradlew :fabric-1.21.1:build
```

```bash
./gradlew :neoforge-26.x:runClient
```

<details>
<summary><b>How the project is laid out</b></summary>

```
common/                     the mod itself, shared by every jar
versions/<minecraft>/common     what is different in that Minecraft version
versions/<minecraft>/<loader>   the entry point and metadata for one loader
branding/                   the pixel art, and the script that draws it
targets.json                which jar runs on what
```

</details>

<details>
<summary><b>Testing</b></summary>

Game tests on a headless server, which are part of every build:

```bash
./gradlew :fabric-26.x:runGameTest
```

A real client that walks through a wall and takes screenshots:

```bash
./gradlew :fabric-26.x:runClientGameTest
```

A real server of any supported version, with the finished jar in its `mods` folder:

```bash
python3 scripts/smoke_test.py neoforge 1.21.1
```

The same, but with a world from an older release, whose jars are in the folder you name:

```bash
python3 scripts/smoke_test.py neoforge 1.21.1 --upgrade-from old-jars
```

The real game on a real server, played with the mouse and keyboard, also on a slow connection. With two players, one of them logs out inside a hole. Needs Linux with Xvfb, xdotool and ImageMagick:

```bash
python3 scripts/client_test.py neoforge 1.21.1 --players 2
```

</details>

<details>
<summary><b>Publishing to CurseForge</b></summary>

1. Create an API token at [CurseForge > API tokens](https://legacy.curseforge.com/account/api-tokens).
2. On GitHub, under **Settings > Secrets and variables > Actions**, add the token as the secret `CURSEFORGE_TOKEN`, and the project's ID as the variable `CURSEFORGE_PROJECT_ID`.
3. Go to **Actions > Publish to CurseForge > Run workflow**. Tick the dry run box to see what would be uploaded first.

The workflow builds and tests everything before it uploads. The version number comes from `mod_version` in `gradle.properties`. The project page text is in [`docs/curseforge.html`](docs/curseforge.html).

</details>

## License

[MIT](LICENSE) © ISenseHostility

<img src="branding/divider.gif" alt="" width="100%">
