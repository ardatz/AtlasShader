package dev.atlasshader.mod.mixin;

import com.mojang.blaze3d.systems.RenderSystem;
import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.pbr.PbrAtlases;
import dev.atlasshader.mod.pbr.PbrTextures;
import dev.atlasshader.mod.pipeline.GeometryPipelines;
import dev.atlasshader.mod.vk.SparseAtlas;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.client.renderer.texture.SpriteLoader;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Why: the PBR atlases mirror their atlas: created with Iris's defaults in createTexture, invalidated when upload finalises
 * the layout, animated in the same tick, and backed sparsely from the sprite rectangles.
 */
@Mixin(TextureAtlas.class)
public abstract class TextureAtlasMixin extends AbstractTexture {
	@Inject(method = "upload", at = @At("HEAD"))
	private void atlasshader$sparse(SpriteLoader.Preparations prep, CallbackInfo ci) {
		if (!AtlasShaderClient.active()) return;
		int[][] rects = prep.regions().values().stream().map(s -> {
			int padding = Math.round(s.getU0() * prep.width()) - s.getX(); // u0 = (x + padding) / width
			return new int[] {s.getX(), s.getY(), s.contents().width() + 2 * padding, s.contents().height() + 2 * padding};
		}).toArray(int[][]::new);
		SparseAtlas.expect(prep.width(), prep.height(), prep.mipLevel() + 1, rects);
	}

	@Inject(method = "upload", at = @At("RETURN"))
	private void atlasshader$upload(SpriteLoader.Preparations preparations, CallbackInfo ci) {
		if (!AtlasShaderClient.active() || (Object) this instanceof PbrAtlases.PbrAtlas) return;
		PbrTextures.clear();
		PbrAtlases.onAtlasUpload((TextureAtlas) (Object) this, preparations);
	}

	@Inject(method = "cycleAnimationFrames", at = @At("TAIL"))
	private void atlasshader$tick(CallbackInfo ci) {
		if (AtlasShaderClient.active() && !((Object) this instanceof PbrAtlases.PbrAtlas)) PbrAtlases.onAtlasTick((TextureAtlas) (Object) this);
	}

	@Inject(method = "createTexture", at = @At("TAIL"))
	private void atlasshader$created(CallbackInfo ci) {
		SparseAtlas.clearExpected();
		GeometryPipelines.ATLAS_TEXTURES.add(getTexture()); // atlasSize is non-zero only for atlas textures (Iris)
		if ((Object) this instanceof PbrAtlases.PbrAtlas pbr) RenderSystem.getDevice().createCommandEncoder().clearColorTexture(getTexture(), pbr.clear);
	}
}
