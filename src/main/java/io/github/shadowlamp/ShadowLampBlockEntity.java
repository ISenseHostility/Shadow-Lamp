package io.github.shadowlamp;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Holds what the lamp memorized when it was switched on, and casts shadows on it every tick. */
public class ShadowLampBlockEntity extends BlockEntity {
	private @Nullable LightBeam beam;
	/** Saved data waiting for the first tick, when the level is there to use it. */
	private int @Nullable [] savedWall;
	private int[] savedScenery = new int[0];

	public ShadowLampBlockEntity(BlockPos pos, BlockState state) {
		super(ShadowLampMod.SHADOW_LAMP_ENTITY, pos, state);
	}

	static void serverTick(Level level, BlockPos pos, BlockState state, ShadowLampBlockEntity lamp) {
		if (lamp.beam == null && lamp.savedWall != null) {
			lamp.beam = LightBeam.restore(pos, state.getValue(ShadowLampBlock.FACING), lamp.savedWall, lamp.savedScenery);
			lamp.savedWall = null;
		}
		if (lamp.beam == null || lamp.beam.facing() != state.getValue(ShadowLampBlock.FACING)) {
			lamp.memorize();
		}
		lamp.beam.castShadows(level);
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
	}

	int litBlockCount() {
		return this.beam == null ? 0 : this.beam.wall().length;
	}

	@Override
	protected void saveAdditional(ValueOutput output) {
		super.saveAdditional(output);
		if (this.beam != null) {
			output.putIntArray("wall", this.beam.packWall(this.worldPosition));
			output.putIntArray("scenery", this.beam.packScenery(this.worldPosition));
		} else if (this.savedWall != null) {
			output.putIntArray("wall", this.savedWall);
			output.putIntArray("scenery", this.savedScenery);
		}
	}

	@Override
	protected void loadAdditional(ValueInput input) {
		super.loadAdditional(input);
		this.beam = null;
		this.savedWall = input.getIntArray("wall").orElse(null);
		this.savedScenery = input.getIntArray("scenery").orElseGet(() -> new int[0]);
	}
}
