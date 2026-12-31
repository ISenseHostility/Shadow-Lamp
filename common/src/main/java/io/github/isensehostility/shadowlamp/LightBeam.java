package io.github.isensehostility.shadowlamp;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import it.unimi.dsi.fastutil.HashCommon;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The light of one lamp, worked out once when it is switched on: which wall blocks it lights, and which cells the
 * light crosses on the way.
 *
 * <p>Each lit block face is sampled at a 4x4 grid of points. A point is in shadow when something sits on the straight
 * line between it and the lamp. All the per-tick work is testing those lines against a handful of boxes.
 */
final class LightBeam {
	/** How far away a wall can be, in blocks from the lamp. */
	static final int RANGE = 16;
	/** Radius of the light cone per block of distance. */
	private static final double SPREAD = 0.75;

	private static final double[] SAMPLE_OFFSETS = {-0.48, -0.16, 0.16, 0.48};
	private static final int SAMPLES = SAMPLE_OFFSETS.length * SAMPLE_OFFSETS.length;
	/** Points that must be dark before a block opens, so a shadow's outline is rounded to whole blocks. */
	private static final int SAMPLES_TO_OPEN = 6;
	/** This close to the wall any sliver of an entity's shadow is enough, so you always fit through your own. */
	private static final double TOUCHING = 0.6;
	/** Sample points sit just in front of the face they belong to. */
	private static final double FACE_GAP = 0.001;
	/** No sample is further than this from the center of its face. */
	private static final double FACE_RADIUS = 0.7;

	/** Whoever is this close to a block when it opens the wall is the one who put it there. */
	private static final double KEY_HOLDER = 8.0;

	/** How often to look for blocks placed or removed in the light, in ticks. A power of two. */
	private static final int BLOCK_CHECK_INTERVAL = 4;

	private final Direction facing;
	private final Vec3 source;
	/** Which tick of the interval is this lamp's, so that a room full of lamps doesn't look all at once. */
	private final int blockCheckTick;
	private final BlockPos[] wall;
	/** Blocks that already stood in the light when the lamp was switched on. They are part of the scenery. */
	private final LongSet scenery;

	/** Offsets from the source to the face centers, then to every sample point. Three doubles each. */
	private final double[] centers;
	private final double[] samples;
	private final AABB bounds;

	private final long[] cells;
	private final BlockState[] cellBlockers;
	/** One bit per sample point, set while a block is keeping it dark. */
	private final int[] blockShadows;
	private boolean blocksChecked;
	/** The block that was just put in the light, and the wall block it keeps dark. */
	private BlockPos key;
	private BlockPos lock;

	private LightBeam(BlockPos lamp, Direction facing, List<BlockPos> wall, LongSet scenery) {
		this.facing = facing;
		this.source = sourceOf(lamp, facing);
		this.blockCheckTick = (int) (HashCommon.mix(lamp.asLong()) & BLOCK_CHECK_INTERVAL - 1);
		this.wall = wall.toArray(BlockPos[]::new);
		this.scenery = scenery;
		this.centers = new double[this.wall.length * 3];
		this.samples = new double[this.wall.length * SAMPLES * 3];

		Vec3 right = unit(rightOf(facing));
		Vec3 up = unit(upOf(facing));
		AABB box = new AABB(this.source, this.source);
		LongOpenHashSet crossed = new LongOpenHashSet();
		for (int i = 0; i < this.wall.length; i++) {
			Vec3 center = faceCenter(this.wall[i], facing);
			put(this.centers, i, center.subtract(this.source));
			box = box.minmax(new AABB(this.wall[i]));
			int sample = i * SAMPLES;
			for (double u : SAMPLE_OFFSETS) {
				for (double v : SAMPLE_OFFSETS) {
					Vec3 point = center.add(right.scale(u)).add(up.scale(v));
					put(this.samples, sample++, point.subtract(this.source));
					BlockGetter.traverseBlocks(this.source, point, crossed, (set, cell) -> {
						set.add(cell.asLong());
						return null;
					}, set -> null);
				}
			}
		}
		crossed.removeAll(scenery);
		this.bounds = box;
		this.cells = crossed.toLongArray();
		this.cellBlockers = new BlockState[this.cells.length];
		this.blockShadows = new int[this.wall.length];
	}

	/** Shines the lamp and records what the light lands on. */
	static LightBeam shine(Level level, BlockPos lamp, Direction facing) {
		Vec3 source = sourceOf(lamp, facing);
		Direction right = rightOf(facing);
		Direction up = upOf(facing);
		List<BlockPos> wall = new ArrayList<>();
		// Something directly against the lens would leave no room for a shadow, so start one block out.
		for (int depth = 2; depth <= RANGE; depth++) {
			double radius = SPREAD * (depth - 1) + 0.5;
			int reach = (int) radius;
			for (int u = -reach; u <= reach; u++) {
				for (int v = -reach; v <= reach; v++) {
					if (u * u + v * v > radius * radius) {
						continue;
					}
					BlockPos pos = lamp.relative(facing, depth).relative(right, u).relative(up, v);
					if (ShadowRules.canOpen(level, pos, ShadowRules.solidState(level, pos)) && isLit(level, source, faceCenter(pos, facing))) {
						wall.add(pos);
					}
				}
			}
		}

		LightBeam beam = new LightBeam(lamp, facing, wall, new LongOpenHashSet());
		LongSet scenery = new LongOpenHashSet();
		for (long cell : beam.cells) {
			if (ShadowRules.castsShadow(ShadowRules.solidState(level, BlockPos.of(cell)))) {
				scenery.add(cell);
			}
		}
		return new LightBeam(lamp, facing, wall, scenery);
	}

