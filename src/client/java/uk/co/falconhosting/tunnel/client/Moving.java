package uk.co.falconhosting.tunnel.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.client.compat.Mc;
import uk.co.falconhosting.tunnel.core.TunnelAccount;
import uk.co.falconhosting.tunnel.core.WorldMoves;
import uk.co.falconhosting.tunnel.core.WorldZip;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Move to Falcon: puts the open singleplayer world on one of the player's Falcon servers. The website
 * does the choosing (the page opened in the browser) and the installing; this packs the world, finds
 * the mods, sends the world when the server's ready and follows it until it's in.
 *
 * <p>It all runs on one worker thread. Screens read {@link #view()}, which is replaced, never changed.
 */
public final class Moving {

	public enum State { IDLE, STARTING, CHOOSING, WAITING, SENDING, INSTALLING, DONE, FAILED }

	/**
	 * What the Move to Falcon screen shows. packed and sent count bytes out of size (the world's size
	 * until it's packed, then the zip's). panelUrl is the server's page once there is one.
	 */
	public record View(State state, String world, String server, String url, String panelUrl, long packed, long sent, long size, boolean packing, Component message, List<String> notes) {
		static final View IDLE = new View(State.IDLE, null, null, null, null, 0, 0, 0, false, null, List.of());

		View with(State state) {
			return new View(state, world, server, url, panelUrl, packed, sent, size, packing, message, notes);
		}
	}

	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel");
	private static final long POLL_MS = 3_000;
	private static final long INSTALL_WAIT_MS = 30 * 60_000;

	private static volatile View view = View.IDLE;
	private static volatile Thread worker;
	// The move on the website, and the packed world, kept for Try Again.
	private static volatile String moveId;
	private static volatile Path zip;

	private Moving() {
	}

	public static View view() {
		return view;
	}

	public static boolean busy() {
		Thread running = worker;
		return running != null && running.isAlive();
	}

	// Starts moving the open world. The caller checks there is one and that the game is signed in.
	static void start() {
		IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
		if (server == null || busy()) return;
		String world = server.getWorldData().getLevelName();
		Path folder = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
		discard();
		view = new View(State.STARTING, world, null, null, null, 0, 0, 0, true, null, List.of());
		run(() -> fromStart(server, world, folder));
	}

	// After a failure: sends the packed world again if it's still there, otherwise starts over.
	static void retry() {
		if (busy()) return;
		String id = moveId;
		Path packed = zip;
		if (id == null || packed == null || !Files.exists(packed)) {
			start();
			return;
		}
		view = new View(State.WAITING, view.world(), view.server(), view.url(), view.panelUrl(), 0, 0, 0, false, null, List.of());
		run(() -> sendAndFollow(id, packed, true));
	}

	// Stops where it is. A world that's already being installed carries on there.
	static void cancel() {
		Thread running = worker;
		if (running != null) running.interrupt();
		discard();
		view = View.IDLE;
	}

	// Back to the start once the screen showing a finished move closes.
	static void dismiss() {
		if (!busy() && (view.state() == State.DONE || view.state() == State.FAILED)) {
			if (view.state() == State.DONE) discard();
			view = View.IDLE;
		}
	}

	private static void run(Runnable job) {
		Thread thread = new Thread(() -> {
			try {
				job.run();
			} catch (Cancelled e) {
				view = View.IDLE;
			} catch (TunnelAccount.SignedOutException e) {
				Minecraft.getInstance().execute(Account::forget);
				fail(Component.translatable("falcon_tunnel.chat.signed_out"));
			} catch (WorldMoves.MoveException e) {
				// A request cut short by Cancel.
				if (Thread.currentThread().isInterrupted()) {
					view = View.IDLE;
					return;
				}
				fail(Component.literal(e.getMessage()));
			} catch (Exception e) {
				LOG.warn("Move to Falcon failed", e);
				fail(Component.translatable("falcon_tunnel.move.error.unknown"));
			}
		}, "Falcon Tunnel move");
		thread.setDaemon(true);
		worker = thread;
		thread.start();
	}

	private static void fromStart(IntegratedServer server, String world, Path folder) {
		String website = Settings.config().websiteUrl();
		String token = Settings.account();
		List<WorldMoves.Mod> mods = new ArrayList<>();
		for (Path jar : InstalledMods.jars()) {
			try {
				mods.add(new WorldMoves.Mod(jar.getFileName().toString(), WorldZip.sha512(jar)));
			} catch (IOException e) {
				LOG.warn("Couldn't read {}: {}", jar, e.toString());
			}
		}
		WorldMoves.Status started = WorldMoves.start(website, token, world, Mc.gameVersion(), InstalledMods.loader(), mods);
		moveId = started.id();
		view = new View(State.CHOOSING, world, null, started.url(), null, 0, 0, 0, true, null, List.of());
		Minecraft.getInstance().execute(() -> Mc.openLink(started.url()));

		Path packed = pack(server, folder);
		zip = packed;
		view = new View(State.CHOOSING, world, view.server(), view.url(), view.panelUrl(), view.size(), 0, sizeOf(packed), false, null, List.of());
		sendAndFollow(started.id(), packed, false);
	}

	// Saves the world, then zips it with saving paused so no file changes under the zip.
	private static Path pack(IntegratedServer server, Path folder) {
		onServer(server, () -> {
			Mc.saveNow(server);
			Mc.setAutosave(server, false);
		});
		try {
			Path out = Files.createDirectories(Minecraft.getInstance().gameDirectory.toPath().resolve("falcon-tunnel")).resolve("move-" + moveId + ".zip");
			long total = WorldZip.size(folder);
			View at = view;
			view = new View(at.state(), at.world(), at.server(), at.url(), at.panelUrl(), 0, 0, total, true, null, List.of());
			try {
				WorldZip.zip(folder, out, "world", done -> {
					if (Thread.currentThread().isInterrupted()) throw new Cancelled();
					View now = view;
					view = new View(now.state(), now.world(), now.server(), now.url(), now.panelUrl(), done, 0, total, true, null, List.of());
				});
			} catch (IOException | RuntimeException e) {
				Files.deleteIfExists(out);
				throw e;
			}
			return out;
		} catch (IOException e) {
			LOG.warn("Couldn't pack the world", e);
			throw new WorldMoves.MoveException("pack", Component.translatable("falcon_tunnel.move.error.pack").getString());
		} finally {
			if (server.isRunning()) server.execute(() -> Mc.setAutosave(server, true));
		}
	}

	// Waits for the server to be ready, sends the world and follows the install. again: sending after a failed try.
	private static void sendAndFollow(String id, Path packed, boolean again) {
		String website = Settings.config().websiteUrl();
		String token = Settings.account();
		long size = sizeOf(packed);
		long since = System.currentTimeMillis();
		while (true) {
			WorldMoves.Status status = WorldMoves.status(website, token, id);
			show(status, size);
			switch (status.state()) {
				case "ready", "failed" -> {
					if ("failed".equals(status.state()) && !again) {
						fail(error(status.error()));
						return;
					}
					again = false;
					if (status.maxBytes() > 0 && size > status.maxBytes()) {
						fail(Component.translatable("falcon_tunnel.move.error.too_big", megabytes(size), megabytes(status.maxBytes())));
						return;
					}
					view = view.with(State.SENDING);
					WorldMoves.Status sent;
					try {
						sent = WorldMoves.upload(website, token, id, packed, status.pieceBytes(), done -> {
							View now = view;
							view = new View(State.SENDING, now.world(), now.server(), now.url(), now.panelUrl(), now.packed(), done, size, false, null, List.of());
						});
					} catch (IOException e) {
						throw new WorldMoves.MoveException("read", Component.translatable("falcon_tunnel.move.error.pack").getString());
					}
					if ("failed".equals(sent.state())) {
						fail(error(sent.error()));
						return;
					}
					view = view.with(State.INSTALLING);
					since = System.currentTimeMillis();
				}
				case "done" -> {
					finished(status);
					return;
				}
				case "expired" -> {
					fail(Component.translatable("falcon_tunnel.move.error.expired"));
					return;
				}
				default -> {
					if ("installing".equals(status.state()) && System.currentTimeMillis() - since > INSTALL_WAIT_MS) {
						fail(Component.translatable("falcon_tunnel.move.error.unknown"));
						return;
					}
				}
			}
			sleep();
		}
	}

	private static void show(WorldMoves.Status status, long size) {
		View now = view;
		State state = switch (status.state()) {
			case "choosing" -> State.CHOOSING;
			case "waiting", "ready" -> State.WAITING;
			case "uploading" -> State.SENDING;
			case "installing" -> State.INSTALLING;
			default -> now.state();
		};
		view = new View(state, now.world(), status.server(), status.url() != null ? status.url() : now.url(), status.panelUrl(), now.packed(), now.sent(), size, false, null, List.of());
	}

	private static void finished(WorldMoves.Status status) {
		View now = view;
		view = new View(State.DONE, now.world(), status.server(), now.url(), status.panelUrl(), now.packed(), now.size(), now.size(), false, null, status.notes());
		discard();
		Component line = Component.translatable("falcon_tunnel.move.chat.done", now.world(), status.server());
		Chat.say(status.panelUrl() == null ? line : Component.empty().append(line).append(" ").append(Chat.link(status.panelUrl())));
	}

	private static void fail(Component message) {
		View now = view;
		view = new View(State.FAILED, now.world(), now.server(), now.url(), now.panelUrl(), now.packed(), now.sent(), now.size(), false, message, List.of());
		Chat.say(Component.translatable("falcon_tunnel.move.chat.failed").append(" ").append(message.copy().withStyle(ChatFormatting.RED)));
	}

	// Deletes the packed world, which is only needed until it's on the server.
	private static void discard() {
		Path packed = zip;
		zip = null;
		if (packed != null) {
			try {
				Files.deleteIfExists(packed);
			} catch (IOException e) {
				LOG.warn("Couldn't delete {}: {}", packed, e.toString());
			}
		}
	}

	private static void onServer(IntegratedServer server, Runnable task) {
		CompletableFuture<Void> done = new CompletableFuture<>();
		server.execute(() -> {
			try {
				task.run();
				done.complete(null);
			} catch (RuntimeException e) {
				done.completeExceptionally(e);
			}
		});
		try {
			done.get(2, TimeUnit.MINUTES);
		} catch (InterruptedException e) {
			throw new Cancelled();
		} catch (Exception e) {
			throw new WorldMoves.MoveException("save", Component.translatable("falcon_tunnel.move.error.pack").getString());
		}
	}

	private static Component error(String message) {
		return message == null ? Component.translatable("falcon_tunnel.move.error.unknown") : Component.literal(message);
	}

	private static long sizeOf(Path file) {
		try {
			return Files.size(file);
		} catch (IOException e) {
			return 0;
		}
	}

	static String megabytes(long bytes) {
		return String.valueOf(Math.max(1, Math.round(bytes / 1_000_000.0)));
	}

	private static void sleep() {
		try {
			Thread.sleep(POLL_MS);
		} catch (InterruptedException e) {
			throw new Cancelled();
		}
	}

	private static final class Cancelled extends RuntimeException {
	}
}
