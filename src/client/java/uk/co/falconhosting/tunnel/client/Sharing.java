package uk.co.falconhosting.tunnel.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.util.HttpUtil;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.client.compat.Mc;
import uk.co.falconhosting.tunnel.core.TunnelAccount;
import uk.co.falconhosting.tunnel.core.TunnelClient;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

/**
 * Starts and stops sharing the open singleplayer world, and the settings for how friends join.
 * Sign-in is in {@link Account} and player actions in {@link WorldPlayers}.
 *
 * <p>Threading: the tunnel calls back on its own threads, and anything that touches the world runs on
 * the integrated server's thread. Screens read {@link #status()}, which is replaced, never changed.
 */
public final class Sharing {

	public enum State { OFF, OPENING, ONLINE, RETRYING, FAILED }

	// kept: whether an account keeps the address.
	public record Status(State state, String address, Component message, boolean kept) {
		static final Status OFF = new Status(State.OFF, null, null, false);

		static Status of(State state, Component message) {
			return new Status(state, null, message, false);
		}
	}

	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");
	private static final String WORLD_ID_FILE = "falcon-tunnel.json";

	private static volatile TunnelClient client;
	private static volatile Status status = Status.OFF;
	// True while a signed-in share waits for the website to give the world its address.
	private static volatile boolean waitingForWebsite;

	private Sharing() {
	}

	public static Status status() {
		return status;
	}

	public static boolean canShare() {
		return Minecraft.getInstance().getSingleplayerServer() != null;
	}

	public static boolean isSharing() {
		return client != null || waitingForWebsite;
	}

	// Returns true once the world is open to other players. Cheats can't be changed after that.
	public static boolean isPublished() {
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		return server != null && server.isPublished();
	}

	public static boolean onlyAllowed() {
		return Settings.config().onlyAllowed();
	}

	public static boolean allowCheats() {
		return Settings.config().allowCheats();
	}

	// Returns the relay in use, for the in-game test's check that it's a local one.
	public static String relayUrl() {
		return Settings.config().relayUrl();
	}

	// Opens the world to other players and gets it a public address. Call on the client thread.
	public static synchronized Component start() {
		Minecraft mc = Minecraft.getInstance();
		IntegratedServer server = mc.getSingleplayerServer();
		if (server == null) return Component.translatable("falcon_tunnel.error.no_world");
		if (client != null) return Component.translatable("falcon_tunnel.error.already_sharing");

		if (!server.isPublished()) {
			if (!Mc.publish(server, gameType(), allowCheats(), HttpUtil.getAvailablePort())) {
				status = Status.of(State.FAILED, Component.translatable("falcon_tunnel.error.publish"));
				return status.message();
			}
			mc.updateTitle();
		}
		WorldPlayers.setOnlyAllowed(server, onlyAllowed());

		URI relay;
		try {
			relay = URI.create(Settings.config().relayUrl());
		} catch (IllegalArgumentException e) {
			status = Status.of(State.FAILED, Component.translatable("falcon_tunnel.error.relay"));
			return status.message();
		}

		status = Status.of(State.OPENING, null);
		String worldKey = Account.signedIn() ? worldKey(server) : null;
		if (worldKey == null) {
			// Signed out: the relay gives the world a random address.
			connect(relay, server.getPort(), "");
			return Component.translatable("falcon_tunnel.chat.opening");
		}

		// Signed in: the website gives the world its address and a relay token for it.
		waitingForWebsite = true;
		String worldName = server.getWorldData().getLevelName();
		TunnelAccount.share(Settings.config().websiteUrl(), Settings.account(), worldKey, worldName)
				.whenComplete((shared, failure) ->
						Minecraft.getInstance().execute(() -> onWebsiteShareResult(relay, shared, failure)));
		return Component.translatable("falcon_tunnel.chat.opening");
	}

