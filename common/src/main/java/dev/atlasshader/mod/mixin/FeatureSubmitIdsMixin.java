package dev.atlasshader.mod.mixin;

import dev.atlasshader.mod.runtime.GeometryHooks;
import dev.atlasshader.mod.vertex.BlockEntityGeometryCache;
import dev.atlasshader.mod.vertex.BlockIdTable;
import dev.atlasshader.mod.vertex.AtlasShaderVertexFormats;
import dev.atlasshader.mod.vertex.EntityIds;
import net.minecraft.client.renderer.feature.BlockModelFeatureRenderer;
import net.minecraft.client.renderer.feature.CustomFeatureRenderer;
import net.minecraft.client.renderer.feature.FlameFeatureRenderer;
import net.minecraft.client.renderer.feature.ItemFeatureRenderer;
import net.minecraft.client.renderer.feature.LeashFeatureRenderer;
import net.minecraft.client.renderer.feature.ModelFeatureRenderer;
import net.minecraft.client.renderer.feature.MovingBlockFeatureRenderer;
import net.minecraft.client.renderer.feature.ShadowFeatureRenderer;
import net.minecraft.client.renderer.feature.TextFeatureRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Why: submits are created while the entity/block entity/item that owns them is known, but their vertices are written later,
 * regrouped by render type. Each submit keeps the ids that were current when it was created (Iris MixinModelSubmit).
 */
@Mixin({ModelFeatureRenderer.Submit.class, ItemFeatureRenderer.Submit.class, CustomFeatureRenderer.Submit.class,
		BlockModelFeatureRenderer.Submit.class, MovingBlockFeatureRenderer.Submit.class, FlameFeatureRenderer.Submit.class,
		LeashFeatureRenderer.Submit.class, ShadowFeatureRenderer.Submit.class, TextFeatureRenderer.Submit.class})
public class FeatureSubmitIdsMixin implements EntityIds.Holder {
	@Unique private long atlasshader$ids, atlasshader$motion;
	@Unique private float atlasshader$ox, atlasshader$oy, atlasshader$oz;

	@Inject(method = "<init>*", at = @At("RETURN"))
	private void atlasshader$capture(CallbackInfo ci) {
		atlasshader$ids = EntityIds.packed() | (GeometryHooks.submittingBlockEntity ? EntityIds.BLOCK_ENTITY_SUBMIT : 0)
				| (EntityIds.localPlayer ? EntityIds.LOCAL_PLAYER_SUBMIT : 0);
		atlasshader$motion = dev.atlasshader.mod.upscale.ObjectMotion.submitKey();
		atlasshader$ox = BlockEntityGeometryCache.originX;
		atlasshader$oy = BlockEntityGeometryCache.originY;
		atlasshader$oz = BlockEntityGeometryCache.originZ;
		// Iris MixinFlameFeatureRenderer: entity fire draws as minecraft:entity_flame (−1 when the pack does not map it)
		if ((Object) this instanceof FlameFeatureRenderer.Submit && AtlasShaderVertexFormats.active())
			atlasshader$ids = atlasshader$ids & ~0xFFFFL | AtlasShaderVertexFormats.ids().entityName(BlockIdTable.ENTITY_FLAME) & 0xFFFFL;
	}

	@Override
	public long atlasshader$ids() {
		return atlasshader$ids;
	}

	@Override
	public long atlasshader$motion() {
		return atlasshader$motion;
	}

	@Override
	public float atlasshader$origin(int axis) {
		return axis == 0 ? atlasshader$ox : axis == 1 ? atlasshader$oy : atlasshader$oz;
	}
}
