package dev.emrion.shaders.mod.dh;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import dev.emrion.shaders.mod.rt.RtCapability;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;

/** One DH vertex buffer (quads, 24 B per vertex). */
final class DhVertexBuffer implements IDhApiVertexBufferWrapper {
	private final String name;
	GpuBuffer vertices;
	private int vertexCount;
	/** The corners for {@link DhShadowCasters}, packed with {@link DhShadowCasters#pack}; null without ray tracing. */
	long[] corners;

	DhVertexBuffer(String name) {
		this.name = name;
	}

	@Override
	public void uploadVertexBuffer(ByteBuffer data, int count) {
		corners = RtCapability.enabled ? DhShadowCasters.corners(data, count) : null;
		if (vertices != null && vertices.size() == data.remaining()) {
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(vertices.slice(), data);
		} else {
			if (vertices != null) vertices.close();
			vertices = data.hasRemaining()
					? RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data) : null;
		}
		vertexCount = count;
	}

	/** DH's quads are drawn with MC's shared quad indices. */
	@Override
	public void uploadIndexBuffer(ByteBuffer data, int count) {}

	@Override
	public int getVertexCount() {
		return vertexCount;
	}

	@Override
	public void close() {
		Minecraft.getInstance().execute(() -> {
			if (vertices != null) vertices.close();
			vertices = null;
			vertexCount = 0;
			corners = null;
		});
	}
}
