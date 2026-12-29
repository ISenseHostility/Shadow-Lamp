# Shadow Lamp

A small Fabric mod for Minecraft 26.4 with one idea: **shadows are holes.**

Shine the lamp at a wall and step into the light. Your shadow falls on the wall, and wherever it falls you can walk through. When you step out of the light, the wall is solid again.

![A villager's shadow opening a wall, a player's own shadow as a doorway, and a pig falling through a trap that closes above it](docs/preview.png)

## How to use it

1. Craft a **Shadow Lamp** from a redstone lamp, an ender pearl and glass, in any arrangement. It is also in the Redstone Blocks creative tab.
2. Place it. Like a dispenser, the lens faces you.
3. Right-click it, or give it a redstone signal. A short ring of sparks shows how far the light reaches on the wall.
4. Put something in the light.

The lamp remembers what it lit at the moment you switched it on. If you rebuild the wall or the room, switch it off and on again.

## Things to build

- **Secret door:** point a lamp at a plain wall. It opens when you walk up to it and seals behind you. Put a second lamp on the far side to get back out.
- **Mob trap:** hang a lamp above a floor with a pit under it. Anything that walks there falls through its own shadow. That includes you.
- **Lock and key:** place a block in the light to open a hole, and take it away to close it. The closer the block is to the lamp, the bigger the hole.

## The rules

| | |
|---|---|
| Reach | A cone up to 16 blocks long, and about 1.5 blocks wide for every block of distance |
| Depth | One block. A wall two blocks thick stays shut |
| Casts a shadow | Players, mobs, armor stands, boats, minecarts and solid blocks |
| Doesn't | Glass, leaves, torches, dropped items, arrows, paintings, item frames, spectators |
| Can open | Full, solid blocks |
| Never opens | Obsidian, crying obsidian, reinforced deepslate, bedrock, and anything with contents, such as chests and furnaces |

- Only surfaces that face the lamp open, so a lamp aimed at a wall won't open the floor in front of it.
- A hole never closes while someone is standing in it.
- If the lamp is switched off or broken, every hole closes. No block is ever lost.

Data packs can protect more blocks with the block tag `shadowlamp:shadow_proof`.

## Installing

You need [Fabric Loader](https://fabricmc.net/use/) and [Fabric API](https://modrinth.com/mod/fabric-api) for Minecraft 26.4 or 26.4.1. Put `shadow-lamp-1.0.0.jar` in your `mods` folder. In multiplayer, the server and every player need it.

## Building

Needs JDK 25.

```bash
./gradlew build
```

The jar ends up in `build/libs`. To play a development copy:

```bash
./gradlew runClient
```

To check the rules on a headless server:

```bash
./gradlew runGameTest
```

To walk a real player through a wall and take screenshots:

```bash
./gradlew runClientGameTest
```
