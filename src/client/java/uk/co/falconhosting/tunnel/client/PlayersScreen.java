package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.social.SocialInteractionsScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import uk.co.falconhosting.tunnel.client.compat.Draw;
import uk.co.falconhosting.tunnel.client.compat.Mc;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.IntConsumer;

/**
 * Two columns: players in the world (with Kick) on the left, and the allowed list (Add and Remove) on
 * the right. The allowed list is the game's whitelist, so it's the same in every world, and it only
 * applies when Who Can Join is set to allowed players only.
 */
public final class PlayersScreen extends TunnelScreen {
	private static final int LIST_WIDTH = 150;
	private static final int LIST_GAP = 20;
	private static final int LIST_ROW = 22;
	// The column headings, then the lists under them.
	private static final int HEADING_Y = 56;
	private static final int LIST_TOP = 72;
	// Space kept under the lists for the pager, the message line and Done.
	private static final int SPACE_BELOW_LISTS = 76;
	// The line for the result of the last action, above Done.
	private static final int MESSAGE_FROM_BOTTOM = 46;
	// Text on a row sits this far down, level with the row's button label.
	private static final int TEXT_DOWN = 6;
	private static final int REFRESH_TICKS = 10;

	private record Label(String text, int x, int y) {
	}

	private final List<Label> labels = new ArrayList<>();
	// Page numbers, drawn centred under their column.
	private final List<Label> pageLabels = new ArrayList<>();
	private List<String> online = List.of();
	private List<String> allowed = List.of();
	private int onlinePage;
	private int allowedPage;
	private int ticksUntilRefresh;
	private String typedName = "";
	// Whether the name box had focus, so it keeps it when the widgets are rebuilt.
	private boolean nameBoxFocused;
	private Component message;
	private EditBox nameBox;

	public PlayersScreen(Screen parent) {
		super(Component.translatable("falcon_tunnel.players.title"), parent);
	}

	private int leftColumnX() {
		return width / 2 - LIST_WIDTH - LIST_GAP / 2;
	}

	private int rightColumnX() {
		return width / 2 + LIST_GAP / 2;
	}

	@Override
	protected void init() {
		labels.clear();
		pageLabels.clear();
		online = WorldPlayers.online();
		allowed = WorldPlayers.allowed();
		int rowsPerPage = Math.max(3, (height - LIST_TOP - SPACE_BELOW_LISTS) / LIST_ROW);

		addOnlineColumn(leftColumnX(), rowsPerPage);
		addAllowedColumn(rightColumnX(), rowsPerPage);
		addBottomButtons();
	}

	private void addOnlineColumn(int x, int rowsPerPage) {
		onlinePage = clampPage(onlinePage, online.size(), rowsPerPage);
		List<String> shown = page(online, onlinePage, rowsPerPage);
		for (int i = 0; i < shown.size(); i++) {
			String name = shown.get(i);
			int y = LIST_TOP + i * LIST_ROW;
			labels.add(new Label(name, x, y + TEXT_DOWN));
			Component kick = Component.translatable("falcon_tunnel.button.kick");
			addRenderableWidget(Button.builder(kick, button -> runAndShow(WorldPlayers.kick(name)))
					.bounds(x + LIST_WIDTH - 50, y, 50, BUTTON_HEIGHT)
					.build());
		}
		addPager(x, LIST_TOP + rowsPerPage * LIST_ROW, online.size(), rowsPerPage, onlinePage, page -> onlinePage = page);
	}

	private void addAllowedColumn(int x, int rowsPerPage) {
		Component hint = Component.translatable("falcon_tunnel.players.name");
		nameBox = new EditBox(font, x, LIST_TOP, LIST_WIDTH - 50, BUTTON_HEIGHT, hint);
		nameBox.setMaxLength(16);
		nameBox.setHint(hint);
		nameBox.setValue(typedName);
		nameBox.setResponder(value -> typedName = value);
		addRenderableWidget(nameBox);
		if (nameBoxFocused) {
			setFocused(nameBox);
		}
		addRenderableWidget(Button.builder(Component.translatable("falcon_tunnel.button.add"), button -> addTypedName())
				.bounds(x + LIST_WIDTH - 46, LIST_TOP, 46, BUTTON_HEIGHT)
				.build());

		// The name box takes the first row.
		int rows = rowsPerPage - 1;
		allowedPage = clampPage(allowedPage, allowed.size(), rows);
		List<String> shown = page(allowed, allowedPage, rows);
		for (int i = 0; i < shown.size(); i++) {
			String name = shown.get(i);
			int y = LIST_TOP + (i + 1) * LIST_ROW;
			labels.add(new Label(name, x, y + TEXT_DOWN));
			Component remove = Component.translatable("falcon_tunnel.button.remove");
			addRenderableWidget(Button.builder(remove, button -> runAndShow(WorldPlayers.remove(name)))
					.bounds(x + LIST_WIDTH - 60, y, 60, BUTTON_HEIGHT)
					.build());
		}
		addPager(x, LIST_TOP + rowsPerPage * LIST_ROW, allowed.size(), rows, allowedPage, page -> allowedPage = page);
	}

