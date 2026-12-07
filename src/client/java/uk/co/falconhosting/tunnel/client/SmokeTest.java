package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import uk.co.falconhosting.tunnel.client.compat.Mc;
import uk.co.falconhosting.tunnel.client.platform.Platform;

//? if >=1.21.9 {
import net.minecraft.client.input.KeyEvent;
//?}

/**
 * A development-only screen check, for NeoForge and for Fabric versions older than Fabric's in-game test
 * framework (1.21.4). Run with {@code ./gradlew :<version>:runClient -Psmoke}, which sets
 * {@code -Dfalcon_tunnel.smokeTest=true}. Once the title screen is up, it opens each of the mod's
 * screens in turn, takes a screenshot of each, then quits the game. The screenshots are in the run
 * folder's screenshots folder.
 *
 * <p>With {@code -PsmokeWorld} as well, it then makes a new world, runs /tunnel, opens the pause menu,
 * checks Share World is there and clicks it, with screenshots, before quitting.
 *
 * <p>With {@code -PsmokeMove=<website>} too, it signs in with a made-up token and moves the world to the
 * stand-in website at that address with Move to Falcon, then says how it went.
 */
final class SmokeTest {
	static final boolean ENABLED = Boolean.getBoolean("falcon_tunnel.smokeTest");
	private static final boolean WORLD = Boolean.getBoolean("falcon_tunnel.smokeTest.world");
	private static final boolean MOVE = Boolean.getBoolean("falcon_tunnel.smokeTest.move");
	// Ticks Move to Falcon gets to finish before the test gives up.
	private static final int MOVE_TICKS = 20 * 90;

	private static final Logger LOG = LoggerFactory.getLogger("Falcon Tunnel smoke test");
	private static final int TICKS_PER_SCREEN = 40;
	private static final int SCREENSHOT_BEFORE_END = 5;

	// Ticks since the title screen appeared, or -1 before then.
	private static int tick = -1;
	private static Screen titleScreen;
	// Ticks since the new world was open and playable, or -1 before then.
	private static int worldTick = -1;
	// Ticks since Move World was pressed, or -1 before then.
	private static int moveTick = -1;

	private SmokeTest() {
	}

	static void tick(Minecraft mc) {
		if (tick < 0) {
			// Wait for the title screen, and for the loading overlay to finish fading out over it.
			// A new game folder asks about accessibility first.
			if (Mc.screen() instanceof AccessibilityOnboardingScreen && !Mc.loading()) {
				Mc.setScreen(new TitleScreen());
			}
			if (!(Mc.screen() instanceof TitleScreen screen) || Mc.loading()) return;
			titleScreen = screen;
			tick = 0;
			LOG.info("[smoke] title screen reached");
			Platform.get().installedMods().forEach(mod -> LOG.info("[smoke] installed: {}", mod));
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
			if (WORLD) {
				openNewWorld(mc);
			} else {
				mc.stop();
			}
		} else if (WORLD && tick > TICKS_PER_SCREEN * 3) {
			tickInWorld(mc);
		}
	}

	private static void openNewWorld(Minecraft mc) {
		//? if >=1.21.9 {
		CreateWorldScreen.openFresh(mc, () -> Mc.setScreen(titleScreen));
		//?} else {
		/*CreateWorldScreen.openFresh(mc, titleScreen);
		*///?}
	}

