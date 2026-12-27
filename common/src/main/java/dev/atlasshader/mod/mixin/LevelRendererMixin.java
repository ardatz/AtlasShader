package dev.atlasshader.mod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.textures.GpuSampler;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.pack.PackManager;
import dev.atlasshader.mod.pipeline.GbufferPipelines;
import dev.atlasshader.mod.runtime.GeometryHooks;
import dev.atlasshader.mod.uniforms.UniformSystem;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Supplier;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.CloudRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.WeatherEffectRenderer;
import net.minecraft.client.renderer.WorldBorderRenderer;
import net.minecraft.client.renderer.chunk.ChunkSectionLayerGroup;
import net.minecraft.client.renderer.chunk.ChunkSectionsToRender;
import net.minecraft.client.renderer.feature.FeatureRenderDispatcher;
import net.minecraft.client.renderer.state.level.WeatherRenderState;
import net.minecraft.client.renderer.state.level.WorldBorderRenderState;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Why: the level's frame structure. {@code render} HEAD is Iris's beginLevelRendering; MC's "Main" pass becomes our opaque
 * gbuffers pass, and translucents move to a second pass after the solid hand and the deferred passes.
 */
@Mixin(LevelRenderer.class)
public class LevelRendererMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void atlasshader$levelStart(CallbackInfo ci) {
		if (!AtlasShaderClient.active()) return;
		PackManager.onLevelStart(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false));
		dev.atlasshader.mod.upscale.VanillaUpscale.beginLevel(); // after the pack's start: only when no pack renders this frame
	}

	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;execute(Lcom/mojang/blaze3d/resource/GraphicsResourceAllocator;Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder$Inspector;)V", shift = At.Shift.AFTER))
	private void atlasshader$levelEnd(CallbackInfo ci) {
		if (AtlasShaderClient.active()) PackManager.onLevelEnd();
	}

	/** Iris renders the shadow pass here, after the chunk draws (Sodium's) and features are prepared, before the main pass. */
	@Inject(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;addMainPass(Lcom/mojang/blaze3d/framegraph/FrameGraphBuilder;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/buffers/GpuBufferSlice;Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Z)V"))
	private void atlasshader$shadows(CallbackInfo ci) {
		if (AtlasShaderClient.active()) GeometryHooks.renderShadows((LevelRenderer) (Object) this);
	}

	@WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lcom/mojang/renderpearl/api/commands/CommandEncoder;createRenderPass(Ljava/util/function/Supplier;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/Optional;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Ljava/util/OptionalDouble;)Lcom/mojang/renderpearl/api/commands/RenderPass;"))
	private RenderPass atlasshader$opaquePass(CommandEncoder encoder, Supplier<String> label, GpuTextureView color, Optional<Vector4fc> clearColor,
			GpuTextureView depth, OptionalDouble clearDepth, Operation<RenderPass> original) {
		RenderPass ours = AtlasShaderClient.active()
				? GeometryHooks.openPhase("opaque", GbufferPipelines.Context.WORLD, UniformSystem.Phase.WORLD, GeometryHooks.TERRAIN_SOLID) : null;
		return ours != null ? ours : original.call(encoder, label, color, clearColor, depth, clearDepth);
	}

	@WrapOperation(method = "lambda$addMainPass$0", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;executeClassicTransparency(Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private void atlasshader$splitMainPass(LevelRenderer self, ChunkSectionsToRender chunks, FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass,
			Operation<Void> original) {
		if (!GeometryHooks.splitMainPass(pass, p -> original.call(self, chunks, frame, p))) original.call(self, chunks, frame, pass);
	}

	// ---- renderStage per draw group (Iris WorldRenderingPhase) ----

	@WrapOperation(method = {"executeSolid", "executeClassicTransparency"}, at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/chunk/ChunkSectionsToRender;renderGroup(Lnet/minecraft/client/renderer/chunk/ChunkSectionLayerGroup;Lcom/mojang/renderpearl/api/commands/RenderPass;Lcom/mojang/renderpearl/api/textures/GpuSampler;Lcom/mojang/renderpearl/api/textures/GpuTextureView;Z)V"))
	private void atlasshader$terrainStage(ChunkSectionsToRender chunks, ChunkSectionLayerGroup group, RenderPass pass, GpuSampler sampler, GpuTextureView atlas,
			boolean wireframe, Operation<Void> original) {
		int stage = group == ChunkSectionLayerGroup.TRANSLUCENT ? GeometryHooks.TERRAIN_TRANSLUCENT : GeometryHooks.TERRAIN_SOLID;
		// Iris (IrisSamplers.getTerrainCache, breaksAnisotropy): nearest min/mag with mips, not MC 26.3's linear chunk sampler
		GpuSampler s = AtlasShaderClient.active() && GeometryHooks.packRendering() ? RenderSystem.getSamplerCache().getClampToEdge(FilterMode.NEAREST, true) : sampler;
		GeometryHooks.withStage(stage, () -> original.call(chunks, group, pass, s, atlas, wireframe));
	}

	@WrapOperation(method = "executeSolid", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeSolid(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private void atlasshader$solidFeatures(FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, Operation<Void> original) {
		GeometryHooks.withStage(GeometryHooks.ENTITIES, () -> original.call(frame, pass));
	}

	@WrapOperation(method = "executeClassicTransparency", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucent(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private void atlasshader$translucentFeatures(FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, Operation<Void> original) {
		GeometryHooks.withStage(GeometryHooks.ENTITIES, () -> original.call(frame, pass));
	}

	@WrapOperation(method = "executeClassicTransparency", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/FeatureRenderDispatcher$PreparedFrame;executeTranslucentAfterTerrain(Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private void atlasshader$afterTerrainFeatures(FeatureRenderDispatcher.PreparedFrame frame, RenderPass pass, Operation<Void> original) {
		GeometryHooks.withStage(GeometryHooks.PARTICLES, () -> original.call(frame, pass));
	}

	@WrapOperation(method = "executeClassicTransparency", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/CloudRenderer;render(Lnet/minecraft/client/CloudStatus;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private void atlasshader$clouds(CloudRenderer clouds, CloudStatus status, RenderPass pass, Operation<Void> original) {
		if (GeometryHooks.inPhase() && !GeometryHooks.draws("clouds")) return;
		GeometryHooks.withStage(20, () -> original.call(clouds, status, pass));
	}

	@WrapOperation(method = "executeClassicTransparency", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WeatherEffectRenderer;render(Lnet/minecraft/client/renderer/state/level/WeatherRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;)V"))
	private void atlasshader$weather(WeatherEffectRenderer weather, WeatherRenderState state, RenderPass pass, Operation<Void> original) {
		GeometryHooks.withStage(GeometryHooks.RAIN_SNOW, () -> original.call(weather, state, pass));
	}

	@WrapOperation(method = "executeClassicTransparency", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/WorldBorderRenderer;render(Lnet/minecraft/client/renderer/state/level/WorldBorderRenderState;Lcom/mojang/renderpearl/api/commands/RenderPass;Lnet/minecraft/world/phys/Vec3;D)V"))
	private void atlasshader$worldBorder(WorldBorderRenderer border, WorldBorderRenderState state, RenderPass pass, Vec3 camera, double distance,
			Operation<Void> original) {
		GeometryHooks.withStage(GeometryHooks.WORLD_BORDER, () -> original.call(border, state, pass, camera, distance));
	}
}