	/** Rebuilds a saved beam. Returns null if the data doesn't fit a lamp facing this way. */
	static LightBeam restore(BlockPos lamp, Direction facing, int[] savedWall, int[] savedScenery) {
		List<BlockPos> wall = new ArrayList<>(savedWall.length);
		for (int packed : savedWall) {
			BlockPos pos = unpack(lamp, packed);
			int depth = pos.subtract(lamp).get(facing.getAxis()) * facing.getAxisDirection().getStep();
			if (depth < 2 || depth > RANGE) {
				return null;
			}
			wall.add(pos);
		}
		LongSet scenery = new LongOpenHashSet();
		for (int packed : savedScenery) {
			scenery.add(unpack(lamp, packed).asLong());
		}
		return new LightBeam(lamp, facing, wall, scenery);
	}

	private static boolean isLit(Level level, Vec3 source, Vec3 point) {
		return BlockGetter.traverseBlocks(source, point, level, (world, cell) -> {
			BlockState state = ShadowRules.solidState(world, cell);
			return ShadowRules.castsShadow(state) && Compat.occlusionShape(world, cell, state).clip(source, point, cell.immutable()) != null ? false : null;
		}, world -> true);
	}

	/** Opens every wall block that is in shadow right now, and returns how many those are. */
	int castShadows(Level level) {
		if (!this.blocksChecked || level.getGameTime() % BLOCK_CHECK_INTERVAL == this.blockCheckTick) {
			this.checkBlocks(level);
		}
		List<AABB> entities = new ArrayList<>();
		List<ServerPlayer> players = new ArrayList<>();
		for (Entity entity : level.getEntities((Entity) null, this.bounds, ShadowRules::castsShadow)) {
			entities.add(entity.getBoundingBox());
			if (this.facing != Direction.UP && entity instanceof ServerPlayer player) {
				players.add(player);
			}
		}
		int open = 0;
		for (int i = 0; i < this.wall.length; i++) {
			if (this.isInShadow(i, entities) && ShadowBlockEntity.cast(level, this.wall[i])) {
				open++;
			}
		}
		for (ServerPlayer player : players) {
			if (Holes.isInHole(level, player.getBoundingBox()) && this.openedFor(player)) {
				Compat.award(player, this.facing == Direction.DOWN ? "trap" : "doorway");
			}
		}
		if (this.key != null) {
			if (level.getBlockState(this.lock).is(ModContent.shadow)) {
				for (Player player : level.players()) {
					if (player.distanceToSqr(Vec3.atCenterOf(this.key)) < KEY_HOLDER * KEY_HOLDER) {
						Compat.award(player, "key");
					}
				}
			}
			this.key = null;
		}
		return open;
	}

	/** Whether a player is in a hole that their own shadow opened, and not a block's. */
	private boolean openedFor(ServerPlayer player) {
		AABB box = player.getBoundingBox();
		for (int face = 0; face < this.wall.length; face++) {
			if (box.intersects(new AABB(this.wall[face])) && Integer.bitCount(this.blockShadows[face]) < SAMPLES_TO_OPEN && this.shadowOn(face, box) != 0) {
				return true;
			}
		}
		return false;
	}

	private boolean isInShadow(int face, List<AABB> entities) {
		int dark = this.blockShadows[face];
		if (Integer.bitCount(dark) >= SAMPLES_TO_OPEN) {
			return true;
		}
		for (AABB box : entities) {
			int shadow = this.shadowOn(face, box);
			if (shadow == 0) {
				continue;
			}
			dark |= shadow;
			if (Integer.bitCount(dark) >= SAMPLES_TO_OPEN || box.inflate(TOUCHING).intersects(new AABB(this.wall[face]))) {
				return true;
			}
		}
		return false;
	}

	/** Blocks rarely change, so their shadows are only redrawn when one does. */
	private void checkBlocks(Level level) {
		boolean changed = false;
		BlockPos added = null;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int i = 0; i < this.cells.length; i++) {
			BlockState state = level.getBlockState(pos.set(this.cells[i]));
			BlockState blocker = ShadowRules.castsShadow(state) ? state : null;
			if (blocker != this.cellBlockers[i]) {
				this.cellBlockers[i] = blocker;
				changed = true;
				if (blocker != null && this.blocksChecked) {
					added = pos.immutable();
				}
			}
		}
		this.blocksChecked = true;
		if (!changed) {
			return;
		}

