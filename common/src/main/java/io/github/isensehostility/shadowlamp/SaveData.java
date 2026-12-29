package io.github.isensehostility.shadowlamp;

import net.minecraft.world.level.block.state.BlockState;

/** The few things the mod saves to disk. How that is done changes between Minecraft versions, so they hide it. */
final class SaveData {
	private SaveData() {
	}

	interface Writer {
		void putInts(String key, int[] values);

		void putState(String key, BlockState state);
	}

	interface Reader {
		/** Null if nothing was saved under this key. */
		int[] getInts(String key);

		/** Air if nothing was saved under this key. */
		BlockState getState(String key);
	}
}
