package uk.co.falconhosting.tunnel.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

/**
 * The game's sign-in to a Falcon account, in falcon-tunnel/credentials.json in the game folder: not the
 * config folder, which modpack exports include. Only the file's owner can read it where the system allows.
 *
 * <p>The sign-in remembers the website that issued it and is only ever sent back there, so a config file
 * pointing the game somewhere else can't collect it.
 *
 * @param account        the game's sign-in token, or empty when signed out
 * @param accountName    the account's display name
 * @param accountWebsite the website that issued the sign-in
 */
public record TunnelCredentials(String account, String accountName, String accountWebsite) {

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");

	public static TunnelCredentials empty() {
		return new TunnelCredentials("", "", "");
	}

	// Returns the sign-in token if it was issued by this website, or empty.
	public String accountFor(String website) {
		return !account.isEmpty() && normal(accountWebsite).equals(normal(website)) ? account : "";
	}

	public TunnelCredentials withAccount(String accountToken, String name, String website) {
		return new TunnelCredentials(orEmpty(accountToken), orEmpty(name), orEmpty(website));
	}

	// Reads the file. Returns empty credentials if there isn't one or it can't be read.
	public static TunnelCredentials load(Path file) {
		try {
			if (!Files.exists(file)) return empty();
			JsonObject json = TunnelConfig.readJson(file);
			return new TunnelCredentials(
					TunnelConfig.getString(json, "account"),
					TunnelConfig.getString(json, "accountName"),
					TunnelConfig.getString(json, "accountWebsite"));
		} catch (IOException | RuntimeException e) {
			LOG.warn("Couldn't read {}: {}", file, e.toString());
			return empty();
		}
	}

	public void save(Path file) throws IOException {
		JsonObject json = new JsonObject();
		json.addProperty("account", account);
		json.addProperty("accountName", accountName);
		json.addProperty("accountWebsite", accountWebsite);
		Files.createDirectories(file.getParent());
		Files.writeString(file, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
		try {
			Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rw-------"));
		} catch (UnsupportedOperationException e) {
			// Windows: the file sits in the player's own profile, which other users can't read.
		}
	}

	private static String normal(String url) {
		return url == null ? "" : url.trim().replaceAll("/+$", "");
	}

	private static String orEmpty(String value) {
		return value == null ? "" : value;
	}
}
