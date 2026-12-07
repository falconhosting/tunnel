package uk.co.falconhosting.tunnel.client;

import uk.co.falconhosting.tunnel.client.platform.Platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The mods Move to Falcon offers to the server: jars in the mods folder that aren't only for the game. */
final class InstalledMods {

	private InstalledMods() {
	}

	// The loader the server needs, as the website names it: "fabric" or "neoforge".
	static String loader() {
		return Platform.get().loader();
	}

	static List<Path> jars() {
		Set<Path> jars = new LinkedHashSet<>();
		for (Platform.InstalledMod mod : Platform.get().installedMods()) {
			if (mod.clientOnly() || mod.id().equals("falcon_tunnel")) continue;
			if (Files.isRegularFile(mod.jar())) jars.add(mod.jar());
		}
		return new ArrayList<>(jars);
	}
}
