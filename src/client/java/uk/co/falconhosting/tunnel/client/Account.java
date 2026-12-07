package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.core.TunnelAccount;

import java.util.concurrent.CompletableFuture;

/**
 * The game's sign-in to a Falcon Hosting account. While signed in, shared worlds go on the account
 * (see {@link Sharing}); keeping addresses and the Discord bot are on the website's Shared worlds page.
 */
public final class Account {
	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");
	private static final long CHECK_INTERVAL_MS = 5 * 60_000;

	// Share World asks whether to sign in once per game session.
	private static boolean askedToSignIn;
	private static volatile long checkedAt;

	private Account() {
	}

	public static boolean signedIn() {
		return !Settings.account().isEmpty();
	}

	public static String name() {
		return Settings.accountName();
	}

	static boolean shouldAskToSignIn() {
		return !signedIn() && !askedToSignIn;
	}

	static void markAsked() {
		askedToSignIn = true;
	}

	// Returns the website's Shared worlds page, where a signed-in game's worlds are managed.
	static String sharedWorldsUrl() {
		return Settings.config().websiteUrl() + "/billing/tunnels";
	}

	static CompletableFuture<TunnelAccount.Started> startSignIn() {
		return TunnelAccount.startSignIn(Settings.config().websiteUrl(), Minecraft.getInstance().getUser().getName());
	}

	static CompletableFuture<TunnelAccount.Poll> poll(String deviceCode) {
		return TunnelAccount.poll(Settings.config().websiteUrl(), deviceCode);
	}

	// Saves the sign-in once it's confirmed in the browser. Worlds shared from now on go on the account.
	static synchronized void onSignedIn(String token, String name) {
		Settings.signIn(token, name);
		checkedAt = System.currentTimeMillis();
		LOG.info("Signed in to Falcon Hosting as {}", name);
	}

	// Signs out here and on the website. A world that's already shared stays shared until stopped.
	static synchronized void signOut() {
		String token = Settings.account();
		Settings.signOut();
		if (token.isEmpty()) return;
		TunnelAccount.signOut(Settings.config().websiteUrl(), token).exceptionally(e -> {
			LOG.warn("Couldn't sign out on the website: {}", Futures.cause(e).toString());
			return null;
		});
	}

	// The website ended the sign-in (signed out there, or the account was suspended).
	static void forget() {
		Settings.signOut();
	}

	// Checks with the website that the game is still signed in, and updates the name. At most every few minutes.
	static void check() {
		String token = Settings.account();
		long now = System.currentTimeMillis();
		if (token.isEmpty() || now - checkedAt < CHECK_INTERVAL_MS) return;
		checkedAt = now;

		TunnelAccount.whoAmI(Settings.config().websiteUrl(), token).whenComplete((name, failure) -> Minecraft.getInstance().execute(() -> {
			// Signed out (or in again) while we were asking: this answer is stale.
			if (!token.equals(Settings.account())) return;

			if (name != null && !name.equals(Settings.accountName())) {
				Settings.setAccountName(name);
			} else if (Futures.cause(failure) instanceof TunnelAccount.SignedOutException) {
				forget();
			}
		}));
	}
}
