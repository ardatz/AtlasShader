package dev.atlasshader.mod.dh;

import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.platform.Platform;
import dev.atlasshader.mod.runtime.FrameExecutor;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/**
 * Entry point of the Distant Horizons support (on when DH is installed; {@code -Datlasshader.dh=false} turns it off). Nothing here references DH's classes, so it
 * loads without the mod; {@link DhBridge} does and is only touched when DH is installed.
 */
public final class DhSupport {
	private DhSupport() {}

	private static Boolean available;
	private static boolean failed;
	/** DH's near and far planes and its render distance in blocks, while it draws for a pack; 0 otherwise. */
	static float near, far;
	static int distance;

	public static boolean available() {
		if (available == null) available = Boolean.getBoolean("atlasshader.dh") && Platform.get().isModLoaded("distanthorizons");
		return available && !failed;
	}

	/** Every client tick: hands DH's rendering to us while a pack runs and back to DH when none does. */
	public static void tick() {
		if (!available()) return;
		try {
			DhBridge.update();
		} catch (Throwable t) {
			fail(t);
		}
	}

	/** After the pack's opaque geometry, before its deferred passes. */
	public static void renderOpaque(FrameExecutor executor) {
		if (!available()) return;
		try {
			DhBridge.renderOpaque(executor);
		} catch (Throwable t) {
			fail(t);
		}
	}

	/** After the pack's deferred passes, before the vanilla translucents. */
	public static void renderWater(FrameExecutor executor) {
		if (!available()) return;
		try {
			DhBridge.renderWater(executor);
		} catch (Throwable t) {
			fail(t);
		}
	}

	/** The uniform {@code dhProjection}: the camera's GL projection with DH's near and far planes. */
	public static Matrix4f projection(Matrix4fc camera, Matrix4f dest) {
		dest.set(camera);
		if (far > near && near > 0) {
			dest.m22(-(far + near) / (far - near));
			dest.m32(-2.0F * far * near / (far - near));
		}
		return dest;
	}

	public static float nearPlane() {
		return near > 0 ? near : 0.01F;
	}

	public static float farPlane() {
		return far > 0 ? far : 0.01F;
	}

	public static int renderDistance(int fallback) {
		return distance > 0 ? distance : fallback;
	}

	private static void fail(Throwable t) {
		failed = true;
		AtlasShaderClient.LOG.error("Distant Horizons support failed and is off until restart", t);
	}
}
