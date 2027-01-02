package io.github.isensehostility.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;

/**
 * Remembers the block a shadow is hiding and puts it back.
 *
 * <p>Lamps have to keep asking for a hole to stay open. If they stop for any reason (the shadow moved, the lamp was
 * switched off, broken or unloaded), the hole closes by itself, so a wall can never be left with a permanent hole.
 */
public class ShadowBlockEntity extends ModBlockEntity {
	/** How long a hole outlives its shadow, in ticks. Smooths over the edge of a moving shadow. */
	static final int LINGER_TICKS = 4;
	/** For blocks that a comparator can't read. */
	static final int NO_SIGNAL = -1;

	private BlockState original = Blocks.AIR.defaultBlockState();
	/** Whether the hidden block was about to do something, like an observer that still has to switch itself off. */
	private boolean busy;
	/** Whether something next to the hidden block changed. It may have to switch on or off for that. */
	private boolean missedSomething;
	/** What a comparator reads from the hidden block. Some blocks can only tell while they are really there. */
	private int signal = NO_SIGNAL;
	private long openUntil;

	public ShadowBlockEntity(BlockPos pos, BlockState state) {
		super(ModContent.shadowEntity, pos, state);
	}

	/** Opens a hole here, or keeps an existing one open a little longer. Returns whether there is one now. */
	static boolean cast(Level level, BlockPos pos) {
		BlockState state = level.getBlockState(pos);
		if (!state.is(ModContent.shadow)) {
			if (!ShadowRules.canOpen(level, pos, state)) {
				return false;
			}
			boolean busy = level.getBlockTicks().hasScheduledTick(pos, state.getBlock());
			int signal = state.hasAnalogOutputSignal() ? Compat.readSignal(level, pos, state) : NO_SIGNAL;
			Compat.swapSilently(level, pos, ModContent.shadow.defaultBlockState());
			if (level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow) {
				shadow.original = state;
				shadow.busy = busy;
				shadow.signal = signal;
				shadow.setChanged();
			}
		}
		if (level.getBlockEntity(pos) instanceof ShadowBlockEntity shadow) {
			shadow.openUntil = level.getGameTime() + LINGER_TICKS;
			return true;
		}
		return false;
	}

	static void serverTick(Level level, BlockPos pos, BlockState state, ShadowBlockEntity shadow) {
		if (level.getGameTime() > shadow.openUntil && !shadow.isOccupied(level)) {
			Compat.swapSilently(level, pos, shadow.original);
			if (shadow.busy) {
				level.scheduleTick(pos, shadow.original.getBlock(), 2);
			}
			if (shadow.missedSomething) {
				Compat.lookAround(level, pos, shadow.original);
			}
		}
	}

	private boolean isOccupied(Level level) {
		return !level.getEntities((Entity) null, new AABB(this.worldPosition), ShadowRules::castsShadow).isEmpty();
	}

	void missSomething() {
		if (!this.missedSomething) {
			this.missedSomething = true;
			this.setChanged();
		}
	}

	BlockState original() {
		return this.original;
	}

	int signal() {
		return this.signal;
	}

	@Override
	protected void save(SaveData.Writer data) {
		data.putState("original", this.original);
		if (this.busy || this.missedSomething) {
			data.putInts("waiting", new int[] {this.busy ? 1 : 0, this.missedSomething ? 1 : 0});
		}
		if (this.signal != NO_SIGNAL) {
			data.putInts("signal", new int[] {this.signal});
		}
	}

	@Override
	protected void load(SaveData.Reader data) {
		this.original = data.getState("original");
		int[] waiting = data.getInts("waiting");
		boolean known = waiting != null && waiting.length == 2;
		// Up to 1.1.1 this wasn't saved. Only observers would wait forever.
		this.busy = known ? waiting[0] != 0 : this.original.is(Blocks.OBSERVER) && this.original.getValue(BlockStateProperties.POWERED);
		this.missedSomething = known && waiting[1] != 0;
		int[] signal = data.getInts("signal");
		this.signal = signal != null && signal.length == 1 ? signal[0] : NO_SIGNAL;
	}
}
