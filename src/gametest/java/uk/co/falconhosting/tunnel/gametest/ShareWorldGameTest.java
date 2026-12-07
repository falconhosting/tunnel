package uk.co.falconhosting.tunnel.gametest;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.network.chat.Component;
import uk.co.falconhosting.tunnel.client.AccountScreen;
import uk.co.falconhosting.tunnel.client.PlayersScreen;
import uk.co.falconhosting.tunnel.client.ShareScreen;
import uk.co.falconhosting.tunnel.client.Sharing;
import uk.co.falconhosting.tunnel.client.WorldPlayers;
import uk.co.falconhosting.tunnel.client.compat.Allowed;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Plays through the whole flow in a real game: pause menu, Share World, start sharing, ping the address
 * through the relay, the players screen, the /tunnel command, and stopping.
 *
 * <p>Needs a relay running locally (see the README). Screenshots are saved to
 * versions/&lt;version&gt;/build/run/clientGameTest/screenshots.
 */
public class ShareWorldGameTest implements FabricClientGameTest {
	private static final int TIMEOUT_TICKS = 20 * 20;
	private static final String OFFLINE_TEXT = "Host is offline";

	@Override
	public void runTest(ClientGameTestContext context) {
		checkLocalRelay(context);

		try (TestSingleplayerContext world = context.worldBuilder().create()) {
			//? if >=26.2 {
			/*world.getConnection().waitForChunksRender();
			*///?} else if >=26.1 {
			/*world.getClientLevel().waitForChunksRender();
			*///?} else {
			world.getClientWorld().waitForChunksRender();
			//?}

			// Share World replaces Open to LAN in the pause menu.
			context.setScreen(() -> new PauseScreen(true));
			context.takeScreenshot("1-pause-menu");
			context.clickScreenButton("falcon_tunnel.button.share_world");

			// Signed out, first time this session: asked whether to sign in.
			context.waitForScreen(AccountScreen.class);
			context.takeScreenshot("2-sign-in-or-not");
			context.clickScreenButton("falcon_tunnel.account.continue_signed_out");
			context.waitForScreen(ShareScreen.class);
			context.takeScreenshot("2b-share-screen-signed-out");

			context.clickScreenButton("falcon_tunnel.button.start");
			context.waitFor(client -> Sharing.status().state() == Sharing.State.ONLINE, TIMEOUT_TICKS);
			context.waitTicks(2);
			context.takeScreenshot("3-sharing");
			String address = context.computeOnClient(client -> Sharing.status().address());

			// Allowed players only is the default, so a random address can't be stumbled on.
			check(whitelistOn(world), "Sharing didn't start with the allowed list on");

			String status = pingThroughRelay(address);
			check(!status.contains(OFFLINE_TEXT), "The address shows the offline screen while sharing: " + status);
			System.out.println("[gametest] " + address + " answered: " + status);

			// The game only runs while the test waits, so start the lookup on the client and wait for it.
			CompletableFuture<Component> adding = context.computeOnClient(client -> WorldPlayers.allow("Notch"));
			context.waitFor(client -> adding.isDone(), TIMEOUT_TICKS);
			System.out.println("[gametest] allow Notch: " + adding.join().getString());

			context.runOnClient(client -> Sharing.setOnlyAllowed(true));
			context.waitTicks(15);
			List<String> whitelist = whitelist(world);
			check(containsIgnoreCase(whitelist, "Notch"), "Notch isn't on the whitelist: " + whitelist);
			check(whitelistOn(world), "Allowed players only didn't turn the whitelist on");

			context.clickScreenButton("falcon_tunnel.button.players");
			context.waitForScreen(PlayersScreen.class);
			context.waitTicks(25);
			context.takeScreenshot("4-players");

			// With the world open, Share World is still where Player Reporting would be.
			context.setScreen(() -> new PauseScreen(true));
			context.takeScreenshot("5-pause-menu-while-sharing");
			context.setScreen(() -> null);

			context.runOnClient(client -> client.player.connection.sendCommand("tunnel remove Notch"));
			context.runOnClient(client -> client.player.connection.sendCommand("tunnel who anyone"));
			context.waitTicks(15);
			context.runOnClient(client -> client.player.connection.sendCommand("tunnel stop"));
			context.waitTicks(10);
			context.takeScreenshot("6-chat-after-commands");

			check(!context.computeOnClient(client -> Sharing.isSharing()), "/tunnel stop didn't stop sharing");
			List<String> after = whitelist(world);
			check(!containsIgnoreCase(after, "Notch"), "/tunnel remove didn't remove Notch: " + after);
			check(!whitelistOn(world), "/tunnel who anyone didn't turn the whitelist off");

			// Once stopped, the same address shows the offline screen.
			context.waitTicks(10);
			String offline = pingThroughRelay(address);
			check(offline.contains(OFFLINE_TEXT), "Expected the offline screen after stopping: " + offline);
			System.out.println("[gametest] all checks passed");
		}
	}

