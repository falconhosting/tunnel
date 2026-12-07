package uk.co.falconhosting.tunnel.client.platform;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;

import java.nio.file.Path;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * What the mod needs from the mod loader, so everything else is written once. FabricPlatform and
 * NeoForgePlatform are the two versions of it, and each jar only has its own loader's one in it.
 */
public abstract class Platform {
	private static Platform current;

	// Returns the platform of the loader the game is running on.
	public static Platform get() {
		return current;
	}

	// Called by the loader's entry point, before anything else in the mod runs.
	protected static void set(Platform platform) {
		current = platform;
	}

	// Returns "fabric" or "neoforge".
	public abstract String loader();

	// Returns the game's config folder.
	public abstract Path configDir();

	// Returns the game folder: .minecraft, or the launcher's instance folder.
	public abstract Path gameDir();

	// Runs handler each time a screen has set up its widgets, including after the window is resized.
	public abstract void afterScreenInit(BiConsumer<Screen, ScreenWidgets> handler);

	// Runs handler at the end of every client tick.
	public abstract void onClientTick(Runnable handler);

	// Runs handler at the end of every server tick, singleplayer worlds included.
	public abstract void onServerTick(Consumer<MinecraftServer> handler);

	// Runs handler when a server starts to stop, as when leaving a singleplayer world.
	public abstract void onServerStopping(Consumer<MinecraftServer> handler);

	// Registers a command that runs on the client, like /tunnel.
	public abstract void registerClientCommand(ClientCommand command);

	// Returns the mods installed as jar files in the mods folder, one entry per mod. Leaves out
	// Minecraft, the loader and mods nested inside other mods' jars.
	public abstract List<InstalledMod> installedMods();

	// A screen's widgets, as it's being set up. Changes show on the screen.
	public interface ScreenWidgets {
		// Returns the widgets on the screen now. Changing the list doesn't change the screen.
		List<AbstractWidget> list();

		void add(AbstractWidget widget);

		void remove(AbstractWidget widget);
	}

	// Builds a client command for whichever command source type the loader uses.
	public interface ClientCommand {
		<S> LiteralArgumentBuilder<S> build();
	}

	/**
	 * A mod in the mods folder. A jar holding more than one mod gives one of these for each.
	 *
	 * @param clientOnly true when the mod says it's only for the client, so players joining don't need it.
	 *                   On Fabric, its environment is "client". On NeoForge, it needs Minecraft or NeoForge
	 *                   on the client side only, or all its @Mod classes are dist = CLIENT (on 1.20.4,
	 *                   which has no dist, its displayTest is IGNORE_ALL_VERSION instead)
	 */
	public record InstalledMod(Path jar, String id, String version, boolean clientOnly) {
	}
}
