package uk.co.falconhosting.tunnel.client.compat;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.SharedConstants;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameType;

import java.net.URI;
import java.util.function.Function;

/**
 * Minecraft calls that differ between versions, so the rest of the mod can be written once.
 *
 * <p>Each method has one branch per version range in Stonecutter comments. The branch for the version
 * being built is live code; the others are commented out.
 */
public final class Mc {
	private Mc() {
	}

	// Shows a screen. Pass null to close the current one.
	public static void setScreen(Screen screen) {
		//? if >=26.2 {
		/*Minecraft.getInstance().gui.setScreen(screen);
		*///?} else {
		Minecraft.getInstance().setScreen(screen);
		//?}
	}

	// Returns the current screen, or null when in game.
	public static Screen screen() {
		//? if >=26.2 {
		/*return Minecraft.getInstance().gui.screen();
		*///?} else {
		return Minecraft.getInstance().screen;
		//?}
	}

	// Returns true while the loading overlay is showing (resources loading, or fading out).
	public static boolean loading() {
		//? if >=26.2 {
		/*return Minecraft.getInstance().gui.overlay() != null;
		*///?} else {
		return Minecraft.getInstance().getOverlay() != null;
		//?}
	}

	// Opens a URL after the game's "Open this link?" prompt, then returns to the current screen. Does nothing for one that isn't a valid URL.
	public static void openLink(String url) {
		try {
			URI.create(url);
		} catch (IllegalArgumentException e) {
			return;
		}
		Screen back = screen();
		//? if >=26.3 {
		/*ConfirmLinkScreen.confirmLinkNow(back, URI.create(url), true);
		*///?} else if >=1.21 {
		ConfirmLinkScreen.confirmLinkNow(back, url, true);
		//?} else if >=1.20.3 {
		/*ConfirmLinkScreen.confirmLinkNow(back, url);
		*///?} else {
		/*ConfirmLinkScreen.confirmLinkNow(url, back, true);
		*///?}
	}

	// Adds a chat line that only this player sees.
	public static void chat(Component message) {
		//? if >=26.2 {
		/*Minecraft.getInstance().gui.chatListener().handleSystemMessage(message, false);
		*///?} else if >=26.1 {
		/*Minecraft.getInstance().gui.getChat().addClientSystemMessage(message);
		*///?} else {
		Minecraft.getInstance().gui.getChat().addMessage(message);
		//?}
	}

	// Opens the world to other players, like Open to LAN. Returns false if it couldn't.
	public static boolean publish(IntegratedServer server, GameType gameType, boolean cheats, int port) {
		//? if >=26.3 {
		/*boolean opened = server.publishServer(MinecraftServer.MultiplayerScope.LAN, cheats, port);
		if (opened) {
			server.setDefaultGameType(gameType);
		}
		return opened;
		*///?} else if >=26.2 {
		/*return server.publishServer(MinecraftServer.MultiplayerScope.LAN, gameType, cheats, port);
		*///?} else {
		return server.publishServer(gameType, cheats, port);
		//?}
	}

	public static String name(GameProfile profile) {
		//? if >=1.21.9 {
		return profile.name();
		//?} else {
		/*return profile.getName();
		*///?}
	}

	// Returns the style set to open a URL when clicked.
	public static Style openUrl(Style style, String url) {
		//? if >=1.21.5 {
		return style.withClickEvent(new ClickEvent.OpenUrl(URI.create(url)));
		//?} else {
		/*return style.withClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
		*///?}
	}

	// Returns the style set to copy text when clicked, with hint shown on hover.
	public static Style copy(Style style, String text, Component hint) {
		//? if >=1.21.5 {
		return style.withClickEvent(new ClickEvent.CopyToClipboard(text))
				.withHoverEvent(new HoverEvent.ShowText(hint));
		//?} else {
		/*return style.withClickEvent(new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, text))
				.withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, hint));
		*///?}
	}

	// Returns a builder for a button that cycles through values, starting at initial.
	public static <T> CycleButton.Builder<T> cycle(Function<T, Component> label, T initial) {
		//? if >=1.21.11 {
		return CycleButton.builder(label, initial);
		//?} else {
		/*return CycleButton.<T>builder(label).withInitialValue(initial);
		*///?}
	}

	// The Minecraft version the game is, e.g. 1.21.11.
	public static String gameVersion() {
		//? if >=1.21.6 {
		return SharedConstants.getCurrentVersion().name();
		//?} else {
		/*return SharedConstants.getCurrentVersion().getName();
		*///?}
	}

	// Saves the world to disk now, as the game does when you quit. Run on the server thread.
	public static void saveNow(MinecraftServer server) {
		server.saveEverything(true, true, true);
	}

	// Stops or starts the world saving by itself, like /save-off and /save-on. Run on the server thread.
	public static void setAutosave(MinecraftServer server, boolean on) {
		for (ServerLevel level : server.getAllLevels()) {
			level.noSave = !on;
		}
	}
}
