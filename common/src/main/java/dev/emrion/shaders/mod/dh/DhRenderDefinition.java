package dev.emrion.shaders.mod.dh;

import com.seibel.distanthorizons.api.enums.config.EDhApiDepthDirection;
import com.seibel.distanthorizons.api.enums.config.EDhApiDepthRange;
import com.seibel.distanthorizons.api.enums.config.EDhApiRenderingApi;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainRenderPass;
import com.seibel.distanthorizons.api.enums.rendering.EDhApiTerrainVertexFormat;
import com.seibel.distanthorizons.api.interfaces.render.IDhApiRenderableBoxGroup;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.*;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.*;
import com.seibel.distanthorizons.api.methods.events.sharedParameterObjects.DhApiRenderParam;
import com.seibel.distanthorizons.api.objects.render.DhApiRenderableBox;
import com.seibel.distanthorizons.api.objects.render.IDebugBox;
import com.seibel.distanthorizons.coreapi.interfaces.dependencyInjection.IOverrideInjector;
import java.nio.ByteBuffer;
import java.util.List;
import net.minecraft.client.Minecraft;

/**
 * What DH calls while Emberlight renders for it: it only collects the terrain draws ({@link DhBridge}). Sky boxes,
 * clouds, DH's own effects and its block textures are left out. The shape follows Iris's IrisDhRenderDefinition (LGPL-3.0).
 */
final class DhRenderDefinition extends AbstractDhApiRenderDefinition {
	@Override public String getName() { return "Emberlight"; }
	@Override public int getPriority() { return IOverrideInjector.DEFAULT_NON_CORE_OVERRIDE_PRIORITY; }
	@Override public boolean isNativeRenderer() { return false; }
	/** The LOD depth is cleared to 1 and tested with LESS. */
	@Override public EDhApiDepthDirection getDepthDirection() { return EDhApiDepthDirection.FORWARD_Z; }
	@Override public EDhApiDepthRange getDepthRange() { return EDhApiDepthRange.NEG_ONE_TO_POS_ONE; }
	@Override public EDhApiRenderingApi getRenderApi() { return EDhApiRenderingApi.VULKAN; }

	@Override
	public EDhApiTerrainVertexFormat getTerrainVertexFormat() {
		return EDhApiTerrainVertexFormat.POS_META_COLOR_MATERIAL_NORMAL_TEXTURE_OFFSET;
	}

	@Override
	public IDhApiMetaRenderer getMetaRenderer() {
		return new IDhApiMetaRenderer() {
			@Override public void runRenderPassSetup(DhApiRenderParam params) {}
			@Override public void runRenderPassCleanup(DhApiRenderParam params) {}
			@Override public void copyToMcTexture(DhApiRenderParam params) {}
			@Override public void clearDhDepthAndColorTextures(DhApiRenderParam params) {}
		};
	}

	@Override
	public IDhApiTerrainRenderer getTerrainRenderer() {
		return (params, pass, buffers) -> {
			boolean water = pass == EDhApiTerrainRenderPass.TRANSPARENT;
			var collecting = DhBridge.collecting;
			if (collecting != null && water) return;
			var camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
			for (int i = 0; i < buffers.size(); i++) {
				var container = buffers.get(i);
				var origin = container.getMinCornerBlockPos();
				var wrappers = water ? container.getVboTransparentWrappers()
						: pass == EDhApiTerrainRenderPass.OPAQUE_WITHOUT_SSAO ? container.getVboWithoutSsaoWrappers()
						: container.getVboOpaqueWrappers();
				for (var wrapper : wrappers) {
					var buffer = (DhVertexBuffer) wrapper;
					if (buffer.vertices == null || buffer.getVertexCount() == 0) continue;
					if (collecting != null) {
						collecting.add(new DhShadowCasters.Source(buffer, origin.x, origin.y, origin.z));
						continue;
					}
					DhBridge.DRAWS.add(new DhRenderer.Draw(buffer.vertices, buffer.getVertexCount() / 4 * 6,
							(float) (origin.x - camera.x), (float) (origin.y - camera.y), (float) (origin.z - camera.z)));
				}
			}
		};
	}

	@Override
	public IDhApiGenericRenderer getGenericRenderer() {
		return new IDhApiGenericRenderer() {
			@Override public void preRender(DhApiRenderParam params) {}
			@Override public void render(DhApiRenderParam params, IDhApiRenderableBoxGroup group) {}
			@Override public void postRender(DhApiRenderParam params) {}
			@Override public void close() {}
		};
	}

	@Override
	public IDhApiBlockTextureAtlas getTextureAtlasWrapper() {
		return new IDhApiBlockTextureAtlas() {
			@Override public void tryCreateOrResize(int width, int height) {}
			@Override public void beforeWriteToTexture() {}
			@Override public void writeToTexture(ByteBuffer pixels, int x, int y, int width, int height) {}
			@Override public void afterWriteToTexture() {}
		};
	}

	@Override public IDhApiSsaoRenderer getSsaoRenderer() { return params -> {}; }
	@Override public IDhApiFogRenderer getFogRenderer() { return (params, fog) -> {}; }
	@Override public IDhApiFarFadeRenderer getFarFadeRenderer() { return params -> {}; }
	@Override public IDhApiAntiAliasRenderer getAntiAliasRenderer() { return params -> {}; }
	@Override public IDhApiVanillaFadeRenderer getVanillaFadeRenderer() { return params -> {}; }
	@Override public IDhApiTestTriangleRenderer getTestTriangleRenderer() { return params -> {}; }

	@Override
	public IDhApiDebugWireframeRenderer getDebugWireframeRenderer() {
		return new IDhApiDebugWireframeRenderer() {
			@Override public void beginRenderBatch(DhApiRenderParam params) {}
			@Override public void renderBox(IDebugBox box) {}
			@Override public void endRenderBatch(DhApiRenderParam params) {}
		};
	}

	@Override
	public IDhApiVertexBufferWrapper createVboWrapper(String name) {
		return new DhVertexBuffer(name);
	}

	@Override
	public IDhApiTerrainContainerUniformBufferWrapper createLodContainerUniformWrapper() {
		return new IDhApiTerrainContainerUniformBufferWrapper() {
			@Override public void tryUpload(IDhApiTerrainBufferContainer container) {}
			@Override public void close() {}
		};
	}

	/** DH's boxes (clouds, beacons) are not drawn, so their data is dropped. */
	@Override
	public IDhApiGenericObjectVertexBufferContainer createGenericObjectVboContainer() {
		return new IDhApiGenericObjectVertexBufferContainer() {
			private volatile EState state = EState.NEW;
			@Override public void uploadDataToGpu() {}
			@Override public void updateCpuSideVertexData(List<DhApiRenderableBox> boxes) {}
			@Override public EState getState() { return state; }
			@Override public void setState(EState next) { state = next; }
			@Override public void close() {}
		};
	}
}
