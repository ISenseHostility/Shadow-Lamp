# Changelog

## 1.1.2

- **A fire on netherrack keeps burning** while the ground under it is a hole. Before, it went out within seconds, and your fireplace stayed cold.
- **Trees keep their leaves.** Leaves no longer start to fall when something next to them changes while the log that holds them is a hole.
- A comparator keeps reading a block in the wall, like a copper bulb or a respawn anchor, while it is a hole.
- A redstone lamp or a piston in the wall now also catches up with a signal it missed if the world was saved and loaded in the meantime. Before, it could stay on or off when it came back.

## 1.1.1

- **Redstone in your walls keeps working.** A hole now passes on redstone just like the block it hides. Before, a redstone lamp behind it could go out while the hole was open, and stay out after it closed.
- A redstone lamp or a piston in the wall no longer misses a signal that changes while it is a hole. It catches up when it is back.
- An azalea on a hole no longer grows into a tree with bone meal. Its roots turned the hidden block into dirt. It waits for the ground to come back, like saplings do.
- Minecraft 1.20.1: if the server stops while you stand in a hole, you come back next to the wall, and no longer inside it.

## 1.1.0

- **Comparators can read the lamp.** The signal is 1 for every block of the wall that is in shadow, up to 15. So a lamp can ring a bell when someone walks by, and tell a small shadow from a big one.
- **Four advancements** to find, under Adventure. They start when you switch on your first lamp.
- The lamp says what it does when you point at it in your inventory.
- Minecraft 1.20.1 and 1.21.1: a carved pumpkin on top of two snow blocks in a wall no longer turns into a snow golem when the hole there closes.
- Blocks that were about to do something when a hole opened now do it when they are back. Before, a redstone lamp could stay lit without power.

## 1.0.1

- Flowers, saplings, redstone dust, rails and vines no longer pop off when something next to them changes while the block they are on is a hole.
- If you log out inside a hole, you come back next to it, and no longer inside the wall. A boat you sit in comes along.
- A sapling waits while the ground under it is a hole. Before, a tree could grow there and turn the hidden block into dirt.
- Rooms full of lamps run more smoothly: the lamps now take turns to look for new blocks in their light, and react just as fast.
- Minecraft 26.2: other mods can now read and save the mod's blocks without an error.

## 1.0.0

**First release.** For Minecraft 1.20.1, 1.21.1 and 26.1 to 26.4.1, on Fabric, Forge and NeoForge.
