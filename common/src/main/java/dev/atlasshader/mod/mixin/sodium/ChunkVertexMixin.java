package dev.atlasshader.mod.mixin.sodium;

import dev.atlasshader.mod.compat.sodium.VertexBlockData;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Why: translucent quads are kept (copied) for sorting and encoded later, so the block data must travel with the vertex. */
@Mixin(ChunkVertexEncoder.Vertex.class)
public class ChunkVertexMixin implements VertexBlockData {
	@Unique private int id = -1, renderType, emission, x, y, z;

	@Override
	public void atlasshader$setBlock(int id, int renderType, int emission, int x, int y, int z) {
		this.id = id;
		this.renderType = renderType;
		this.emission = emission;
		this.x = x;
		this.y = y;
		this.z = z;
	}

	@Override public int atlasshader$id() { return id; }
	@Override public int atlasshader$renderType() { return renderType; }
	@Override public int atlasshader$emission() { return emission; }
	@Override public int atlasshader$x() { return x; }
	@Override public int atlasshader$y() { return y; }
	@Override public int atlasshader$z() { return z; }

	@Inject(method = "copyVertexTo", at = @At("HEAD"))
	private static void atlasshader$copy(ChunkVertexEncoder.Vertex from, ChunkVertexEncoder.Vertex to, CallbackInfo ci) {
		VertexBlockData f = (VertexBlockData) from;
		((VertexBlockData) to).atlasshader$setBlock(f.atlasshader$id(), f.atlasshader$renderType(), f.atlasshader$emission(), f.atlasshader$x(), f.atlasshader$y(), f.atlasshader$z());
	}
}
