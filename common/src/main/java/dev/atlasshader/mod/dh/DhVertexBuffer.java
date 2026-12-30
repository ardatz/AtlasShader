package dev.atlasshader.mod.dh;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.seibel.distanthorizons.api.interfaces.render.renderDef.objects.IDhApiVertexBufferWrapper;
import dev.atlasshader.mod.rt.RtCapability;
import dev.atlasshader.mod.runtime.Formats;
import dev.atlasshader.mod.vk.VulkanContext;
import java.nio.ByteBuffer;
import net.minecraft.client.Minecraft;

/** One DH vertex buffer (quads, 24 B per vertex). */
final class DhVertexBuffer implements IDhApiVertexBufferWrapper {
	private static final boolean PACK = !Boolean.getBoolean("atlasshader.dh.unpacked");
	private final String name;
	GpuBuffer vertices;
	private int vertexCount;
	/** The groups of packed quads in {@link #vertices} at {@link #address}; null when it holds DH's own vertices. */
	DhQuads packed;
	long address;
	/** The corners for {@link DhShadowCasters}, packed with {@link DhShadowCasters#pack}; null without ray tracing. */
	long[] corners;

	DhVertexBuffer(String name) {
		this.name = name;
	}

	@Override
	public void uploadVertexBuffer(ByteBuffer data, int count) {
		corners = RtCapability.enabled ? DhShadowCasters.corners(data, count) : null;
		packed = RtCapability.enabled && PACK ? DhQuads.pack(data, count) : null;
		if (packed != null) {
			if (vertices != null) vertices.close();
			vertices = RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST | Formats.USAGE_RT_INPUT, packed.data);
			packed.free();
			address = address(vertices);
			if ((address & 15) != 0) { // the shaders read 16 B at a time
				vertices.close();
				vertices = null;
				packed = null;
			}
		}
		if (packed == null) {
			if (vertices != null && vertices.size() == data.remaining()) {
				RenderSystem.getDevice().createCommandEncoder().writeToBuffer(vertices.slice(), data);
			} else {
				if (vertices != null) vertices.close();
				vertices = data.hasRemaining()
						? RenderSystem.getDevice().createBuffer(() -> name, GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, data) : null;
			}
		}
		vertexCount = count;
	}

	/** DH's quads are drawn with MC's shared quad indices. */
	@Override
	public void uploadIndexBuffer(ByteBuffer data, int count) {}

	private static long address(GpuBuffer buffer) {
		try (var stack = org.lwjgl.system.MemoryStack.stackPush()) {
			return org.lwjgl.vulkan.VK12.vkGetBufferDeviceAddress(VulkanContext.get().vk, org.lwjgl.vulkan.VkBufferDeviceAddressInfo.calloc(stack)
					.sType$Default().buffer(((com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer) buffer).vkBuffer()));
		}
	}

	@Override
	public int getVertexCount() {
		return vertexCount;
	}

	@Override
	public void close() {
		Minecraft.getInstance().execute(() -> {
			if (vertices != null) vertices.close();
			vertices = null;
			packed = null;
			vertexCount = 0;
			corners = null;
		});
	}
}
