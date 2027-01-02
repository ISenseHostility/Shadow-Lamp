package io.github.isensehostility.shadowlamp;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.painting.Painting;
import net.minecraft.world.entity.decoration.painting.PaintingVariants;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The room: a lamp at one end, a two-thick wall five blocks away, and a floor to stand on. */
public class ShadowLampTests {
	private static final BlockPos LAMP = new BlockPos(3, 3, 0);
	private static final int WALL_Z = 5;
	private static final Vec3 IN_THE_LIGHT = new Vec3(3.5, 2, 3.5);

	private static BlockState lamp(Direction facing) {
		return ModContent.shadowLamp.defaultBlockState().setValue(ShadowLampBlock.FACING, facing);
	}

	private static void room(GameTestHelper test, Block wall) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				test.setBlock(x, 1, z, Blocks.SMOOTH_STONE);
			}
			for (int y = 2; y < 8; y++) {
				test.setBlock(x, y, WALL_Z, wall);
				test.setBlock(x, y, WALL_Z + 1, Blocks.STONE);
			}
		}
		test.setBlock(LAMP, lamp(Direction.SOUTH));
	}

	private static void flip(GameTestHelper test) {
		test.useBlock(LAMP, test.makeMockPlayer(GameType.CREATIVE));
	}

	private static List<BlockPos> holes(GameTestHelper test) {
		List<BlockPos> holes = new ArrayList<>();
		test.forEveryBlockInStructure(pos -> {
			if (test.getBlockState(pos).is(ModContent.shadow)) {
				holes.add(pos.immutable());
			}
		});
		return holes;
	}

	private static void assertHoles(GameTestHelper test, boolean any) {
		List<BlockPos> holes = holes(test);
		test.assertTrue(holes.isEmpty() != any, (any ? "expected holes, found " : "expected a solid wall, found ") + holes);
	}

	@GameTest
	public void wallStaysSolidInFullLight(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		test.assertTrue(test.getBlockEntity(LAMP, ShadowLampBlockEntity.class).litBlockCount() > 20, "lamp should have memorized the wall");
		test.runAfterDelay(15, () -> {
			assertHoles(test, false);
			test.succeed();
		});
	}

	@GameTest
	public void shadowOpensOneLayerAndEveryBlockComesBack(GameTestHelper test) {
		room(test, Blocks.STONE);
		// States and blocks that would react if their surroundings were updated.
		BlockState log = Blocks.OAK_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.X);
		test.setBlock(new BlockPos(3, 2, WALL_Z), log);
		test.setBlock(3, 3, WALL_Z, Blocks.SAND);
		test.setBlock(3, 4, WALL_Z, Blocks.SAND);
		flip(test);
		Entity pig = test.spawnWithNoFreeWill(EntityTypes.PIG, IN_THE_LIGHT);
		test.runAfterDelay(5, () -> {
			test.assertBlockPresent(ModContent.shadow, 3, 2, WALL_Z);
			for (BlockPos hole : holes(test)) {
				test.assertValueEqual(WALL_Z, hole.getZ(), "depth of the hole");
			}
			pig.discard();
		});
		test.runAfterDelay(20, () -> {
			assertHoles(test, false);
			test.assertBlockState(new BlockPos(3, 2, WALL_Z), log);
			test.assertBlockPresent(Blocks.SAND, 3, 3, WALL_Z);
			test.assertBlockPresent(Blocks.SAND, 3, 4, WALL_Z);
			test.succeed();
		});
	}

	@GameTest
	public void obsidianBedrockAndContainersStayShut(GameTestHelper test) {
		room(test, Blocks.OBSIDIAN);
		test.setBlock(3, 2, WALL_Z, Blocks.BEDROCK);
		test.setBlock(3, 3, WALL_Z, Blocks.BARREL);
		flip(test);
		test.assertValueEqual(0, test.getBlockEntity(LAMP, ShadowLampBlockEntity.class).litBlockCount(), "memorized blocks");
		test.spawnWithNoFreeWill(EntityTypes.PIG, IN_THE_LIGHT);
		test.runAfterDelay(10, () -> {
			assertHoles(test, false);
			test.succeed();
		});
	}

	@GameTest(maxTicks = 60)
	public void closerToTheLampMeansABiggerShadow(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		test.setBlock(3, 3, 4, Blocks.GOLD_BLOCK);
		int[] far = new int[1];
		test.runAfterDelay(10, () -> {
			far[0] = holes(test).size();
			test.setBlock(3, 3, 4, Blocks.AIR);
			test.setBlock(3, 3, 2, Blocks.GOLD_BLOCK);
		});
		test.runAfterDelay(30, () -> {
			int near = holes(test).size();
			test.assertValueEqual(1, far[0], "holes behind a block touching the wall");
			test.assertTrue(near >= 4, "expected a bigger hole from a block near the lamp, got " + near);
			test.setBlock(3, 3, 2, Blocks.AIR);
		});
		test.runAfterDelay(45, () -> {
			assertHoles(test, false);
			test.succeed();
		});
	}

	@GameTest
	public void glassAndDroppedItemsCastNoShadow(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		test.setBlock(3, 3, 2, Blocks.GLASS);
		test.spawnItem(Items.DIAMOND, IN_THE_LIGHT);
		test.runAfterDelay(12, () -> {
			assertHoles(test, false);
			test.succeed();
		});
	}

	@GameTest
	public void thingsAlreadyInTheLightAreScenery(GameTestHelper test) {
		room(test, Blocks.STONE);
		test.setBlock(3, 2, 3, Blocks.GOLD_BLOCK);
		test.setBlock(3, 3, 3, Blocks.OAK_SLAB);
		flip(test);
		test.runAfterDelay(12, () -> {
			assertHoles(test, false);
			test.succeed();
		});
	}

	@GameTest(maxTicks = 80)
	public void mobsFallThroughTheirOwnShadow(GameTestHelper test) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				test.setBlock(x, 0, z, Blocks.OBSIDIAN);
				test.setBlock(x, 3, z, Blocks.STONE);
			}
		}
		BlockPos ceilingLamp = new BlockPos(3, 7, 3);
		test.setBlock(ceilingLamp, lamp(Direction.DOWN));
		test.useBlock(ceilingLamp, test.makeMockPlayer(GameType.CREATIVE));
		// Off to the side and across the seam of four blocks: the hardest spot to fall from.
		Entity zombie = test.spawnWithNoFreeWill(EntityTypes.ZOMBIE, new Vec3(5.0, 4, 4.0));
		test.runAfterDelay(40, () -> {
			double y = test.relativeVec(zombie.position()).y;
			test.assertTrue(y < 1.5, "the zombie should be in the pit, but is at height " + y);
			assertHoles(test, false);
			test.succeed();
		});
	}

	@GameTest(maxTicks = 60)
	public void neverClosesOnSomeone(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		Entity pig = test.spawnWithNoFreeWill(EntityTypes.PIG, new Vec3(3.5, 2, 4.4));
		test.runAfterDelay(5, () -> {
			Vec3 inside = test.absoluteVec(new Vec3(3.5, 2, WALL_Z + 0.5));
			pig.teleportTo(inside.x, inside.y, inside.z);
			// Breaking the lamp is the worst case: nothing is left to look after the hole.
			test.setBlock(LAMP, Blocks.AIR);
		});
		test.runAfterDelay(30, () -> {
			test.assertBlockPresent(ModContent.shadow, 3, 2, WALL_Z);
			pig.discard();
		});
		test.runAfterDelay(40, () -> {
			assertHoles(test, false);
			test.assertBlockPresent(Blocks.STONE, 3, 2, WALL_Z);
			test.succeed();
		});
	}

	/** Walks a player-sized body along the wall: wherever it stands, the wall it is about to enter must be open. */
	@GameTest(maxTicks = 400)
	public void youAlwaysFitThroughYourOwnShadow(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		// A zombie is exactly as wide as a player, and a little taller.
		Entity body = test.spawnWithNoFreeWill(EntityTypes.ZOMBIE, new Vec3(2, 2, WALL_Z - 0.31));
		body.setNoGravity(true);
		int stops = 21;
		for (int i = 0; i < stops; i++) {
			double x = 2.0 + i * 0.15;
			test.runAfterDelay(1 + i * 15L, () -> {
				Vec3 spot = test.absoluteVec(new Vec3(x, 2, WALL_Z - 0.31));
				body.teleportTo(spot.x, spot.y, spot.z);
			});
			test.runAfterDelay(4 + i * 15L, () -> {
				AABB ahead = body.getBoundingBox().deflate(1.0E-4).move(0, 0, 0.6);
				test.assertTrue(test.getLevel().noCollision(body, ahead), "the wall is in the way at x=" + x);
				Vec3 away = test.absoluteVec(new Vec3(3.5, 2, -1.5));
				body.teleportTo(away.x, away.y, away.z);
			});
		}
		test.runAfterDelay(stops * 15L + 5, test::succeed);
	}

	@GameTest(maxTicks = 80)
	public void waterDoesNotWashAHoleAway(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		test.setBlock(3, 3, 4, Blocks.GOLD_BLOCK);
		test.runAfterDelay(6, () -> test.setBlock(3, 4, 4, Blocks.WATER));
		test.runAfterDelay(50, () -> {
			test.assertBlockPresent(ModContent.shadow, 3, 3, WALL_Z);
			test.setBlock(3, 3, 4, Blocks.AIR);
		});
		test.runAfterDelay(65, () -> {
			test.assertBlockPresent(Blocks.STONE, 3, 3, WALL_Z);
			test.succeed();
		});
	}

	@GameTest(maxTicks = 160)
	public void paintingsStayUpAndCastNoShadow(GameTestHelper test) {
		room(test, Blocks.STONE);
		BlockPos spot = test.absolutePos(new BlockPos(3, 3, WALL_Z - 1));
		var variant = test.getLevel().registryAccess().lookupOrThrow(Registries.PAINTING_VARIANT).getOrThrow(PaintingVariants.KEBAB);
		Painting painting = new Painting(test.getLevel(), spot, Direction.NORTH, variant);
		test.getLevel().addFreshEntity(painting);
		flip(test);
		test.runAfterDelay(10, () -> {
			assertHoles(test, false);
			test.spawnWithNoFreeWill(EntityTypes.ZOMBIE, IN_THE_LIGHT);
		});
		test.runAfterDelay(140, () -> {
			test.assertBlockPresent(ModContent.shadow, 3, 3, WALL_Z);
			test.assertTrue(painting.isAlive(), "the painting fell off");
			test.succeed();
		});
	}

	@GameTest(maxTicks = 60)
	public void redstoneSwitchesTheLamp(GameTestHelper test) {
		room(test, Blocks.STONE);
		test.setBlock(LAMP.above(), Blocks.REDSTONE_BLOCK);
		test.runAfterDelay(3, () -> {
			test.assertBlockProperty(LAMP, ShadowLampBlock.LIT, true);
			test.assertTrue(test.getBlockEntity(LAMP, ShadowLampBlockEntity.class).litBlockCount() > 20, "lamp should have memorized the wall");
			test.setBlock(LAMP.above(), Blocks.AIR);
		});
		test.runAfterDelay(8, () -> {
			test.assertBlockProperty(LAMP, ShadowLampBlock.LIT, false);
			test.succeed();
		});
	}

	/** A key left in the light must still be a key after the world is reloaded, not become scenery. */
	@GameTest(maxTicks = 60)
	public void survivesSaveAndLoad(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		int lit = test.getBlockEntity(LAMP, ShadowLampBlockEntity.class).litBlockCount();
		test.setBlock(3, 3, 3, Blocks.GOLD_BLOCK);
		test.runAfterDelay(8, () -> {
			assertHoles(test, true);
			for (BlockPos pos : holes(test)) {
				reload(test, pos);
			}
			reload(test, LAMP);
		});
		test.runAfterDelay(20, () -> {
			test.assertValueEqual(lit, test.getBlockEntity(LAMP, ShadowLampBlockEntity.class).litBlockCount(), "memorized blocks after reload");
			assertHoles(test, true);
			test.setBlock(3, 3, 3, Blocks.AIR);
		});
		test.runAfterDelay(35, () -> {
			assertHoles(test, false);
			test.assertBlockPresent(Blocks.STONE, 3, 3, WALL_Z);
			test.succeed();
		});
	}

	private static void reload(GameTestHelper test, BlockPos pos) {
		BlockPos at = test.absolutePos(pos);
		var level = test.getLevel();
		var saved = level.getBlockEntity(at).saveWithFullMetadata(level.registryAccess());
		level.removeBlockEntity(at);
		level.setBlockEntity(BlockEntity.loadStatic(at, level.getBlockState(at), saved, level.registryAccess()));
	}

	/** Lamps take turns to look for new blocks, but each one still has to notice them just as fast. */
	@GameTest(maxTicks = 60)
	public void aBlockInTheLightWorksWithinFiveTicks(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		for (int i = 0; i < 4; i++) {
			// Every place in the four ticks between two looks.
			int start = 5 + i * 11;
			test.runAfterDelay(start, () -> test.setBlock(3, 3, 3, Blocks.GOLD_BLOCK));
			test.runAfterDelay(start + 5, () -> {
				assertHoles(test, true);
				test.setBlock(3, 3, 3, Blocks.AIR);
			});
		}
		test.runAfterDelay(55, test::succeed);
	}

	@GameTest
	public void thingsOnAHoleStay(GameTestHelper test) {
		floorTrap(test, Blocks.GRASS_BLOCK);
		test.setBlock(3, 4, 3, Blocks.POPPY);
		test.setBlock(4, 4, 3, Blocks.REDSTONE_WIRE);
		test.setBlock(3, 4, 4, Blocks.RAIL);
		test.setBlock(3, 6, 3, Blocks.GOLD_BLOCK);
		test.runAfterDelay(8, () -> {
			for (BlockPos pos : List.of(new BlockPos(3, 3, 3), new BlockPos(4, 3, 3), new BlockPos(3, 3, 4))) {
				test.assertBlockPresent(ModContent.shadow, pos);
			}
			test.setBlock(4, 4, 4, Blocks.GLASS);
			test.setBlock(2, 4, 3, Blocks.GLASS);
			test.assertBlockPresent(Blocks.POPPY, 3, 4, 3);
			test.assertBlockPresent(Blocks.REDSTONE_WIRE, 4, 4, 3);
			test.assertBlockPresent(Blocks.RAIL, 3, 4, 4);
			// The hole isn't soil for everything: a cactus could never stand on grass.
			test.assertFalse(Blocks.CACTUS.defaultBlockState().canSurvive(test.getLevel(), test.absolutePos(new BlockPos(3, 4, 3))), "a hole in grass can't hold a cactus");
			test.succeed();
		});
	}

	@GameTest
	public void aSaplingWaitsForItsGround(GameTestHelper test) {
		floorTrap(test, Blocks.PODZOL);
		BlockPos sapling = new BlockPos(3, 4, 3);
		test.setBlock(sapling, Blocks.OAK_SAPLING);
		test.setBlock(3, 6, 3, Blocks.GOLD_BLOCK);
		test.runAfterDelay(8, () -> {
			test.assertBlockPresent(ModContent.shadow, 3, 3, 3);
			grow(test, sapling);
			test.assertBlockState(sapling, Blocks.OAK_SAPLING.defaultBlockState());
			test.setBlock(3, 6, 3, Blocks.AIR);
		});
		test.runAfterDelay(18, () -> {
			test.assertBlockPresent(Blocks.PODZOL, 3, 3, 3);
			grow(test, sapling);
			test.assertBlockState(sapling, Blocks.OAK_SAPLING.defaultBlockState().setValue(SaplingBlock.STAGE, 1));
			test.succeed();
		});
	}

	private static void grow(GameTestHelper test, BlockPos sapling) {
		BlockPos pos = test.absolutePos(sapling);
		((SaplingBlock) Blocks.OAK_SAPLING).advanceTree(test.getLevel(), pos, test.getLevel().getBlockState(pos), test.getLevel().getRandom());
	}

	/** A floor at 3 with a pit under it, and a lamp above it that is on. */
	private static void floorTrap(GameTestHelper test, Block floor) {
		for (int x = 0; x < 8; x++) {
			for (int z = 0; z < 8; z++) {
				test.setBlock(x, 0, z, Blocks.OBSIDIAN);
				test.setBlock(x, 3, z, floor);
			}
		}
		BlockPos ceilingLamp = new BlockPos(3, 7, 3);
		test.setBlock(ceilingLamp, lamp(Direction.DOWN));
		test.useBlock(ceilingLamp, test.makeMockPlayer(GameType.CREATIVE));
	}

	@GameTest
	public void loggingOutInAWallPutsYouNextToIt(GameTestHelper test) {
		room(test, Blocks.STONE);
		for (int x = 0; x < 8; x++) {
			for (int y = 2; y < 8; y++) {
				test.setBlock(x, y, WALL_Z + 1, Blocks.AIR);
			}
		}
		flip(test);
		logOutInside(test, new Vec3(3.5, 2, 4.0), new Vec3(3.5, 2, WALL_Z + 0.7), false, new Vec3(3.5, 2, WALL_Z + 1.3));
	}

	@GameTest
	public void loggingOutInABoatTakesItAlong(GameTestHelper test) {
		room(test, Blocks.STONE);
		for (int x = 0; x < 8; x++) {
			for (int y = 2; y < 8; y++) {
				test.setBlock(x, y, WALL_Z + 1, Blocks.AIR);
			}
		}
		flip(test);
		logOutInside(test, new Vec3(3.5, 2, 4.0), new Vec3(3.5, 2, WALL_Z + 0.7), true, new Vec3(3.5, 2, WALL_Z + 1.6875));
	}

	@GameTest
	public void loggingOutInAFloorPutsYouAboveOrBelow(GameTestHelper test) {
		floorTrap(test, Blocks.STONE);
		logOutInside(test, new Vec3(3.5, 4, 3.5), new Vec3(3.5, 3.5, 3.5), false, new Vec3(3.5, 4, 3.5));
	}

	private static void logOutInside(GameTestHelper test, Vec3 opensIt, Vec3 inside, boolean boat, Vec3 expected) {
		ServerPlayer player = test.makeMockServerPlayerInLevel();
		player.setGameMode(GameType.SURVIVAL);
		player.setNoGravity(true);
		move(test, player, opensIt);
		test.runAfterDelay(3, () -> {
			assertHoles(test, true);
			move(test, player, inside);
			if (boat) {
				Entity ride = test.spawn(EntityTypes.OAK_BOAT, inside);
				ride.setNoGravity(true);
				test.assertTrue(player.startRiding(ride, true, false), "the player can't get into the boat");
			}
			Entity mover = player.getRootVehicle();
			test.getLevel().getServer().getPlayerList().remove(player);
			Vec3 found = test.relativeVec(mover.position());
			test.assertTrue(found.distanceTo(expected) < 0.08, "expected to be at " + expected + ", but was put at " + found);
			for (BlockPos hole : holes(test)) {
				test.assertFalse(mover.getBoundingBox().intersects(new AABB(test.absolutePos(hole))), "still in a hole");
			}
		});
		test.runAfterDelay(15, () -> {
			assertHoles(test, false);
			test.succeed();
		});
	}

	private static void move(GameTestHelper test, Entity entity, Vec3 to) {
		Vec3 spot = test.absoluteVec(to);
		entity.teleportTo(spot.x, spot.y, spot.z);
	}

	@GameTest(maxTicks = 60)
	public void theSignalCountsTheBlocksInShadow(GameTestHelper test) {
		room(test, Blocks.STONE);
		flip(test);
		var lamp = test.getBlockEntity(LAMP, ShadowLampBlockEntity.class);
		test.runAfterDelay(5, () -> {
			test.assertValueEqual(0, lamp.signal(), "signal without a shadow");
			test.setBlock(3, 3, 3, Blocks.GOLD_BLOCK);
		});
		test.runAfterDelay(15, () -> {
			test.assertTrue(holes(test).size() > 1, "expected a few holes");
			test.assertValueEqual(holes(test).size(), lamp.signal(), "signal");
			test.setBlock(3, 3, 3, Blocks.AIR);
			test.setBlock(3, 3, 1, Blocks.GOLD_BLOCK);
		});
		test.runAfterDelay(30, () -> {
			test.assertTrue(holes(test).size() > 15, "expected many holes");
			test.assertValueEqual(15, lamp.signal(), "signal of a big shadow");
			test.succeed();
		});
	}

	/** An observer switches itself on and off again. Hidden halfway, it still has to switch off, also after a reload. */
	@GameTest(maxTicks = 60)
	public void anObserverFinishesItsPulse(GameTestHelper test) {
		List<BlockPos> observers = List.of(new BlockPos(2, 3, 3), new BlockPos(5, 3, 3));
		for (BlockPos pos : observers) {
			test.setBlock(pos, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
		}
		test.runAfterDelay(6, () -> observers.forEach(pos -> test.setBlock(pos.above(), Blocks.STONE)));
		for (BlockPos pos : observers) {
			boolean[] hidden = new boolean[1];
			test.onEachTick(() -> {
				if (!hidden[0] && test.getBlockState(pos).is(Blocks.OBSERVER) && test.getBlockState(pos).getValue(BlockStateProperties.POWERED)) {
					hidden[0] = true;
					test.assertTrue(ShadowBlockEntity.cast(test.getLevel(), test.absolutePos(pos)), "the observer doesn't open");
					if (pos.getX() == 5) {
						reload(test, pos);
					}
				}
			});
			test.runAfterDelay(30, () -> {
				test.assertTrue(hidden[0], "the observer never switched on");
				test.assertBlockState(pos, Blocks.OBSERVER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
			});
		}
		test.runAfterDelay(31, test::succeed);
	}

	/** What a hidden redstone lamp was about to do or missed, and what a comparator reads, must survive a reload as well. */
	@GameTest(maxTicks = 60)
	public void aHiddenBlockRemembersItsRedstoneAfterAReload(GameTestHelper test) {
		BlockPos goesOut = new BlockPos(2, 3, 3);
		BlockPos goesOn = new BlockPos(5, 3, 3);
		BlockPos anchor = new BlockPos(3, 3, 6);
		test.setBlock(goesOut.above(), Blocks.REDSTONE_BLOCK);
		test.setBlock(goesOut, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true));
		test.setBlock(goesOn, Blocks.REDSTONE_LAMP);
		test.setBlock(anchor, Blocks.RESPAWN_ANCHOR.defaultBlockState().setValue(BlockStateProperties.RESPAWN_ANCHOR_CHARGES, 2));
		test.runAfterDelay(5, () -> {
			// It waits four ticks before it goes out.
			test.setBlock(goesOut.above(), Blocks.AIR);
			for (BlockPos pos : List.of(goesOut, goesOn, anchor)) {
				test.assertTrue(ShadowBlockEntity.cast(test.getLevel(), test.absolutePos(pos)), "the block at " + pos + " doesn't open");
			}
			test.setBlock(goesOn.above(), Blocks.REDSTONE_BLOCK);
			for (BlockPos pos : List.of(goesOut, goesOn, anchor)) {
				reload(test, pos);
			}
			test.assertValueEqual(7, test.getBlockEntity(anchor, ShadowBlockEntity.class).signal(), "signal of the hidden block");
		});
		test.runAfterDelay(30, () -> {
			test.assertBlockState(goesOut, Blocks.REDSTONE_LAMP.defaultBlockState());
			test.assertBlockState(goesOn, Blocks.REDSTONE_LAMP.defaultBlockState().setValue(BlockStateProperties.LIT, true));
			test.succeed();
		});
	}

	/** Minecraft and other mods save blocks through this, up to 26.2. */
	@GameTest
	public void blocksCanDescribeThemselves(GameTestHelper test) {
		for (Block block : List.of(ModContent.shadowLamp, ModContent.shadow)) {
			var codec = ((ModBlock) block).codec().codec();
			test.assertTrue(codec.parse(JsonOps.INSTANCE, new JsonObject()).getOrThrow() == block, "the codec of " + block + " makes another block");
		}
		test.succeed();
	}

	@GameTest
	public void canBeCraftedAndPickedUpAgain(GameTestHelper test) {
		var grid = CraftingInput.of(3, 1, List.of(new ItemStack(Items.GLASS), new ItemStack(Items.REDSTONE_LAMP), new ItemStack(Items.ENDER_PEARL)));
		var recipe = test.getLevel().recipeAccess().getRecipeFor(RecipeType.CRAFTING, grid, test.getLevel());
		test.assertTrue(recipe.isPresent(), "no recipe matches");
		test.assertTrue(recipe.get().value().assemble(grid).is(ModContent.shadowLampItem), "the recipe makes something else");

		test.setBlock(LAMP, lamp(Direction.SOUTH));
		test.getLevel().destroyBlock(test.absolutePos(LAMP), true);
		test.succeedWhen(() -> test.assertItemEntityPresent(ModContent.shadowLampItem));
	}
}
