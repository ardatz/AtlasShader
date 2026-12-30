package dev.atlasshader.mod.dh;

import static org.lwjgl.vulkan.VK10.*;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.IndexType;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.backend.vulkan.VulkanGpuBuffer;
import dev.atlasshader.format.VertexLayouts;
import dev.atlasshader.mod.debug.Profiler;
import dev.atlasshader.mod.rt.RtCapability;
import dev.atlasshader.mod.runtime.FrameExecutor;
import dev.atlasshader.mod.vk.Blend;
import dev.atlasshader.mod.vk.Descriptors;
import dev.atlasshader.mod.vk.GraphicsPipelineBuilder;
import dev.atlasshader.mod.vk.RawCommands;
import dev.atlasshader.mod.vk.RawPass;
import dev.atlasshader.mod.vk.ShaderModules;
import dev.atlasshader.mod.vk.VulkanContext;
import java.util.List;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.KHRPushDescriptor;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkDescriptorImageInfo;
import org.lwjgl.vulkan.VkMemoryBarrier;
import org.lwjgl.vulkan.VkRect2D;
import org.lwjgl.vulkan.VkSamplerCreateInfo;
import org.lwjgl.vulkan.VkViewport;
import org.lwjgl.vulkan.VkWriteDescriptorSet;

/**
 * Draws DH's buffers into the gbuffers against the LOD depth: the terrain with the pack's {@code dh_terrain} program, the
 * water blended over it with {@code dh_water}.
 */
final class DhRenderer {
	private DhRenderer() {}

	record Draw(DhVertexBuffer buffer, int indexCount, float x, float y, float z) {}

	/** Room for AtlasShaderDraw (zeros) and the buffer origin behind it. */
	private static final int PUSH_SIZE = 80;

	private static final class Program {
		long builtFor, pipeline, pullPipeline, layout, set0Layout;
	}

	private static final Program TERRAIN = new Program(), WATER = new Program();
	private static long sampler;

