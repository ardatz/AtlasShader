package dev.atlasshader.mod.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.CompiledRenderPipeline;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.debug.PipelineLog;
import dev.atlasshader.mod.runtime.GeometryHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Why: every MC draw picks its pipeline here; this is the single swap point for our geometry pipelines. */
@Mixin(RenderSystem.class)
public class RenderSystemMixin {
	@Inject(method = "getCompiledPipelineNullable", at = @At("HEAD"), cancellable = true)
	private static void atlasshader$swap(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
		if (!AtlasShaderClient.active()) return;
		CompiledRenderPipeline ours = GeometryHooks.swap(pipeline);
		if (ours != null) cir.setReturnValue(ours);
	}

	@Inject(method = "getCompiledPipelineNullable", at = @At("RETURN"))
	private static void atlasshader$log(RenderPipeline pipeline, CallbackInfoReturnable<CompiledRenderPipeline> cir) {
		if (PipelineLog.ENABLED && AtlasShaderClient.active()) PipelineLog.seen(pipeline, cir.getReturnValue());
	}
}
