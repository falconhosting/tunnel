package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.client.compat.Allowed;
import uk.co.falconhosting.tunnel.client.compat.Mc;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * The world's players and whitelist. Minecraft changes happen on the server thread; screens read
 * snapshots of the two lists without waiting for that thread.
 */
public final class WorldPlayers {
	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");

	private static volatile List<String> online = List.of();
	private static volatile List<String> allowed = List.of();

	private WorldPlayers() {
	}

	public static List<String> online() {
		return online;
	}

	public static List<String> allowed() {
		return allowed;
	}

	static void clear() {
		online = List.of();
		allowed = List.of();
	}

	// Called from the server tick and after player changes.
	static void refresh(IntegratedServer server) {
		online = server.getPlayerList().getPlayers().stream()
				.map(player -> Mc.name(player.getGameProfile()))
				.filter(name -> !isHost(server, name))
				.sorted(String.CASE_INSENSITIVE_ORDER)
				.toList();
		allowed = Arrays.stream(Allowed.names(server))
				.filter(name -> !isHost(server, name))
				.sorted(String.CASE_INSENSITIVE_ORDER)
				.toList();
	}

	// Turns the whitelist on or off. Turning it on adds the host first, then disconnects anyone not on it.
	static void setOnlyAllowed(IntegratedServer server, boolean onlyAllowed) {
		server.execute(() -> {
			if (onlyAllowed) {
				Allowed.allowHost(server);
			}
			Allowed.setOn(server, onlyAllowed);
			refresh(server);
			if (!onlyAllowed) return;

			for (ServerPlayer player : List.copyOf(server.getPlayerList().getPlayers())) {
				boolean mayStay = Allowed.isHost(server, player.getGameProfile())
						|| Allowed.isAllowed(server, player.getGameProfile());
				if (!mayStay) {
					player.connection.disconnect(Component.translatable("falcon_tunnel.kick.not_allowed"));
				}
			}
		});
	}

	// Looking up a Minecraft name may take a moment.
	public static CompletableFuture<Component> allow(String rawName) {
		String name = rawName.trim();
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		if (server == null) {
			return CompletableFuture.completedFuture(Component.translatable("falcon_tunnel.error.no_world"));
		}
		if (!name.matches("[A-Za-z0-9_]{3,16}")) {
			return CompletableFuture.completedFuture(Component.translatable("falcon_tunnel.players.bad_name", name));
		}
		return Allowed.allow(server, name)
				.thenApplyAsync(added -> {
					refresh(server);
					return (Component) switch (added.result()) {
						case NO_ACCOUNT -> Component.translatable("falcon_tunnel.players.no_account", name);
						case ALREADY -> Component.translatable("falcon_tunnel.players.already_allowed", added.name());
						case ADDED -> Component.translatable("falcon_tunnel.players.allowed", added.name());
					};
				}, server)
				.exceptionally(e -> {
					LOG.warn("Couldn't look up {}: {}", name, Futures.cause(e).toString());
					return Component.translatable("falcon_tunnel.players.lookup_failed");
				});
	}

	public static CompletableFuture<Component> remove(String name) {
		return onServer(server -> {
			String removed = Allowed.remove(server, name);
			if (removed == null) return Component.translatable("falcon_tunnel.players.not_on_list", name);

			ServerPlayer player = server.getPlayerList().getPlayerByName(removed);
			if (player != null && Allowed.isOn(server)) {
				player.connection.disconnect(Component.translatable("falcon_tunnel.kick.not_allowed"));
			}
			return Component.translatable("falcon_tunnel.players.removed", removed);
		});
	}

	// Kicking does not remove someone from the whitelist.
	public static CompletableFuture<Component> kick(String name) {
		return onServer(server -> {
			ServerPlayer player = server.getPlayerList().getPlayerByName(name);
			if (player == null || Allowed.isHost(server, player.getGameProfile())) {
				return Component.translatable("falcon_tunnel.players.not_online", name);
			}
			player.connection.disconnect(Component.translatable("falcon_tunnel.kick.kicked"));
			return Component.translatable("falcon_tunnel.players.kicked", Mc.name(player.getGameProfile()));
		});
	}

	// Runs a change on the server thread, then publishes fresh lists to the screens.
	private static CompletableFuture<Component> onServer(Function<IntegratedServer, Component> task) {
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		if (server == null) {
			return CompletableFuture.completedFuture(Component.translatable("falcon_tunnel.error.no_world"));
		}
		return CompletableFuture.supplyAsync(() -> {
			Component result = task.apply(server);
			refresh(server);
			return result;
		}, server).exceptionally(e -> {
			LOG.warn("Couldn't change the world's players: {}", e.toString());
			return Component.translatable("falcon_tunnel.players.failed");
		});
	}

	private static boolean isHost(IntegratedServer server, String name) {
		return server.getSingleplayerProfile() != null
				&& Mc.name(server.getSingleplayerProfile()).equalsIgnoreCase(name);
	}
}
