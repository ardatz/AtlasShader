package dev.atlasshader.mod.fabric;

import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.fabric.update.UpdatePrompt;
import dev.atlasshader.mod.gui.F3Info;
import dev.atlasshader.mod.gui.LoadingHud;
import dev.atlasshader.mod.mixin.DebugScreenEntriesAccessor;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.resources.Identifier;

/** Fabric client entrypoint: wires {@link AtlasShaderClient} to Fabric API. */
public final class AtlasShaderFabric implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		AtlasShaderClient.init(KeyMappingHelper::registerKeyMapping);
		registerF3();
		ClientTickEvents.END_CLIENT_TICK.register(client -> UpdatePrompt.tick());
		ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(AtlasShaderClient.command()));
		HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(AtlasShaderClient.MOD_ID, "loading"), LoadingHud::extractRenderState);
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> {
			if (AtlasShaderClient.clientStarted(client)) ClientLifecycleEvents.CLIENT_STOPPING.register(c -> AtlasShaderClient.clientStopping());
		});
	}

	/** Runs before MC creates its debug entry list (loads the F3 profile), like NeoForge's RegisterDebugEntriesEvent. */
	private static void registerF3() {
		DebugScreenEntriesAccessor.atlasshader$register(F3Info.ID, new F3Info());
		Map<DebugScreenProfile, Map<Identifier, DebugScreenEntryStatus>> profiles = new HashMap<>(DebugScreenEntries.PROFILES);
		Map<Identifier, DebugScreenEntryStatus> def = new HashMap<>(profiles.get(DebugScreenProfile.DEFAULT));
		def.put(F3Info.ID, DebugScreenEntryStatus.IN_OVERLAY);
		profiles.put(DebugScreenProfile.DEFAULT, Map.copyOf(def));
		DebugScreenEntriesAccessor.atlasshader$setProfiles(Map.copyOf(profiles));
	}
}
