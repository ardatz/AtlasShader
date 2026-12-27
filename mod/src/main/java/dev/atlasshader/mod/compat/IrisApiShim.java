package dev.atlasshader.mod.compat;

import dev.atlasshader.mod.AtlasShaderClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/**
 * Pre-launch: without Iris, puts our copy of the Iris API on the class path so mods that look for it see ours.
 * We never claim the "iris" mod id: mods that see it mixin into and call Iris internals.
 */
public final class IrisApiShim implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		FabricLoader loader = FabricLoader.getInstance();
		// Distant Horizons support is on whenever DH is installed (-Datlasshader.dh=false turns it off); set before anything reads it
		if (System.getProperty("atlasshader.dh") == null && loader.isModLoaded("distanthorizons")) System.setProperty("atlasshader.dh", "true");
		if (loader.isModLoaded("iris")) {
			AtlasShaderClient.LOG.info("Iris is installed: not providing the Iris API");
			return;
		}
		try {
			Path src = loader.getModContainer(AtlasShaderClient.MOD_ID).orElseThrow().findPath("atlasshader-irisapi.jar").orElseThrow();
			// the class loader needs a real file; copy only when it differs (another running instance may hold it open)
			Path dst = loader.getGameDir().resolve("atlasshader").resolve("atlasshader-irisapi.jar");
			Files.createDirectories(dst.getParent());
			if (!Files.exists(dst) || Files.mismatch(src, dst) != -1) Files.copy(src, dst, StandardCopyOption.REPLACE_EXISTING);
			// shortcut: loader-internal API (stable since loader 0.12); replace if Fabric ever offers a public one
			net.fabricmc.loader.impl.launch.FabricLauncherBase.getLauncher().addToClassPath(dst);
			AtlasShaderClient.LOG.info("Providing the Iris API (v0) for other mods, backed by AtlasShader");
		} catch (Exception e) {
			AtlasShaderClient.LOG.warn("Could not provide the Iris API; mods asking for it will see no shaders", e);
		}
	}
}
