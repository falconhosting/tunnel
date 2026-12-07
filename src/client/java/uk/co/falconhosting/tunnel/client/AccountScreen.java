package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import uk.co.falconhosting.tunnel.client.compat.Draw;
import uk.co.falconhosting.tunnel.client.compat.Mc;
import uk.co.falconhosting.tunnel.core.TunnelAccount;

import java.util.ArrayList;
import java.util.List;

/**
 * Signs the game in to a Falcon Hosting account. There are two ways in:
 * <ul>
 *   <li>{@link #choice}: shown the first time Share World is opened in a session while signed out.
 *   Lists what signing in gives, with Sign In and Continue Signed Out. Both lead on to Share World.</li>
 *   <li>{@link #signIn}: from the Sign In button on Share World. Sign In or Back.</li>
 * </ul>
 * Sign-in works like signing in on a TV: the website gives a code and a page, the page opens in the
 * browser, and this screen polls until the player confirms there. No password goes through the game.
 */
public final class AccountScreen extends TunnelScreen {
	private enum Step { IDLE, STARTING, WAITING, DECLINED, EXPIRED, FAILED }

	private static final int TICKS_PER_SECOND = 20;
	private static final int MAX_TEXT_WIDTH = 320;
	// The space under the text before the buttons: room for the code while waiting, a small gap otherwise.
	private static final int CODE_SPACE = 44;
	private static final int TEXT_GAP = 12;

	private record Line(FormattedCharSequence text, int colour) {
	}

	// Where to go after signing in or continuing signed out, or null to go back to parent.
	private final Screen next;
	private final List<Line> lines = new ArrayList<>();

	private volatile Step step = Step.IDLE;
	private volatile TunnelAccount.Started started;
	private volatile Component error;
	// The step the widgets were built for.
	private Step shownStep;
	private boolean polling;
	private int ticksUntilPoll;
	private int top;

	private AccountScreen(Screen parent, Screen next) {
		super(Component.translatable("falcon_tunnel.screen.title"), parent);
		this.next = next;
	}

	// Returns the screen for the pause menu: sign in or carry on without, then Share World.
	public static AccountScreen choice(Screen pauseMenu) {
		return new AccountScreen(pauseMenu, new ShareScreen(pauseMenu));
	}

	// Returns the screen for Share World's Sign In button. Goes back to Share World either way.
	public static AccountScreen signIn(Screen shareScreen) {
		return new AccountScreen(shareScreen, null);
	}

	@Override
	protected void init() {
		shownStep = step;
		lines.clear();
		int x = (width - COLUMN_WIDTH) / 2;
		int textWidth = Math.min(MAX_TEXT_WIDTH, width - 40);
		top = Math.max(height / 6, 32);

		switch (shownStep) {
			case IDLE -> {
				addText(Component.translatable("falcon_tunnel.account.intro"), textWidth, WHITE);
				addText(Component.translatable("falcon_tunnel.account.benefit.keep"), textWidth, GREY);
				addText(Component.translatable("falcon_tunnel.account.benefit.panel"), textWidth, GREY);
				addText(Component.translatable("falcon_tunnel.account.benefit.discord"), textWidth, GREY);
				lines.add(new Line(FormattedCharSequence.EMPTY, 0));
				String key = next != null ? "falcon_tunnel.account.optional" : "falcon_tunnel.account.optional_back";
				addText(Component.translatable(key), textWidth, GREY);
			}
			case STARTING -> addText(Component.translatable("falcon_tunnel.account.starting"), textWidth, GREY);
			case WAITING -> addText(Component.translatable("falcon_tunnel.account.waiting"), textWidth, GREY);
			case DECLINED -> addText(Component.translatable("falcon_tunnel.account.declined"), textWidth, GREY);
			case EXPIRED -> addText(Component.translatable("falcon_tunnel.account.expired"), textWidth, GREY);
			case FAILED -> addText(error, textWidth, RED);
		}

		// While waiting, the code is drawn between the text and the buttons.
		int y = top + lines.size() * LINE + (shownStep == Step.WAITING ? CODE_SPACE : TEXT_GAP);

		if (shownStep == Step.WAITING) {
			addRenderableWidget(Button.builder(Component.translatable("falcon_tunnel.account.open_again"), button -> openBrowser())
					.bounds(x, y, COLUMN_WIDTH, BUTTON_HEIGHT)
					.build());
			addRenderableWidget(Button.builder(CommonComponents.GUI_CANCEL, button -> {
				step = Step.IDLE;
				rebuildWidgets();
			}).bounds(x, y + ROW, COLUMN_WIDTH, BUTTON_HEIGHT).build());
			return;
		}

		if (shownStep != Step.STARTING) {
			addRenderableWidget(new BlueButton(x, y, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.account.sign_in"), button -> {
				startSignIn();
				rebuildWidgets();
			}));
		}
		Component leaveLabel = next != null
				? Component.translatable("falcon_tunnel.account.continue_signed_out")
				: CommonComponents.GUI_BACK;
		addRenderableWidget(Button.builder(leaveLabel, button -> leave()).bounds(x, y + ROW, COLUMN_WIDTH, BUTTON_HEIGHT).build());
	}

	private void addText(Component text, int width, int colour) {
		for (FormattedCharSequence line : font.split(text, width)) {
			lines.add(new Line(line, colour));
		}
	}

	private void startSignIn() {
		step = Step.STARTING;
		Account.startSignIn().whenComplete((result, failure) -> Minecraft.getInstance().execute(() -> {
			if (step != Step.STARTING) return;

			if (failure == null) {
				started = result;
				step = Step.WAITING;
				ticksUntilPoll = result.intervalSeconds() * TICKS_PER_SECOND;
				openBrowser();
				return;
			}

			Throwable cause = Futures.cause(failure);
			error = cause instanceof TunnelAccount.AccountException e
					? Component.literal(e.getMessage())
					: Component.translatable("falcon_tunnel.account.unreachable");
			step = Step.FAILED;
		}));
	}

	private void openBrowser() {
		TunnelAccount.Started current = started;
		if (current != null) {
			Mc.openLink(current.url());
		}
	}

	// Goes on to Share World, or back to it.
	private void leave() {
		Account.markAsked();
		Mc.setScreen(next != null ? next : parent);
	}

	@Override
	public void tick() {
		if (step != shownStep) {
			rebuildWidgets();
		}
		if (step != Step.WAITING || polling || --ticksUntilPoll > 0) return;

		TunnelAccount.Started current = started;
		ticksUntilPoll = current.intervalSeconds() * TICKS_PER_SECOND;
		polling = true;
		Account.poll(current.deviceCode()).whenComplete((poll, failure) -> Minecraft.getInstance().execute(() -> {
			polling = false;
			if (failure != null || step != Step.WAITING) return;

			switch (poll.status()) {
				case APPROVED -> {
					Account.onSignedIn(poll.token(), poll.name());
					Chat.say(Component.translatable("falcon_tunnel.chat.signed_in", poll.name()));
					leave();
				}
				case DENIED -> step = Step.DECLINED;
				case EXPIRED, UNKNOWN -> step = Step.EXPIRED;
				case PENDING -> {
					// Keep waiting.
				}
			}
		}));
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

		if (shownStep == Step.WAITING && started != null) {
			draw.centered(font, Component.translatable("falcon_tunnel.account.code"), centerX, y + 4, GREY);
			draw.centeredScaled(font, started.userCode(), centerX, y + 18, 2f, AQUA);
		}
	}
}
