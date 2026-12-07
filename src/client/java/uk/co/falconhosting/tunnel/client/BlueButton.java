package uk.co.falconhosting.tunnel.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

//? if >=1.21.9 {
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.util.ARGB;
//?}
//? if >=1.21.11 {
import net.minecraft.resources.Identifier;
//?} else if >=1.21.9 {
/*import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
*///?} else {
/*import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import uk.co.falconhosting.tunnel.client.compat.Draw;
*///?}

//? if >=26.1 {
/*import net.minecraft.client.gui.GuiGraphicsExtractor;
*///?} else {
import net.minecraft.client.gui.GuiGraphics;
//?}

/**
 * A normal button drawn blue, for the button to press on a screen: Share World, Sign In and Manage on
 * the Panel. It keeps the game's hover and disabled looks. From 1.21.9 the button sprite is drawn
 * with a blue tint; on older versions a translucent blue box is drawn over it.
 */
public final class BlueButton extends Button {
	private static final int BLUE = 0x5C8DFF;
	private static final int BLUE_HOVERED = 0x8DB0FF;

	public BlueButton(int x, int y, int width, int height, Component message, OnPress onPress) {
		super(x, y, width, height, message, onPress, DEFAULT_NARRATION);
	}

	//? if >=1.21.9 {
	private static final WidgetSprites SPRITES = new WidgetSprites(
			sprite("widget/button"), sprite("widget/button_disabled"), sprite("widget/button_highlighted"));

	private int tint() {
		if (!active) return 0xFFFFFF;
		return isHoveredOrFocused() ? BLUE_HOVERED : BLUE;
	}
	//?}

	// 1.21.11 renamed ResourceLocation to Identifier.
	//? if >=1.21.11 {
	private static Identifier sprite(String path) {
		return Identifier.withDefaultNamespace(path);
	}
	//?} else if >=1.21.9 {
	/*private static ResourceLocation sprite(String path) {
		return ResourceLocation.withDefaultNamespace(path);
	}
	*///?}

	//? if >=26.1 {
	/*@Override
	protected void extractContents(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SPRITES.get(active, isHoveredOrFocused()),
				getX(), getY(), getWidth(), getHeight(), ARGB.color(alpha, tint()));
		extractDefaultLabel(graphics.textRendererForWidget(this, GuiGraphicsExtractor.HoveredTextEffects.NONE));
	}
	*///?} else if >=1.21.11 {
	@Override
	protected void renderContents(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SPRITES.get(active, isHoveredOrFocused()),
				getX(), getY(), getWidth(), getHeight(), ARGB.color(alpha, tint()));
		renderDefaultLabel(graphics.textRendererForWidget(this, GuiGraphics.HoveredTextEffects.NONE));
	}
	//?} else if >=1.21.9 {
	/*@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, SPRITES.get(active, isHoveredOrFocused()),
				getX(), getY(), getWidth(), getHeight(), ARGB.color(alpha, tint()));
		int textColour = (active ? 0xFFFFFF : 0xA0A0A0) | Mth.ceil(alpha * 255.0F) << 24;
		renderString(graphics, Minecraft.getInstance().font, textColour);
	}
	*///?} else {
	/*@Override
	protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
		super.renderWidget(graphics, mouseX, mouseY, partialTick);
		if (active) {
			// Blue over the button face (inside the border), then the label again on top.
			int blue = (isHoveredOrFocused() ? BLUE_HOVERED : BLUE) | 0x99000000;
			new Draw(graphics).fill(getX() + 1, getY() + 1, getX() + getWidth() - 1, getY() + getHeight() - 1, blue);
		}
		int textColour = (active ? 0xFFFFFF : 0xA0A0A0) | Mth.ceil(alpha * 255.0F) << 24;
		renderScrollingString(graphics, Minecraft.getInstance().font, 2, textColour);
	}
	*///?}
}
