package uk.co.falconhosting.tunnel.client.platform.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModEnvironment;
import net.fabricmc.loader.api.metadata.ModMetadata;
import net.fabricmc.loader.api.metadata.ModOrigin;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import uk.co.falconhosting.tunnel.client.FalconTunnelClient;
import uk.co.falconhosting.tunnel.client.platform.Platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

// The mod on Fabric, with Fabric API. Fabric starts the mod here (fabric.mod.json's client entry point).
public final class FabricPlatform extends Platform implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		set(this);
		FalconTunnelClient.init();
	}

	@Override
	public String loader() {
		return "fabric";
	}

	@Override
	public Path configDir() {
		return FabricLoader.getInstance().getConfigDir();
	}

	@Override
	public Path gameDir() {
		return FabricLoader.getInstance().getGameDir();
	}

	@Override
	public void afterScreenInit(BiConsumer<Screen, ScreenWidgets> handler) {
		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> handler.accept(screen, new ScreenWidgets() {
			@Override
			public List<AbstractWidget> list() {
				return List.copyOf(widgets(screen));
			}

			@Override
			public void add(AbstractWidget widget) {
				widgets(screen).add(widget);
			}

			@Override
			public void remove(AbstractWidget widget) {
				widgets(screen).remove(widget);
			}
		}));
	}

	// Fabric API's live list of a screen's widgets: adding or removing changes the screen.
	private static List<AbstractWidget> widgets(Screen screen) {
		//? if >=26.1 {
		/*return Screens.getWidgets(screen);
		*///?} else {
		return Screens.getButtons(screen);
		//?}
	}

	@Override
	public void onClientTick(Runnable handler) {
		ClientTickEvents.END_CLIENT_TICK.register(client -> handler.run());
	}

	@Override
	public void onServerTick(Consumer<MinecraftServer> handler) {
		ServerTickEvents.END_SERVER_TICK.register(handler::accept);
	}

	@Override
	public void onServerStopping(Consumer<MinecraftServer> handler) {
		ServerLifecycleEvents.SERVER_STOPPING.register(handler::accept);
	}

	@Override
	public void registerClientCommand(ClientCommand command) {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(command.build()));
	}

	@Override
	public List<InstalledMod> installedMods() {
		FabricLoader loader = FabricLoader.getInstance();
		Path modsDir = loader.getGameDir().resolve("mods").toAbsolutePath().normalize();
		List<InstalledMod> mods = new ArrayList<>();
		for (ModContainer mod : loader.getAllMods()) {
			// Mods nested in another mod's jar have a NESTED origin; Minecraft, Java and the loader aren't in the mods folder.
			ModOrigin origin = mod.getOrigin();
			if (origin.getKind() != ModOrigin.Kind.PATH) continue;
			for (Path path : origin.getPaths()) {
				if (!isJarIn(path, modsDir)) continue;
				ModMetadata meta = mod.getMetadata();
				boolean clientOnly = meta.getEnvironment() == ModEnvironment.CLIENT;
				mods.add(new InstalledMod(path, meta.getId(), meta.getVersion().getFriendlyString(), clientOnly));
			}
		}
		return mods;
	}

	private static boolean isJarIn(Path path, Path folder) {
		Path file = path.toAbsolutePath().normalize();
		return folder.equals(file.getParent()) && file.getFileName().toString().endsWith(".jar") && Files.isRegularFile(file);
	}
}