	// Fails unless the game is set to use a relay on this machine, and it's running. Never Falcon's.
	private static void checkLocalRelay(ClientGameTestContext context) {
		String relay = context.computeOnClient(client -> Sharing.relayUrl());
		check(relay.startsWith("ws://127.0.0.1"), "The test must use a relay on this machine, not " + relay);

		int controlPort = URI.create(relay).getPort();
		try (Socket probe = new Socket(InetAddress.getLoopbackAddress(), controlPort)) {
			probe.getOutputStream();
		} catch (IOException e) {
			throw new AssertionError("No relay on this machine. In the relay repo, run "
					+ "PUBLIC_PORT=35565 DATA_PORT=35566 CONTROL_PORT=38443 npm run local", e);
		}
	}

	private static List<String> whitelist(TestSingleplayerContext world) {
		return world.getServer().computeOnServer(server -> List.of(server.getPlayerList().getWhiteListNames()));
	}

	private static boolean whitelistOn(TestSingleplayerContext world) {
		return world.getServer().computeOnServer(Allowed::isOn);
	}

	private static boolean containsIgnoreCase(List<String> names, String name) {
		return names.stream().anyMatch(listed -> listed.equalsIgnoreCase(name));
	}

	private static void check(boolean condition, String failure) {
		if (!condition) throw new AssertionError(failure);
	}

	// Sends a server list ping for address to the local relay and returns the status JSON.
	private static String pingThroughRelay(String address) {
		int port = Integer.getInteger("falcon_tunnel.test.publicPort", 25565);
		try (Socket socket = new Socket(InetAddress.getLoopbackAddress(), port)) {
			socket.setSoTimeout(5000);

			ByteArrayOutputStream handshake = new ByteArrayOutputStream();
			writeVarInt(handshake, 0); // packet id
			writeVarInt(handshake, 774); // protocol version
			byte[] host = address.getBytes(StandardCharsets.UTF_8);
			writeVarInt(handshake, host.length);
			handshake.writeBytes(host);
			handshake.write(0x63); // port 25565, big-endian
			handshake.write(0xdd);
			writeVarInt(handshake, 1); // next state: status

			socket.getOutputStream().write(frame(handshake.toByteArray()));
			socket.getOutputStream().write(frame(new byte[] {0})); // status request

			InputStream in = socket.getInputStream();
			readVarInt(in); // packet length
			readVarInt(in); // packet id
			int jsonLength = readVarInt(in);
			return new String(in.readNBytes(jsonLength), StandardCharsets.UTF_8);
		} catch (IOException e) {
			throw new AssertionError("Couldn't ping " + address + " through the relay on this machine", e);
		}
	}

	private static byte[] frame(byte[] body) {
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		writeVarInt(out, body.length);
		out.writeBytes(body);
		return out.toByteArray();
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
