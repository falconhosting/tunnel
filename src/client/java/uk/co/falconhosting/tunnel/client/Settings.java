package uk.co.falconhosting.tunnel.client;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.core.TunnelConfig;
import uk.co.falconhosting.tunnel.core.TunnelCredentials;

import java.io.IOException;
import java.nio.file.Path;

/**
 * What the mod keeps between games: its settings (config/falcon-tunnel.json) and its sign-in
 * (falcon-tunnel/credentials.json in the game folder). Only the client thread saves; other threads read.
 */
final class Settings {
	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");

	private static Path configFile;
	private static Path credentialsFile;
	private static volatile TunnelConfig config = TunnelConfig.defaults();
	private static volatile TunnelCredentials credentials = TunnelCredentials.empty();

	private Settings() {
	}

	static void init(Path config, Path credentials) {
		configFile = config;
		credentialsFile = credentials;
		Settings.config = TunnelConfig.load(config);
		Settings.credentials = TunnelCredentials.load(credentials);
	}

	static TunnelConfig config() {
		return config;
	}

	// Returns the sign-in token for the website in use, or empty when signed out.
	static String account() {
		return credentials.accountFor(config.websiteUrl());
	}

	static String accountName() {
		return account().isEmpty() ? "" : credentials.accountName();
	}

	static void save(TunnelConfig next) {
		config = next;
		try {
			next.save(configFile);
		} catch (IOException e) {
			LOG.warn("Couldn't save {}: {}", configFile, e.getMessage());
		}
	}

	static void signIn(String token, String name) {
		saveCredentials(credentials.withAccount(token, name, config.websiteUrl()));
	}

	static void signOut() {
		saveCredentials(TunnelCredentials.empty());
	}

	static void setAccountName(String name) {
		saveCredentials(credentials.withAccount(credentials.account(), name, credentials.accountWebsite()));
	}

	private static void saveCredentials(TunnelCredentials next) {
		credentials = next;
		try {
			next.save(credentialsFile);
		} catch (IOException e) {
			LOG.warn("Couldn't save {}: {}", credentialsFile, e.getMessage());
		}
	}
}
