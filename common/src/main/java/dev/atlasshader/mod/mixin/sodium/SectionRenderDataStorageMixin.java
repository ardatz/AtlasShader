package dev.atlasshader.mod.mixin.sodium;

import dev.atlasshader.mod.compat.sodium.MeshVersions;
import net.caffeinemc.mods.sodium.client.gpu.arena.BufferSegment;
import net.caffeinemc.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Why: RT on the Sodium path (compat.sodium.SodiumRt) must see every mesh upload. Sodium frees the old segment before it
 * allocates the new one, so an upload of the same size can get the same BufferSegment object back; and the version lets it
 * skip a region whose meshes did not change or move.
 */
@Mixin(SectionRenderDataStorage.class)
public class SectionRenderDataStorageMixin implements MeshVersions {
	@Unique private final int[] atlasshader$uploads = new int[RenderRegion.REGION_SIZE];
	@Unique private int atlasshader$version;

	@Override
	public int[] atlasshader$uploads() {
		return atlasshader$uploads;
	}

	@Override
	public int atlasshader$version() {
		return atlasshader$version;
	}

	@Inject(method = "setVertexData", at = @At("HEAD"))
	private void atlasshader$upload(int section, BufferSegment allocation, int[] vertexCounts, CallbackInfo ci) {
		atlasshader$uploads[section]++;
		atlasshader$version++;
		dev.atlasshader.mod.compat.sodium.SodiumRt.meshUploads++;
	}

	@Inject(method = {"removeData(IZZ)V", "onVertexSegmentChanged", "onBufferResized"}, at = @At("HEAD"))
	private void atlasshader$changed(CallbackInfo ci) {
		atlasshader$version++;
	}
}
