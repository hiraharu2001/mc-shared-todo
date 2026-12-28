package io.github.hiraharu2001.sharedtodo.client;

import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import io.github.hiraharu2001.sharedtodo.core.TodoItem;
import java.util.LinkedHashSet;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/** ja: 1 つの項目の担当者を、自分とメンバーの中から何人でも選ぶ画面。 */
final class AssignScreen extends PanelScreen {
	private static final int BUTTON_HEIGHT = 20;

	private final TodoScreen parent;
	private final String itemId;
	private RowList list;
	private Button backButton;

	AssignScreen(TodoScreen parent, ShareSession session, String itemId) {
		super(Component.translatable("shared-todo.assign.title"), session);
		this.parent = parent;
		this.itemId = itemId;
	}

	@Override
	protected void init() {
		list = addRenderableWidget(new RowList(minecraft));
		backButton = addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose()).size(CONTENT_WIDTH, BUTTON_HEIGHT).build());
		repositionElements();
	}

	@Override
	void arrange() {
		int listTop = top + 28;
		list.updateSizeAndPosition(CONTENT_WIDTH, bottom - BUTTON_HEIGHT - GAP - listTop, left, listTop);
		backButton.setPosition(left, bottom - BUTTON_HEIGHT);
	}

	@Override
	void refresh() {
		TodoItem item = session.board().item(itemId);
		if (item == null || item.state() == TodoItem.State.DELETED) {
			onClose();
			return;
		}
		Set<String> names = new LinkedHashSet<>();
		names.add(session.self());
		names.addAll(session.board().membersExcept(session.self()));
		// ja: 共有から抜けた人も、担当から外せるように残す。
		names.addAll(item.assignees());
		list.setRows(names.stream().<Row>map(name -> new CandidateRow(name, item)).toList());
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title, left, top + 2, WHITE);
		TodoItem item = session.board().item(itemId);
		if (item != null) {
			graphics.text(font, font.plainSubstrByWidth(item.text(), CONTENT_WIDTH), left, top + 14, GRAY);
		}
	}

	private final class CandidateRow extends Row {
		private static final int CHECKBOX = 17;
		private static final int FACE = 16;

		private final String name;
		private final IconButton checkbox;

		CandidateRow(String name, TodoItem item) {
			super(name, 24);
			this.name = name;
			boolean assigned = item.assignees().contains(name);
			checkbox = add(new IconButton(CHECKBOX, CHECKBOX, false, () -> assigned ? TodoScreen.CHECKED : TodoScreen.UNCHECKED,
					Component.translatable(assigned ? "shared-todo.assign.remove" : "shared-todo.assign.add", name),
					() -> session.toggleAssignee(itemId, name)));
			checkbox.active = assigned || ShareSession.isPlainName(name) && item.assignees().size() < TodoItem.MAX_ASSIGNEES;
		}

		/** ja: 行のどこを押しても選べるようにする。 */
		@Override
		public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
			if (super.mouseClicked(event, doubleClick)) {
				return true;
			}
			if (!event.isLeftMouse() || !checkbox.active) {
				return false;
			}
			checkbox.playDownSound(minecraft.getSoundManager());
			checkbox.onPress(event);
			return true;
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			if (hovered) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight() - 1, 0x18FFFFFF);
			}
			place(checkbox, getX() + 2, getY() + 3, graphics);
			PlayerFaces.extract(graphics, name, getX() + 26, getY() + 3, FACE, WHITE);
			Component label = name.equals(session.self()) ? Component.translatable("shared-todo.assign.self", name) : Component.literal(name);
			graphics.text(font, label, getX() + 48, getY() + 8, WHITE);
		}
	}
}
