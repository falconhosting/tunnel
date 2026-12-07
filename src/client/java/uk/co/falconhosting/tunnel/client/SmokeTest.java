package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.client.compat.Mc;

//? if <1.21.4 {
/*import net.minecraft.client.Screenshot;
*///?}

/**
 * A development-only screen check for versions older than Fabric's in-game test framework (1.20.1 and
 * 1.21.1). Run with {@code ./gradlew :<version>:runClient -Psmoke}, which sets
 * {@code -Dfalcon_tunnel.smokeTest=true}. Once the title screen is up, it opens each of the mod's
 * screens in turn, takes a screenshot of each, then quits the game.
 */
final class SmokeTest {
	static final boolean ENABLED = Boolean.getBoolean("falcon_tunnel.smokeTest");

	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel smoke test");
	private static final int TICKS_PER_SCREEN = 40;
	private static final int SCREENSHOT_BEFORE_END = 5;

	// Ticks since the title screen appeared, or -1 before then.
	private static int tick = -1;
	private static Screen titleScreen;

	private SmokeTest() {
	}

	static void tick(Minecraft mc) {
		if (tick < 0) {
			// Wait for the title screen, and for the loading overlay to finish fading out over it.
			if (!(Mc.screen() instanceof TitleScreen screen) || Mc.loading()) return;
			titleScreen = screen;
			tick = 0;
			LOG.info("[smoke] title screen reached");
		}

		tick++;
		if (tick == 1) {
			Mc.setScreen(AccountScreen.choice(titleScreen));
		} else if (tick == TICKS_PER_SCREEN - SCREENSHOT_BEFORE_END) {
			screenshot(mc, "smoke-1-sign-in-or-not");
		} else if (tick == TICKS_PER_SCREEN) {
			Mc.setScreen(new ShareScreen(titleScreen));
		} else if (tick == TICKS_PER_SCREEN * 2 - SCREENSHOT_BEFORE_END) {
			screenshot(mc, "smoke-2-share-world");
		} else if (tick == TICKS_PER_SCREEN * 2) {
			Mc.setScreen(new PlayersScreen(titleScreen));
		} else if (tick == TICKS_PER_SCREEN * 3 - SCREENSHOT_BEFORE_END) {
			screenshot(mc, "smoke-3-players");
		} else if (tick == TICKS_PER_SCREEN * 3) {
			String last = Mc.screen() == null ? "none" : Mc.screen().getClass().getSimpleName();
			LOG.info("[smoke] all screens opened and drawn: {}", last);
			mc.stop();
		}
	}

	// Saves a screenshot to the game's screenshots folder. Only needed on the versions this runs on.
	private static void screenshot(Minecraft mc, String name) {
		//? if <1.21.4 {
		/*Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(),
				message -> LOG.info("[smoke] {}", message.getString()));
		*///?}
	}
}
