package uk.co.falconhosting.tunnel.client;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.metadata.ModOrigin;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** The mods Move to Falcon offers to the server: jars in the mods folder that aren't only for the game. */
final class InstalledMods {
	// The loader the server needs, as the website names it.
	static final String LOADER = "fabric";

	private InstalledMods() {
	}

	static List<Path> jars() {
		FabricLoader loader = FabricLoader.getInstance();
		Path folder = loader.getGameDir().resolve("mods").toAbsolutePath().normalize();
		Set<Path> jars = new LinkedHashSet<>();
		for (ModContainer mod : loader.getAllMods()) {
			// Jars inside another jar come with it; the game, Java and the loader aren't in the mods folder.
			if (mod.getOrigin().getKind() != ModOrigin.Kind.PATH) continue;
			if (!mod.getMetadata().getEnvironment().matches(EnvType.SERVER)) continue;
			if (mod.getMetadata().getId().equals("falcon_tunnel")) continue;
			for (Path path : mod.getOrigin().getPaths()) {
				Path jar = path.toAbsolutePath().normalize();
				if (folder.equals(jar.getParent()) && jar.getFileName().toString().endsWith(".jar") && Files.isRegularFile(jar)) {
					jars.add(jar);
				}
			}
		}
		return new ArrayList<>(jars);
	}
}
