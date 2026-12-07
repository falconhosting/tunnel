package uk.co.falconhosting.tunnel.client;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import uk.co.falconhosting.tunnel.client.compat.Mc;
import uk.co.falconhosting.tunnel.client.platform.Platform;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

// The mod's start: the pause menu button, the /tunnel command and game events. The loader's entry point
// (FabricPlatform or NeoForgePlatform) calls init.
public final class FalconTunnelClient {

	// Pause menu buttons that Share World replaces. Only one of them is there at a time.
	private static final Set<String> REPLACEABLE_BUTTONS = Set.of("menu.shareToLan", "menu.playerReporting");

	// Buttons narrower than this are icon buttons (Player Reporting is one from 26.2) and are left alone.
	private static final int MIN_FULL_WIDTH = 90;

	// Set by /tunnel. The chat screen closes after a command runs, so we open Share World on the next tick.
	private static boolean openShareWorldNextTick;

	private FalconTunnelClient() {
	}

	public static void init() {
		Platform platform = Platform.get();
		// Settings in the config folder; tokens in the game folder, which modpack exports leave out.
		Settings.init(platform.configDir().resolve("falcon-tunnel.json"), platform.gameDir().resolve("falcon-tunnel").resolve("credentials.json"));

		platform.afterScreenInit((screen, widgets) -> {
			if (screen instanceof PauseScreen && Minecraft.getInstance().hasSingleplayerServer()) {
				addShareWorldButton(screen, widgets);
			}
		});

		platform.onClientTick(() -> {
			if (SmokeTest.ENABLED) {
				SmokeTest.tick(Minecraft.getInstance());
			}
			if (openShareWorldNextTick) {
				openShareWorldNextTick = false;
				openShareWorld(Mc.screen());
			}
		});

		platform.onServerTick(server -> {
			if (server instanceof IntegratedServer integrated && server.getTickCount() % 10 == 0) {
				WorldPlayers.refresh(integrated);
			}
		});

		platform.onServerStopping(server -> {
			if (server instanceof IntegratedServer) {
				Sharing.worldClosed();
			}
		});

		platform.registerClientCommand(TunnelCommand::build);
	}

	// Opens Share World. While signed out, asks first (once per session) whether to sign in.
	static void openShareWorld(Screen parent) {
		Mc.setScreen(Account.shouldAskToSignIn() ? AccountScreen.choice(parent) : new ShareScreen(parent));
	}

	/**
	 * Puts Share World in place of Open to LAN, or Player Reporting once the world is open. If neither is
	 * there as a full-width button (26.3 moved Open to LAN into World Options), inserts a new row above
	 * the bottom one (Save and Quit) and moves that row down.
	 */
	private static void addShareWorldButton(Screen screen, Platform.ScreenWidgets widgets) {
		List<AbstractWidget> buttons = widgets.list();

		for (AbstractWidget widget : buttons) {
			if (widget.getWidth() >= MIN_FULL_WIDTH && isReplaceable(widget)) {
				widgets.remove(widget);
				widgets.add(shareWorldButton(screen, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight()));
				return;
			}
		}

		AbstractWidget bottom = null;
		for (AbstractWidget widget : buttons) {
			if (widget.getWidth() >= MIN_FULL_WIDTH && (bottom == null || widget.getY() > bottom.getY())) {
				bottom = widget;
			}
		}
		if (bottom == null) return;

		int y = bottom.getY();
		int rowHeight = bottom.getHeight() + 4;
		for (AbstractWidget widget : buttons) {
			if (widget.getY() >= y) {
				widget.setY(widget.getY() + rowHeight);
			}
		}
		widgets.add(shareWorldButton(screen, bottom.getX(), y, bottom.getWidth(), bottom.getHeight()));
	}

	private static boolean isReplaceable(AbstractWidget widget) {
		return widget.getMessage().getContents() instanceof TranslatableContents text
				&& REPLACEABLE_BUTTONS.contains(text.getKey());
	}

	private static BlueButton shareWorldButton(Screen screen, int x, int y, int width, int height) {
		Component label = Component.translatable("falcon_tunnel.button.share_world");
		return new BlueButton(x, y, width, height, label, button -> openShareWorld(screen));
	}

	// /tunnel, for the command source type S of whichever loader is running.
	private static final class TunnelCommand<S> {
		static <S> LiteralArgumentBuilder<S> build() {
			return new TunnelCommand<S>().tunnel();
		}

