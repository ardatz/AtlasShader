package dev.atlasshader.mod.mixin;

import com.mojang.blaze3d.vertex.BufferBuilder;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Why: ExtendedBufferBuilder writes the extra elements into the vertex MC just began (vertex package). */
@Mixin(BufferBuilder.class)
public interface BufferBuilderAccessor {
	@Accessor("vertexPointer")
	long atlasshader$vertexPointer();

	@Accessor("vertexPointer")
	void atlasshader$setVertexPointer(long pointer);

	@Accessor("vertices")
	int atlasshader$vertices();

	@Accessor("vertices")
	void atlasshader$setVertices(int vertices);

	@Accessor("buffer")
	com.mojang.blaze3d.vertex.ByteBufferBuilder atlasshader$buffer();

	@Accessor("elementsToFill")
	void atlasshader$setElementsToFill(int elements);
}
