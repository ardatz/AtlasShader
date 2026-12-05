package dev.emrion.shaders.mod.rt;

import org.jspecify.annotations.Nullable;

/**
 * Terrain beyond the loaded chunks, from another mod (a LOD renderer), as casters for the ray-traced sun shadows. Only
 * positions: no other ray effect sees these. Called by reflection, so the signatures use JDK types only. Render thread.
 */
public final class RtFarGeometry {
	private RtFarGeometry() {}

	/** The scene that takes casters now, or null while sun shadows are not ray traced. Handles die with their scene. */
	public static @Nullable Object scene() {
		return RtConfig.enabled && !RtConfig.shadows.equals("off") ? RtScene.get() : null;
	}

	/** Blocks around the camera (per axis, section centres) within which loaded chunks are traced themselves; 0: all of them. */
	public static double loadedRange() {
		return RtConfig.distanceBlocks();
	}

	/**
	 * Adds {@code quads} quads: 4 corners of 3 floats each at native address {@code positions} (copied now), relative to
	 * the block position (x, y, z). Returns the handle for {@link #remove}.
	 */
	public static Object add(Object scene, int x, int y, int z, long positions, int quads) {
		return ((RtScene) scene).addFar(x, y, z, positions, quads);
	}

	public static void remove(Object scene, Object handle) {
		((RtScene) scene).removeFar((RtScene.Entry) handle);
	}
}
