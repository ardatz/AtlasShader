package dev.emrion.shaders.mod.compat;

import dev.emrion.shaders.mod.gui.FrameGenScreen;
import dev.emrion.shaders.mod.gui.PerformanceScreen;
import dev.emrion.shaders.mod.gui.RtOptionsScreen;
import dev.emrion.shaders.mod.gui.UpscaleScreen;
import dev.emrion.shaders.mod.pack.PackScreen;
import java.util.function.Function;
import net.caffeinemc.mods.sodium.api.config.ConfigEntryPoint;
import net.caffeinemc.mods.sodium.api.config.structure.ConfigBuilder;
import net.caffeinemc.mods.sodium.api.config.structure.ModOptionsBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Our pages in the list at the left of Sodium's video settings; each opens our own screen and returns to Sodium's. */
public final class SodiumConfigPages implements ConfigEntryPoint {
	@Override
	public void registerConfigLate(ConfigBuilder builder) {
		ModOptionsBuilder mod = builder.registerOwnModOptions()
				.setName("AtlasShader")
				.setNonTintedIcon(net.minecraft.resources.Identifier.fromNamespaceAndPath("emberlight", "textures/gui/icon.png"))
				.setColorTheme(builder.createColorTheme().setBaseThemeRGB(0xFF49D0C0));
		page(builder, mod, "Shader Packs", PackScreen::new);
		page(builder, mod, "Ray Tracing", RtOptionsScreen::new);
		page(builder, mod, "Upscaling", UpscaleScreen::new);
		page(builder, mod, "Frame Generation", FrameGenScreen::new);
		page(builder, mod, "Performance", PerformanceScreen::new);
	}

	private static void page(ConfigBuilder builder, ModOptionsBuilder mod, String name, Function<Screen, Screen> screen) {
		mod.addPage(builder.createExternalPage()
				.setName(dev.emrion.shaders.mod.gui.AtlasText.t(Component.literal(name)))
				.setScreenConsumer(parent -> Minecraft.getInstance().gui.setScreen(screen.apply(parent))));
	}
}
