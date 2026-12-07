package uk.co.falconhosting.tunnel.client;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.PauseScreen;
import uk.co.falconhosting.tunnel.core.TunnelConfig;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Moves a world to Falcon in a real game, against a stand-in for the website on this machine: Share
 * World's Move to Falcon, the world packed and sent a piece at a time once a server is picked, and the
 * move followed until it's done. In this package to sign the game in without a browser.
 *
 * <p>Screenshots are saved to versions/&lt;version&gt;/build/run/clientGameTest/screenshots.
 */
public class MoveWorldGameTest implements FabricClientGameTest {
	private static final int TIMEOUT_TICKS = 20 * 60;
	private static final String TOKEN = "game-token-0123456789";

	// The stand-in website: picks a server after a few looks, then takes the world.
	private static final ByteArrayOutputStream world = new ByteArrayOutputStream();
	private static final List<String> pieces = new ArrayList<>();
	private static volatile int looks;
	private static volatile boolean installed;
	private static String url;

	@Override
	public void runTest(ClientGameTestContext context) {
		HttpServer website;
		try {
			website = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		} catch (IOException e) {
			throw new AssertionError(e);
		}
		website.createContext("/", MoveWorldGameTest::handle);
		website.start();
		url = "http://127.0.0.1:" + website.getAddress().getPort();
		String before = System.getProperty(TunnelConfig.WEBSITE_PROPERTY, "");
		System.setProperty(TunnelConfig.WEBSITE_PROPERTY, url);
		context.runOnClient(client -> Settings.signIn(TOKEN, "Alex"));

		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			//? if >=26.2 {
			/*singleplayer.getConnection().waitForChunksRender();
			*///?} else if >=26.1 {
			/*singleplayer.getClientLevel().waitForChunksRender();
			*///?} else {
			singleplayer.getClientWorld().waitForChunksRender();
			//?}

			context.setScreen(() -> new ShareScreen(new PauseScreen(true)));
			context.waitTicks(2);
			context.takeScreenshot("move-1-share-world");
			context.clickScreenButton("falcon_tunnel.button.move");
			context.waitForScreen(MoveScreen.class);
			context.takeScreenshot("move-2-intro");

			context.clickScreenButton("falcon_tunnel.move.button.start");
			// The game asks before opening the website in the browser; say no, and carry on in the game.
			context.waitFor(client -> Moving.view().state() != Moving.State.STARTING, TIMEOUT_TICKS);
			context.waitTicks(5);
			context.setScreen(() -> new MoveScreen(null));
			context.waitTicks(2);
			context.takeScreenshot("move-3-choosing");

			context.waitFor(client -> Moving.view().state() == Moving.State.DONE || Moving.view().state() == Moving.State.FAILED, TIMEOUT_TICKS);
			context.waitTicks(2);
			context.takeScreenshot("move-4-done");
			Moving.View done = Moving.view();
			check(done.state() == Moving.State.DONE, "The move didn't finish: " + (done.message() == null ? done.state() : done.message().getString()));
			check(installed, "The website was never asked how the install went");
			check(pieces.size() > 1, "Expected the world in more than one piece: " + pieces);

			List<String> names = zipNames(world.toByteArray());
			check(names.contains("world/level.dat"), "The zip has no world/level.dat: " + names);
			check(names.stream().noneMatch(name -> name.endsWith("session.lock")), "The zip has the world's lock in it");
			System.out.println("[gametest] moved " + names.size() + " files in " + pieces.size() + " pieces");
		} finally {
			context.runOnClient(client -> Settings.signOut());
			System.setProperty(TunnelConfig.WEBSITE_PROPERTY, before);
			website.stop(0);
		}
	}

	private static synchronized void handle(HttpExchange ex) throws IOException {
		byte[] body = ex.getRequestBody().readAllBytes();
		if (!("Bearer " + TOKEN).equals(ex.getRequestHeaders().getFirst("Authorization"))) {
			answer(ex, 401, "{\"error\":\"signed_out\"}");
			return;
		}
		String path = ex.getRequestURI().getPath();
		String move = "\"url\":\"" + url + "/billing/move/m1\",\"server\":\"Toast SMP\",\"panelUrl\":\"" + url + "/billing/services/svc\",\"maxBytes\":2000000000,\"pieceBytes\":65536";
		switch (path) {
			case "/api/tunnel/game/move" -> answer(ex, 200, "{\"id\":\"m1\",\"status\":\"choosing\"," + move + "}");
			case "/api/tunnel/game/move/m1" -> {
				String state = world.size() > 0 && pieces.get(pieces.size() - 1).startsWith("last") ? "done" : ++looks < 3 ? "choosing" : "ready";
				if ("done".equals(state)) installed = true;
				answer(ex, 200, "{\"status\":\"" + state + "\"," + move + ",\"notes\":[\"1 mod isn't on Modrinth, so it didn't come across: homemade.jar. Upload it in Files.\"]}");
			}
			case "/api/tunnel/game/move/m1/world" -> {
				String query = ex.getRequestURI().getQuery();
				long offset = Long.parseLong(query.replaceAll(".*offset=(\\d+).*", "$1"));
				long total = Long.parseLong(query.replaceAll(".*total=(\\d+).*", "$1"));
				if (offset != world.size()) {
					answer(ex, 409, "{\"error\":\"out_of_order\"}");
					return;
				}
				world.write(body);
				boolean last = world.size() == total;
				pieces.add((last ? "last " : "") + offset + "+" + body.length);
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

	private static List<String> zipNames(byte[] zip) {
		List<String> names = new ArrayList<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
			for (ZipEntry entry; (entry = in.getNextEntry()) != null; ) {
				names.add(entry.getName());
			}
		} catch (IOException e) {
			throw new AssertionError("The world isn't a zip that can be read", e);
		}
		return names;
	}

	private static void check(boolean condition, String failure) {
		if (!condition) throw new AssertionError(failure);
	}
}
