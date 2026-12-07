package uk.co.falconhosting.tunnel.client.compat;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.UserWhiteList;
import net.minecraft.server.players.UserWhiteListEntry;

import java.util.concurrent.CompletableFuture;

//? if >=1.21.9 {
import net.minecraft.server.players.NameAndId;
//?} else {
/*import java.util.Arrays;
*///?}

/**
 * The world's allowed list, which is the server whitelist. Minecraft 1.21.9 changed the whitelist from
 * GameProfiles to NameAndIds, and moved the on/off switch from PlayerList to MinecraftServer.
 *
 * <p>Call these on the server thread, except {@link #allow}, which handles that itself.
 */
public final class Allowed {
	private Allowed() {
	}

	public enum Result { ADDED, ALREADY, NO_ACCOUNT }

	// name is spelled as Mojang has it, or as typed if there's no such account.
	public record Added(Result result, String name) {
	}

	public static boolean isOn(MinecraftServer server) {
		//? if >=1.21.9 {
		return server.isUsingWhitelist();
		//?} else {
		/*return server.getPlayerList().isUsingWhitelist();
		*///?}
	}

	public static void setOn(MinecraftServer server, boolean on) {
		//? if >=1.21.9 {
		server.setUsingWhitelist(on);
		//?} else {
		/*server.getPlayerList().setUsingWhiteList(on);
		*///?}
	}

	public static String[] names(MinecraftServer server) {
		return server.getPlayerList().getWhiteListNames();
	}

	public static boolean isHost(MinecraftServer server, GameProfile profile) {
		//? if >=1.21.9 {
		return server.isSingleplayerOwner(new NameAndId(profile));
		//?} else {
		/*return server.isSingleplayerOwner(profile);
		*///?}
	}

	public static boolean isAllowed(MinecraftServer server, GameProfile profile) {
		UserWhiteList list = server.getPlayerList().getWhiteList();
		//? if >=1.21.9 {
		return list.isWhiteListed(new NameAndId(profile));
		//?} else {
		/*return list.isWhiteListed(profile);
		*///?}
	}

	// Adds the host, so turning the whitelist on can't lock them out of their own world.
	public static void allowHost(MinecraftServer server) {
		GameProfile host = server.getSingleplayerProfile();
		if (host == null) return;
		UserWhiteList list = server.getPlayerList().getWhiteList();
		//? if >=1.21.9 {
		NameAndId id = new NameAndId(host);
		if (!list.isWhiteListed(id)) {
			list.add(new UserWhiteListEntry(id));
		}
		//?} else {
		/*if (!list.isWhiteListed(host)) {
			list.add(new UserWhiteListEntry(host));
		}
		*///?}
	}

	// Looks up a name with Mojang off the server thread, then adds it on the server thread.
	public static CompletableFuture<Added> allow(MinecraftServer server, String name) {
		//? if >=1.21.9 {
		return CompletableFuture
				.supplyAsync(() -> server.services().nameToIdCache().get(name))
				.thenApplyAsync(found -> {
					if (found.isEmpty()) return new Added(Result.NO_ACCOUNT, name);
					NameAndId id = found.get();
					UserWhiteList list = server.getPlayerList().getWhiteList();
					if (list.isWhiteListed(id)) return new Added(Result.ALREADY, id.name());
					list.add(new UserWhiteListEntry(id));
					return new Added(Result.ADDED, id.name());
				}, server);
		//?} else {
		/*return CompletableFuture
				.supplyAsync(() -> server.getProfileCache().get(name))
				.thenApplyAsync(found -> {
					if (found.isEmpty()) return new Added(Result.NO_ACCOUNT, name);
					GameProfile profile = found.get();
					UserWhiteList list = server.getPlayerList().getWhiteList();
					if (list.isWhiteListed(profile)) return new Added(Result.ALREADY, profile.getName());
					list.add(new UserWhiteListEntry(profile));
					return new Added(Result.ADDED, profile.getName());
				}, server);
		*///?}
	}

	// Removes a name from the list. Returns the name as it was listed, or null if it wasn't there.
	public static String remove(MinecraftServer server, String name) {
		UserWhiteList list = server.getPlayerList().getWhiteList();
		//? if >=1.21.9 {
		for (UserWhiteListEntry entry : list.getEntries()) {
			NameAndId user = entry.getUser();
			if (user != null && user.name().equalsIgnoreCase(name)) {
				list.remove(user);
				return user.name();
			}
		}
		return null;
		//?} else {
		/*String listed = Arrays.stream(list.getUserList())
				.filter(listedName -> listedName.equalsIgnoreCase(name))
				.findFirst()
				.orElse(null);
		if (listed == null) return null;
		GameProfile profile = server.getProfileCache().get(listed).orElse(null);
		if (profile == null || !list.isWhiteListed(profile)) return null;
		list.remove(profile);
		return listed;
		*///?}
	}
}
