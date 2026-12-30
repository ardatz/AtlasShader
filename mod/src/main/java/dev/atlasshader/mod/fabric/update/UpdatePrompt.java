package dev.atlasshader.mod.fabric.update;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Asks on the main menu whether to take a newer release; nothing is downloaded without a yes. Off with
 * {@code -Datlas.update=false}, and whenever the mod is not a jar in the mods folder.
 */
public final class UpdatePrompt {
    private UpdatePrompt() {
    }

    private static final Updater CORE = new Updater("ardatz/AtlasShader", "atlasshader-fabric-[0-9][0-9.]*\\.jar");
    private static boolean started;
    private static boolean asked;
    private static volatile Updater.Release found;
    private static Path jar;

    /** Every client tick. */
    public static void tick() {
        if (!started) {
            started = true;
            check();
        }
        Updater.Release release = found;
        if (release == null || asked) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        Screen menu = mc.gui.screen();
        if (!(menu instanceof TitleScreen || menu != null && menu.getClass().getName().equals("atlasmenu.AtlasScreen")
                || menu != null && menu.getClass().getName().equals("atlas.Title"))) {
            return;
        }
        asked = true;
        mc.gui.setScreen(new ConfirmScreen(yes -> {
            if (yes) {
                install(release, menu);
            } else {
                mc.gui.setScreen(menu);
            }
        }, Component.literal("AtlasShader"), Component.translatable("atlasshader.update.question", release.version()), Component.translatable("atlasshader.update.yes"), Component.translatable("atlasshader.update.no")));
    }

    private static void check() {
        if ("false".equals(System.getProperty("atlas.update"))) {
            return;
        }
        ModContainer mod = FabricLoader.getInstance().getModContainer("atlasshader").orElse(null);
        if (mod == null || mod.getOrigin().getKind() != ModOrigin.Kind.PATH || mod.getOrigin().getPaths().size() != 1) {
            return;
        }
        jar = mod.getOrigin().getPaths().getFirst().toAbsolutePath().normalize();
        Path mods = FabricLoader.getInstance().getGameDir().resolve("mods").toAbsolutePath().normalize();
        if (!Files.isRegularFile(jar) || !jar.toString().endsWith(".jar") || !mods.equals(jar.getParent())) {
            return;
        }
        String current = mod.getMetadata().getVersion().getFriendlyString();
        Thread.ofPlatform().daemon().name("atlasshader-update-check").start(() -> {
            try {
                found = CORE.newer(current);
            } catch (Exception e) {
                System.out.println("[atlasshader] no update check: " + e);
            }
        });
    }

    private static void install(Updater.Release release, Screen menu) {
        Minecraft mc = Minecraft.getInstance();
        Runnable back = () -> mc.gui.setScreen(menu);
        mc.gui.setScreen(new AlertScreen(back, Component.literal("AtlasShader"), Component.translatable("atlasshader.update.downloading")));
        Path folder = FabricLoader.getInstance().getGameDir().resolve("atlas-update").resolve("atlasshader");
        Thread.ofPlatform().daemon().name("atlasshader-update-download").start(() -> {
            Component result;
            try {
                Path staged = CORE.download(release, folder);
                Updater.installOnExit(jar, staged, jar.resolveSibling(release.file()));
                result = Component.translatable("atlasshader.update.done");
            } catch (Exception e) {
                System.out.println("[atlasshader] update failed: " + e);
                result = Component.translatable("atlasshader.update.failed");
            }
            Component text = result;
            mc.execute(() -> mc.gui.setScreen(new AlertScreen(back, Component.literal("AtlasShader"), text)));
        });
    }
}