	static void draw(FrameExecutor.DhPass pass, List<Draw> draws) {
		if (draws.isEmpty()) return;
		VulkanContext ctx = pass.ctx();
		Program program = pass.water() ? WATER : TERRAIN;
		if (program.builtFor != pass.set1Layout()) build(ctx, pass, program);
		// the shared index buffer grows by recording an upload: before our command buffer starts
		var sequential = RenderSystem.getSequentialBuffer(PrimitiveTopology.QUADS);
		int most = 0;
		for (Draw d : draws) most = Math.max(most, d.indexCount());
		var indices = (VulkanGpuBuffer) sequential.getBuffer(most);
		int indexType = sequential.type() == IndexType.INT ? VK_INDEX_TYPE_UINT32 : VK_INDEX_TYPE_UINT16;

		VkCommandBuffer cb = RawCommands.begin(ctx);
		try (MemoryStack stack = MemoryStack.stackPush()) {
			barrier(cb, stack);
			Profiler.mark(cb, "MC (between our passes)");
			RawPass.resume(cb, pass.width(), pass.height(), pass.depthView(), pass.colorViews());
			vkCmdSetViewport(cb, 0, VkViewport.calloc(1, stack).width(pass.width()).height(pass.height()).maxDepth(1.0F));
			var scissor = VkRect2D.calloc(1, stack);
			scissor.extent().set(pass.width(), pass.height());
			vkCmdSetScissor(cb, 0, scissor);
			long layout = program.layout;
			vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, program.pipeline);
			if (!pass.set0().isEmpty()) {
				var writes = VkWriteDescriptorSet.calloc(pass.set0().size(), stack);
				for (int i = 0; i < pass.set0().size(); i++) {
					String name = pass.set0().get(i);
					long view = name.equals("Sampler2") ? pass.lightmapView() : pass.whiteView();
					var image = VkDescriptorImageInfo.calloc(1, stack).sampler(sampler).imageView(view).imageLayout(VK_IMAGE_LAYOUT_GENERAL);
					writes.get(i).sType$Default().dstBinding(VertexLayouts.SET0_CANONICAL.indexOf(name))
							.descriptorType(VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER).descriptorCount(1).pImageInfo(image);
				}
				KHRPushDescriptor.vkCmdPushDescriptorSetKHR(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 0, writes);
			}
			vkCmdBindDescriptorSets(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, layout, 1, stack.longs(pass.set1()), stack.ints(pass.dynamicOffsets()));
			vkCmdPushConstants(cb, layout, VK_SHADER_STAGE_ALL, 0, stack.calloc(PUSH_SIZE));
			vkCmdBindIndexBuffer(cb, indices.vkBuffer(), 0, indexType);
			var offset = stack.mallocFloat(3);
			var push = stack.malloc(4, 20);
			var buffer = stack.mallocLong(1);
			var zero = stack.longs(0);
			boolean pulling = false;
			if (!pass.water()) draws.sort(java.util.Comparator.comparingDouble(DhRenderer::distance)); // hidden pixels are not lit
			for (Draw d : draws) {
				boolean packed = d.buffer().packed != null;
				if (packed != pulling) {
					vkCmdBindPipeline(cb, VK_PIPELINE_BIND_POINT_GRAPHICS, packed ? program.pullPipeline : program.pipeline);
					pulling = packed;
				}
				offset.put(0, d.x()).put(1, d.y()).put(2, d.z());
				vkCmdPushConstants(cb, layout, VK_SHADER_STAGE_ALL, VertexLayouts.DH_PUSH_OFFSET, offset);
				if (packed) {
					drawPacked(cb, layout, d, push);
					continue;
				}
				buffer.put(0, ((VulkanGpuBuffer) d.buffer().vertices).vkBuffer());
				vkCmdBindVertexBuffers(cb, 0, buffer, zero);
				vkCmdDrawIndexed(cb, d.indexCount(), 1, 0, 0, 0);
			}
			RawPass.end(cb);
			barrier(cb, stack);
			Profiler.mark(cb, pass.water() ? "Distant Horizons water" : "Distant Horizons terrain");
		}
		RawCommands.submit(ctx, cb);
	}

	private static double distance(Draw d) {
		var p = d.buffer().packed;
		if (p == null) return 0;
		double x = Math.max(0, Math.max(d.x() + p.min[0], -d.x() - p.max[0])), y = Math.max(0, Math.max(d.y() + p.min[1], -d.y() - p.max[1]));
		double z = Math.max(0, Math.max(d.z() + p.min[2], -d.z() - p.max[2]));
		return x * x + y * y + z * z;
	}

	/** The quads that can face the camera; DH's own renderer leaves the others to the back face culling. */
	private static void drawPacked(VkCommandBuffer cb, long layout, Draw d, java.nio.ByteBuffer push) {
		DhQuads packed = d.buffer().packed;
		for (int kind = 0; kind < 3; kind++) {
			int first = 0, count = 0;
			boolean pushed = false;
			var groups = packed.groups[kind];
			for (int i = 0; i <= groups.length; i++) {
				boolean seen = i < groups.length && DhQuads.faces(groups[i], -d.x(), -d.y(), -d.z());
				if (seen) {
					if (count == 0) first = groups[i].first();
					count += groups[i].count();
				} else if (count != 0) {
					if (!pushed) {
						push.putInt(0, kind).putLong(4, d.buffer().address + packed.offsets[kind]);
						vkCmdPushConstants(cb, layout, VK_SHADER_STAGE_ALL, VertexLayouts.DH_PUSH_KIND, push.slice(0, 12).order(java.nio.ByteOrder.nativeOrder()));
						pushed = true;
					}
					vkCmdDrawIndexed(cb, count * 6, 1, 0, first * 4, 0);
					count = 0;
				}
			}
		}
	}

	private static void barrier(VkCommandBuffer cb, MemoryStack stack) {
		var memory = VkMemoryBarrier.calloc(1, stack).sType$Default().srcAccessMask(VK_ACCESS_MEMORY_WRITE_BIT)
				.dstAccessMask(VK_ACCESS_MEMORY_READ_BIT | VK_ACCESS_MEMORY_WRITE_BIT);
		vkCmdPipelineBarrier(cb, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, 0, memory, null, null);
	}

	/** A new pack (its set layout) brings new shaders. */
	private static void build(VulkanContext ctx, FrameExecutor.DhPass pass, Program program) {
		long oldPipeline = program.pipeline, oldPull = program.pullPipeline, oldLayout = program.layout, oldSet0 = program.set0Layout;
		if (oldPipeline != 0) ctx.destroyLater(() -> {
			vkDestroyPipeline(ctx.vk, oldPipeline, null);
			vkDestroyPipeline(ctx.vk, oldPull, null);
			vkDestroyPipelineLayout(ctx.vk, oldLayout, null);
			vkDestroyDescriptorSetLayout(ctx.vk, oldSet0, null);
		});
		program.pipeline = program.pullPipeline = 0;
		if (sampler == 0) try (MemoryStack stack = MemoryStack.stackPush()) {
			var info = VkSamplerCreateInfo.calloc(stack).sType$Default().magFilter(VK_FILTER_LINEAR).minFilter(VK_FILTER_LINEAR)
					.addressModeU(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE).addressModeV(VK_SAMPLER_ADDRESS_MODE_CLAMP_TO_EDGE);
			var p = stack.mallocLong(1);
			int result = vkCreateSampler(ctx.vk, info, null, p);
			if (result != VK_SUCCESS) throw new IllegalStateException("vkCreateSampler: " + result);
			sampler = p.get(0);
		}
		var set0 = new Descriptors.LayoutBuilder();
		for (String name : pass.set0()) set0.add(VertexLayouts.SET0_CANONICAL.indexOf(name), VK_DESCRIPTOR_TYPE_COMBINED_IMAGE_SAMPLER, VK_SHADER_STAGE_ALL);
		program.set0Layout = set0.build(ctx, true);
		program.layout = Descriptors.pipelineLayout(ctx, PUSH_SIZE, program.set0Layout, pass.set1Layout());
		Blend[] blends = new Blend[pass.colorFormats().length];
		if (pass.water()) java.util.Arrays.fill(blends, Blend.ALPHA);
		long vertex = ShaderModules.create(ctx, pass.vertexSpirv()), fragment = ShaderModules.create(ctx, pass.fragmentSpirv());
		long pull = RtCapability.enabled ? ShaderModules.create(ctx, pass.pullSpirv()) : 0;
		try {
			program.pipeline = new GraphicsPipelineBuilder().stage(VK_SHADER_STAGE_VERTEX_BIT, vertex).stage(VK_SHADER_STAGE_FRAGMENT_BIT, fragment)
					.layout(program.layout).colors(pass.colorFormats(), blends).depth(pass.depthFormat(), true, true, VK_COMPARE_OP_LESS)
					.vertexBinding(0, 24, 0)
					.attribute(0, 0, VK_FORMAT_R16G16B16A16_UINT, 0)
					.attribute(1, 0, VK_FORMAT_R8G8B8A8_UNORM, 8)
					.attribute(2, 0, VK_FORMAT_R8G8B8A8_UINT, 12)
					.attribute(3, 0, VK_FORMAT_R8G8B8A8_UINT, 16)
					.attribute(4, 0, VK_FORMAT_R8G8B8A8_UINT, 20)
					.build(ctx, VK_NULL_HANDLE);
			if (pull != 0) program.pullPipeline = new GraphicsPipelineBuilder().stage(VK_SHADER_STAGE_VERTEX_BIT, pull)
					.stage(VK_SHADER_STAGE_FRAGMENT_BIT, fragment).layout(program.layout).colors(pass.colorFormats(), blends)
					.depth(pass.depthFormat(), true, true, VK_COMPARE_OP_LESS).build(ctx, VK_NULL_HANDLE);
			program.builtFor = pass.set1Layout();
		} finally {
			ShaderModules.destroy(ctx, vertex);
			ShaderModules.destroy(ctx, fragment);
			if (pull != 0) ShaderModules.destroy(ctx, pull);
		}
	}
}
