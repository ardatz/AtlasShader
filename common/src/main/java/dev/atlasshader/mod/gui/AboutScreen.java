package dev.atlasshader.mod.gui;

import dev.atlasshader.mod.upscale.Dlss;
import dev.atlasshader.mod.upscale.DlssFiles;
import java.net.URI;
import java.util.List;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.jspecify.annotations.Nullable;

/** Licences and where the NVIDIA DLSS files come from. */
public final class AboutScreen extends ShaderScreenBase {
	public AboutScreen(@Nullable Screen parent) {
		super(Component.literal("About"), parent);
	}

	@Override
	protected void build() {
		section("AtlasShader");
		note(() -> Component.literal("AtlasShader is free software under LGPL-3.0-only, provided as is, without any warranty. Credits and licences are in the files inside the jar."), TEXT);
		space(4);
		section("NVIDIA DLSS");
		note(() -> Component.literal("The DLSS bridge in this mod is MIT licensed and contains no NVIDIA code. It talks to the NVIDIA driver on your computer."), TEXT);
		space(4);
		note(() -> Component.literal("NVIDIA's DLSS files are not part of this mod. They are downloaded from NVIDIA only when you ask, under NVIDIA's own licence."), TEXT);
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