	// Connects with the website's token, or falls back to sharing without the account.
	private static synchronized void onWebsiteShareResult(URI relay, TunnelAccount.Shared shared, Throwable failure) {
		if (!waitingForWebsite) return;
		waitingForWebsite = false;

		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		if (server == null) {
			status = Status.OFF;
			return;
		}

		if (shared != null) {
			connect(relay, server.getPort(), shared.token());
			return;
		}

		Throwable cause = Futures.cause(failure);
		if (cause instanceof TunnelAccount.SignedOutException) {
			Account.forget();
			Chat.say(Component.translatable("falcon_tunnel.chat.signed_out").withStyle(ChatFormatting.GRAY));
		} else if (cause instanceof TunnelAccount.AccountException e && "disabled".equals(e.reason)) {
			status = Status.of(State.FAILED, Component.literal(e.getMessage()));
			Chat.say(status.message().copy().withStyle(ChatFormatting.RED));
			return;
		} else {
			LOG.warn("Couldn't share on the account: {}", cause == null ? "no answer" : cause.getMessage());
			Chat.say(Component.translatable("falcon_tunnel.chat.no_website").withStyle(ChatFormatting.GRAY));
		}
		connect(relay, server.getPort(), "");
	}

	// token: the world's relay token from the website, or empty for a random address.
	private static void connect(URI relay, int port, String token) {
		client = new TunnelClient(relay, token, port, new TunnelClient.Listener() {
			@Override
			public void onReady(TunnelClient.Ready ready) {
				LOG.info("Sharing at {} (local port {}{})", ready.hostname(), port, ready.kept() ? ", kept" : "");
				status = new Status(State.ONLINE, ready.hostname(), null, ready.kept());
				Chat.say(Component.translatable("falcon_tunnel.chat.ready", Chat.address(ready.hostname())));
			}

			@Override
			public void onProblem(String message, boolean retrying) {
				LOG.warn("{}", message);
				Component text = Component.literal(message);
				status = Status.of(retrying ? State.RETRYING : State.FAILED, text);
				Chat.say(text.copy().withStyle(retrying ? ChatFormatting.GRAY : ChatFormatting.RED));
				if (!retrying) {
					Minecraft.getInstance().execute(Sharing::clearIfStopped);
				}
			}
		});
		client.start();
	}

	/**
	 * Returns the world's ID, stored in its save folder so the website recognises the same world each
	 * time, even after a rename. Creates one the first time. Returns null if the file can't be written.
	 */
	private static String worldKey(IntegratedServer server) {
		Path file = server.getWorldPath(LevelResource.ROOT).resolve(WORLD_ID_FILE);
		try {
			if (Files.exists(file)) {
				JsonObject json = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
				String id = json.has("worldId") ? json.get("worldId").getAsString() : "";
				if (id.matches("[A-Za-z0-9-]{8,64}")) return id;
			}
			String id = UUID.randomUUID().toString();
			JsonObject json = new JsonObject();
			json.addProperty("worldId", id);
			Files.writeString(file, json + "\n", StandardCharsets.UTF_8);
			return id;
		} catch (IOException | RuntimeException e) {
			// Can't write the file, or it's been edited into something that isn't JSON. Share without the account.
			LOG.warn("Couldn't read or write this world's ID: {}", e.toString());
			return null;
		}
	}

	// Stops sharing. The address goes offline and players who joined through it are disconnected.
	public static synchronized Component stop() {
		if (client == null && !waitingForWebsite) return Component.translatable("falcon_tunnel.error.not_sharing");
		closeTunnel();
		status = Status.OFF;
		LOG.info("Stopped sharing");
		return Component.translatable("falcon_tunnel.chat.stopped");
	}

	static synchronized void worldClosed() {
		closeTunnel();
		status = Status.OFF;
		WorldPlayers.clear();
	}

	private static void closeTunnel() {
		waitingForWebsite = false;
		if (client != null) {
			client.close();
		}
		client = null;
	}

	// Called when the tunnel has given up: keeps its error on screen but lets the player start again.
	private static synchronized void clearIfStopped() {
		if (client != null && client.isStopped()) {
			client = null;
		}
	}

	public static GameType gameType() {
		return GameType.byName(Settings.config().gameMode(), GameType.SURVIVAL);
	}

	public static void setGameType(GameType type) {
		Settings.save(Settings.config().withGameMode(type.getName()));
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		// If the world is already open, this is the mode new players join in.
		if (server != null && server.isPublished()) {
			server.execute(() -> server.setDefaultGameType(type));
		}
	}

	public static void setAllowCheats(boolean allow) {
		Settings.save(Settings.config().withAllowCheats(allow));
	}

	public static void setOnlyAllowed(boolean onlyAllowed) {
		Settings.save(Settings.config().withOnlyAllowed(onlyAllowed));
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		if (server != null && server.isPublished()) {
			WorldPlayers.setOnlyAllowed(server, onlyAllowed);
		}
	}
}
