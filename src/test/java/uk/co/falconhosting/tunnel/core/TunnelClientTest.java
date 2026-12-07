package uk.co.falconhosting.tunnel.core;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs against the real relay. Set FALCON_RELAY_DIR to an absolute path to the relay repo (needs Node
 * and its npm install), e.g. FALCON_RELAY_DIR=$PWD/../tunnel-relay ./gradlew :1.21.11:test. Skipped without it.
 */
class TunnelClientTest {
	private static final String TOKEN = "mod-test-token-0123456789";
	private static Process relay;
	private static int publicPort;
	private static int controlPort;

	@TempDir
	static Path state;

	@BeforeAll
	static void startRelay() throws Exception {
		String dir = System.getenv("FALCON_RELAY_DIR");
		assumeTrue(dir != null && !dir.isBlank(), "FALCON_RELAY_DIR isn't set; skipping the relay test");
		publicPort = freePort();
		controlPort = freePort();
		ProcessBuilder pb = new ProcessBuilder("node", "--import", "tsx", "src/index.ts").directory(new File(dir)).redirectErrorStream(true);
		pb.environment().putAll(Map.of(
				"STANDALONE", "1",
				"RELAY_HOSTNAME", "127.0.0.1",
				"BIND_HOST", "127.0.0.1",
				"PUBLIC_PORT", String.valueOf(publicPort),
				"DATA_PORT", String.valueOf(freePort()),
				"CONTROL_PORT", String.valueOf(controlPort),
				"STATE_DIR", state.toString(),
				"STATIC_TUNNELS", TOKEN + "=test.falconserver.io",
				"HOST_ANSWER_TIMEOUT_MS", "5000",
				"ANONYMOUS_TUNNELS", "1"));
		relay = pb.start();
		BufferedReader out = new BufferedReader(new InputStreamReader(relay.getInputStream(), StandardCharsets.UTF_8));
		CompletableFuture<Void> listening = new CompletableFuture<>();
		startThread(() -> {
			try {
				for (String line; (line = out.readLine()) != null; ) {
					System.out.println("relay: " + line);
					if (line.contains("listening")) listening.complete(null);
				}
			} catch (IOException ignored) {
			}
		});
		listening.get(30, TimeUnit.SECONDS);
	}

	@AfterAll
	static void stopRelay() {
		if (relay != null) relay.destroy();
	}

	@Test
	void playersReachTheWorldAndSeeTheOfflineScreenAfter() throws Exception {
		try (ServerSocket world = echoServer()) {
			CompletableFuture<String> ready = new CompletableFuture<>();
			TunnelClient client = new TunnelClient(controlUri(), TOKEN, world.getLocalPort(), listener(ready));
			client.start();
			assertEquals("test.falconserver.io", ready.get(10, TimeUnit.SECONDS));

			// A player's bytes go to the world and come back (the echo), handshake included.
			byte[] handshake = Protocol.handshake("test.falconserver.io", 2);
			byte[] payload = "hello through the tunnel".getBytes(StandardCharsets.UTF_8);
			try (Socket player = new Socket(InetAddress.getLoopbackAddress(), publicPort)) {
				player.setSoTimeout(5000);
				OutputStream out = player.getOutputStream();
				out.write(handshake);
				out.write(payload);
				byte[] back = new DataInputStream(player.getInputStream()).readNBytes(handshake.length + payload.length);
				assertArrayEquals(payload, Arrays.copyOfRange(back, handshake.length, back.length));
			}

			client.close();
			assertTrue(eventually(() -> Protocol.statusMotd(publicPort, "test.falconserver.io").startsWith("Host is offline")));
		}
	}

	@Test
	void aClosedWorldIsRefusedStraightAway() throws Exception {
		int closedPort = freePort();
		CompletableFuture<String> ready = new CompletableFuture<>();
		try (TunnelClient client = new TunnelClient(controlUri(), TOKEN, closedPort, listener(ready))) {
			client.start();
			ready.get(10, TimeUnit.SECONDS);
			long started = System.nanoTime();
			String reason = Protocol.loginDisconnect(publicPort, "test.falconserver.io");
			assertTrue(reason.contains("The host didn't answer"), reason);
			assertTrue(System.nanoTime() - started < TimeUnit.SECONDS.toNanos(3), "refused without waiting for the relay's timeout");
		}
	}

