package io.github.hiraharu2001.sharedtodo.client;

import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** ja: 中央のパネルに見出しと一覧を置く画面の共通部分。見た目はバニラのフレンド画面にそろえる。 */
abstract class PanelScreen extends Screen {
	static final int WHITE = 0xFFFFFFFF;
	static final int GRAY = 0xFFA0A0A0;
	static final int DARK_GRAY = 0xFF707070;
	static final int GREEN = 0xFF7FD962;
	static final int GOLD = 0xFFFFD35C;

	static final int CONTENT_WIDTH = 264;
	static final int GAP = 4;
	private static final int BORDER = 12;
	private static final int MAX_CONTENT_HEIGHT = 240;
	private static final Identifier PANEL = Identifier.withDefaultNamespace("friends/background");

	protected final ShareSession session;
	protected int left;
	protected int top;
	protected int bottom;

	PanelScreen(Component title, ShareSession session) {
		super(title);
		this.session = session;
	}

	/** ja: リストかメンバーが変わったとき、入力中の文字とフォーカスを保ったまま表示だけを更新する。 */
	abstract void refresh();

	/** ja: ウィジェットを作り直さずに、いまの大きさに合わせて置き直す。 */
	abstract void arrange();

	@Override
	protected void repositionElements() {
		int height = Math.min(MAX_CONTENT_HEIGHT, this.height - 2 * BORDER - 16);
		left = (width - CONTENT_WIDTH) / 2;
		top = (this.height - height) / 2;
		bottom = top + height;
		arrange();
		refresh();
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor graphics) {
		super.extractBackground(graphics);
		graphics.blitSprite(GuiPipeline.TEXTURED, PANEL, left - BORDER, top - BORDER, CONTENT_WIDTH + 2 * BORDER, bottom - top + 2 * BORDER);
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	public boolean isInGameUi() {
		return true;
	}

	static final class RowList extends ContainerObjectSelectionList<Row> {
		RowList(Minecraft minecraft) {
			super(minecraft, CONTENT_WIDTH, 0, 0, 20);
		}

		void setRows(List<Row> rows) {
			double scroll = scrollAmount();
			Row focused = getFocused();
			clearEntries();
			for (Row row : rows) {
				addEntry(row, row.rowHeight());
			}
			setScrollAmount(scroll);
			if (focused != null && !rows.contains(focused)) {
				moveFocus(focused, rows);
			}
		}

		private void moveFocus(Row from, List<Row> rows) {
			int index = from.children().indexOf(from.getFocused());
			for (Row row : rows) {
				if (row.id().equals(from.id()) && index >= 0 && index < row.children().size()) {
					setFocused(row);
					row.setFocused(row.children().get(index));
					return;
				}
			}
			setFocused(null);
		}

		@Override
		public int getRowWidth() {
			return CONTENT_WIDTH - scrollbarWidth() - 2;
		}

		@Override
		public int getRowLeft() {
			return getX();
		}

		@Override
		protected int scrollBarX() {
			return getRight() - scrollbarWidth();
		}

		@Override
		protected void extractListBackground(GuiGraphicsExtractor graphics) {
		}

		@Override
		protected void extractListSeparators(GuiGraphicsExtractor graphics) {
		}
	}

	abstract static class Row extends ContainerObjectSelectionList.Entry<Row> {
		private final String id;
		private final int rowHeight;
		private final List<AbstractWidget> widgets = new ArrayList<>();

		Row(String id, int rowHeight) {
			this.id = id;
			this.rowHeight = rowHeight;
		}

		String id() {
			return id;
		}

		int rowHeight() {
			return rowHeight;
		}

		<T extends AbstractWidget> T add(T widget) {
			widgets.add(widget);
			return widget;
		}

		static void place(AbstractWidget widget, int x, int y, GuiGraphicsExtractor graphics) {
			widget.setPosition(x, y);
			widget.extractRenderState(graphics);
		}

		@Override
		public List<? extends GuiEventListener> children() {
			return widgets;
		}

		@Override
		public List<? extends NarratableEntry> narratables() {
			return widgets;
		}

		@Override
		public void visitWidgets(Consumer<AbstractWidget> visitor) {
			widgets.forEach(visitor);
		}
	}
}
