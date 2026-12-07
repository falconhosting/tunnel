package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import uk.co.falconhosting.tunnel.client.compat.Draw;
import uk.co.falconhosting.tunnel.client.compat.Mc;

import java.util.ArrayList;
import java.util.List;

/**
 * Move to Falcon, from Share World: puts the open world on a Falcon server (see {@link Moving}). The
 * server is picked on the website, which opens in the browser; this screen follows the move. Going
 * back leaves it running, and chat says when it's done.
 */
public final class MoveScreen extends TunnelScreen {
	private static final int MAX_TEXT_WIDTH = 320;
	private static final int TEXT_GAP = 14;
	// The progress line sits under the text, before the buttons.
	private static final int PROGRESS_SPACE = 16;

	private record Line(FormattedCharSequence text, int colour) {
	}

	private final List<Line> lines = new ArrayList<>();
	private Moving.State shownState;
	private boolean shownSignedIn;
	private int top;
	private int progressY;

	public MoveScreen(Screen parent) {
		super(Component.translatable("falcon_tunnel.move.title"), parent);
	}

	@Override
	protected void init() {
		Moving.View move = Moving.view();
		shownState = move.state();
		shownSignedIn = Account.signedIn();
		lines.clear();
		int x = (width - COLUMN_WIDTH) / 2;
		int textWidth = Math.min(MAX_TEXT_WIDTH, width - 40);
		top = Math.max(height / 5, 32);
		String server = move.server() != null ? move.server() : Component.translatable("falcon_tunnel.move.your_server").getString();
		List<Button> buttons = new ArrayList<>();

		switch (shownState) {
			case IDLE -> {
				if (!Sharing.canShare()) {
					addText(Component.translatable("falcon_tunnel.move.no_world"), textWidth, GREY);
					break;
				}
				String world = Minecraft.getInstance().getSingleplayerServer().getWorldData().getLevelName();
				addText(Component.translatable("falcon_tunnel.move.intro", world), textWidth, WHITE);
				lines.add(new Line(FormattedCharSequence.EMPTY, 0));
				addText(Component.translatable("falcon_tunnel.move.copied"), textWidth, GREY);
				if (shownSignedIn) {
					buttons.add(new BlueButton(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.move.button.start"), button -> {
						Moving.start();
						rebuildWidgets();
					}));
				} else {
					addText(Component.translatable("falcon_tunnel.move.sign_in_first"), textWidth, GREY);
					buttons.add(new BlueButton(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.account.sign_in"),
							button -> Mc.setScreen(AccountScreen.signIn(this))));
				}
			}
			case STARTING -> addText(Component.translatable("falcon_tunnel.move.starting"), textWidth, GREY);
			case CHOOSING -> {
				addText(Component.translatable("falcon_tunnel.move.choosing", move.world()), textWidth, WHITE);
				buttons.add(link("falcon_tunnel.move.button.open_website", move.url(), x));
			}
			case WAITING -> addText(Component.translatable("falcon_tunnel.move.waiting", server), textWidth, WHITE);
			case SENDING -> addText(Component.translatable("falcon_tunnel.move.keep_open"), textWidth, GREY);
			case INSTALLING -> addText(Component.translatable("falcon_tunnel.move.installing", server), textWidth, WHITE);
			case DONE -> {
				addText(Component.translatable("falcon_tunnel.move.done", move.world(), server), textWidth, WHITE);
				for (String note : move.notes()) {
					lines.add(new Line(FormattedCharSequence.EMPTY, 0));
					addText(Component.literal(note), textWidth, GREY);
				}
				if (move.panelUrl() != null) buttons.add(blueLink("falcon_tunnel.move.button.panel", move.panelUrl(), x));
			}
			case FAILED -> {
				addText(move.message() != null ? move.message() : Component.translatable("falcon_tunnel.move.error.unknown"), textWidth, RED);
				buttons.add(new BlueButton(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.move.button.retry"), button -> {
					Moving.retry();
					rebuildWidgets();
				}));
				if (move.panelUrl() != null) buttons.add(link("falcon_tunnel.move.button.panel", move.panelUrl(), x));
				else if (move.url() != null) buttons.add(link("falcon_tunnel.move.button.open_website", move.url(), x));
			}
		}

		boolean working = Moving.busy() && shownState != Moving.State.IDLE;
		if (working && shownState != Moving.State.INSTALLING) {
			buttons.add(Button.builder(Component.translatable("falcon_tunnel.move.button.cancel"), button -> {
				Moving.cancel();
				rebuildWidgets();
			}).bounds(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT).build());
		}
		boolean finished = shownState == Moving.State.DONE || shownState == Moving.State.FAILED;
		buttons.add(Button.builder(finished ? CommonComponents.GUI_DONE : CommonComponents.GUI_BACK, button -> onClose())
				.bounds(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT).build());

		progressY = top + lines.size() * LINE + TEXT_GAP / 2;
		boolean progress = shownState == Moving.State.CHOOSING || shownState == Moving.State.SENDING;
		int y = top + lines.size() * LINE + (progress ? PROGRESS_SPACE + TEXT_GAP : TEXT_GAP);
		for (Button button : buttons) {
			button.setY(y);
			addRenderableWidget(button);
			y += ROW;
		}
	}

	private Button link(String key, String url, int x) {
		return Button.builder(Component.translatable(key), button -> Mc.openLink(url)).bounds(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT).build();
	}

	private Button blueLink(String key, String url, int x) {
		return new BlueButton(x, 0, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable(key), button -> Mc.openLink(url));
	}

	private void addText(Component text, int width, int colour) {
		for (FormattedCharSequence line : font.split(text, width)) {
			lines.add(new Line(line, colour));
		}
	}

	@Override
	public void tick() {
		if (Moving.view().state() != shownState || Account.signedIn() != shownSignedIn) {
			rebuildWidgets();
		}
	}

	@Override
	public void onClose() {
		Moving.dismiss();
		super.onClose();
	}

	@Override
	protected void drawText(Draw draw) {
		int centerX = width / 2;
		draw.centered(font, title, centerX, top - 20, WHITE);
		int y = top;
		for (Line line : lines) {
			draw.centered(font, line.text(), centerX, y, line.colour());
			y += LINE;
		}

		Moving.View move = Moving.view();
		if (shownState == Moving.State.CHOOSING) {
			Component text = move.packing()
					? Component.translatable("falcon_tunnel.move.packing", percent(move.packed(), move.size()))
					: Component.translatable("falcon_tunnel.move.packed");
			draw.centered(font, text, centerX, progressY, AQUA);
		} else if (shownState == Moving.State.SENDING) {
			String server = move.server() != null ? move.server() : Component.translatable("falcon_tunnel.move.your_server").getString();
			draw.centered(font, Component.translatable("falcon_tunnel.move.sending", server, percent(move.sent(), move.size())), centerX, progressY, AQUA);
		}
	}

	private static String percent(long done, long total) {
		return String.valueOf(total <= 0 ? 0 : Math.min(100, done * 100 / total));
	}
}
