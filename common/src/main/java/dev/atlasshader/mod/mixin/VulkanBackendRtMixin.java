package dev.atlasshader.mod.mixin;

import com.mojang.renderpearl.backend.vulkan.VulkanBackend;
import com.mojang.renderpearl.backend.vulkan.init.FeatureSet;
import com.mojang.renderpearl.backend.vulkan.VulkanPhysicalDevice;
import dev.atlasshader.mod.rt.RtCapability;
import org.lwjgl.util.vma.Vma;
import org.lwjgl.util.vma.VmaAllocatorCreateInfo;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Why: records whether MC enabled the optional "AtlasShader RT" set, and only then lets VMA add VK_MEMORY_ALLOCATE_DEVICE_ADDRESS_BIT
 * (vkGetBufferDeviceAddress on a buffer is invalid without it). MC creates VMA with no flags.
 */
@Mixin(VulkanBackend.class)
public class VulkanBackendRtMixin {
	@Inject(method = "createDevice(Lcom/mojang/renderpearl/backend/vulkan/init/FeatureSet;Lcom/mojang/renderpearl/backend/vulkan/VulkanPhysicalDevice;)Lorg/lwjgl/vulkan/VkDevice;", at = @At("HEAD"))
	private static void atlasshader$rtEnabled(FeatureSet featureSet, VulkanPhysicalDevice physicalDevice, CallbackInfoReturnable<?> cir) {
		RtCapability.enabled = RtCapability.REQUESTED && featureSet.contains(RtCapability.FEATURE_SET);
		dev.atlasshader.mod.rt.RtOmm.supported = RtCapability.enabled && featureSet.contains(dev.atlasshader.mod.rt.RtOmm.FEATURE_SET);
		dev.atlasshader.mod.rt.RtRaygen.supported = RtCapability.enabled && featureSet.contains(dev.atlasshader.mod.rt.RtRaygen.FEATURE_SET);
		dev.atlasshader.mod.vk.Barriers.RAYGEN = dev.atlasshader.mod.rt.RtRaygen.supported ? org.lwjgl.vulkan.KHRSynchronization2.VK_PIPELINE_STAGE_2_RAY_TRACING_SHADER_BIT_KHR : 0;
		dev.atlasshader.mod.debug.PipelineStats.active = featureSet.contains(dev.atlasshader.mod.debug.PipelineStats.FEATURE_SET);
		dev.atlasshader.mod.framegen.Reflex.supported = featureSet.contains(dev.atlasshader.mod.framegen.Reflex.FEATURE_SET);
		dev.atlasshader.mod.debug.VramReport.budgetSupported = featureSet.contains(dev.atlasshader.mod.debug.VramReport.FEATURE_SET);
		dev.atlasshader.mod.hdr.Hdr.metadataSupported = featureSet.contains(dev.atlasshader.mod.hdr.Hdr.FEATURE_SET);
		dev.atlasshader.mod.upscale.Dlss.enabledOnDevice = featureSet.extensions().contains("VK_NVX_image_view_handle");
		dev.atlasshader.mod.upscale.Xess.enabledOnDevice = featureSet.contains(dev.atlasshader.mod.upscale.Xess.FEATURE_SET);
	}

	@ModifyArg(method = "createVma", at = @At(value = "INVOKE", target = "Lorg/lwjgl/util/vma/Vma;vmaCreateAllocator(Lorg/lwjgl/util/vma/VmaAllocatorCreateInfo;Lorg/lwjgl/PointerBuffer;)I"), index = 0)
	private static VmaAllocatorCreateInfo atlasshader$bdaFlag(VmaAllocatorCreateInfo info) {
		return RtCapability.enabled ? info.flags(info.flags() | Vma.VMA_ALLOCATOR_CREATE_BUFFER_DEVICE_ADDRESS_BIT) : info;
	}
}
