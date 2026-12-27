package dev.atlasshader.mod.neoforge;

import dev.atlasshader.mod.platform.Platform;
import java.nio.file.Path;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import net.minecraft.client.Minecraft;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.moddiscovery.ModInfo;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.TagsUpdatedEvent;

public final class NeoForgePlatform implements Platform {
	public NeoForgePlatform() {
		// Distant Horizons support is on whenever DH is installed (-Datlasshader.dh=false turns it off); set before anything reads it
		if (System.getProperty("atlasshader.dh") == null && isModLoaded("distanthorizons")) System.setProperty("atlasshader.dh", "true");
	}

	@Override public Path gameDir() { return FMLPaths.GAMEDIR.get(); }

	@Override public Path configDir() { return FMLPaths.CONFIGDIR.get(); }

	// the loading mod list: already complete when mixin plugins ask (ModList is built later)
	@Override public boolean isModLoaded(String id) { return FMLLoader.getCurrent().getLoadingModList().getModFileById(id) != null; }

	@Override
	public Map<String, String> modVersions() {
		return FMLLoader.getCurrent().getLoadingModList().getMods().stream()
				.collect(Collectors.toMap(ModInfo::getModId, m -> m.getVersion().toString(), (a, b) -> a));
	}

	@Override public void onEndClientTick(Consumer<Minecraft> listener) { NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, e -> listener.accept(Minecraft.getInstance())); }

	@Override
	public void onClientTagsLoaded(Runnable listener) {
		NeoForge.EVENT_BUS.addListener(TagsUpdatedEvent.ClientPacketReceived.class, e -> listener.run());
	}
}
