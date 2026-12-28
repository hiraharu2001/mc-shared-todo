package io.github.hiraharu2001.sharedtodo.client;

import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.network.chat.Component;

/** ja: 絵だけのボタン。message は読み上げに、tooltip は表示に使う。 */
final class IconButton extends Button {
	private final Supplier<WidgetSprites> icon;
	private final int iconSize;
	private final boolean framed;

	IconButton(int size, int iconSize, boolean framed, Supplier<WidgetSprites> icon, Component message, Runnable onPress) {
		super(0, 0, size, size, message, button -> onPress.run(), DEFAULT_NARRATION);
		this.icon = icon;
		this.iconSize = iconSize;
		this.framed = framed;
	}

	IconButton withTooltip(Component tooltip) {
		setTooltip(Tooltip.create(tooltip));
		return this;
	}

	@Override
	protected void extractContents(GuiGraphicsExtractor graphics) {
		if (framed) {
			extractDefaultSprite(graphics);
		}
		int inset = (width - iconSize) / 2;
		graphics.blitSprite(GuiPipeline.TEXTURED, icon.get().get(isActive(), isHighlighted()), getX() + inset, getY() + inset, iconSize, iconSize);
	}
}
