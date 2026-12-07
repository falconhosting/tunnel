package uk.co.falconhosting.tunnel.client;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import uk.co.falconhosting.tunnel.client.compat.Draw;
import uk.co.falconhosting.tunnel.client.compat.Mc;

/**
 * The Share World screen: start or stop sharing, the address, and how friends join. Opened from the
 * pause menu or with /tunnel.
 */
public final class ShareScreen extends TunnelScreen {
	// The title and the status (one or two lines) sit this far above the first row of buttons.
	private static final int TITLE_ABOVE = 56;
	private static final int STATUS_ABOVE = 34;
	// A one-line status is drawn halfway down the two-line space.
	private static final int ONE_LINE_DOWN = 6;
	// The first row's highest and preferred positions, and the space kept clear for Done below the rest.
	private static final int TOP_MIN = 48;
	private static final int TOP_PREFERRED_MIN = 76;
	private static final int DONE_SPACE = 34;
	// Start and Copy have a little more room under them than the other rows.
	private static final int FIRST_ROW_GAP = 6;

	// What the widgets were built for. tick() rebuilds them when any of these change.
	private Sharing.Status shownStatus;
	private boolean shownSharing;
	private boolean shownSignedIn;

	private int top;
	// Y of the hint under Manage on the Panel, or -1 if there's no room for it.
	private int panelHintY = -1;
	// Where the Sign In button or the signed-in name goes.
	private int accountX, accountY, accountWidth;

	public ShareScreen(Screen parent) {
		super(Component.translatable("falcon_tunnel.screen.title"), parent);
		Account.check();
	}

	@Override
	protected void init() {
		shownStatus = Sharing.status();
		shownSharing = Sharing.isSharing();
		shownSignedIn = Account.signedIn();

		int x = (width - COLUMN_WIDTH) / 2;
		int rows = shownSignedIn ? 6 : 5;
		int contentHeight = rows * ROW + FIRST_ROW_GAP;
		// Lower on a tall window; higher on a short one, so Done never covers anything.
		int preferredTop = Math.max(height / 4 + 8, TOP_PREFERRED_MIN);
		int lowestTop = height - DONE_SPACE - contentHeight;
		top = Math.max(Math.min(preferredTop, lowestTop), TOP_MIN);
		int y = top;

		addStartAndCopyButtons(x, y);
		y += ROW + FIRST_ROW_GAP;

		addRenderableWidget(Mc.cycle(ShareScreen::whoCanJoinLabel, Sharing.onlyAllowed())
				.withValues(false, true)
				.withTooltip(ShareScreen::whoCanJoinTooltip)
				.create(x, y, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.who"),
						(button, onlyAllowed) -> Sharing.setOnlyAllowed(onlyAllowed)));
		y += ROW;

		addRenderableWidget(Mc.cycle(GameType::getShortDisplayName, Sharing.gameType())
				.withValues(GameType.SURVIVAL, GameType.CREATIVE, GameType.ADVENTURE, GameType.SPECTATOR)
				.create(x, y, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.game_mode"),
						(button, mode) -> Sharing.setGameType(mode)));
		y += ROW;

		CycleButton<Boolean> cheats = CycleButton.onOffBuilder(Sharing.allowCheats())
				.create(x, y, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.cheats"),
						(button, allow) -> Sharing.setAllowCheats(allow));
		// Minecraft fixes the cheats setting when the world is first opened to others.
		if (Sharing.isPublished()) {
			cheats.active = false;
			cheats.setTooltip(Tooltip.create(Component.translatable("falcon_tunnel.cheats.fixed")));
		}
		addRenderableWidget(cheats);
		y += ROW;

		// Players and Move to Falcon share a row.
		int halfWidth = COLUMN_WIDTH / 2 - 2;
		Button players = Button.builder(Component.translatable("falcon_tunnel.button.players"),
						button -> Mc.setScreen(new PlayersScreen(this)))
				.bounds(x, y, halfWidth, BUTTON_HEIGHT)
				.build();
		players.active = Sharing.canShare();
		addRenderableWidget(players);
		Button move = Button.builder(Component.translatable("falcon_tunnel.button.move"),
						button -> Mc.setScreen(new MoveScreen(this)))
				.bounds(x + COLUMN_WIDTH / 2 + 2, y, halfWidth, BUTTON_HEIGHT)
				.build();
		move.active = Sharing.canShare() || Moving.busy();
		move.setTooltip(Tooltip.create(Component.translatable("falcon_tunnel.button.move.tooltip")));
		addRenderableWidget(move);
		y += ROW;

		panelHintY = -1;
		if (shownSignedIn) {
			addManageOnPanelButton(x, y);
			boolean roomForHint = y + ROW + LINE <= height - DONE_FROM_BOTTOM - 4;
			if (roomForHint) {
				panelHintY = y + ROW;
			}
		}

		addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
				.bounds(x, height - DONE_FROM_BOTTOM, COLUMN_WIDTH, BUTTON_HEIGHT)
				.build());

