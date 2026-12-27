package dev.emrion.shaders.mod.vk;

/** Set while a grayscale glyph atlas view is being created (render thread only). */
public final class GrayscaleViews {
	public static boolean creating;

	private GrayscaleViews() {}
}
