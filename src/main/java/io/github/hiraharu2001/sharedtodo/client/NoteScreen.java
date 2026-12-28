package io.github.hiraharu2001.sharedtodo.client;

import io.github.hiraharu2001.sharedtodo.core.NotePart;
import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import io.github.hiraharu2001.sharedtodo.core.TodoItem;
import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.narration.NarratedElementType;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

/** ja: 1 つの項目のメモ。読むときは URL を押して開け、書くときは文字だけの欄になる。 */
final class NoteScreen extends PanelScreen {
	private static final int BUTTON_HEIGHT = 20;
	private static final int COUNTER_HEIGHT = 14;

	private final TodoScreen parent;
	private final String itemId;
	private boolean editing;
	private RowList list;
	private MultiLineEditBox editor;
	private Button editButton;
	private Button backButton;
	private Button saveButton;
	private Button cancelButton;

	NoteScreen(TodoScreen parent, ShareSession session, String itemId) {
		super(Component.translatable("shared-todo.note.title"), session);
		this.parent = parent;
		this.itemId = itemId;
		this.editing = session.board().note(itemId).isEmpty();
	}

	@Override
	protected void init() {
		list = addRenderableWidget(new RowList(minecraft));
		editButton = addRenderableWidget(button(Component.translatable("shared-todo.note.edit"), this::startEditing));
		backButton = addRenderableWidget(button(CommonComponents.GUI_BACK, this::onClose));
		saveButton = addRenderableWidget(button(Component.translatable("shared-todo.note.save"), this::save));
		cancelButton = addRenderableWidget(button(CommonComponents.GUI_CANCEL, this::stopEditing));
		repositionElements();
	}

	private static Button button(Component label, Runnable onPress) {
		return Button.builder(label, button -> onPress.run()).size((CONTENT_WIDTH - GAP) / 2, BUTTON_HEIGHT).build();
	}

	@Override
	void arrange() {
		int bodyTop = top + 28;
		int buttonTop = bottom - BUTTON_HEIGHT;
		int right = left + CONTENT_WIDTH - backButton.getWidth();
		list.updateSizeAndPosition(CONTENT_WIDTH, buttonTop - GAP - bodyTop, left, bodyTop);
		editButton.setPosition(left, buttonTop);
		backButton.setPosition(right, buttonTop);
		saveButton.setPosition(left, buttonTop);
		cancelButton.setPosition(right, buttonTop);
		placeEditor(bodyTop, buttonTop - GAP - COUNTER_HEIGHT - bodyTop);
	}

	/** ja: 入力欄は幅と高さを後から変えられないため、画面の大きさが変わるたびに作り直して中身を移す。 */
	private void placeEditor(int y, int height) {
		if (editor != null && editor.getX() == left && editor.getY() == y && editor.getHeight() == height) {
			return;
		}
		String text = editor == null ? session.board().note(itemId) : editor.getValue();
		boolean focused = editor == null ? editing : getFocused() == editor;
		if (editor != null) {
			removeWidget(editor);
		}
		editor = MultiLineEditBox.builder().setX(left).setY(y).setPlaceholder(Component.translatable("shared-todo.note.hint"))
				.build(font, CONTENT_WIDTH, height, title);
		editor.setCharacterLimit(NotePart.MAX_NOTE);
		editor.setValue(text);
		addRenderableWidget(editor);
		if (focused) {
			setFocused(editor);
		}
	}

	@Override
	protected void setInitialFocus() {
		if (editing) {
			setInitialFocus(editor);
		}
	}

	@Override
	void refresh() {
		TodoItem item = session.board().item(itemId);
		if (item == null || item.state() == TodoItem.State.DELETED) {
			onClose();
			return;
		}
		list.setVisible(!editing);
		editButton.setVisible(!editing);
		backButton.setVisible(!editing);
		editor.setVisible(editing);
		saveButton.setVisible(editing);
		cancelButton.setVisible(editing);
		String note = session.board().note(itemId);
		list.setRows(note.isEmpty() ? List.of() : List.of(new NoteRow(note)));
	}

	private void startEditing() {
		editing = true;
		editor.setValue(session.board().note(itemId));
		refresh();
		setFocused(editor);
	}

	private void save() {
		session.setNote(itemId, editor.getValue());
		stopEditing();
	}

	private void stopEditing() {
		editing = false;
		setFocused(null);
		if (session.board().note(itemId).isEmpty()) {
			onClose();
		} else {
			refresh();
		}
	}

	@Override
	public void onClose() {
		if (editing) {
			stopEditing();
		} else {
			minecraft.gui.setScreen(parent);
		}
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

	private void open(Style style) {
		if (style.getClickEvent() != null) {
			defaultHandleClickEvent(style.getClickEvent(), minecraft, this);
		}
	}

	private final class NoteRow extends Row {
		private final NoteView view;

		NoteRow(String note) {
			this(new NoteView(NoteText.withLinks(note), font));
		}

		private NoteRow(NoteView view) {
			super("note", view.getHeight() + 8);
			this.view = add(view);
			view.setComponentClickHandler(NoteScreen.this::open);
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			place(view, getX() + 2, getY() + 4, graphics);
		}
	}

	private static final class NoteView extends MultiLineTextWidget {
		NoteView(Component text, Font font) {
			super(text, font);
			setMaxWidth(CONTENT_WIDTH - 14);
			active = true;
		}

		/** ja: リンク以外の場所を押しても、ボタンの音を鳴らさない。 */
		@Override
		public void playDownSound(SoundManager soundManager) {
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			output.add(NarratedElementType.TITLE, getMessage());
		}
	}
}
