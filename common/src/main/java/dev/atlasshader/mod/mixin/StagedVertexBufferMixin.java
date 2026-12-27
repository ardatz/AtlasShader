package dev.atlasshader.mod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import dev.atlasshader.mod.rt.RtEntities;
import dev.atlasshader.mod.vertex.AtlasShaderVertexFormats;
import dev.atlasshader.mod.vertex.EntityIds;
import dev.atlasshader.mod.vertex.ExtendedBufferBuilder;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Why: every feature draw (entities, block entities, items) gets its vertex format and BufferBuilder here. While the world or
 * hand frame is prepared with a pack active, ENTITY draws become ATLASSHADER_ENTITY and world text GLYPH, written by ExtendedBufferBuilder.
 */
@Mixin(StagedVertexBuffer.class)
public class StagedVertexBufferMixin {
	@ModifyVariable(method = "appendDraw(Lcom/mojang/renderpearl/api/vertex/VertexFormat;Lcom/mojang/renderpearl/api/pipeline/PrimitiveTopology;Lcom/mojang/blaze3d/vertex/VertexSorting;)Lnet/minecraft/client/renderer/StagedVertexBuffer$Draw;",
			at = @At("HEAD"), argsOnly = true)
	private VertexFormat atlasshader$entityFormat(VertexFormat format) {
		if (!EntityIds.extending) return format;
		return format == DefaultVertexFormat.ENTITY ? AtlasShaderVertexFormats.ENTITY
				: format == DefaultVertexFormat.POSITION_TEX_LIGHTMAP_COLOR ? AtlasShaderVertexFormats.GLYPH : format;
	}

	@WrapOperation(method = "getVertexBuilder", at = @At(value = "NEW", target = "com/mojang/blaze3d/vertex/BufferBuilder"))
	private BufferBuilder atlasshader$extendedBuilder(ByteBufferBuilder buffer, PrimitiveTopology topology, VertexFormat format,
			Operation<BufferBuilder> original) {
		return format == AtlasShaderVertexFormats.ENTITY || format == AtlasShaderVertexFormats.GLYPH ? new ExtendedBufferBuilder(buffer, topology, format) : original.call(buffer, topology, format);
	}

	@com.llamalad7.mixinextras.injector.ModifyReturnValue(method = "getVertexBuilder", at = @At("RETURN"))
	private com.mojang.blaze3d.vertex.VertexConsumer atlasshader$builderDraw(com.mojang.blaze3d.vertex.VertexConsumer builder,
			@com.llamalad7.mixinextras.sugar.Local(argsOnly = true) StagedVertexBuffer.Draw draw) {
		if (builder instanceof ExtendedBufferBuilder b) b.rtDraw = draw;
		return builder;
	}

	/** RT entities: the draws' CPU vertex slices, just before they are copied to the GPU and freed. */
	@Inject(method = "uploadDrawsToBuffers", at = @At("HEAD"))
	private void atlasshader$rtEntities(com.mojang.renderpearl.api.device.GpuDevice device, java.util.List<StagedVertexBuffer.Draw> draws,
			com.mojang.renderpearl.api.buffers.GpuBuffer vertices, com.mojang.renderpearl.api.buffers.GpuBuffer indices, int vertexSize, int indexSize,
			CallbackInfo ci) {
		RtEntities.onUpload(draws);
		dev.atlasshader.mod.upscale.ObjectMotion.onUpload(draws);
	}
}
