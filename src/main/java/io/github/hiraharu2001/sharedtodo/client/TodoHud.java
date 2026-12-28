package io.github.hiraharu2001.sharedtodo.client;

import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import io.github.hiraharu2001.sharedtodo.core.TodoItem;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;

/** ja: 画面を開かなくても残りが分かるように、未完了の項目を右上へ出す。 */
final class TodoHud implements HudElement {
	static final int MIN_SCALE = 50;
	static final int MAX_SCALE = 200;

	private static final int MAX_ROWS = 5;
	private static final int MAX_TEXT_WIDTH = 120;
	private static final int ROW = 11;
	private static final int PADDING = 4;
	private static final int MARGIN = 4;
	private static final int ICON = 8;
	/** ja: ステータス効果のアイコンが 2 段まで並ぶ高さ。 */
	private static final int EFFECTS_HEIGHT = 52;

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		Minecraft minecraft = Minecraft.getInstance();
		ShareSession session = SharedTodoClient.session();
		if (session == null || SharedTodoClient.isHudHidden() || minecraft.gui.hud.isHidden()
				|| minecraft.getDebugOverlay().showDebugScreen() || minecraft.gui.screen() instanceof PanelScreen) {
			return;
		}
		List<TodoItem> items = new ArrayList<>(session.board().items(TodoItem.State.DOING).reversed());
		items.addAll(session.board().items(TodoItem.State.OPEN).reversed());
		if (items.isEmpty() && minecraft.gui.screen() instanceof HudScreen) {
			items.add(new TodoItem("", 0, 0, TodoItem.State.DOING, List.of(session.self()), Component.translatable("shared-todo.hud.sample").getString()));
		}
		if (items.isEmpty()) {
			return;
		}
		items.sort(Comparator.comparingInt(item -> rank(item, session.self())));

		Font font = minecraft.font;
		Component header = Component.translatable("shared-todo.hud.header", items.size());
		List<TodoItem> shown = items.subList(0, Math.min(MAX_ROWS, items.size()));
		List<String> texts = shown.stream().map(item -> fit(font, item.text())).toList();
		Component more = Component.translatable("shared-todo.hud.more", items.size() - shown.size());
		boolean overflow = items.size() > shown.size();

		int content = Math.max(font.width(header), overflow ? font.width(more) : 0);
		for (String text : texts) {
			content = Math.max(content, ICON + 4 + font.width(text));
		}
		if (shown.stream().anyMatch(item -> !item.assignees().isEmpty())) {
			content += 6 + PlayerFaces.rowWidth(ICON);
		}
		int rows = 1 + shown.size() + (overflow ? 1 : 0);
		int width = content + 2 * PADDING;
		int height = rows * ROW - 2 + 2 * PADDING;
		int top = minecraft.player.getActiveEffects().isEmpty() ? MARGIN : EFFECTS_HEIGHT + MARGIN;
		float scale = Math.min(SharedTodoClient.hudScale() / 100F, Math.min(
				(graphics.guiWidth() - 2F * MARGIN) / width, (graphics.guiHeight() - top - (float) MARGIN) / height));

		// ja: 右上の角を固定したまま大きさを変える。
		graphics.pose().pushMatrix();
		graphics.pose().translate(graphics.guiWidth() - MARGIN - width * scale, top);
		graphics.pose().scale(scale, scale);
		graphics.fill(0, 0, width, height, minecraft.options.getBackgroundColor(0.4F));
		int x = PADDING;
		int y = PADDING;
		graphics.text(font, header, x, y, PanelScreen.GOLD);
		for (int i = 0; i < shown.size(); i++) {
			y += ROW;
			TodoItem item = shown.get(i);
			if (item.isDoing()) {
				DoingIcon.extract(graphics, true, x, y, ICON, PanelScreen.WHITE);
			} else {
				graphics.outline(x + 1, y + 1, ICON - 2, ICON - 2, PanelScreen.GRAY);
			}
			boolean others = rank(item, session.self()) == 4;
			graphics.text(font, texts.get(i), x + ICON + 4, y, others ? PanelScreen.GRAY : PanelScreen.WHITE);
			PlayerFaces.extractRow(graphics, item.assignees(), x + content, y, ICON, PanelScreen.WHITE);
		}
		if (overflow) {
			graphics.text(font, more, x, y + ROW, PanelScreen.GRAY);
		}
		graphics.pose().popMatrix();
	}

	/** ja: 作業中のものを先に、そのあと自分の担当、担当なし、ほかの人の担当の順に並べる。 */
	private static int rank(TodoItem item, String self) {
		boolean mine = item.assignees().contains(self);
		if (item.isDoing()) {
			return mine ? 0 : 1;
		}
		return mine ? 2 : item.assignees().isEmpty() ? 3 : 4;
	}

	private static String fit(Font font, String text) {
		return font.width(text) <= MAX_TEXT_WIDTH ? text : font.plainSubstrByWidth(text, MAX_TEXT_WIDTH - font.width("…")) + "…";
	}
}
