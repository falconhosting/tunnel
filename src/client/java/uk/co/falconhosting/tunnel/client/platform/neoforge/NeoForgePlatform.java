package uk.co.falconhosting.tunnel.client.platform.neoforge;

import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.server.MinecraftServer;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforgespi.language.IModInfo;
import uk.co.falconhosting.tunnel.client.FalconTunnelClient;
import uk.co.falconhosting.tunnel.client.platform.Platform;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

// NeoForge 20.5 split TickEvent into one event per side, and @Mod got dist.
//? if >=1.20.5 {
import net.neoforged.fml.loading.modscan.ModAnnotation;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforgespi.language.ModFileScanData;
//?} else {
/*import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.event.TickEvent;
*///?}

// The mod on NeoForge. NeoForge starts the mod by creating this, on the client only.
//? if >=1.20.5 {
@Mod(value = "falcon_tunnel", dist = Dist.CLIENT)
//?} else {
/*@Mod("falcon_tunnel")
*///?}
public final class NeoForgePlatform extends Platform {
	// Mods that need these on the client side only are client-only mods.
	private static final Set<String> GAME_AND_LOADER = Set.of("minecraft", "neoforge");

	public NeoForgePlatform() {
		//? if <1.20.5 {
		/*if (FMLEnvironment.dist != Dist.CLIENT) return;
		*///?}
		set(this);
		FalconTunnelClient.init();
	}

	@Override
	public String loader() {
		return "neoforge";
	}

	@Override
	public Path configDir() {
		return FMLPaths.CONFIGDIR.get();
	}

	@Override
	public Path gameDir() {
		return FMLPaths.GAMEDIR.get();
	}

	@Override
	public void afterScreenInit(BiConsumer<Screen, ScreenWidgets> handler) {
		NeoForge.EVENT_BUS.addListener(ScreenEvent.Init.Post.class, event -> handler.accept(event.getScreen(), new ScreenWidgets() {
			@Override
			public List<AbstractWidget> list() {
				List<AbstractWidget> widgets = new ArrayList<>();
				event.getListenersList().forEach(listener -> {
					if (listener instanceof AbstractWidget widget) {
						widgets.add(widget);
					}
				});
				return widgets;
			}

			@Override
			public void add(AbstractWidget widget) {
				event.addListener(widget);
			}

			@Override
			public void remove(AbstractWidget widget) {
				event.removeListener(widget);
			}
		}));
	}

	@Override
	public void onClientTick(Runnable handler) {
		//? if >=1.20.5 {
		NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, event -> handler.run());
		//?} else {
		/*NeoForge.EVENT_BUS.addListener(TickEvent.ClientTickEvent.class, event -> {
			if (event.phase == TickEvent.Phase.END) handler.run();
		});
		*///?}
	}

	@Override
	public void onServerTick(Consumer<MinecraftServer> handler) {
		//? if >=1.20.5 {
		NeoForge.EVENT_BUS.addListener(ServerTickEvent.Post.class, event -> handler.accept(event.getServer()));
		//?} else {
		/*NeoForge.EVENT_BUS.addListener(TickEvent.ServerTickEvent.class, event -> {
			if (event.phase == TickEvent.Phase.END) handler.accept(event.getServer());
		});
		*///?}
	}

	@Override
	public void onServerStopping(Consumer<MinecraftServer> handler) {
		NeoForge.EVENT_BUS.addListener(ServerStoppingEvent.class, event -> handler.accept(event.getServer()));
	}

	@Override
	public void registerClientCommand(ClientCommand command) {
		NeoForge.EVENT_BUS.addListener(RegisterClientCommandsEvent.class, event -> event.getDispatcher().register(command.build()));
	}

	@Override
	public List<InstalledMod> installedMods() {
		Path modsDir = FMLPaths.MODSDIR.get().toAbsolutePath().normalize();
		List<InstalledMod> mods = new ArrayList<>();
		for (IModInfo mod : ModList.get().getMods()) {
			// Mods nested in another mod's jar are read from inside it; Minecraft and NeoForge aren't in the mods folder.
			Path path = mod.getOwningFile().getFile().getFilePath();
			if (!isJarIn(path, modsDir)) continue;
			mods.add(new InstalledMod(path, mod.getModId(), mod.getVersion().toString(), clientOnly(mod)));
		}
		return mods;
	}

	// NeoForge has no single setting for this, so it goes by the ways client-only mods say so.
	private static boolean clientOnly(IModInfo mod) {
		for (IModInfo.ModVersion dependency : mod.getDependencies()) {
			if (GAME_AND_LOADER.contains(dependency.getModId()) && dependency.getSide() == IModInfo.DependencySide.CLIENT) {
				return true;
			}
		}
		//? if >=1.20.5 {
		return onlyClientEntryPoints(mod);
		//?} else {
		/*return "IGNORE_ALL_VERSION".equals(mod.getConfig().getConfigElement("displayTest").orElse(null));
		*///?}
	}

	//? if >=1.20.5 {
	// Returns true when every @Mod class of the mod is for the client only (dist = Dist.CLIENT).
	private static boolean onlyClientEntryPoints(IModInfo mod) {
		ModFileScanData scan = mod.getOwningFile().getFile().getScanResult();
		if (scan == null) return false;
		boolean found = false;
		for (ModFileScanData.AnnotationData annotation : scan.getAnnotations()) {
			if (!annotation.annotationType().getClassName().equals(Mod.class.getName())
					|| !mod.getModId().equals(annotation.annotationData().get("value"))) {
				continue;
			}
			// No dist means both sides.
			if (!(annotation.annotationData().get("dist") instanceof List<?> dists) || dists.isEmpty()) return false;
			for (Object dist : dists) {
				if (!(dist instanceof ModAnnotation.EnumHolder holder) || !holder.value().equals(Dist.CLIENT.name())) return false;
			}
			found = true;
		}
		return found;
	}
	//?}

	private static boolean isJarIn(Path path, Path folder) {
		if (path.getFileSystem() != folder.getFileSystem()) return false;
		Path file = path.toAbsolutePath().normalize();
		return folder.equals(file.getParent()) && file.getFileName().toString().endsWith(".jar") && Files.isRegularFile(file);
	}
}
