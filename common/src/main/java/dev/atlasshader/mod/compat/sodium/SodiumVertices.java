package dev.atlasshader.mod.compat.sodium;

import dev.atlasshader.mod.vertex.BlockContext;
import dev.atlasshader.mod.vertex.AtlasShaderVertexFormats;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;

/** Copies the worker thread's current block (BlockContext) into a quad's Sodium vertices. */
public final class SodiumVertices {
	private SodiumVertices() {}

	public static void tag(ChunkVertexEncoder.Vertex[] quad) {
		if (!AtlasShaderVertexFormats.active()) return;
		BlockContext c = BlockContext.get();
		for (ChunkVertexEncoder.Vertex v : quad) c.copyTo((VertexBlockData) v);
	}
}
