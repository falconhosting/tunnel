package uk.co.falconhosting.tunnel.core;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;
import java.util.function.LongConsumer;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Packs a world folder into a zip for Move to Falcon, and hashes mod files to look them up on Modrinth. */
public final class WorldZip {
	// The game's lock on the open world (Windows won't let it be read), and the mod's own file in the save.
	private static final Set<String> LEFT_OUT = Set.of("session.lock", "falcon-tunnel.json");

	private WorldZip() {
	}

	/**
	 * Zips every file in world under a folder called root, so the zip unpacks to one world folder.
	 * Links are left out. progress gets the bytes read so far, out of {@link #size}.
	 */
	public static void zip(Path world, Path zip, String root, LongConsumer progress) throws IOException {
		List<Path> files = files(world);
		long done = 0;
		try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(zip))) {
			// Region files are compressed already: the quickest setting packs them about as small.
			out.setLevel(Deflater.BEST_SPEED);
			byte[] buffer = new byte[64 * 1024];
			for (Path file : files) {
				String name = root + "/" + world.relativize(file).toString().replace('\\', '/');
				out.putNextEntry(new ZipEntry(name));
				try (InputStream in = Files.newInputStream(file)) {
					int read;
					while ((read = in.read(buffer)) > 0) {
						out.write(buffer, 0, read);
						done += read;
						progress.accept(done);
					}
				}
				out.closeEntry();
			}
		}
	}

	// The total size of the files zip packs.
	public static long size(Path world) throws IOException {
		long total = 0;
		for (Path file : files(world)) {
			total += Files.size(file);
		}
		return total;
	}

	private static List<Path> files(Path world) throws IOException {
		List<Path> files = new ArrayList<>();
		Files.walkFileTree(world, new SimpleFileVisitor<>() {
			@Override
			public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
				boolean leftOut = file.getParent().equals(world) && LEFT_OUT.contains(file.getFileName().toString());
				if (attrs.isRegularFile() && !leftOut) {
					files.add(file);
				}
				return FileVisitResult.CONTINUE;
			}
		});
		files.sort(null);
		return files;
	}

	// Returns the file's SHA-512 in lowercase hex.
	public static String sha512(Path file) throws IOException {
		try {
			MessageDigest digest = MessageDigest.getInstance("SHA-512");
			try (InputStream in = Files.newInputStream(file)) {
				byte[] buffer = new byte[64 * 1024];
				int read;
				while ((read = in.read(buffer)) > 0) {
					digest.update(buffer, 0, read);
				}
			}
			return HexFormat.of().formatHex(digest.digest());
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}
}
