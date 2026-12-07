package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import uk.co.falconhosting.tunnel.client.compat.Draw;
import uk.co.falconhosting.tunnel.client.compat.Mc;

//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
*///?} else {
import net.minecraft.client.gui.GuiGraphics;
//?}

/**
 * Base class for the mod's screens. Draws the widgets, then calls {@link #drawText} for the screen's
 * own text on top. Closing goes back to the screen it was opened from.
 */
abstract class TunnelScreen extends Screen {
	protected static final int GREY = 0xFFA0A0A0;
	protected static final int WHITE = 0xFFFFFFFF;
	protected static final int RED = 0xFFFF5555;
	protected static final int AQUA = 0xFF55FFFF;

	// The column of buttons most screens use, and the spacing of its rows.
	protected static final int COLUMN_WIDTH = 220;
	protected static final int BUTTON_HEIGHT = 20;
	protected static final int ROW = 24;
	protected static final int LINE = 10;
	// Done sits this far up from the bottom of the window.
	protected static final int DONE_FROM_BOTTOM = 28;

	protected final Screen parent;

	protected TunnelScreen(Component title, Screen parent) {
		super(title);
		this.parent = parent;
	}

	protected abstract void drawText(Draw draw);

	// Minecraft 26.1 renamed render to extractRenderState.
	//? if >=26.1 {
	/*@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		drawText(new Draw(graphics));
	}
	*///?} else {
	@Override
	public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		//? if <1.20.2 {
		/*renderBackground(graphics);
		*///?}
		super.render(graphics, mouseX, mouseY, partialTick);
		drawText(new Draw(graphics));
	}
	//?}

	@Override
	public void onClose() {
		Mc.setScreen(parent);
	}
}
