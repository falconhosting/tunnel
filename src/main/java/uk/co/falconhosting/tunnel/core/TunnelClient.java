package uk.co.falconhosting.tunnel.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.net.http.WebSocketHandshakeException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

/**
 * The host side of a tunnel. See docs/protocol.md in the relay repo.
 *
 * <p>Keeps one control WebSocket open to the relay. When the relay says a player is joining, it opens
 * a new TCP connection to the relay and pipes it to the local server. Reconnects with backoff if the
 * control connection drops.
 */
public final class TunnelClient implements Closeable {

	// Callbacks run on the tunnel's own threads.
	public interface Listener {
		void onReady(Ready ready);

		// retrying is false when the tunnel has given up.
		void onProblem(String message, boolean retrying);
	}

	/**
	 * @param kept    whether an account keeps this address
	 * @param website the relay's website, or null if it has none
	 */
	public record Ready(String hostname, int maxPlayers, boolean kept, String website) {
	}

	static final byte[] DATA_MAGIC = "FTD1".getBytes(StandardCharsets.US_ASCII);

	private static final long MIN_BACKOFF_MS = 1_000;
	private static final long MAX_BACKOFF_MS = 60_000;
	// The relay limits joins too; this keeps a misbehaving relay from opening threads without end.
	static final int MAX_PLAYER_CONNECTIONS = 64;
	// A join's id: 16 random bytes from the relay, in hex.
	private static final Pattern JOIN_ID = Pattern.compile("[0-9a-f]{32}");

	private final URI controlUri;
	private final int localPort;
	private final Listener listener;
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
	private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(task -> {
		Thread thread = new Thread(task, "Falcon Tunnel");
		thread.setDaemon(true);
		return thread;
	});
	private final Set<Socket> sockets = ConcurrentHashMap.newKeySet();
	private final AtomicInteger playerConnections = new AtomicInteger();

	// The website's token for this world, or the one the relay gave us for this share.
	private volatile String token;
	private volatile WebSocket control;
	private volatile String dataHost;
	private volatile int dataPort;
	private volatile boolean stopped;
	private volatile boolean wasReady;
	private volatile boolean reportedRetrying;
	private volatile long backoffMs = MIN_BACKOFF_MS;

	public TunnelClient(URI controlUri, String token, int localPort, Listener listener) {
		this.controlUri = controlUri;
		this.token = token;
		this.localPort = localPort;
		this.listener = listener;
	}

	public void start() {
		scheduler.execute(this::connect);
	}

	// Closes the tunnel and every player connection going through it.
	@Override
	public void close() {
		stopped = true;
		WebSocket ws = control;
		if (ws != null) {
			ws.sendClose(WebSocket.NORMAL_CLOSURE, "World closed").exceptionally(e -> null);
		}
		for (Socket socket : sockets) {
			closeQuietly(socket);
		}
		scheduler.shutdownNow();
	}

	public boolean isStopped() {
		return stopped;
	}

	// Returns the token, or empty until the relay has issued one.
	public String token() {
		return token;
	}

	private void connect() {
		if (stopped) return;

		WebSocket.Builder builder = http.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
		// Without a token the relay hands out a random address.
		if (!token.isEmpty()) {
			builder.header("Authorization", "Bearer " + token);
		}

		builder.buildAsync(controlUri, new ControlListener()).whenComplete((ws, error) -> {
			if (error == null) {
				control = ws;
				if (stopped) {
					ws.sendClose(WebSocket.NORMAL_CLOSURE, "World closed").exceptionally(e -> null);
				}
				return;
			}
			Throwable cause = error.getCause() != null ? error.getCause() : error;
			if (cause instanceof WebSocketHandshakeException handshake) {
				onHandshakeRejected(handshake.getResponse().statusCode());
			} else {
				retry("Can't reach the Falcon Tunnel relay.");
			}
		});
	}

