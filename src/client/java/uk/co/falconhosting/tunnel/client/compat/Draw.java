package uk.co.falconhosting.tunnel.client.compat;

import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;

//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
*///?} else {
import net.minecraft.client.gui.GuiGraphics;
//?}

/**
 * Draws text and boxes on a screen. Minecraft 26.1 renamed GuiGraphics to GuiGraphicsExtractor and
 * renamed its methods, and 1.21.6 changed how scaling works.
 */
public final class Draw {
	//? if >=26.1 {
	/*private final GuiGraphicsExtractor graphics;

	public Draw(GuiGraphicsExtractor graphics) {
		this.graphics = graphics;
	}
	*///?} else {
	private final GuiGraphics graphics;

	public Draw(GuiGraphics graphics) {
		this.graphics = graphics;
	}
	//?}

	public void centered(Font font, Component text, int x, int y, int colour) {
		//? if >=26.1 {
		/*graphics.centeredText(font, text, x, y, colour);
		*///?} else {
		graphics.drawCenteredString(font, text, x, y, colour);
		//?}
	}

	public void centered(Font font, FormattedCharSequence text, int x, int y, int colour) {
		//? if >=26.1 {
		/*graphics.centeredText(font, text, x, y, colour);
		*///?} else {
		graphics.drawCenteredString(font, text, x, y, colour);
		//?}
	}

	public void centered(Font font, String text, int x, int y, int colour) {
		//? if >=26.1 {
		/*graphics.centeredText(font, text, x, y, colour);
		*///?} else {
		graphics.drawCenteredString(font, text, x, y, colour);
		//?}
	}

	public void text(Font font, Component text, int x, int y, int colour) {
		//? if >=26.1 {
		/*graphics.text(font, text, x, y, colour);
		*///?} else {
		graphics.drawString(font, text, x, y, colour);
		//?}
	}

	public void text(Font font, String text, int x, int y, int colour) {
		//? if >=26.1 {
		/*graphics.text(font, text, x, y, colour);
		*///?} else {
		graphics.drawString(font, text, x, y, colour);
		//?}
	}

	public void fill(int x1, int y1, int x2, int y2, int colour) {
		graphics.fill(x1, y1, x2, y2, colour);
	}

	// Draws text centred on (x, y), scaled up by scale.
	public void centeredScaled(Font font, String text, int x, int y, float scale, int colour) {
		//? if >=1.21.6 {
		graphics.pose().pushMatrix();
		graphics.pose().translate(x, y);
		graphics.pose().scale(scale, scale);
		centered(font, text, 0, 0, colour);
		graphics.pose().popMatrix();
		//?} else {
		/*graphics.pose().pushPose();
		graphics.pose().translate(x, y, 0);
		graphics.pose().scale(scale, scale, 1);
		centered(font, text, 0, 0, colour);
		graphics.pose().popPose();
		*///?}
	}
}
