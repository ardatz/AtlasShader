package dev.atlasshader.mod.mixin.sodium;

import dev.atlasshader.mod.debug.HitchLog;
import java.util.Collection;
import net.caffeinemc.mods.sodium.client.render.chunk.UniformBufferManager;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.BuilderTaskOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Why: the hitch log times Sodium's chunk mesh uploads (render thread). */
@Mixin(RenderRegionManager.class)
public class RenderRegionManagerMixin {
	@Unique
	private static long atlasshader$uploadStart;

	@Inject(method = "uploadResults(Ljava/util/Collection;Lnet/caffeinemc/mods/sodium/client/render/chunk/UniformBufferManager;)V", at = @At("HEAD"), require = 0)
	private void atlasshader$uploadBegin(Collection<BuilderTaskOutput> results, UniformBufferManager ubm, CallbackInfo ci) {
		atlasshader$uploadStart = System.nanoTime();
	}

	@Inject(method = "uploadResults(Ljava/util/Collection;Lnet/caffeinemc/mods/sodium/client/render/chunk/UniformBufferManager;)V", at = @At("TAIL"), require = 0)
	private void atlasshader$uploadEnd(Collection<BuilderTaskOutput> results, UniformBufferManager ubm, CallbackInfo ci) {
		HitchLog.add(HitchLog.CHUNKS, atlasshader$uploadStart, results.size());
	}
}
