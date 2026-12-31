package io.github.isensehostility.shadowlamp;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.fabricmc.fabric.api.client.gametest.v1.world.TestWorldSave;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

/** Plays the mod in a real game window: a player walks through their own shadow, and a mob falls into a trap. */
public class ShadowLampClientTest implements FabricClientGameTest {
	private static final int WALL_Z = 9;
	private static final BlockPos LAMP = new BlockPos(0, -59, 0);

	@Override
	public void runTest(ClientGameTestContext context) {
		TestWorldSave save;
		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			context.getInput().pressKey(options -> options.keyToggleGui);
			run(world, "fill -9 -61 -3 9 -61 16 smooth_stone");
			run(world, "fill -9 -60 9 9 -52 9 stone_bricks");
			run(world, "setblock 0 -60 0 polished_andesite");
			run(world, "setblock 0 -59 0 shadowlamp:shadow_lamp[facing=south]");
			run(world, "effect give @p night_vision infinite 0 true");
			run(world, "tp @p 4.5 -60 -1.5 25 5");
			world.getConnection().waitForChunksRender();
			shot(context, "1-lamp-off");

			world.getServer().runOnServer(server -> flip(server.overworld()));
			context.waitTicks(4);
			shot(context, "2-lamp-on-shows-reach");
			run(world, "summon villager 0.5 -60 5.5 {NoAI:1b,Silent:1b,Rotation:[180f,0f]}");
			context.waitTicks(45);
			shot(context, "3-villager-shadow");
			run(world, "tp @e[type=villager] 0 -200 0");
			context.waitTicks(30);

			walkThrough(context, world, "straight", 0.5, 4.5, false, true);
			walkThrough(context, world, "off-center, across a seam", 3.0, 4.5, false, false);
			walkThrough(context, world, "sprinting", -1.8, 1.5, true, false);

			trap(context, world);
			save = world.getWorldSave();
			quitInsideAHole(context, world);
		}
		// Quitting closed the world. On the way out, the game has to put the player next to the hole.
		try (TestSingleplayerContext world = save.open()) {
			context.waitTicks(20);
			double z = context.computeOnClient(client -> client.player.getZ());
			float health = context.computeOnClient(client -> client.player.getHealth());
			System.out.println("[shadowlamp] came back at z=" + z + " with health " + health);
			if (z > WALL_Z - 0.29 && z < WALL_Z + 1.29 || health < 20) {
				throw new AssertionError("Quitting inside a hole put the player in the wall, at z=" + z + " with health " + health);
			}
			// Next to the wall they are still in the light.
			run(world, "tp @p 0.5 -60 -1.5 0 0");
			context.waitTicks(15);
			if (world.getServer().computeOnServer(server -> countHoles(server.overworld())) != 0) {
				throw new AssertionError("The hole is still open");
			}
		}
	}

	private static void quitInsideAHole(ClientGameTestContext context, TestSingleplayerContext world) {
		run(world, "tp @p 0.5 -60 7.5 0 0");
		context.waitTicks(15);
		run(world, "tp @p 0.5 -60 " + (WALL_Z + 0.5) + " 0 0");
		context.waitTicks(15);
		if (world.getServer().computeOnServer(server -> countHoles(server.overworld())) == 0) {
			throw new AssertionError("The player is not in a hole");
		}
	}

	private static void walkThrough(ClientGameTestContext context, TestSingleplayerContext world, String how, double x, double z, boolean sprint, boolean photos) {
		run(world, "tp @p " + x + " -60 " + z + " 0 0");
		context.waitTicks(15);
		if (photos) {
			shot(context, "4-own-shadow");
		}
		if (sprint) {
			context.getInput().holdControl();
		}
		context.getInput().holdKey(options -> options.keyUp);
		double last = z;
		int stalled = 0;
		int ticks = 0;
		while (last < WALL_Z + 3 && ticks < 100) {
			context.waitTick();
			ticks++;
			double now = context.computeOnClient(client -> client.player.getZ());
			if (ticks > 3 && now - last < 0.05) {
				stalled++;
			}
			if (photos && last < WALL_Z - 1.2 && now >= WALL_Z - 1.2) {
				shot(context, "5-about-to-enter");
			}
			last = now;
		}
		context.getInput().releaseKey(options -> options.keyUp);
		if (sprint) {
			context.getInput().releaseControl();
		}
		System.out.println("[shadowlamp] walked " + how + ": z=" + last + " after " + ticks + " ticks, stalled for " + stalled);
		if (last < WALL_Z + 3) {
			throw new AssertionError("The wall stopped a player walking " + how + " at z=" + last);
		}
		context.waitTicks(10);
		int open = world.getServer().computeOnServer(server -> countHoles(server.overworld()));
		if (open != 0) {
			throw new AssertionError(open + " holes still open after walking " + how);
		}
		if (photos) {
			run(world, "tp @p " + x + " -60 13.5 180 0");
			context.waitTicks(10);
			shot(context, "6-sealed-behind-you");
		}
	}

	private static void trap(ClientGameTestContext context, TestSingleplayerContext world) {
		run(world, "fill 20 -60 0 30 -52 10 stone_bricks hollow");
		run(world, "fill 21 -57 1 29 -57 9 oak_planks");
		run(world, "fill 20 -59 0 30 -53 0 air");
		run(world, "setblock 25 -52 5 shadowlamp:shadow_lamp[facing=down]");
		run(world, "setblock 25 -51 5 redstone_block");
		run(world, "tp @p 25.5 -57 -5.5 0 12");
		run(world, "setblock 25 -58 -6 barrier");
		context.waitTicks(60);
		world.getConnection().waitForChunksRender();
		run(world, "summon pig 25.5 -56 4.5 {NoAI:0b,Silent:1b}");
		context.waitTicks(3);
		shot(context, "7-trap-opens");
		context.waitTicks(40);
		shot(context, "8-trap-closed");
	}

	private static void flip(ServerLevel level) {
		level.setBlockAndUpdate(LAMP, level.getBlockState(LAMP).cycle(ShadowLampBlock.LIT));
	}

	private static int countHoles(ServerLevel level) {
		int holes = 0;
		for (BlockPos pos : BlockPos.betweenClosed(-9, -61, WALL_Z, 9, -52, WALL_Z)) {
			if (level.getBlockState(pos).is(ModContent.shadow)) {
				holes++;
			}
		}
		return holes;
	}

	private static void run(TestSingleplayerContext world, String command) {
		world.getServer().runCommand(command);
	}

	private static void shot(ClientGameTestContext context, String name) {
		context.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withSize(1920, 1080));
	}
}
