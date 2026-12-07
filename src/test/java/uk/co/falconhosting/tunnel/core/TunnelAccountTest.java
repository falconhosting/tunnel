package uk.co.falconhosting.tunnel.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Signing the game in and sharing a world on the account, against a stand-in for the website's
 * /api/tunnel/game routes: the requests the mod sends, and what it makes of each answer.
 */
class TunnelAccountTest {
	private static HttpServer website;
	private static String url;
	// Where the fake website says to confirm the sign-in: its own page, unless a test says otherwise.
	private static volatile String signInPage;
	private static final String TOKEN = "game-token-0123456789";
	private static final AtomicReference<JsonObject> lastShare = new AtomicReference<>();
	private static volatile int polls;

	@BeforeAll
	static void start() throws IOException {
		website = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		website.createContext("/", TunnelAccountTest::handle);
		website.start();
		url = "http://127.0.0.1:" + website.getAddress().getPort();
		signInPage = url + "/sign-in";
	}

	@AfterAll
	static void stop() {
		website.stop(0);
	}

	private static void handle(HttpExchange ex) throws IOException {
		String path = ex.getRequestURI().getPath();
		String auth = ex.getRequestHeaders().getFirst("Authorization");
		boolean signedIn = ("Bearer " + TOKEN).equals(auth);
		String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		switch (path) {
			case "/api/tunnel/game/login" -> answer(ex, 200, "{\"userCode\":\"K7Q-M2X\",\"deviceCode\":\"device\",\"url\":\"" + signInPage + "\",\"expiresIn\":900,\"interval\":3}");
			case "/api/tunnel/game/login/poll" -> answer(ex, 200, ++polls < 2 ? "{\"status\":\"pending\"}" : "{\"status\":\"approved\",\"token\":\"" + TOKEN + "\",\"name\":\"Alex\"}");
			case "/api/tunnel/game/me" -> answer(ex, signedIn ? 200 : 401, signedIn ? "{\"name\":\"Alex\"}" : "{\"error\":\"signed_out\"}");
			case "/api/tunnel/game/share" -> {
				if (!signedIn) {
					answer(ex, 401, "{\"error\":\"signed_out\"}");
					return;
				}
				JsonObject json = JsonParser.parseString(body).getAsJsonObject();
				lastShare.set(json);
				if (json.get("worldKey").getAsString().equals("disabled-world")) answer(ex, 403, "{\"error\":\"disabled\"}");
				else answer(ex, 200, "{\"token\":\"world-token\",\"hostname\":\"quiet-fox.falconserver.io\",\"kept\":false}");
			}
			case "/api/tunnel/game/logout" -> answer(ex, 200, "{\"ok\":true}");
			default -> answer(ex, 404, "{}");
		}
	}

	private static void answer(HttpExchange ex, int status, String json) throws IOException {
		byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json");
		ex.sendResponseHeaders(status, bytes.length);
		ex.getResponseBody().write(bytes);
		ex.close();
	}

	@Test
	void signsInWithACodeAndCollectsItsToken() {
		TunnelAccount.Started started = TunnelAccount.startSignIn(url, "Steve").join();
		assertEquals("K7Q-M2X", started.userCode());
		assertEquals(3, started.intervalSeconds());
		assertEquals(TunnelAccount.Status.PENDING, TunnelAccount.poll(url, started.deviceCode()).join().status());
		TunnelAccount.Poll done = TunnelAccount.poll(url, started.deviceCode()).join();
		assertEquals(TunnelAccount.Status.APPROVED, done.status());
		assertEquals(TOKEN, done.token());
		assertEquals("Alex", done.name());
	}

	@Test
	void aSignInPageOnAnotherSiteIsRefused() {
		signInPage = "https://example.test/sign-in";
		try {
			CompletionException e = assertThrows(CompletionException.class, () -> TunnelAccount.startSignIn(url, "Steve").join());
			TunnelAccount.AccountException refused = assertInstanceOf(TunnelAccount.AccountException.class, e.getCause());
			assertEquals("bad_url", refused.reason);
		} finally {
			signInPage = url + "/sign-in";
		}
	}

	@Test
	void knowsWhenItsSignInHasEnded() {
		assertEquals("Alex", TunnelAccount.whoAmI(url, TOKEN).join());
		CompletionException e = assertThrows(CompletionException.class, () -> TunnelAccount.whoAmI(url, "old-token").join());
		assertInstanceOf(TunnelAccount.SignedOutException.class, e.getCause());
	}

	@Test
	void sharesAWorldOnTheAccountWithItsKeyAndName() {
		TunnelAccount.Shared shared = TunnelAccount.share(url, TOKEN, "world-1234-abcd", "Our SMP").join();
		assertEquals("world-token", shared.token());
		assertEquals("quiet-fox.falconserver.io", shared.hostname());
		JsonObject sent = lastShare.get();
		assertEquals("world-1234-abcd", sent.get("worldKey").getAsString());
		assertEquals("Our SMP", sent.get("worldName").getAsString());
		assertTrue(!sent.has("token"));

		CompletionException out = assertThrows(CompletionException.class, () -> TunnelAccount.share(url, "old-token", "world-1234-abcd", "x").join());
		assertInstanceOf(TunnelAccount.SignedOutException.class, out.getCause());
		CompletionException disabled = assertThrows(CompletionException.class, () -> TunnelAccount.share(url, TOKEN, "disabled-world", "x").join());
		TunnelAccount.AccountException refused = assertInstanceOf(TunnelAccount.AccountException.class, disabled.getCause());
		assertEquals("disabled", refused.reason);
	}

	@Test
	void signsOut() {
		TunnelAccount.signOut(url, TOKEN).join();
	}
}
