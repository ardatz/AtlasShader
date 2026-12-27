package dev.atlasshader.mod.mixin.sodium;

import dev.atlasshader.mod.compat.sodium.BandedBatch;
import net.caffeinemc.mods.sodium.client.gpu.device.batch.VKMultiDrawBatch;
import net.caffeinemc.mods.sodium.client.gpu.device.context.DrawContext;
import org.jspecify.annotations.Nullable;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.vulkan.VkMultiDrawIndexedInfoEXT;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** Why: lets DefaultChunkRendererMixin draw a sub-range of a region's commands (one distance band at a time). */
@Mixin(VKMultiDrawBatch.class)
public class VKMultiDrawBatchMixin implements BandedBatch {
	@Shadow @Final private long pCommands;
	@Unique private int @Nullable [] atlasshader$bands;
	/** A view of the command array, kept: MC reads only its address (position) and takes the count from the call. */
	@Unique private java.nio.@Nullable IntBuffer atlasshader$commands;

	@Override
	public int @Nullable [] atlasshader$bands() {
		return atlasshader$bands;
	}

	@Override
	public void atlasshader$setBands(int @Nullable [] bands) {
		atlasshader$bands = bands;
	}

	@Override
	public void atlasshader$draw(DrawContext context, int from, int to) {
		int ints = VkMultiDrawIndexedInfoEXT.SIZEOF / 4;
		var b = atlasshader$commands;
		if (b == null || b.capacity() < to * ints) atlasshader$commands = b = MemoryUtil.memIntBuffer(pCommands, to * ints);
		context.getPass().multiDrawIndexed(b.position(from * ints), 1, 0, to - from);
	}
}
