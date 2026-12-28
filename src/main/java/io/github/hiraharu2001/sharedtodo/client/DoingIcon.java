package io.github.hiraharu2001.sharedtodo.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;

/** ja: 作業中の印。バニラのツルハシの絵を借りる。 */
final class DoingIcon {
	private static final Identifier ON = Identifier.withDefaultNamespace("textures/item/golden_pickaxe.png");
	private static final Identifier OFF = Identifier.withDefaultNamespace("textures/item/iron_pickaxe.png");

	private DoingIcon() {
	}

	static void extract(GuiGraphicsExtractor graphics, boolean on, int x, int y, int size, int color) {
		graphics.blit(GuiPipeline.TEXTURED, on ? ON : OFF, x, y, 0, 0, size, size, 16, 16, 16, 16, color);
	}
}
