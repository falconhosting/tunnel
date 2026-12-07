package uk.co.falconhosting.tunnel.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Move to Falcon from the game's side, against a stand-in for the website's /api/tunnel/game/move
 * routes: the world packed into one folder, the mods hashed, and the zip sent a piece at a time.
 */
class WorldMovesTest {
	private static HttpServer website;
	private static String url;
	private static final String TOKEN = "game-token-0123456789";
	private static final AtomicReference<JsonObject> started = new AtomicReference<>();
	private static final List<String> pieces = new ArrayList<>();
	private static final ByteArrayOutputStream received = new ByteArrayOutputStream();
	private static volatile String panelUrl;

	@TempDir
	Path dir;

	@BeforeAll
	static void start() throws IOException {
		website = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		website.createContext("/", WorldMovesTest::handle);
		website.start();
		url = "http://127.0.0.1:" + website.getAddress().getPort();
		panelUrl = url + "/billing/services/svc";
	}

	@AfterAll
	static void stop() {
		website.stop(0);
	}

	private static synchronized void handle(HttpExchange ex) throws IOException {
		String path = ex.getRequestURI().getPath();
		if (!("Bearer " + TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"))) {
			answer(ex, 401, "{\"error\":\"signed_out\"}");
			return;
		}
		byte[] body = ex.getRequestBody().readAllBytes();
		String move = "\"url\":\"" + url + "/billing/move/m1\",\"server\":\"Toast SMP\",\"panelUrl\":\"" + panelUrl + "\",\"maxBytes\":1000,\"pieceBytes\":10";
		switch (path) {
			case "/api/tunnel/game/move" -> {
				started.set(JsonParser.parseString(new String(body, StandardCharsets.UTF_8)).getAsJsonObject());
				answer(ex, 200, "{\"id\":\"m1\",\"status\":\"choosing\"," + move + "}");
			}
			case "/api/tunnel/game/move/m1" -> answer(ex, 200, "{\"status\":\"done\"," + move + ",\"notes\":[\"homemade.jar isn't on Modrinth.\"]}");
			case "/api/tunnel/game/move/m1/world" -> {
				assertEquals("PUT", ex.getRequestMethod());
				assertEquals(String.valueOf(body.length), ex.getRequestHeaders().getFirst("Content-Length"));
				pieces.add(ex.getRequestURI().getQuery() + " " + body.length);
				received.write(body);
				boolean last = ex.getRequestURI().getQuery().contains("offset=20");
				answer(ex, 200, "{\"status\":\"" + (last ? "installing" : "uploading") + "\"," + move + "}");
			}
			default -> answer(ex, 404, "{\"error\":\"not_found\"}");
		}
	}

	private static void answer(HttpExchange ex, int status, String body) throws IOException {
		byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
		ex.getResponseHeaders().set("Content-Type", "application/json");
		ex.sendResponseHeaders(status, bytes.length);
		ex.getResponseBody().write(bytes);
		ex.close();
	}

	@Test
	void packsTheWorldIntoOneFolderWithoutTheLock() throws IOException {
		Path world = Files.createDirectories(dir.resolve("New World"));
		Files.writeString(world.resolve("level.dat"), "level");
		Files.writeString(world.resolve("session.lock"), "lock");
		Files.writeString(world.resolve("falcon-tunnel.json"), "{}");
		Files.createDirectories(world.resolve("region"));
		Files.writeString(world.resolve("region").resolve("r.0.0.mca"), "chunks");
		Path zip = dir.resolve("world.zip");
		AtomicLong progress = new AtomicLong();

		WorldZip.zip(world, zip, "world", progress::set);

		List<String> names = new ArrayList<>();
		try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
			for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
				names.add(entry.getName());
			}
		}
		assertEquals(List.of("world/level.dat", "world/region/r.0.0.mca"), names);
		assertEquals(WorldZip.size(world), progress.get());
		assertEquals(11, progress.get());
	}

	@Test
	void hashesAFileForModrinth() throws IOException {
		Path jar = Files.writeString(dir.resolve("mod.jar"), "abc");
		// SHA-512 of "abc".
		assertEquals("ddaf35a193617abacc417349ae20413112e6fa4e89a97ea20a9eeee64b55d39a2192992a274fc1a836ba3c23a3feebbd454d4423643ce80e2a9ac94fa54ca49f", WorldZip.sha512(jar));
	}

	@Test
	void startsAMoveAndSendsTheWorldAPieceAtATime() throws IOException {
		WorldMoves.Status status = WorldMoves.start(url, TOKEN, "New World", "1.21.11", "fabric", List.of(new WorldMoves.Mod("lithium.jar", "a".repeat(128))));
		assertEquals("m1", status.id());
		assertEquals("choosing", status.state());
		assertEquals(url + "/billing/move/m1", status.url());
		assertEquals(10, status.pieceBytes());
		JsonObject sent = started.get();
		assertEquals("New World", sent.get("world").getAsString());
		assertEquals("fabric", sent.get("loader").getAsString());
		assertEquals("lithium.jar", sent.getAsJsonArray("mods").get(0).getAsJsonObject().get("file").getAsString());

		byte[] zip = new byte[25];
		for (int i = 0; i < zip.length; i++) zip[i] = (byte) i;
		Path file = Files.write(dir.resolve("upload.zip"), zip);
		AtomicLong progress = new AtomicLong();
		pieces.clear();
		received.reset();

		WorldMoves.Status after = WorldMoves.upload(url, TOKEN, "m1", file, 10, progress::set);

		assertEquals(List.of("offset=0&total=25 10", "offset=10&total=25 10", "offset=20&total=25 5"), pieces);
		assertArrayEquals(zip, received.toByteArray());
		assertEquals(25, progress.get());
		assertEquals("installing", after.state());

		WorldMoves.Status done = WorldMoves.status(url, TOKEN, "m1");
		assertEquals("done", done.state());
		assertEquals(List.of("homemade.jar isn't on Modrinth."), done.notes());
		assertEquals(panelUrl, done.panelUrl());
	}

	@Test
	void refusesPagesOffTheWebsiteAndSignedOutGames() {
		panelUrl = "https://elsewhere.example/billing";
		try {
			WorldMoves.MoveException e = assertThrows(WorldMoves.MoveException.class, () -> WorldMoves.status(url, TOKEN, "m1"));
			assertEquals("bad_url", e.reason);
		} finally {
			panelUrl = url + "/billing/services/svc";
		}
		assertThrows(TunnelAccount.SignedOutException.class, () -> WorldMoves.status(url, "wrong", "m1"));
	}
}
