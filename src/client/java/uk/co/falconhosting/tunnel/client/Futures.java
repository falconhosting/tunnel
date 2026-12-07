package uk.co.falconhosting.tunnel.client;

import java.util.concurrent.CompletionException;

final class Futures {
	private Futures() {
	}

	// Returns the real error from a failed CompletableFuture, which often wraps it in a CompletionException.
	static Throwable cause(Throwable failure) {
		if (failure instanceof CompletionException && failure.getCause() != null) {
			return failure.getCause();
		}
		return failure;
	}
}
