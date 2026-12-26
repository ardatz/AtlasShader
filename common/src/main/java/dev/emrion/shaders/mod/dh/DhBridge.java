package dev.emrion.shaders.mod.dh;

import com.seibel.distanthorizons.api.DhApi;
import com.seibel.distanthorizons.api.objects.math.DhApiMat4f;
import dev.emrion.shaders.mod.EmrionShadersClient;
import dev.emrion.shaders.mod.pack.PackManager;
import dev.emrion.shaders.mod.rt.RtFarGeometry;
import dev.emrion.shaders.mod.runtime.FrameExecutor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;

/** Talks to DH's API: takes its rendering over and asks it for the terrain of each frame. */
final class DhBridge {
	private DhBridge() {}

	static final List<DhRenderer.Draw> DRAWS = new ArrayList<>();
	/** While not null, DH's terrain call only lists its opaque buffers here, for {@link DhShadowCasters}. */
	static List<DhShadowCasters.Source> collecting;
	private static int frame;

	private static DhRenderDefinition definition;
	private static boolean taken;
	private static boolean previousInjections, previousDeferred;

	static void update() {
		var proxy = DhApi.Delayed.renderProxy;
		if (proxy == null) return;
		boolean wanted = PackManager.running();
		if (wanted == taken) return;
		if (wanted) {
			if (definition == null) definition = new DhRenderDefinition();
			previousInjections = proxy.getUseDhRenderInjections();
			previousDeferred = proxy.getDeferTransparentRendering();
			proxy.setUseDhRenderInjections(false);
			proxy.setDeferTransparentRendering(true);
			proxy.setRenderDefinitionOverrideAsync(definition, "Emberlight")
					.thenAccept(r -> EmrionShadersClient.LOG.info("Distant Horizons renderer taken over: {} {}", r.success, r.message));
		} else {
			proxy.clearRenderDefinitionOverrideAsync();
			proxy.setUseDhRenderInjections(previousInjections);
			proxy.setDeferTransparentRendering(previousDeferred);
			DhSupport.near = DhSupport.far = 0;
			DhSupport.distance = 0;
			DhShadowCasters.clear();
		}
		taken = wanted;
	}

	static void renderOpaque(FrameExecutor executor) {
		if (RtFarGeometry.scene() != null) collectCasters();
		render(executor, false);
	}

	/**
	 * Every so often DH is asked what it would draw looking straight down, so casters behind the camera are there too. DH
	 * rebuilds its visible list on every opaque pass and the water pass reuses it, so this must run before the frame's own
	 * opaque pass: in between, far LOD water would be missing for that frame.
	 */
	private static void collectCasters() {
		if (frame++ % 20 == 0) {
			var proxy = DhApi.Delayed.renderProxy;
			var world = DhApi.Delayed.worldProxy;
			var level = taken && world != null && world.worldLoaded() ? world.getSinglePlayerLevel() : null;
			if (level != null) {
				var found = new ArrayList<DhShadowCasters.Source>();
				collecting = found;
				try {
					float r = DhShadowCasters.REACH;
					proxy.renderLodPass(matrix(new Matrix4f().rotationX((float) (Math.PI / 2))),
							matrix(new Matrix4f().setOrtho(-r, r, -r, r, -2048, 2048)),
							Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false), level, false);
				} finally {
					collecting = null;
				}
				DhShadowCasters.found(found);
			}
		}
		DhShadowCasters.tick();
	}

	static void renderWater(FrameExecutor executor) {
		render(executor, true);
	}

	private static void render(FrameExecutor executor, boolean water) {
		var proxy = DhApi.Delayed.renderProxy;
		var world = DhApi.Delayed.worldProxy;
		var configs = DhApi.Delayed.configs;
		if (!taken || proxy == null || world == null || configs == null || !world.worldLoaded()
				|| !configs.graphics().renderingEnabled().getValue()) return;
		var level = world.getSinglePlayerLevel();
		if (level == null) return;
		float delta = Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false);
		int distance = configs.graphics().chunkRenderDistance().getValue() * 16;
		DhSupport.distance = distance;
		float dhNear = proxy.getNearClipPlaneDistanceInBlocks(delta);
		DhSupport.near = Math.min(dhNear, nearLimit(executor.projection()));
		DhSupport.far = (float) ((distance + 512) * Math.sqrt(2));

		var pass = executor.dhPass(water);
		if (pass == null) return;
		DRAWS.clear();
		proxy.renderLodPass(matrix(executor.modelView()), matrix(DhSupport.projection(executor.projection(), new Matrix4f())), delta, level, water);
		try {
			DhRenderer.draw(pass, DRAWS);
		} finally {
			DRAWS.clear();
		}
	}

	/**
	 * Packs hand the near terrain over to DH's with a fade around the player, starting at 0.4 of the vanilla render distance
	 * (Complementary: smoothstep(far * 0.4, far * 0.6, lengthCylinder)). DH's near plane is flat: beyond that radius at the
	 * centre of the view, it cut the fading LOD water along a straight line, with wedges toward the screen's sides. So the plane
	 * stays inside the radius even along the corner rays, whose view depth is the shortest for a given distance.
	 */
	private static float nearLimit(Matrix4fc projection) {
		float x = 1.0F / projection.m00(), y = 1.0F / projection.m11();
		float cornerCos = (float) (1.0 / Math.sqrt(1.0F + x * x + y * y));
		return Minecraft.getInstance().options.getEffectiveRenderDistance() * 16 * 0.4F * cornerCos;
	}

	/** DH's matrices are row major. */
	private static DhApiMat4f matrix(Matrix4fc m) {
		var result = new DhApiMat4f(m.get(new float[16]));
		result.transpose();
		return result;
	}
}