	@Test
	void aWrongTokenGivesUp() throws Exception {
		CompletableFuture<String> problem = new CompletableFuture<>();
		TunnelClient client = new TunnelClient(controlUri(), "wrong-token-0123456789", 1, new TunnelClient.Listener() {
			public void onReady(TunnelClient.Ready ready) {
				problem.completeExceptionally(new AssertionError("should not open"));
			}

			public void onProblem(String message, boolean retrying) {
				problem.complete(retrying + ": " + message);
			}
		});
		client.start();
		assertEquals("false: Falcon Tunnel didn't accept this game's token.", problem.get(10, TimeUnit.SECONDS));
		assertTrue(client.isStopped());
	}

	@Test
	void withoutATokenTheRelayGivesARandomAddress() throws Exception {
		try (ServerSocket world = echoServer()) {
			CompletableFuture<String> first = new CompletableFuture<>();
			CompletableFuture<String> second = new CompletableFuture<>();
			try (TunnelClient a = new TunnelClient(controlUri(), "", world.getLocalPort(), listener(first));
				 TunnelClient b = new TunnelClient(controlUri(), "", world.getLocalPort(), listener(second))) {
				a.start();
				b.start();
				String one = first.get(10, TimeUnit.SECONDS);
				String two = second.get(10, TimeUnit.SECONDS);
				assertTrue(one.matches("[a-z]+-[a-z]+(-\\d+)?\\.falconserver\\.io"), one);
				assertFalse(one.equals(two));
			}
		}
	}

	@Test
	void configIsWrittenWithDefaultsAndReadBack(@TempDir Path dir) throws Exception {
		Path file = dir.resolve("config/falcon-tunnel.json");
		assertEquals(TunnelConfig.defaults(), TunnelConfig.load(file));
		assertTrue(Files.exists(file));
		assertEquals(TunnelConfig.DEFAULT_RELAY, TunnelConfig.load(file).relayUrl());
		assertTrue(TunnelConfig.defaults().onlyAllowed(), "allowed players only by default");

		TunnelConfig changed = TunnelConfig.defaults().withOnlyAllowed(false).withGameMode("creative").withAllowCheats(true);
		changed.save(file);
		assertEquals(changed, TunnelConfig.load(file), "turning the allowed list off is remembered");
		assertEquals("survival", TunnelConfig.defaults().withGameMode("hardcore").gameMode());
		assertFalse(Files.readString(file).contains("token"), "no tokens in the config file");

		// Unknown keys are ignored, an empty relay is the built-in one, and a missing onlyAllowed is the default.
		Files.writeString(file, "{\"enabled\": true, \"relay\": \"\"}");
		TunnelConfig partial = TunnelConfig.load(file);
		assertEquals(TunnelConfig.DEFAULT_RELAY, partial.relayUrl());
		assertTrue(partial.onlyAllowed());
		Files.writeString(file, "not json");
		assertEquals(TunnelConfig.defaults(), TunnelConfig.load(file));
	}

	@Test
	void playersAreOnlyPipedToTheRelaysOwnHost() {
		assertTrue(TunnelClient.dataHostAllowed("relay.falconserver.io", "RELAY.falconserver.io"));
		assertFalse(TunnelClient.dataHostAllowed("192.168.0.10", "relay.falconserver.io"));
		assertFalse(TunnelClient.dataHostAllowed("evil.example", "relay.falconserver.io"));
		assertFalse(TunnelClient.dataHostAllowed(null, "relay.falconserver.io"));
		// A development relay on this machine names its LAN address for players.
		assertTrue(TunnelClient.dataHostAllowed("192.168.2.12", "127.0.0.1"));
	}

	private static URI controlUri() {
		return URI.create("ws://127.0.0.1:" + controlPort + "/v1/control");
	}

	private static TunnelClient.Listener listener(CompletableFuture<String> ready) {
		return new TunnelClient.Listener() {
			public void onReady(TunnelClient.Ready r) {
				ready.complete(r.hostname());
			}

			public void onProblem(String message, boolean retrying) {
				if (!retrying) ready.completeExceptionally(new AssertionError(message));
			}
		};
	}