	private void onHandshakeRejected(int httpStatus) {
		switch (httpStatus) {
			case 401 -> giveUp("Falcon Tunnel didn't accept this game's token.");
			case 403 -> giveUp("This address has been disabled.");
			case 429 -> retryAfter("Too many tunnels from your connection. Trying again in a minute.", MAX_BACKOFF_MS);
			case 503 -> retryAfter("Falcon Tunnel is paused. Trying again in a minute.", MAX_BACKOFF_MS);
			default -> retry("The Falcon Tunnel relay answered with an error (" + httpStatus + ").");
		}
	}

	private void onControlClosed(int code) {
		control = null;
		if (stopped) return;

		switch (code) {
			// The same address was opened somewhere else (e.g. the world opened twice). Let that one have it.
			case 4001 -> giveUp("This world's address was opened from somewhere else.");
			case 4004 -> giveUp("This address has been disabled.");
			case 4005 -> retryAfter("Falcon Tunnel is paused. Trying again in a minute.", MAX_BACKOFF_MS);
			default -> retry("Lost the connection to Falcon Tunnel. Reconnecting.");
		}
	}

	private void giveUp(String message) {
		if (stopped) return;
		stopped = true;
		listener.onProblem(message, false);
		scheduler.shutdown();
	}

	private void retry(String message) {
		retryAfter(message, backoffMs);
		backoffMs = Math.min(backoffMs * 2, MAX_BACKOFF_MS);
	}

	private void retryAfter(String message, long delayMs) {
		if (stopped) return;

		// Only report the first failure of an outage, not every attempt.
		if (!reportedRetrying) {
			reportedRetrying = true;
			listener.onProblem(message, true);
		}
		try {
			scheduler.schedule(this::connect, delayMs, TimeUnit.MILLISECONDS);
		} catch (RejectedExecutionException e) {
			// close() shut the scheduler down in the meantime.
		}
	}

	private void onMessage(String text) {
		try {
			JsonObject message = JsonParser.parseString(text).getAsJsonObject();
			String type = message.has("type") ? message.get("type").getAsString() : "";
			switch (type) {
				case "ready" -> onRelayReady(message);
				case "connect" -> onPlayerJoining(message.get("id").getAsString());
				default -> {
					// Sent by a newer relay. Ignore it.
				}
			}
		} catch (RuntimeException e) {
			// Not JSON, or missing what it should have. Ignored, like a message type we don't know.
		}
	}

	private void onPlayerJoining(String id) {
		if (dataHost == null || !JOIN_ID.matcher(id).matches()) return;
		if (playerConnections.incrementAndGet() > MAX_PLAYER_CONNECTIONS) {
			playerConnections.decrementAndGet();
			refuse(id);
			return;
		}
		startDaemonThread("Falcon Tunnel player", () -> {
			try {
				openPlayer(id);
			} finally {
				playerConnections.decrementAndGet();
			}
		});
	}

	private void onRelayReady(JsonObject message) {
		JsonObject data = message.getAsJsonObject("data");
		String host = data.get("host").getAsString();
		// Players are only ever piped to the relay itself, never to another host it names.
		if (!dataHostAllowed(host, controlUri.getHost())) {
			giveUp("The Falcon Tunnel relay sent an address that isn't its own.");
			WebSocket ws = control;
			if (ws != null) {
				ws.sendClose(WebSocket.NORMAL_CLOSURE, "Wrong data host").exceptionally(e -> null);
			}
			return;
		}
		dataHost = host;
		dataPort = data.get("port").getAsInt();

		int maxPlayers = message.has("limits") ? message.getAsJsonObject("limits").get("players").getAsInt() : 0;
		boolean kept = message.has("kept") && message.get("kept").getAsBoolean();
		String website = message.has("website") ? message.get("website").getAsString() : null;

		// Keep the token the relay issued, so reconnecting gets the same address back.
		if (token.isEmpty() && message.has("token")) {
			token = message.get("token").getAsString();
		}

		backoffMs = MIN_BACKOFF_MS;
		boolean firstTime = !wasReady;
		wasReady = true;
		// Tell the listener on the first connect, and again when we're back after an outage.
		if (firstTime || reportedRetrying) {
			listener.onReady(new Ready(message.get("hostname").getAsString(), maxPlayers, kept, website));
		}
		reportedRetrying = false;
	}

