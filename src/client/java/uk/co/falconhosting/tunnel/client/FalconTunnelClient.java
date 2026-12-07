package uk.co.falconhosting.tunnel.client;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import uk.co.falconhosting.tunnel.client.compat.Mc;

import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

// Fabric API 26.1 renamed ClientCommandManager to ClientCommands.
//? if >=26.1 {
/*import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;
*///?} else {
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;
//?}

public final class FalconTunnelClient implements ClientModInitializer {

	// Pause menu buttons that Share World replaces. Only one of them is there at a time.
	private static final Set<String> REPLACEABLE_BUTTONS = Set.of("menu.shareToLan", "menu.playerReporting");

	// Buttons narrower than this are icon buttons (Player Reporting is one from 26.2) and are left alone.
	private static final int MIN_FULL_WIDTH = 90;

	// Set by /tunnel. The chat screen closes after a command runs, so we open Share World on the next tick.
	private static boolean openShareWorldNextTick;

	@Override
	public void onInitializeClient() {
		FabricLoader loader = FabricLoader.getInstance();
		// Settings in the config folder; tokens in the game folder, which modpack exports leave out.
		Settings.init(loader.getConfigDir().resolve("falcon-tunnel.json"), loader.getGameDir().resolve("falcon-tunnel").resolve("credentials.json"));

		ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
			if (screen instanceof PauseScreen && client.hasSingleplayerServer()) {
				addShareWorldButton(screen);
			}
		});

		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			if (SmokeTest.ENABLED) {
				SmokeTest.tick(client);
			}
			if (openShareWorldNextTick) {
				openShareWorldNextTick = false;
				openShareWorld(Mc.screen());
			}
		});

		ServerTickEvents.END_SERVER_TICK.register(server -> {
			if (server instanceof IntegratedServer integrated && server.getTickCount() % 10 == 0) {
				WorldPlayers.refresh(integrated);
			}
		});

		ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
			if (server instanceof IntegratedServer) {
				Sharing.worldClosed();
			}
		});

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> registerCommand(dispatcher));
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
	private static void addShareWorldButton(Screen screen) {
		List<AbstractWidget> buttons = widgets(screen);

		for (AbstractWidget widget : List.copyOf(buttons)) {
			if (widget.getWidth() >= MIN_FULL_WIDTH && isReplaceable(widget)) {
				buttons.remove(widget);
				buttons.add(shareWorldButton(screen, widget.getX(), widget.getY(), widget.getWidth(), widget.getHeight()));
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
		buttons.add(shareWorldButton(screen, bottom.getX(), y, bottom.getWidth(), bottom.getHeight()));
	}

	private static boolean isReplaceable(AbstractWidget widget) {
		return widget.getMessage().getContents() instanceof TranslatableContents text
				&& REPLACEABLE_BUTTONS.contains(text.getKey());
	}

	private static BlueButton shareWorldButton(Screen screen, int x, int y, int width, int height) {
		Component label = Component.translatable("falcon_tunnel.button.share_world");
		return new BlueButton(x, y, width, height, label, button -> openShareWorld(screen));
	}

	private static List<AbstractWidget> widgets(Screen screen) {
		//? if >=26.1 {
		/*return Screens.getWidgets(screen);
		*///?} else {
		return Screens.getButtons(screen);
		//?}
	}

	private static void registerCommand(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		SuggestionProvider<FabricClientCommandSource> onlinePlayers = (context, builder) -> {
			WorldPlayers.online().forEach(builder::suggest);
			return builder.buildFuture();
		};
		SuggestionProvider<FabricClientCommandSource> allowedPlayers = (context, builder) -> {
			WorldPlayers.allowed().forEach(builder::suggest);
			return builder.buildFuture();
		};

		dispatcher.register(literal("tunnel")
				.executes(context -> {
					openShareWorldNextTick = true;
					return 1;
				})
				.then(literal("start").executes(context -> reply(context, Sharing::start)))
				.then(literal("stop").executes(context -> reply(context, Sharing::stop)))
				.then(literal("address").executes(context -> reply(context, FalconTunnelClient::addressMessage)))
				.then(literal("keep").executes(context -> reply(context, FalconTunnelClient::keepMessage)))
				.then(literal("players").executes(context -> reply(context, FalconTunnelClient::playersMessage)))
				.then(literal("allow").then(argument("name", StringArgumentType.word())
						.executes(FalconTunnelClient::allowCommand)))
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
						.then(literal("anyone").executes(context -> reply(context, () -> setWhoCanJoin(false))))
						.then(literal("allowed").executes(context -> reply(context, () -> setWhoCanJoin(true))))));
	}

	private static int reply(CommandContext<FabricClientCommandSource> context, Supplier<Component> action) {
		context.getSource().sendFeedback(Chat.withPrefix(action.get()));
		return 1;
	}

	private static int allowCommand(CommandContext<FabricClientCommandSource> context) {
		String name = StringArgumentType.getString(context, "name");
		context.getSource().sendFeedback(Chat.withPrefix(Component.translatable("falcon_tunnel.players.looking_up", name)));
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
