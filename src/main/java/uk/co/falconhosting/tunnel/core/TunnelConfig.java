package uk.co.falconhosting.tunnel.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;

/**
 * The mod's settings, stored in config/falcon-tunnel.json. Nothing secret goes in here: modpack exports
 * include the config folder, so sign-ins and kept addresses are in {@link TunnelCredentials} instead.
 *
 * @param relay       relay URL, or empty for Falcon's relay
 * @param onlyAllowed only players on the whitelist can join
 * @param gameMode    game mode friends join in: survival, creative, adventure or spectator
 * @param allowCheats whether friends can use commands
 * @param website     website URL, or empty for Falcon Hosting's
 */
public record TunnelConfig(String relay, boolean onlyAllowed, String gameMode, boolean allowCheats, String website) {

	public static final String DEFAULT_WEBSITE = "https://falconhosting.co.uk";
	public static final String DEFAULT_RELAY = "wss://relay.falconserver.io/v1/control";

	/**
	 * System properties that override the file, with no checks. Only used in development, so the in-game
	 * tests always use a local relay and website and never Falcon's.
	 */
	public static final String RELAY_PROPERTY = "falcon_tunnel.relay";
	public static final String WEBSITE_PROPERTY = "falcon_tunnel.website";

	private static final Set<String> GAME_MODES = Set.of("survival", "creative", "adventure", "spectator");
	private static final Set<String> WEBSITE_HOSTS = Set.of("falconhosting.co.uk", "www.falconhosting.co.uk", "awakenode.co.uk", "www.awakenode.co.uk");
	private static final String RELAY_DOMAIN = "falconserver.io";
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");

	// Worlds are shared with allowed players only unless that's turned off: a random address is easy to stumble on.
	public static TunnelConfig defaults() {
		return new TunnelConfig("", true, "survival", false, "");
	}

	/**
	 * Returns the relay to connect to. A relay set in the file is only used if it's one of Falcon's over
	 * wss://, since the game sends it a token. Anything else falls back to Falcon's own.
	 */
	public String relayUrl() {
		String override = System.getProperty(RELAY_PROPERTY, "");
		if (!override.isBlank()) return override;
		if (relay.isBlank()) return DEFAULT_RELAY;
		if (isFalconRelay(relay)) return relay;
		LOG.warn("Ignoring the relay in falcon-tunnel.json ({}): only Falcon's relays over wss:// are used", relay);
		return DEFAULT_RELAY;
	}

	// Returns the website URL without a trailing slash. Like the relay, only Falcon's websites over https:// are used.
	public String websiteUrl() {
		String override = System.getProperty(WEBSITE_PROPERTY, "");
		String url;
		if (!override.isBlank()) {
			url = override;
		} else if (website.isBlank()) {
			url = DEFAULT_WEBSITE;
		} else if (isFalconWebsite(website)) {
			url = website;
		} else {
			LOG.warn("Ignoring the website in falcon-tunnel.json ({}): only Falcon's websites over https:// are used", website);
			url = DEFAULT_WEBSITE;
		}
		return url.replaceAll("/+$", "");
	}

	static boolean isFalconRelay(String url) {
		URI uri = parse(url);
		if (uri == null || !"wss".equals(uri.getScheme()) || uri.getHost() == null) return false;
		String host = uri.getHost().toLowerCase(Locale.ROOT);
		return host.equals(RELAY_DOMAIN) || host.endsWith("." + RELAY_DOMAIN);
	}

	static boolean isFalconWebsite(String url) {
		URI uri = parse(url);
		return uri != null && "https".equals(uri.getScheme()) && uri.getHost() != null
				&& WEBSITE_HOSTS.contains(uri.getHost().toLowerCase(Locale.ROOT));
	}

	private static URI parse(String url) {
		try {
			return URI.create(url.trim());
		} catch (IllegalArgumentException e) {
			return null;
		}
	}

	public TunnelConfig withOnlyAllowed(boolean value) {
		return new TunnelConfig(relay, value, gameMode, allowCheats, website);
	}

	public TunnelConfig withGameMode(String value) {
		return new TunnelConfig(relay, onlyAllowed, GAME_MODES.contains(value) ? value : "survival", allowCheats, website);
	}

	public TunnelConfig withAllowCheats(boolean value) {
		return new TunnelConfig(relay, onlyAllowed, gameMode, value, website);
	}

	// Reads the file, creating it with defaults if it's missing. Returns defaults if it can't be read.
	public static TunnelConfig load(Path file) {
		try {
			if (!Files.exists(file)) {
				TunnelConfig config = defaults();
				config.save(file);
				return config;
			}
			JsonObject json = readJson(file);
			String mode = getString(json, "gameMode");
			return new TunnelConfig(
					getString(json, "relay"),
					!json.has("onlyAllowed") || getBoolean(json, "onlyAllowed"),
					GAME_MODES.contains(mode) ? mode : "survival",
					getBoolean(json, "allowCheats"),
					getString(json, "website"));
		} catch (IOException | RuntimeException e) {
			// Can't read it, or it isn't a JSON object. A bad config file shouldn't stop the game.
			LOG.warn("Couldn't read {}, using the defaults: {}", file, e.toString());
			return defaults();
		}
	}

	public void save(Path file) throws IOException {
		JsonObject json = new JsonObject();
		json.addProperty("relay", relay);
		json.addProperty("onlyAllowed", onlyAllowed);
		json.addProperty("gameMode", gameMode);
		json.addProperty("allowCheats", allowCheats);
		json.addProperty("website", website);
		Files.createDirectories(file.getParent());
		Files.writeString(file, GSON.toJson(json) + "\n", StandardCharsets.UTF_8);
	}

	static JsonObject readJson(Path file) throws IOException {
		return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
	}

	static String getString(JsonObject json, String key) {
		return json.has(key) && json.get(key).isJsonPrimitive() ? json.get(key).getAsString().trim() : "";
	}

	private static boolean getBoolean(JsonObject json, String key) {
		return json.has(key) && json.get(key).isJsonPrimitive() && json.get(key).getAsBoolean();
	}
}