	private static ServerSocket echoServer() throws IOException {
		ServerSocket server = new ServerSocket(0, 50, InetAddress.getLoopbackAddress());
		startThread(() -> {
			while (!server.isClosed()) {
				try {
					Socket s = server.accept();
					startThread(() -> {
						try (s) {
							s.getInputStream().transferTo(s.getOutputStream());
						} catch (IOException ignored) {
						}
					});
				} catch (IOException e) {
					return;
				}
			}
		});
		return server;
	}

	private static int freePort() throws IOException {
		try (ServerSocket s = new ServerSocket(0)) {
			return s.getLocalPort();
		}
	}

	private interface Check {
		boolean ok() throws Exception;
	}

	private static boolean eventually(Check check) throws InterruptedException {
		long until = System.currentTimeMillis() + 5000;
		while (System.currentTimeMillis() < until) {
			try {
				if (check.ok()) return true;
			} catch (Exception ignored) {
			}
			Thread.sleep(50);
		}
		return false;
	}

	// Just enough of the Minecraft protocol to ping and start a login.
	static final class Protocol {
		static byte[] handshake(String address, int nextState) {
			ByteArrayOutputStream body = new ByteArrayOutputStream();
			writeVarInt(body, 0x00);
			writeVarInt(body, 769);
			writeString(body, address);
			body.write(0x63);
			body.write(0xdd);
			writeVarInt(body, nextState);
			return frame(body.toByteArray());
		}

		static String statusMotd(int port, String address) throws IOException {
			try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
				s.setSoTimeout(3000);
				s.getOutputStream().write(handshake(address, 1));
				s.getOutputStream().write(frame(new byte[] {0x00}));
				String json = readStringPacket(s.getInputStream());
				// The description's text pieces, enough to check the first line.
				return json.replaceAll(".*\"extra\":\\[\\{\"text\":\"([^\"]*)\".*", "$1");
			}
		}

		static String loginDisconnect(int port, String address) throws IOException {
			try (Socket s = new Socket(InetAddress.getLoopbackAddress(), port)) {
				s.setSoTimeout(8000);
				s.getOutputStream().write(handshake(address, 2));
				ByteArrayOutputStream start = new ByteArrayOutputStream();
				writeVarInt(start, 0x00);
				writeString(start, "Alex");
				start.writeBytes(new byte[16]);
				s.getOutputStream().write(frame(start.toByteArray()));
				return readStringPacket(s.getInputStream());
			}
		}

		private static String readStringPacket(InputStream in) throws IOException {
			readVarInt(in);
			int id = readVarInt(in);
			if (id != 0x00) throw new IOException("Unexpected packet " + id);
			int len = readVarInt(in);
			return new String(in.readNBytes(len), StandardCharsets.UTF_8);
		}

		private static byte[] frame(byte[] body) {
			ByteArrayOutputStream out = new ByteArrayOutputStream();
			writeVarInt(out, body.length);
			out.writeBytes(body);
			return out.toByteArray();
		}

		private static void writeString(ByteArrayOutputStream out, String value) {
			byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
			writeVarInt(out, bytes.length);
			out.writeBytes(bytes);
		}

		private static void writeVarInt(ByteArrayOutputStream out, int value) {
			while ((value & ~0x7f) != 0) {
				out.write((value & 0x7f) | 0x80);
				value >>>= 7;
			}
			out.write(value);
		}

		private static int readVarInt(InputStream in) throws IOException {
			int value = 0;
			for (int i = 0; i < 5; i++) {
				int b = in.read();
				if (b < 0) throw new IOException("Closed");
				value |= (b & 0x7f) << (7 * i);
				if ((b & 0x80) == 0) return value;
			}
			throw new IOException("VarInt too long");
		}
	}

	// A background thread; plain, so the tests also run on Java 17 (Minecraft 1.20.1).
	private static Thread startThread(Runnable task) {
		Thread thread = new Thread(task);
		thread.setDaemon(true);
		thread.start();
		return thread;
	}
}
