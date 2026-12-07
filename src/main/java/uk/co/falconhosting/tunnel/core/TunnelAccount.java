package uk.co.falconhosting.tunnel.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

/**
 * Talks to the website's game API (/api/tunnel/game/...) to sign the game in to a Falcon account and
 * share worlds on it.
 *
 * <p>Sign-in uses a device code: the website gives the game a code and a URL, the player confirms in
 * their browser while the game polls, and the game then gets a token to keep. When signed in, the game
 * asks the website for each world's address and relay token before connecting.
 */
public final class TunnelAccount {

	public record Started(String userCode, String deviceCode, String url, int expiresInSeconds, int intervalSeconds) {
	}

	public enum Status { PENDING, APPROVED, DENIED, EXPIRED, UNKNOWN }

	// token and name are only set when approved.
	public record Poll(Status status, String token, String name) {
	}

	public record Shared(String token, String hostname, boolean kept) {
	}

	// The sign-in has ended, e.g. signed out on the website or the account was suspended.
	public static final class SignedOutException extends RuntimeException {
		SignedOutException() {
			super("Signed out");
		}
	}

	// The website refused the request or couldn't be reached.
	public static final class AccountException extends RuntimeException {
		public final String reason;

		AccountException(String reason, String message) {
			super(message);
			this.reason = reason;
		}
	}

	private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();

	private TunnelAccount() {
	}

	public static CompletableFuture<Started> startSignIn(String website, String minecraftName) {
		JsonObject body = new JsonObject();
		if (minecraftName != null) {
			body.addProperty("minecraftName", minecraftName);
		}
		return send(website + "/api/tunnel/game/login", body, null).thenApply(res -> {
			JsonObject json = parse(res.body());
			if (res.statusCode() != 200 || json == null) throw refused(json, res.statusCode());
			String url = json.get("url").getAsString();
			// The page to confirm on is opened in the browser: only ever one on the website itself.
			if (!sameOrigin(url, website)) throw new AccountException("bad_url", "Couldn't reach Falcon Hosting. Try again.");
			return new Started(
					json.get("userCode").getAsString(),
					json.get("deviceCode").getAsString(),
					url,
					json.has("expiresIn") ? json.get("expiresIn").getAsInt() : 900,
					json.has("interval") ? Math.max(1, json.get("interval").getAsInt()) : 3);
		});
	}

	public static CompletableFuture<Poll> poll(String website, String deviceCode) {
		JsonObject body = new JsonObject();
		body.addProperty("deviceCode", deviceCode);
		return send(website + "/api/tunnel/game/login/poll", body, null).thenApply(res -> {
			JsonObject json = parse(res.body());
			if (res.statusCode() != 200 || json == null || !json.has("status")) {
				return new Poll(Status.PENDING, null, null);
			}
			return switch (json.get("status").getAsString()) {
				case "approved" -> {
					String name = json.has("name") ? json.get("name").getAsString() : "";
					yield new Poll(Status.APPROVED, json.get("token").getAsString(), name);
				}
				case "denied" -> new Poll(Status.DENIED, null, null);
				case "expired" -> new Poll(Status.EXPIRED, null, null);
				case "unknown" -> new Poll(Status.UNKNOWN, null, null);
				default -> new Poll(Status.PENDING, null, null);
			};
		});
	}

	// Returns the account's name. Fails with SignedOutException if the sign-in has ended.
	public static CompletableFuture<String> whoAmI(String website, String token) {
		return send(website + "/api/tunnel/game/me", null, token).thenApply(res -> {
			if (res.statusCode() == 401) throw new SignedOutException();
			JsonObject json = parse(res.body());
			if (res.statusCode() != 200 || json == null || !json.has("name")) throw refused(json, res.statusCode());
			return json.get("name").getAsString();
		});
	}

	// Shares a world on the account and gets its address.
	public static CompletableFuture<Shared> share(String website, String token, String worldKey, String worldName) {
		JsonObject body = new JsonObject();
		body.addProperty("worldKey", worldKey);
		if (worldName != null) {
			body.addProperty("worldName", worldName);
		}
		return send(website + "/api/tunnel/game/share", body, token).thenApply(res -> {
			if (res.statusCode() == 401) throw new SignedOutException();
			JsonObject json = parse(res.body());
			if (res.statusCode() != 200 || json == null) throw refused(json, res.statusCode());
			boolean kept = json.has("kept") && json.get("kept").getAsBoolean();
			return new Shared(json.get("token").getAsString(), json.get("hostname").getAsString(), kept);
		});
	}

	// Ends the sign-in on the website. The caller forgets the token whatever the result.
	public static CompletableFuture<Void> signOut(String website, String token) {
		return send(website + "/api/tunnel/game/logout", new JsonObject(), token).thenApply(res -> null);
	}

	// Returns true if url is on the website's scheme, host and port.
	static boolean sameOrigin(String url, String website) {
		try {
			URI a = URI.create(url);
			URI b = URI.create(website);
			return a.getScheme() != null && a.getScheme().equals(b.getScheme())
					&& a.getHost() != null && a.getHost().equalsIgnoreCase(b.getHost())
					&& a.getPort() == b.getPort();
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	private static AccountException refused(JsonObject json, int httpStatus) {
		String reason = json != null && json.has("error") ? json.get("error").getAsString() : "http_" + httpStatus;
		String message = switch (reason) {
			case "disabled" -> "This world's address has been disabled.";
			case "slow_down" -> "Too many tries. Wait a few minutes.";
			default -> "Couldn't reach Falcon Hosting. Try again.";
		};
		return new AccountException(reason, message);
	}

	// POSTs body as JSON, or GETs if it's null. Sends token as a bearer token if given.
	private static CompletableFuture<HttpResponse<String>> send(String url, JsonObject body, String token) {
		HttpRequest request;
		try {
			HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(15));
			if (token != null) {
				builder.header("Authorization", "Bearer " + token);
			}
			if (body != null) {
				builder.header("Content-Type", "application/json")
						.POST(HttpRequest.BodyPublishers.ofString(body.toString()));
			} else {
				builder.GET();
			}
			request = builder.build();
		} catch (IllegalArgumentException e) {
			return CompletableFuture.failedFuture(new AccountException("bad_url", "The website address isn't valid."));
		}
		return HTTP.sendAsync(request, HttpResponse.BodyHandlers.ofString());
	}

	private static JsonObject parse(String body) {
		try {
			return JsonParser.parseString(body).getAsJsonObject();
		} catch (RuntimeException e) {
			return null;
		}
	}
}
