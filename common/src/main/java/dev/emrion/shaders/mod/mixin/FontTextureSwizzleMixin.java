package dev.emrion.shaders.mod.mixin;

import com.mojang.renderpearl.api.device.GpuDevice;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.emrion.shaders.mod.vk.GrayscaleViews;
import net.minecraft.client.gui.font.FontTexture;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * Why: a grayscale glyph atlas (TrueType and unihex fonts) holds coverage in red only. MC's text shader reads it as
 * {@code .rrrr}; pack programs read {@code .rgba} and drew a filled box for each letter of a sign. Swizzling the view
 * gives both the same texel, as Iris does.
 */
@Mixin(FontTexture.class)
public class FontTextureSwizzleMixin {
	@Shadow @Final private boolean colored;

	@Redirect(method = "<init>", at = @At(value = "INVOKE",
			target = "Lcom/mojang/renderpearl/api/device/GpuDevice;createTextureView(Lcom/mojang/renderpearl/api/textures/GpuTexture;)Lcom/mojang/renderpearl/api/textures/GpuTextureView;"))
	private GpuTextureView emrion$grayscaleView(GpuDevice device, GpuTexture texture) {
		GrayscaleViews.creating = !colored;
		try {
			return device.createTextureView(texture);
		} finally {
			GrayscaleViews.creating = false;
		}
	}
}