	private void addBottomButtons() {
		int y = height - DONE_FROM_BOTTOM;
		if (Sharing.isPublished()) {
			// Share World has taken Player Reporting's place in the pause menu, so it goes here instead.
			addRenderableWidget(Button.builder(Component.translatable("menu.playerReporting"), button -> Mc.setScreen(socialScreen()))
					.bounds(leftColumnX(), y, LIST_WIDTH, BUTTON_HEIGHT)
					.build());
			addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
					.bounds(rightColumnX(), y, LIST_WIDTH, BUTTON_HEIGHT)
					.build());
		} else {
			addRenderableWidget(Button.builder(CommonComponents.GUI_DONE, button -> onClose())
					.bounds(width / 2 - 100, y, 200, BUTTON_HEIGHT)
					.build());
		}
	}

	private void addTypedName() {
		String name = typedName.trim();
		if (name.isEmpty()) return;
		message = Component.translatable("falcon_tunnel.players.looking_up", name);
		typedName = "";
		runAndShow(WorldPlayers.allow(name));
	}

	// Shows the result of an action when it finishes, and rebuilds the lists.
	private void runAndShow(CompletableFuture<Component> action) {
		action.thenAccept(result -> minecraft.execute(() -> {
			message = result;
			nameBoxFocused = getFocused() == nameBox;
			rebuildWidgets();
		}));
	}

	// Adds < and > buttons and a page number under a column, if it has more than one page.
	private void addPager(int x, int y, int total, int rowsPerPage, int currentPage, IntConsumer setPage) {
		int pageCount = pageCount(total, rowsPerPage);
		if (pageCount == 1) return;

		Button previous = Button.builder(Component.literal("<"), button -> {
			setPage.accept(currentPage - 1);
			rebuildWidgets();
		}).bounds(x, y, BUTTON_HEIGHT, BUTTON_HEIGHT).build();
		previous.active = currentPage > 0;

		Button next = Button.builder(Component.literal(">"), button -> {
			setPage.accept(currentPage + 1);
			rebuildWidgets();
		}).bounds(x + LIST_WIDTH - BUTTON_HEIGHT, y, BUTTON_HEIGHT, BUTTON_HEIGHT).build();
		next.active = currentPage < pageCount - 1;

		addRenderableWidget(previous);
		addRenderableWidget(next);
		pageLabels.add(new Label((currentPage + 1) + " / " + pageCount, x + LIST_WIDTH / 2, y + TEXT_DOWN));
	}

	// At least 1, so an empty list still has a page to show.
	private static int pageCount(int total, int rowsPerPage) {
		return Math.max(1, (int) Math.ceil((double) total / rowsPerPage));
	}

	private static int clampPage(int page, int total, int rowsPerPage) {
		return Math.max(0, Math.min(page, pageCount(total, rowsPerPage) - 1));
	}

	private static List<String> page(List<String> all, int page, int rowsPerPage) {
		int from = Math.min(all.size(), page * rowsPerPage);
		return all.subList(from, Math.min(all.size(), from + rowsPerPage));
	}

	@Override
	public void tick() {
		if (--ticksUntilRefresh > 0) return;
		ticksUntilRefresh = REFRESH_TICKS;

		boolean changed = !WorldPlayers.online().equals(online) || !WorldPlayers.allowed().equals(allowed);
		if (changed) {
			nameBoxFocused = getFocused() == nameBox;
			rebuildWidgets();
		}
	}

	@Override
	protected void drawText(Draw draw) {
		int left = leftColumnX();
		int right = rightColumnX();
		draw.centered(font, title, width / 2, 15, WHITE);
		draw.text(font, Component.translatable("falcon_tunnel.players.online", online.size()), left, HEADING_Y, WHITE);
		draw.text(font, Component.translatable("falcon_tunnel.players.allowed_list", allowed.size()), right, HEADING_Y, WHITE);
		if (online.isEmpty()) {
			draw.text(font, Component.translatable("falcon_tunnel.players.nobody"), left, LIST_TOP + TEXT_DOWN, GREY);
		}
		for (Label label : labels) {
			draw.text(font, label.text(), label.x(), label.y(), WHITE);
		}
		for (Label label : pageLabels) {
			draw.centered(font, Component.literal(label.text()), label.x(), label.y(), WHITE);
		}

		Component note = message;
		if (note == null && !Sharing.onlyAllowed()) {
			note = Component.translatable("falcon_tunnel.players.list_off");
		}
		if (note != null) {
			draw.centered(font, note, width / 2, height - MESSAGE_FROM_BOTTOM, GREY);
		}
	}

	// Returns Player Reporting, set to come back here when closed. The 1.20.1 version can't take a screen to return to.
	private Screen socialScreen() {
		//? if >=1.20.5 {
		return new SocialInteractionsScreen(this);
		//?} else {
		/*return new SocialInteractionsScreen();
		*///?}
	}
}
