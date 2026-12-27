package dev.atlasshader.mod.compat;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.atlasshader.mod.pack.PackScreen;

/** Mod Menu's settings button on our entry opens the shader pack screen. Only Mod Menu loads this class. */
public final class ModMenuEntry implements ModMenuApi {
	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return PackScreen::new;
	}
}
