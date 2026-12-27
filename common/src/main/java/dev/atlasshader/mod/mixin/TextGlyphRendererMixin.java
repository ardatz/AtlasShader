package dev.atlasshader.mod.mixin;

import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.runtime.GeometryHooks;
import dev.atlasshader.mod.vertex.EntityIds;
import net.minecraft.client.renderer.rendertype.RenderType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Why: Iris draws block-entity text (sign glyphs) with gbuffers_block_translucent (TEXT_BE); glyph render types are picked here. */
@Mixin(targets = "net.minecraft.client.renderer.feature.TextFeatureRenderer$GlyphRenderer")
public class TextGlyphRendererMixin {
	@ModifyArg(method = "acceptRenderable", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/feature/TextFeatureRenderer;getVertexBuilder(Lnet/minecraft/client/renderer/rendertype/RenderType;)Lcom/mojang/blaze3d/vertex/VertexConsumer;"))
	private RenderType atlasshader$blockEntityText(RenderType type) {
		return AtlasShaderClient.active() && EntityIds.fromBlockEntity ? GeometryHooks.blockEntityCopy(type) : type;
	}
}
