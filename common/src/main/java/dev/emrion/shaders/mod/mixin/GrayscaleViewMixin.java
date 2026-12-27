package dev.emrion.shaders.mod.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanGpuTextureView;
import dev.emrion.shaders.mod.vk.GrayscaleViews;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkImageViewCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** Why: {@link FontTextureSwizzleMixin}; the component mapping can only be set while the view is created. */
@Mixin(VulkanGpuTextureView.class)
public class GrayscaleViewMixin {
	@ModifyArg(method = "<init>", index = 1, at = @At(value = "INVOKE",
			target = "Lorg/lwjgl/vulkan/VK12;vkCreateImageView(Lorg/lwjgl/vulkan/VkDevice;Lorg/lwjgl/vulkan/VkImageViewCreateInfo;Lorg/lwjgl/vulkan/VkAllocationCallbacks;Ljava/nio/LongBuffer;)I"))
	private static VkImageViewCreateInfo emrion$redInEveryChannel(VkImageViewCreateInfo info) {
		if (GrayscaleViews.creating)
			info.components().r(VK10.VK_COMPONENT_SWIZZLE_R).g(VK10.VK_COMPONENT_SWIZZLE_R)
					.b(VK10.VK_COMPONENT_SWIZZLE_R).a(VK10.VK_COMPONENT_SWIZZLE_R);
		return info;
	}
}
