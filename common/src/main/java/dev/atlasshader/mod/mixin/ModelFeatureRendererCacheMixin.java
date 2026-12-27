package dev.atlasshader.mod.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.atlasshader.mod.vertex.BlockEntityGeometryCache;
import dev.atlasshader.mod.vertex.EntityIds;
import net.minecraft.client.model.Model;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Why: static block-entity models (chests, shulkers) are rebuilt every frame in both passes; BlockEntityGeometryCache reuses them. */
@Mixin(ModelFeatureRenderer.class)
public class ModelFeatureRendererCacheMixin {
	@Unique private ModelFeatureRenderer.Submit<?> atlasshader$submit;
	@Unique private Object atlasshader$builder;
	@Unique private boolean atlasshader$hit;

	@WrapMethod(method = "prepareModel")
	private void atlasshader$cache(ModelFeatureRenderer.Submit<?> submit, Operation<Void> original) {
		atlasshader$submit = submit;
		atlasshader$hit = false;
		try {
			original.call(submit);
			if (!atlasshader$hit) BlockEntityGeometryCache.end(submit, atlasshader$builder);
		} finally {
			atlasshader$submit = null;
			atlasshader$builder = null;
		}
	}

	@ModifyExpressionValue(method = "prepareModel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/renderer/feature/ModelFeatureRenderer;getVertexBuilder(Lnet/minecraft/client/renderer/rendertype/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
	private VertexConsumer atlasshader$builder(VertexConsumer builder) {
		atlasshader$builder = builder;
		return builder;
	}

	@WrapOperation(method = "prepareModel", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/model/Model;setupAnim(Ljava/lang/Object;)V"))
	private void atlasshader$setupAnim(Model<?> model, Object state, Operation<Void> original) {
		var s = atlasshader$submit;
		if ((Object) s instanceof EntityIds.Holder h
				&& BlockEntityGeometryCache.begin(s, atlasshader$builder, h.atlasshader$motion(), h.atlasshader$origin(0), h.atlasshader$origin(1), h.atlasshader$origin(2))) {
			atlasshader$hit = true;
			return;
		}
		original.call(model, state);
	}

	@WrapOperation(method = "prepareModel", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/model/Model;renderToBuffer(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;III)V"))
	private void atlasshader$render(Model<?> model, PoseStack pose, VertexConsumer buffer, int light, int overlay, int color, Operation<Void> original) {
		if (!atlasshader$hit) original.call(model, pose, buffer, light, overlay, color);
	}
}
