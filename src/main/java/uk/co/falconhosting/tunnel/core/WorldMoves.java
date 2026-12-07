package uk.co.falconhosting.tunnel.core;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Move to Falcon's requests to the website (/api/tunnel/game/move): starting a move, following it,
 * and sending the world a piece at a time. Every call blocks, so run them off the game's threads.
 */
public final class WorldMoves {

	// A mod the game sends to be looked up on Modrinth.
	public record Mod(String file, String sha512) {
	}

	/**
	 * Where a move has got to. state: choosing (pick a server in the browser), waiting (it's being set
	 * up), ready (send the world), uploading, installing, done, failed or expired.
	 */
	public record Status(String id, String state, String url, String server, String panelUrl, long maxBytes, long pieceBytes, String error, List<String> notes) {
	}

	// The website refused the request or couldn't be reached. reason is its error code, or http_<status>.
	public static final class MoveException extends RuntimeException {
		public final String reason;

		public MoveException(String reason, String message) {
			super(message);
			this.reason = reason;
		}
	}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private WorldMoves() {
	}

	public static Status start(String website, String token, String world, String mcVersion, String loader, List<Mod> mods) {
		JsonObject body = new JsonObject();
		body.addProperty("world", world);
		body.addProperty("mcVersion", mcVersion);
		body.addProperty("loader", loader);
		JsonArray list = new JsonArray();
		for (Mod mod : mods) {
			JsonObject item = new JsonObject();
			item.addProperty("file", mod.file());
			item.addProperty("sha512", mod.sha512());
			list.add(item);
		}
		body.add("mods", list);
		HttpRequest request = request(website + "/api/tunnel/game/move", token, Duration.ofSeconds(30))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body.toString()))
				.build();
		return status(website, send(request), null);
	}

	public static Status status(String website, String token, String id) {
		return status(website, send(request(website + "/api/tunnel/game/move/" + id, token, Duration.ofSeconds(15)).GET().build()), id);
	}

	/**
	 * Sends the zip a piece at a time. progress gets the bytes sent so far. Returns the move once the
	 * last piece is in, when the server has started installing it.
	 */
	public static Status upload(String website, String token, String id, Path zip, long pieceBytes, LongConsumer progress) throws IOException {
		long total = Files.size(zip);
		long piece = Math.max(1, pieceBytes);
		Status status = null;
		for (long offset = 0; offset < total; offset += piece) {
			long size = Math.min(piece, total - offset);
			long start = offset;
			InputStream in = Files.newInputStream(zip);
			in.skipNBytes(start);
			InputStream counted = new FilterInputStream(in) {
				private long sent;

				@Override
				public int read(byte[] b, int off, int len) throws IOException {
					int n = super.read(b, off, (int) Math.min(len, size - sent));
					if (n > 0) {
						sent += n;
						progress.accept(start + sent);
					}
					return sent >= size && n <= 0 ? -1 : n;
				}

				@Override
				public int read() throws IOException {
					byte[] one = new byte[1];
					return read(one, 0, 1) == 1 ? one[0] & 0xff : -1;
				}
			};
			HttpRequest.BodyPublisher body = HttpRequest.BodyPublishers.fromPublisher(HttpRequest.BodyPublishers.ofInputStream(() -> counted), size);
			HttpRequest request = request(website + "/api/tunnel/game/move/" + id + "/world?offset=" + start + "&total=" + total, token, Duration.ofMinutes(15))
					.header("Content-Type", "application/octet-stream")
					.PUT(body)
					.build();
			try {
				status = status(website, send(request), id);
			} finally {
				in.close();
			}
			if ("failed".equals(status.state())) return status;
		}
		return status;
	}

	private static HttpRequest.Builder request(String url, String token, Duration timeout) {
		try {
			return HttpRequest.newBuilder(URI.create(url)).timeout(timeout).header("Authorization", "Bearer " + token);
		} catch (IllegalArgumentException e) {
			throw new MoveException("bad_url", "The website address isn't valid.");
		}
	}

	private static HttpResponse<String> send(HttpRequest request) {
		try {
			return HTTP.send(request, HttpResponse.BodyHandlers.ofString());
		} catch (IOException e) {
			throw new MoveException("unreachable", "Couldn't reach Falcon Hosting. Check your internet and try again.");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MoveException("cancelled", "Cancelled.");
		}
	}

	// Reads a move from an answer. A failed move comes back as a status with its error; anything else that isn't a move throws.
	private static Status status(String website, HttpResponse<String> res, String id) {
		JsonObject json = parse(res.body());
		if (res.statusCode() == 401) throw new TunnelAccount.SignedOutException();
		if (json == null || !json.has("status")) {
			String reason = json != null && json.has("error") ? json.get("error").getAsString() : "http_" + res.statusCode();
			throw new MoveException(reason, message(reason));
		}
		String url = text(json, "url");
		String panelUrl = text(json, "panelUrl");
		// Pages opened in the browser: only ever ones on the website itself.
		if ((url != null && !TunnelAccount.sameOrigin(url, website)) || (panelUrl != null && !TunnelAccount.sameOrigin(panelUrl, website))) {
			throw new MoveException("bad_url", message("bad_url"));
		}
		List<String> notes = new ArrayList<>();
		if (json.has("notes") && json.get("notes").isJsonArray()) {
			for (JsonElement note : json.getAsJsonArray("notes")) {
				notes.add(note.getAsString());
			}
		}
		return new Status(
				id != null ? id : text(json, "id"),
				json.get("status").getAsString(),
				url,
				text(json, "server"),
				panelUrl,
				number(json, "maxBytes"),
				number(json, "pieceBytes"),
				text(json, "error"),
				notes);
	}

	private static String message(String reason) {
		return switch (reason) {
			case "slow_down" -> "Too many tries. Wait a few minutes.";
			case "too_big" -> "Your world is too big to send from the game.";
			case "not_found" -> "That move has gone. Start again.";
			case "not_waiting", "out_of_order", "not_ready" -> "The upload got out of step. Try again.";
			default -> "Couldn't reach Falcon Hosting. Try again.";
		};
	}

	private static String text(JsonObject json, String key) {
		return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : null;
	}

	private static long number(JsonObject json, String key) {
		return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsLong() : 0;
	}

	private static JsonObject parse(String body) {
		try {
			return JsonParser.parseString(body).getAsJsonObject();
		} catch (RuntimeException e) {
			return null;
		}
	}
}
