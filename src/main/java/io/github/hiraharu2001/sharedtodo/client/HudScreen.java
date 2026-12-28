package io.github.hiraharu2001.sharedtodo.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** ja: プレイ中の表示の設定。右上の実物を見ながら変えられるように、画面の隅に小さく出して背景も暗くしない。 */
final class HudScreen extends Screen {
	private static final int CONTENT_WIDTH = 150;
	private static final int CONTENT_HEIGHT = 86;
	private static final int BORDER = 12;
	private static final int STEP = 10;

	private final Screen parent;
	private int left;
	private int top;

	HudScreen(Screen parent) {
		super(Component.translatable("shared-todo.hud.title"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		left = BORDER + 4;
		top = height - CONTENT_HEIGHT - BORDER - 4;
		addRenderableWidget(Button.builder(visibility(), button -> {
			SharedTodoClient.toggleHud();
			button.setMessage(visibility());
		}).bounds(left, top + 16, CONTENT_WIDTH, 20).build());
		addRenderableWidget(new ScaleSlider(left, top + 40));
		addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose()).bounds(left, top + 66, CONTENT_WIDTH, 20).build());
	}

	private static Component visibility() {
		return CommonComponents.optionStatus(Component.translatable("shared-todo.hud.visible"), !SharedTodoClient.isHudHidden());
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		graphics.blitSprite(GuiPipeline.TEXTURED, PanelScreen.PANEL, left - BORDER, top - BORDER, CONTENT_WIDTH + 2 * BORDER, CONTENT_HEIGHT + 2 * BORDER);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title, left, top + 2, PanelScreen.WHITE);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void removed() {
		BoardStore.setHudScale(SharedTodoClient.hudScale());
	}

	private static final class ScaleSlider extends AbstractSliderButton {
		private static final double RANGE = TodoHud.MAX_SCALE - TodoHud.MIN_SCALE;

		ScaleSlider(int x, int y) {
			super(x, y, CONTENT_WIDTH, 20, Component.empty(), (SharedTodoClient.hudScale() - TodoHud.MIN_SCALE) / RANGE);
			updateMessage();
		}

		@Override
		protected void updateMessage() {
			setMessage(Component.translatable("shared-todo.hud.scale", SharedTodoClient.hudScale()));
		}

		@Override
		protected void applyValue() {
			int percent = TodoHud.MIN_SCALE + (int) Math.round(value * RANGE / STEP) * STEP;
			value = (percent - TodoHud.MIN_SCALE) / RANGE;
			SharedTodoClient.setHudScale(percent);
		}

		/** ja: 標準の 1 回分の移動は刻みより小さく、丸めると元の値に戻ってしまう。 */
		@Override
		public boolean keyPressed(KeyEvent event) {
			if (canChangeValue && (event.isLeft() || event.isRight())) {
				setValue(value + (event.isLeft() ? -STEP : STEP) / RANGE);
				return true;
			}
			return super.keyPressed(event);
		}
	}
}
