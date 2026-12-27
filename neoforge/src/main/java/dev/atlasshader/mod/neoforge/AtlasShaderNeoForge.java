package dev.atlasshader.mod.neoforge;

import dev.atlasshader.mod.AtlasShaderClient;
import dev.atlasshader.mod.gui.F3Info;
import dev.atlasshader.mod.gui.LoadingHud;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.resources.Identifier;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterDebugEntriesEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStartedEvent;
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent;
import net.neoforged.neoforge.common.NeoForge;

/** NeoForge client entrypoint: wires {@link AtlasShaderClient} to NeoForge's events (the Fabric module does the same with Fabric API). */
@Mod(value = AtlasShaderClient.MOD_ID, dist = Dist.CLIENT)
public final class AtlasShaderNeoForge {
	public AtlasShaderNeoForge(IEventBus modBus) {
		List<KeyMapping> keys = new ArrayList<>();
		AtlasShaderClient.init(k -> {
			keys.add(k);
			return k;
		});
		modBus.addListener(RegisterKeyMappingsEvent.class, e -> keys.forEach(e::register));
		modBus.addListener(RegisterGuiLayersEvent.class,
				e -> e.registerAboveAll(Identifier.fromNamespaceAndPath(AtlasShaderClient.MOD_ID, "loading"), LoadingHud::extractRenderState));
		modBus.addListener(RegisterDebugEntriesEvent.class, e -> {
			e.register(F3Info.ID, new F3Info());
			e.includeInProfile(F3Info.ID, DebugScreenProfile.DEFAULT, DebugScreenEntryStatus.IN_OVERLAY);
		});
		NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, e -> e.getDispatcher().register(AtlasShaderClient.command()));
		NeoForge.EVENT_BUS.addListener(ClientStartedEvent.class, e -> {
			if (AtlasShaderClient.clientStarted(e.getClient())) NeoForge.EVENT_BUS.addListener(ClientStoppingEvent.class, x -> AtlasShaderClient.clientStopping());
		});
	}
}