	private static void tickInWorld(Minecraft mc) {
		Screen screen = Mc.screen();
		if (worldTick < 0) {
			if (tick == TICKS_PER_SCREEN * 4 && screen instanceof CreateWorldScreen) {
				LOG.info("[smoke] creating a world");
				press(button(screen, "selectWorld.create"));
			}
			// The pause menu opens by itself if the window isn't focused.
			if (mc.hasSingleplayerServer() && (screen == null || screen instanceof PauseScreen)) {
				worldTick = 0;
				LOG.info("[smoke] in the world");
			}
			return;
		}

		worldTick++;
		if (worldTick == TICKS_PER_SCREEN / 4) {
			// As if typed in chat. The loader runs it on the client, and it opens Share World.
			Mc.setScreen(null);
			mc.getConnection().sendCommand("tunnel");
		} else if (worldTick == TICKS_PER_SCREEN / 2) {
			LOG.info("[smoke] /tunnel opened: {}", screen == null ? "nothing" : screen.getClass().getSimpleName());
			Mc.setScreen(null);
		} else if (worldTick == TICKS_PER_SCREEN) {
			if (!(screen instanceof PauseScreen)) {
				mc.pauseGame(false);
			}
		} else if (worldTick == TICKS_PER_SCREEN * 2 - SCREENSHOT_BEFORE_END) {
			screenshot(mc, "smoke-4-pause-menu");
		} else if (worldTick == TICKS_PER_SCREEN * 2) {
			Button shareWorld = screen == null ? null : button(screen, "falcon_tunnel.button.share_world");
			LOG.info("[smoke] Share World in the pause menu: {}", shareWorld != null ? "yes" : "MISSING");
			press(shareWorld);
		} else if (worldTick == TICKS_PER_SCREEN * 3 - SCREENSHOT_BEFORE_END) {
			screenshot(mc, "smoke-5-share-world-from-pause-menu");
		} else if (worldTick == TICKS_PER_SCREEN * 3) {
			LOG.info("[smoke] Share World opened: {}", screen == null ? "none" : screen.getClass().getSimpleName());
			if (!MOVE) {
				mc.stop();
				return;
			}
			Settings.signIn("smoke-token-0123456789", "Smoke");
			Mc.setScreen(new ShareScreen(null));
		} else if (MOVE && worldTick == TICKS_PER_SCREEN * 4) {
			Button move = screen == null ? null : button(screen, "falcon_tunnel.button.move");
			LOG.info("[smoke] Move to Falcon in Share World: {}", move != null && move.active ? "yes" : "MISSING");
			press(move);
		} else if (MOVE && worldTick == TICKS_PER_SCREEN * 5 - SCREENSHOT_BEFORE_END) {
			screenshot(mc, "smoke-6-move");
		} else if (MOVE && worldTick == TICKS_PER_SCREEN * 5) {
			press(screen == null ? null : button(screen, "falcon_tunnel.move.button.start"));
			moveTick = 0;
		} else if (moveTick >= 0) {
			tickMove(mc, screen);
		}
	}

	private static void tickMove(Minecraft mc, Screen screen) {
		moveTick++;
		Moving.State state = Moving.view().state();
		// The game asks before opening the website in the browser; carry on in the game instead.
		if (!(screen instanceof MoveScreen) && state != Moving.State.STARTING) {
			Mc.setScreen(new MoveScreen(null));
		}
		boolean finished = state == Moving.State.DONE || state == Moving.State.FAILED;
		if (finished || moveTick >= MOVE_TICKS) {
			if (moveTick < MOVE_TICKS && moveTick % 10 != 0) return;
			screenshot(mc, "smoke-7-move-" + state.name().toLowerCase());
			Moving.View view = Moving.view();
			LOG.info("[smoke] move: {}{}", state, view.message() == null ? "" : " (" + view.message().getString() + ")");
			view.notes().forEach(note -> LOG.info("[smoke] move note: {}", note));
			Settings.signOut();
			moveTick = -2;
			mc.stop();
		}
	}

	// Returns the screen's button with this translation key, or null.
	private static Button button(Screen screen, String key) {
		for (GuiEventListener child : screen.children()) {
			if (child instanceof Button button && button.getMessage().getContents() instanceof TranslatableContents text
					&& text.getKey().equals(key)) {
				return button;
			}
		}
		return null;
	}

	private static void press(Button button) {
		if (button == null) return;
		//? if >=1.21.9 {
		// As if Enter were pressed on it.
		button.onPress(new KeyEvent(257, 0, 0));
		//?} else {
		/*button.onPress();
		*///?}
	}

	// Saves a screenshot to the game's screenshots folder.
	private static void screenshot(Minecraft mc, String name) {
		//? if >=26.2 {
		/*Screenshot.grab(mc.gameDirectory, name + ".png", mc.gameRenderer.mainRenderTarget(), 1,
				message -> LOG.info("[smoke] {}", message.getString()));
		*///?} else if >=1.21.6 {
		Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(), 1,
				message -> LOG.info("[smoke] {}", message.getString()));
		//?} else {
		/*Screenshot.grab(mc.gameDirectory, name + ".png", mc.getMainRenderTarget(),
				message -> LOG.info("[smoke] {}", message.getString()));
		*///?}
	}
}