	// Connects one joining player: a new connection to the relay, piped to the local server.
	private void openPlayer(String id) {
		Socket local = track(new Socket());
		try {
			local.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), localPort), 3000);
		} catch (IOException e) {
			closeQuietly(local);
			// Tell the relay straight away so the player isn't left waiting.
			refuse(id);
			return;
		}

		Socket relay = track(new Socket());
		try {
			relay.connect(new InetSocketAddress(dataHost, dataPort), 10_000);
			relay.setTcpNoDelay(true);
			local.setTcpNoDelay(true);
			OutputStream out = relay.getOutputStream();
			out.write(DATA_MAGIC);
			out.write(HexFormat.of().parseHex(id));
			out.flush();
		} catch (IOException | IllegalArgumentException e) {
			closeQuietly(local);
			closeQuietly(relay);
			return;
		}

		AtomicInteger openDirections = new AtomicInteger(2);
		startDaemonThread("Falcon Tunnel to player", () -> pipe(local, relay, openDirections));
		pipe(relay, local, openDirections);
	}

	private void refuse(String id) {
		WebSocket ws = control;
		if (ws == null) return;
		JsonObject message = new JsonObject();
		message.addProperty("type", "refuse");
		message.addProperty("id", id);
		ws.sendText(message.toString(), true).exceptionally(x -> null);
	}

	/**
	 * Returns true if players may be piped to dataHost: the relay's own host name. A relay on this machine,
	 * which only the development setting can choose, may name its LAN address for players instead.
	 */
	static boolean dataHostAllowed(String dataHost, String controlHost) {
		if (dataHost == null || controlHost == null) return false;
		return dataHost.equalsIgnoreCase(controlHost) || isLoopback(controlHost);
	}

	private static boolean isLoopback(String host) {
		String h = host.toLowerCase(Locale.ROOT);
		return h.equals("localhost") || h.equals("127.0.0.1") || h.equals("::1") || h.equals("[::1]");
	}

	/**
	 * Copies one direction of a connection. When it ends, the other side gets a half-close; once both
	 * directions are done, both sockets are closed.
	 */
	private void pipe(Socket from, Socket to, AtomicInteger openDirections) {
		// Not try-with-resources: closing a socket's stream closes the socket, and the other direction
		// may still be running.
		try {
			from.getInputStream().transferTo(to.getOutputStream());
			to.shutdownOutput();
		} catch (IOException e) {
			closeQuietly(from);
			closeQuietly(to);
		}
		if (openDirections.decrementAndGet() == 0) {
			closeQuietly(from);
			closeQuietly(to);
		}
	}

	private Socket track(Socket socket) {
		sockets.add(socket);
		return socket;
	}

	private void closeQuietly(Socket socket) {
		sockets.remove(socket);
		try {
			socket.close();
		} catch (IOException ignored) {
		}
	}

	// Plain threads rather than virtual ones, so this still runs on Java 17 (Minecraft 1.20.1).
	private static void startDaemonThread(String name, Runnable task) {
		Thread thread = new Thread(task, name);
		thread.setDaemon(true);
		thread.start();
	}

	private final class ControlListener implements WebSocket.Listener {
		private final StringBuilder buffer = new StringBuilder();

		@Override
		public void onOpen(WebSocket ws) {
			ws.request(1);
		}

		@Override
		public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
			buffer.append(data);
			if (last) {
				String message = buffer.toString();
				buffer.setLength(0);
				onMessage(message);
			}
			ws.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onPing(WebSocket ws, ByteBuffer message) {
			// The JDK sends the pong itself.
			ws.request(1);
			return null;
		}

		@Override
		public CompletionStage<?> onClose(WebSocket ws, int statusCode, String reason) {
			onControlClosed(statusCode);
			return null;
		}

		@Override
		public void onError(WebSocket ws, Throwable error) {
			onControlClosed(-1);
		}
	}
}
