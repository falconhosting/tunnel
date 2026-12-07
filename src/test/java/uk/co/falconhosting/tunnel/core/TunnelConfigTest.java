package uk.co.falconhosting.tunnel.core;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

// The development override the in-game tests use, so they never reach Falcon's relay or website.
class TunnelConfigTest {
	@AfterEach
	void clear() {
		System.clearProperty(TunnelConfig.RELAY_PROPERTY);
		System.clearProperty(TunnelConfig.WEBSITE_PROPERTY);
	}

	@Test
	void defaultsAreFalconsRelayAndWebsite() {
		TunnelConfig config = TunnelConfig.defaults();
		assertEquals(TunnelConfig.DEFAULT_RELAY, config.relayUrl());
		assertEquals(TunnelConfig.DEFAULT_WEBSITE, config.websiteUrl());
	}

	@Test
	void aPropertyWinsOverTheFileAndTheDefault() {
		System.setProperty(TunnelConfig.RELAY_PROPERTY, "ws://127.0.0.1:38443/v1/control");
		System.setProperty(TunnelConfig.WEBSITE_PROPERTY, "http://127.0.0.1:3000/");
		TunnelConfig fromFile = new TunnelConfig("wss://relay.falconserver.io/v1/control", true, "survival", false, "");
		assertEquals("ws://127.0.0.1:38443/v1/control", fromFile.relayUrl());
		assertEquals("http://127.0.0.1:3000", fromFile.websiteUrl());
	}

	@Test
	void onlyFalconsRelaysAndWebsitesAreTakenFromTheFile() {
		TunnelConfig other = new TunnelConfig("wss://evil.example/v1/control", true, "survival", false, "https://evil.example");
		assertEquals(TunnelConfig.DEFAULT_RELAY, other.relayUrl());
		assertEquals(TunnelConfig.DEFAULT_WEBSITE, other.websiteUrl());

		TunnelConfig plain = new TunnelConfig("ws://relay.falconserver.io/v1/control", true, "survival", false, "http://falconhosting.co.uk");
		assertEquals(TunnelConfig.DEFAULT_RELAY, plain.relayUrl(), "never a token over ws://");
		assertEquals(TunnelConfig.DEFAULT_WEBSITE, plain.websiteUrl(), "never a token over http://");

		TunnelConfig falcon = new TunnelConfig("wss://eu.relay.falconserver.io/v1/control", true, "survival", false, "https://awakenode.co.uk/");
		assertEquals("wss://eu.relay.falconserver.io/v1/control", falcon.relayUrl());
		assertEquals("https://awakenode.co.uk", falcon.websiteUrl());

		assertFalse(TunnelConfig.isFalconRelay("wss://falconserver.io.evil.example/v1/control"));
		assertTrue(TunnelConfig.isFalconWebsite("https://www.falconhosting.co.uk"));
		assertFalse(TunnelConfig.isFalconWebsite("https://falconhosting.co.uk.evil.example"));
	}
}