		private LiteralArgumentBuilder<S> tunnel() {
			SuggestionProvider<S> onlinePlayers = (context, builder) -> {
				WorldPlayers.online().forEach(builder::suggest);
				return builder.buildFuture();
			};
			SuggestionProvider<S> allowedPlayers = (context, builder) -> {
				WorldPlayers.allowed().forEach(builder::suggest);
				return builder.buildFuture();
			};

			return literal("tunnel")
					.executes(context -> {
						openShareWorldNextTick = true;
						return 1;
					})
					.then(literal("start").executes(context -> reply(Sharing::start)))
					.then(literal("stop").executes(context -> reply(Sharing::stop)))
					.then(literal("address").executes(context -> reply(FalconTunnelClient::addressMessage)))
					.then(literal("keep").executes(context -> reply(FalconTunnelClient::keepMessage)))
					.then(literal("players").executes(context -> reply(FalconTunnelClient::playersMessage)))
					.then(literal("allow").then(argument("name", StringArgumentType.word())
							.executes(context -> allow(StringArgumentType.getString(context, "name")))))
					.then(literal("remove").then(argument("name", StringArgumentType.word())
							.suggests(allowedPlayers)
							.executes(context -> {
								WorldPlayers.remove(StringArgumentType.getString(context, "name")).thenAccept(Chat::say);
								return 1;
							})))
					.then(literal("kick").then(argument("name", StringArgumentType.word())
							.suggests(onlinePlayers)
							.executes(context -> {
								WorldPlayers.kick(StringArgumentType.getString(context, "name")).thenAccept(Chat::say);
								return 1;
							})))
					.then(literal("who")
							.then(literal("anyone").executes(context -> reply(() -> setWhoCanJoin(false))))
							.then(literal("allowed").executes(context -> reply(() -> setWhoCanJoin(true)))));
		}

		private LiteralArgumentBuilder<S> literal(String name) {
			return LiteralArgumentBuilder.literal(name);
		}

		private <T> RequiredArgumentBuilder<S, T> argument(String name, ArgumentType<T> type) {
			return RequiredArgumentBuilder.argument(name, type);
		}
	}

	// Commands run on the client thread, so their replies go straight into chat.
	private static int reply(Supplier<Component> action) {
		Mc.chat(Chat.withPrefix(action.get()));
		return 1;
	}

	private static int allow(String name) {
		Mc.chat(Chat.withPrefix(Component.translatable("falcon_tunnel.players.looking_up", name)));
		WorldPlayers.allow(name).thenAccept(Chat::say);
		return 1;
	}

	private static Component setWhoCanJoin(boolean onlyAllowed) {
		Sharing.setOnlyAllowed(onlyAllowed);
		String choice = onlyAllowed ? "falcon_tunnel.who.allowed" : "falcon_tunnel.who.anyone";
		return Component.translatable("falcon_tunnel.who.set", Component.translatable(choice));
	}

	private static Component addressMessage() {
		Sharing.Status status = Sharing.status();
		if (status.state() != Sharing.State.ONLINE) {
			return Component.translatable(Sharing.isSharing() ? "falcon_tunnel.status.opening" : "falcon_tunnel.error.not_sharing");
		}
		return Component.translatable("falcon_tunnel.chat.ready", Chat.address(status.address()));
	}

	// Keeping an address is done on the website now, so this just says where.
	private static Component keepMessage() {
		if (!Account.signedIn()) {
			return Component.translatable("falcon_tunnel.chat.keep_sign_in");
		}
		return Component.translatable("falcon_tunnel.chat.keep_on_panel", Chat.link(Account.sharedWorldsUrl()));
	}

	private static Component playersMessage() {
		String whoCanJoin = Sharing.onlyAllowed() ? "falcon_tunnel.who.allowed" : "falcon_tunnel.who.anyone";
		return Component.translatable("falcon_tunnel.players.summary",
				nameList(WorldPlayers.online()),
				nameList(WorldPlayers.allowed()),
				Component.translatable(whoCanJoin));
	}

	private static Component nameList(List<String> names) {
		if (names.isEmpty()) {
			return Component.translatable("falcon_tunnel.players.none");
		}
		return Component.literal(String.join(", ", names));
	}
}
