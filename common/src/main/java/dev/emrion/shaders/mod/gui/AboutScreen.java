package dev.emrion.shaders.mod.gui;

import dev.emrion.shaders.mod.upscale.Dlss;
import dev.emrion.shaders.mod.upscale.DlssFiles;
import java.net.URI;
import java.util.List;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Licences and the terms that come with the bundled NVIDIA DLSS bridge. */
public final class AboutScreen extends EmberScreen {
	public AboutScreen(@Nullable Screen parent) {
		super(Component.literal("About"), parent);
	}

	@Override
	protected void build() {
		section("AtlasShader");
		note(() -> Component.literal("AtlasShader is a modified version of Emberlight, licensed under LGPL-3.0-only. It is provided as is, without any warranty."), TEXT);
		space(4);
		section("NVIDIA DLSS");
		note(() -> Component.literal("The DLSS bridge files contain NVIDIA software. They are not covered by the LGPL and have their own terms (LICENSE-DLSS.txt in the mod jar)."), TEXT);
		space(4);
		note(() -> Component.literal("Do not reverse engineer, decompile or disassemble them. Do not remove their notices or get around their technical limits."), TEXT);
		space(4);
		note(() -> Component.literal("Do not copy, sell, rent or distribute them apart from AtlasShader. Use them only with NVIDIA GPUs."), TEXT);
		space(4);
		note(() -> Component.literal("Do not use them where a failure could cause injury, death or serious damage. You are responsible for any use that breaks these terms."), TEXT);
		space(4);
		note(() -> Component.literal("AtlasShader is not sponsored or endorsed by NVIDIA."), TEXT);
		space(4);
		footer(button("NVIDIA licence", () -> ConfirmLinkScreen.confirmLinkNow(this, URI.create(DlssFiles.LICENCE_URL))),
				primary("Done", this::onClose));
	}

	@Override
	protected void footerLines(List<Component> out) {
		out.add(Component.literal(Dlss.TRADEMARKS));
	}
}