		// Bottom left, next to Done. On a narrow window, top left instead.
		int edge = 6;
		int spaceLeftOfDone = x - 2 * edge;
		boolean fitsBesideDone = spaceLeftOfDone >= 80;
		accountX = edge;
		accountY = fitsBesideDone ? height - DONE_FROM_BOTTOM : edge;
		accountWidth = fitsBesideDone ? Math.min(110, spaceLeftOfDone) : 100;
		if (!shownSignedIn) {
			addSignInButton();
		}
	}

	private void addStartAndCopyButtons(int x, int y) {
		boolean sharing = Sharing.isSharing();
		int halfWidth = COLUMN_WIDTH / 2 - 2;

		Component startLabel = Component.translatable(sharing ? "falcon_tunnel.button.stop" : "falcon_tunnel.button.start");
		Button start = Button.builder(startLabel, button -> {
			Chat.say(sharing ? Sharing.stop() : Sharing.start());
			rebuildWidgets();
		}).bounds(x, y, halfWidth, BUTTON_HEIGHT).build();
		start.active = Sharing.canShare();
		addRenderableWidget(start);

		Button copy = Button.builder(Component.translatable("falcon_tunnel.button.copy"), button -> {
			minecraft.keyboardHandler.setClipboard(shownStatus.address());
			button.setMessage(Component.translatable("falcon_tunnel.button.copied"));
		}).bounds(x + COLUMN_WIDTH / 2 + 2, y, halfWidth, BUTTON_HEIGHT).build();
		copy.active = shownStatus.state() == Sharing.State.ONLINE;
		addRenderableWidget(copy);
	}

	// Keeping the address, the Discord bot and so on are on the website's Shared worlds page.
	private void addManageOnPanelButton(int x, int y) {
		BlueButton manage = new BlueButton(x, y, COLUMN_WIDTH, BUTTON_HEIGHT, Component.translatable("falcon_tunnel.button.manage"),
				button -> Mc.openLink(Account.sharedWorldsUrl()));
		manage.setTooltip(Tooltip.create(Component.translatable("falcon_tunnel.button.manage.tooltip")));
		addRenderableWidget(manage);
	}

	private void addSignInButton() {
		BlueButton signIn = new BlueButton(accountX, accountY, accountWidth, BUTTON_HEIGHT,
				Component.translatable("falcon_tunnel.account.sign_in"),
				button -> Mc.setScreen(AccountScreen.signIn(this)));
		signIn.setTooltip(Tooltip.create(Component.translatable("falcon_tunnel.account.sign_in.tooltip")));
		addRenderableWidget(signIn);
	}

	private static Component whoCanJoinLabel(boolean onlyAllowed) {
		return Component.translatable(onlyAllowed ? "falcon_tunnel.who.allowed" : "falcon_tunnel.who.anyone");
	}

	private static Tooltip whoCanJoinTooltip(boolean onlyAllowed) {
		return Tooltip.create(Component.translatable(
				onlyAllowed ? "falcon_tunnel.who.allowed.tooltip" : "falcon_tunnel.who.anyone.tooltip"));
	}

	@Override
	public void tick() {
		// The tunnel changes state on its own threads. Rebuild the buttons when it does.
		boolean changed = Sharing.status() != shownStatus
				|| Sharing.isSharing() != shownSharing
				|| Account.signedIn() != shownSignedIn;
		if (changed) {
			rebuildWidgets();
		}
	}

	@Override
	protected void drawText(Draw draw) {
		int centerX = width / 2;
		draw.centered(font, title, centerX, Math.max(top - TITLE_ABOVE, 8), WHITE);

		if (panelHintY >= 0) {
			draw.centered(font, Component.translatable("falcon_tunnel.button.manage.under"), centerX, panelHintY, GREY);
		}
		if (shownSignedIn) {
			drawSignedInName(draw);
		}

		int statusY = top - STATUS_ABOVE;
		int oneLineY = statusY + ONE_LINE_DOWN;
		Sharing.Status status = shownStatus;
		switch (status.state()) {
			case OFF -> {
				String key = Sharing.canShare() ? "falcon_tunnel.status.off" : "falcon_tunnel.error.no_world";
				draw.centered(font, Component.translatable(key), centerX, oneLineY, GREY);
			}
			case OPENING -> draw.centered(font, Component.translatable("falcon_tunnel.status.opening"), centerX, oneLineY, GREY);
			case ONLINE -> {
				String key = status.kept() ? "falcon_tunnel.status.online_kept" : "falcon_tunnel.status.online";
				draw.centered(font, Component.translatable(key), centerX, statusY, GREY);
				draw.centered(font, Component.literal(status.address()), centerX, statusY + 2 * ONE_LINE_DOWN, AQUA);
			}
			case RETRYING -> draw.centered(font, status.message(), centerX, oneLineY, GREY);
			case FAILED -> draw.centered(font, status.message(), centerX, oneLineY, RED);
		}
	}

	// A green dot and the account name, where the Sign In button would be.
	private void drawSignedInName(Draw draw) {
		String name = font.plainSubstrByWidth(Account.name(), Math.max(20, accountWidth - 12));
		Component text = Component.literal("● ").withStyle(ChatFormatting.GREEN)
				.append(Component.literal(name).withStyle(ChatFormatting.WHITE));
		draw.text(font, text, accountX + 2, accountY + 6, WHITE);
	}
}
