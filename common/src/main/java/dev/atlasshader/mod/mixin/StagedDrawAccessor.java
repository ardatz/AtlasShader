package dev.atlasshader.mod.mixin;

import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.vertex.VertexFormat;
import java.util.List;
import net.minecraft.client.renderer.StagedVertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Why: RT entities copy a draw's CPU vertex slices before StagedVertexBuffer uploads and frees them. */
@Mixin(StagedVertexBuffer.Draw.class)
public interface StagedDrawAccessor {
	@Accessor("format")
	VertexFormat atlasshader$format();

	@Accessor("primitiveTopology")
	PrimitiveTopology atlasshader$topology();

	@Accessor("vertexBufferSlices")
	List<ByteBufferBuilder.Result> atlasshader$slices();

	@Accessor("vertexCount")
	int atlasshader$vertexCount();
}
