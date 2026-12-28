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
		List<TodoItem> items = new ArrayList<>(session.board().items(TodoItem.State.OPEN).reversed());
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
		int rows = 1 + shown.size() + (overflow ? 1 : 0);
		int left = graphics.guiWidth() - MARGIN - 2 * PADDING - content;
		int top = minecraft.player.getActiveEffects().isEmpty() ? MARGIN : EFFECTS_HEIGHT + MARGIN;
		graphics.fill(left, top, graphics.guiWidth() - MARGIN, top + 2 * PADDING + rows * ROW - 2, minecraft.options.getBackgroundColor(0.4F));

		int x = left + PADDING;
		int y = top + PADDING;
		graphics.text(font, header, x, y, PanelScreen.GOLD);
		for (int i = 0; i < shown.size(); i++) {
			y += ROW;
			TodoItem item = shown.get(i);
			if (item.assignee().isEmpty()) {
				graphics.outline(x + 1, y + 1, ICON - 2, ICON - 2, PanelScreen.GRAY);
			} else {
				PlayerFaces.extract(graphics, item.assignee(), x, y, ICON, PanelScreen.WHITE);
			}
			boolean others = rank(item, session.self()) == 2;
			graphics.text(font, texts.get(i), x + ICON + 4, y, others ? PanelScreen.GRAY : PanelScreen.WHITE);
		}
		if (overflow) {
			graphics.text(font, more, x, y + ROW, PanelScreen.GRAY);
		}
	}

	/** ja: 自分の担当、担当なし、ほかの人の担当の順に並べる。 */
	private static int rank(TodoItem item, String self) {
		return item.assignee().equals(self) ? 0 : item.assignee().isEmpty() ? 1 : 2;
	}

	private static String fit(Font font, String text) {
		return font.width(text) <= MAX_TEXT_WIDTH ? text : font.plainSubstrByWidth(text, MAX_TEXT_WIDTH - font.width("…")) + "…";
	}
}