		int[] before = this.blockShadows.clone();
		Arrays.fill(this.blockShadows, 0);
		for (int i = 0; i < this.cells.length; i++) {
			if (this.cellBlockers[i] == null) {
				continue;
			}
			pos.set(this.cells[i]);
			for (AABB part : Compat.occlusionShape(level, pos, this.cellBlockers[i]).toAabbs()) {
				AABB box = part.move(pos);
				for (int face = 0; face < this.wall.length; face++) {
					this.blockShadows[face] |= this.shadowOn(face, box);
				}
			}
		}
		for (int face = 0; added != null && face < this.wall.length; face++) {
			if (Integer.bitCount(before[face]) < SAMPLES_TO_OPEN && Integer.bitCount(this.blockShadows[face]) >= SAMPLES_TO_OPEN) {
				this.key = added;
				this.lock = this.wall[face];
				break;
			}
		}
	}

	/** The sample points of a face that a box keeps dark, one bit each. */
	private int shadowOn(int face, AABB box) {
		if (!this.isBetween(this.centers, face, box, FACE_RADIUS)) {
			return 0;
		}
		int shadow = 0;
		for (int i = 0; i < SAMPLES; i++) {
			if (this.isBetween(this.samples, face * SAMPLES + i, box, 0.0)) {
				shadow |= 1 << i;
			}
		}
		return shadow;
	}

	/** Whether the line from the lamp to a point passes through a box grown by {@code margin}. */
	private boolean isBetween(double[] points, int index, AABB box, double margin) {
		double enter = 0.0;
		double exit = 1.0;
		for (int axis = 0; axis < 3; axis++) {
			double from = axis == 0 ? this.source.x : axis == 1 ? this.source.y : this.source.z;
			double min = (axis == 0 ? box.minX : axis == 1 ? box.minY : box.minZ) - margin - from;
			double max = (axis == 0 ? box.maxX : axis == 1 ? box.maxY : box.maxZ) + margin - from;
			double step = points[index * 3 + axis];
			if (Math.abs(step) < 1.0E-9) {
				if (min >= 0.0 || max <= 0.0) {
					return false;
				}
				continue;
			}
			double a = min / step;
			double b = max / step;
			enter = Math.max(enter, Math.min(a, b));
			exit = Math.min(exit, Math.max(a, b));
			if (enter >= exit) {
				return false;
			}
		}
		return true;
	}

	Direction facing() {
		return this.facing;
	}

	BlockPos[] wall() {
		return this.wall;
	}

	/** Lit blocks on the edge of the light, for showing where it reaches. */
	List<Vec3> outline() {
		LongSet lit = new LongOpenHashSet();
		for (BlockPos pos : this.wall) {
			lit.add(pos.asLong());
		}
		Direction right = rightOf(this.facing);
		Direction up = upOf(this.facing);
		List<Vec3> edge = new ArrayList<>();
		for (BlockPos pos : this.wall) {
			for (Direction side : new Direction[] {right, right.getOpposite(), up, up.getOpposite()}) {
				if (!lit.contains(pos.relative(side).asLong())) {
					edge.add(faceCenter(pos, this.facing));
					break;
				}
			}
		}
		return edge;
	}

	int[] packWall(BlockPos lamp) {
		int[] packed = new int[this.wall.length];
		for (int i = 0; i < packed.length; i++) {
			packed[i] = pack(lamp, this.wall[i]);
		}
		return packed;
	}

	int[] packScenery(BlockPos lamp) {
		return this.scenery.longStream().mapToInt(cell -> pack(lamp, BlockPos.of(cell))).toArray();
	}

	/** Positions are saved relative to the lamp, so a copied lamp points at its own wall and not the original's. */
	private static int pack(BlockPos lamp, BlockPos pos) {
		BlockPos offset = pos.subtract(lamp);
		return (offset.getX() + 32) << 12 | (offset.getY() + 32) << 6 | offset.getZ() + 32;
	}

	private static BlockPos unpack(BlockPos lamp, int packed) {
		return lamp.offset((packed >> 12 & 63) - 32, (packed >> 6 & 63) - 32, (packed & 63) - 32);
	}

	private static Vec3 sourceOf(BlockPos lamp, Direction facing) {
		return Vec3.atCenterOf(lamp).add(unit(facing).scale(0.51));
	}

	private static Vec3 faceCenter(BlockPos pos, Direction facing) {
		return Vec3.atCenterOf(pos).subtract(unit(facing).scale(0.5 + FACE_GAP));
	}

	private static Vec3 unit(Direction direction) {
		return new Vec3(direction.getStepX(), direction.getStepY(), direction.getStepZ());
	}

	private static Direction rightOf(Direction facing) {
		return facing.getAxis() == Direction.Axis.X ? Direction.SOUTH : Direction.EAST;
	}

	private static Direction upOf(Direction facing) {
		return facing.getAxis() == Direction.Axis.Y ? Direction.SOUTH : Direction.UP;
	}

	private static void put(double[] array, int index, Vec3 value) {
		array[index * 3] = value.x;
		array[index * 3 + 1] = value.y;
		array[index * 3 + 2] = value.z;
	}
}
