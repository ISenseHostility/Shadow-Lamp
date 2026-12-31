package io.github.isensehostility.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Holds what the lamp memorized when it was switched on, and casts shadows on it every tick. */
public class ShadowLampBlockEntity extends ModBlockEntity {
	private LightBeam beam;
	/** Saved data waiting for the first tick, when the level is there to use it. */
	private int[] savedWall;
	private int[] savedScenery = new int[0];
	/** What a comparator reads. Below zero until the first tick, so that one from a saved world is always told. */
	private int signal = -1;

	public ShadowLampBlockEntity(BlockPos pos, BlockState state) {
		super(ModContent.shadowLampEntity, pos, state);
	}

	static void serverTick(Level level, BlockPos pos, BlockState state, ShadowLampBlockEntity lamp) {
		if (lamp.beam == null && lamp.savedWall != null) {
			lamp.beam = LightBeam.restore(pos, state.getValue(ShadowLampBlock.FACING), lamp.savedWall, lamp.savedScenery);
			lamp.savedWall = null;
		}
		if (lamp.beam == null || lamp.beam.facing() != state.getValue(ShadowLampBlock.FACING)) {
			lamp.memorize();
		}
		lamp.setSignal(Math.min(lamp.beam.castShadows(level), 15));
	}

	/** Remembers everything the lamp lights right now, and briefly shows the player where that is. */
	void memorize() {
		this.beam = LightBeam.shine(this.level, this.worldPosition, this.getBlockState().getValue(ShadowLampBlock.FACING));
		this.savedWall = null;
		this.setChanged();
		if (this.level instanceof ServerLevel serverLevel) {
			for (Vec3 point : this.beam.outline()) {
				serverLevel.sendParticles(ParticleTypes.END_ROD, point.x, point.y, point.z, 1, 0.0, 0.0, 0.0, 0.0);
			}
		}
	}

	void forget() {
		this.beam = null;
		this.savedWall = null;
		this.setChanged();
		this.setSignal(0);
	}

	private void setSignal(int signal) {
		if (signal != this.signal) {
			this.signal = signal;
			this.level.updateNeighbourForOutputSignal(this.worldPosition, ModContent.shadowLamp);
		}
	}

	/** One for every block that is in shadow, up to 15. */
	int signal() {
		return Math.max(this.signal, 0);
	}

	int litBlockCount() {
		return this.beam == null ? 0 : this.beam.wall().length;
	}

	@Override
	protected void save(SaveData.Writer data) {
		if (this.beam != null) {
			data.putInts("wall", this.beam.packWall(this.worldPosition));
			data.putInts("scenery", this.beam.packScenery(this.worldPosition));
		} else if (this.savedWall != null) {
			data.putInts("wall", this.savedWall);
			data.putInts("scenery", this.savedScenery);
		}
	}

	@Override
	protected void load(SaveData.Reader data) {
		this.beam = null;
		this.savedWall = data.getInts("wall");
		int[] scenery = data.getInts("scenery");
		this.savedScenery = scenery == null ? new int[0] : scenery;
	}
}
