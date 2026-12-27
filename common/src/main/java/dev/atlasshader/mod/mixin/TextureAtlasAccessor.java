package dev.atlasshader.mod.mixin;

import java.util.List;
import net.minecraft.client.renderer.texture.SpriteContents;
import net.minecraft.client.renderer.texture.TextureAtlas;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Why: a PBR atlas built after the block atlas fast-forwards its animation states and redraws them (PbrAtlases.upload). */
@Mixin(TextureAtlas.class)
public interface TextureAtlasAccessor {
	@Accessor("animatedTexturesStates")
	List<SpriteContents.AnimationState> atlasshader$animationStates();

	@Invoker("uploadAnimationFrames")
	void atlasshader$uploadAnimationFrames();
}
