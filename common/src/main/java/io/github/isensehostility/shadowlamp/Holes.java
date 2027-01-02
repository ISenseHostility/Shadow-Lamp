package io.github.isensehostility.shadowlamp;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.List;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** What the game has to know about holes, and doesn't ask them. The mixins do that. */
public final class Holes {
	/** The furthest someone is moved to get out of a hole, and in what steps. */
	private static final double WAY_OUT = 3.0;
	private static final double STEP = 0.0625;
	/** Standing against a block is not the same as being in it. */
	private static final double TOUCHING = 1.0E-5;

	/** Where a hole is opening or closing right now. */
	private static BlockPos swapping;

	private Holes() {
	}

	/** Whether the block that appears here was there all along, so it shouldn't act as if someone just placed it. */
	public static boolean isSwapping(Level level, BlockPos pos) {
		return !level.isClientSide() && pos.equals(swapping);
	}

	/** Swaps a block while {@link #isSwapping} says so. Only for the server, which has a single thread for this. */
	static void whileSwapping(BlockPos pos, Runnable swap) {
		swapping = pos;
		try {
			swap.run();
		} finally {
			swapping = null;
		}
	}

	/** Whether a block that seems to have lost its hold is only next to a hole, and still fits on the real wall. */
	public static boolean holdsOn(BlockState state, Level level, BlockPos pos) {
		for (Direction side : Direction.values()) {
			BlockPos neighbor = pos.relative(side);
			if (level.isLoaded(neighbor) && level.getBlockState(neighbor).is(ModContent.shadow)) {
				// The game on the player's side doesn't know what a hole is hiding. The server decides.
				return level.isClientSide() || state.canSurvive(withoutHoles(level), pos);
			}
		}
		return false;
	}

	/** The same level, but every hole looks like the block it hides. Read-only, for a single question. */
	private static LevelReader withoutHoles(Level level) {
		InvocationHandler handler = (view, method, arguments) -> {
			// Methods have other names on some loaders, so go by what they take and return.
			if (method.getParameterCount() == 1 && method.getParameterTypes()[0] == BlockPos.class) {
				if (method.getReturnType() == BlockState.class) {
					return ShadowRules.solidState(level, (BlockPos) arguments[0]);
				}
				if (method.getReturnType() == FluidState.class) {
					return ShadowRules.solidState(level, (BlockPos) arguments[0]).getFluidState();
				}
			}
			try {
				// Default methods build on the ones above, so they have to go through this view as well.
				return method.isDefault() ? InvocationHandler.invokeDefault(view, method, arguments) : method.invoke(level, arguments);
			} catch (InvocationTargetException exception) {
				throw exception.getCause();
			}
		};
		return (LevelReader) Proxy.newProxyInstance(LevelReader.class.getClassLoader(), new Class<?>[] {LevelReader.class}, handler);
	}

	/** How far leaves are from a log, if one of the logs next to them is hidden. Seven is too far. */
	public static int distanceToLog(LevelReader level, BlockPos leaves, int distance) {
		if (distance > 1 && level instanceof Level world) {
			for (Direction side : Direction.values()) {
				BlockPos neighbor = leaves.relative(side);
				if (isAt(world, neighbor)) {
					distance = Math.min(distance, LeavesBlock.getOptionalDistanceAt(ShadowRules.solidState(world, neighbor)).orElse(6) + 1);
				}
			}
		}
		return distance;
	}

	/**
	 * What a comparator reads from the wall. Like the game does it: from the block in front of it, or else from the one
	 * behind that. The game itself finds nothing to read where there is a hole.
	 */
	public static int readByComparator(Level level, BlockPos comparator, Direction side, int signal) {
		BlockPos near = comparator.relative(side);
		int hidden = hiddenSignal(level, near);
		if (hidden >= 0) {
			return hidden;
		}
		BlockState state = level.getBlockState(near);
		if (signal < 15 && !state.hasAnalogOutputSignal() && state.isRedstoneConductor(level, near)) {
			return Math.max(signal, hiddenSignal(level, near.relative(side)));
		}
		return signal;
	}

	private static int hiddenSignal(Level level, BlockPos pos) {
		return isAt(level, pos) && level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow ? shadow.signal() : ShadowBlockEntity.NO_SIGNAL;
	}

	/** Whether there is a hole at exactly this place. */
	public static boolean isAt(Level level, BlockPos pos) {
		return level.getBlockState(pos).is(ModContent.shadow);
	}

	/** Whether the ground that a tree here would stand on has a hole in it. Trunks are up to two blocks wide. */
	public static boolean areUnder(Level level, BlockPos pos) {
		for (BlockPos ground : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, -1, 1))) {
			if (level.getBlockState(ground).is(ModContent.shadow)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Puts a player who is about to log out next to the hole they are in, along with whatever they ride. With nobody in
	 * it the hole closes, and they would come back inside the wall.
	 */
	public static void leave(ServerPlayer player) {
		Entity ride = player.getRootVehicle();
		// A boat with someone else in it stays behind.
		List<Entity> group = ride.hasExactlyOnePlayerPassenger() ? ride.getPassengersAndSelf().toList() : List.of(player);
		Level level = player.level();
		if (!ShadowRules.castsShadow(player) || group.stream().noneMatch(entity -> isInHole(level, room(entity)))) {
			return;
		}
		for (double distance = STEP; distance <= WAY_OUT; distance += STEP) {
			for (Direction side : new Direction[] {Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.UP, Direction.DOWN}) {
				Vec3 step = new Vec3(side.getStepX(), side.getStepY(), side.getStepZ()).scale(distance);
				if (group.stream().allMatch(entity -> isFree(level, entity, step))) {
					for (Entity entity : group) {
						entity.setPos(entity.position().add(step));
					}
					return;
				}
			}
		}
	}

	/** Everybody at once, when the server stops. */
	public static void leaveAll(MinecraftServer server) {
		// A server that couldn't start has no list yet.
		if (server.getPlayerList() != null) {
			server.getPlayerList().getPlayers().forEach(Holes::leave);
		}
	}

	private static boolean isFree(Level level, Entity entity, Vec3 step) {
		AABB box = room(entity).move(step).deflate(TOUCHING);
		return !isInHole(level, box) && level.noCollision(entity, box);
	}

	/** The space someone needs. In a boat your legs hang through the bottom and into the ground, and that is fine. */
	private static AABB room(Entity entity) {
		AABB box = entity.getBoundingBox();
		double bottom = Math.max(box.minY, entity.getRootVehicle().getBoundingBox().minY);
		return new AABB(box.minX, bottom, box.minZ, box.maxX, Math.max(box.maxY, bottom), box.maxZ);
	}

	static boolean isInHole(Level level, AABB box) {
		AABB inside = box.deflate(TOUCHING);
		for (BlockPos pos : BlockPos.betweenClosed(BlockPos.containing(inside.minX, inside.minY, inside.minZ), BlockPos.containing(inside.maxX, inside.maxY, inside.maxZ))) {
			if (level.getBlockState(pos).is(ModContent.shadow)) {
				return true;
			}
		}
		return false;
	}
}
