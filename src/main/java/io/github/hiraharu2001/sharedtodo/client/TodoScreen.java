package io.github.hiraharu2001.sharedtodo.client;

import io.github.hiraharu2001.sharedtodo.core.Board;
import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import io.github.hiraharu2001.sharedtodo.core.TodoItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.client.gui.components.AbstractButton;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.WidgetSprites;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.client.input.InputWithModifiers;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import org.jspecify.annotations.Nullable;

final class TodoScreen extends PanelScreen {
	static final WidgetSprites UNCHECKED = sprites("widget/checkbox", "widget/checkbox_highlighted");
	static final WidgetSprites CHECKED = sprites("widget/checkbox_selected", "widget/checkbox_selected_highlighted");
	private static final WidgetSprites DELETE = sprites("widget/cross_button", "widget/cross_button_highlighted");
	private static final WidgetSprites ASSIGN = sprites("friends/profile", "friends/profile_highlighted");
	private static final WidgetSprites SHARE = sprites("friends/friends", "friends/friends");
	private static final WidgetSprites HUD_SHOWN = sprites("friends/presence_all", "friends/presence_all");
	private static final WidgetSprites HUD_HIDDEN = sprites("friends/presence_none", "friends/presence_none");

	private static final int BUTTON = 20;
	private static final int FACE = 12;
	private static final int LINE = 10;

	private EditBox input;
	private Button addButton;
	private IconButton hudButton;
	private IconButton shareButton;
	private Button acceptButton;
	private Button declineButton;
	private RowList list;
	private Map<String, ItemRow> itemRows = new HashMap<>();
	private @Nullable String editing;
	private @Nullable String nextToEdit;

	TodoScreen(ShareSession session) {
		super(Component.translatable("shared-todo.title"), session);
	}

	static WidgetSprites sprites(String normal, String highlighted) {
		return new WidgetSprites(Identifier.withDefaultNamespace(normal), Identifier.withDefaultNamespace(highlighted));
	}

	@Override
	protected void init() {
		Component hint = Component.translatable("shared-todo.input.hint");
		input = new EditBox(font, CONTENT_WIDTH - BUTTON - GAP, BUTTON, hint);
		input.setMaxLength(TodoItem.MAX_TEXT);
		input.setHint(hint);
		input.setResponder(text -> addButton.active = !TodoItem.cleanText(text).isEmpty());
		addButton = Button.builder(Component.literal("+"), button -> addItem()).size(BUTTON, BUTTON)
				.tooltip(Component.translatable("shared-todo.input.add")).build();
		addButton.active = false;
		hudButton = new IconButton(BUTTON, 16, true, () -> SharedTodoClient.isHudHidden() ? HUD_HIDDEN : HUD_SHOWN,
				Component.translatable("shared-todo.hud.title"), () -> minecraft.gui.setScreen(new HudScreen(this)))
				.withTooltip(Component.translatable("shared-todo.hud.title"));
		shareButton = new IconButton(BUTTON, 16, true, () -> SHARE, Component.translatable("shared-todo.share.title"),
				() -> minecraft.gui.setScreen(new ShareScreen(this, session)))
				.withTooltip(Component.translatable("shared-todo.share.title"));
		acceptButton = Button.builder(Component.translatable("shared-todo.invite.accept"), button -> session.accept(inviter())).size(44, 16)
				.tooltip(Component.translatable("shared-todo.invite.accept.hint")).build();
		declineButton = Button.builder(Component.translatable("shared-todo.invite.decline"), button -> session.decline(inviter())).size(44, 16).build();
		list = new RowList(minecraft);

		addRenderableWidget(input);
		addRenderableWidget(addButton);
		addRenderableWidget(acceptButton);
		addRenderableWidget(declineButton);
		addRenderableWidget(list);
		addRenderableWidget(hudButton);
		addRenderableWidget(shareButton);
		repositionElements();
	}

	@Override
	protected void setInitialFocus() {
		setInitialFocus(input);
	}

	@Override
	public void added() {
		if (isInitialized()) {
			refresh();
		}
	}

	private @Nullable String inviter() {
		return session.pendingInvites().stream().findFirst().orElse(null);
	}

	private void addItem() {
		if (session.add(input.getValue()) != null) {
			input.setValue("");
			list.setScrollAmount(0);
		}
		setFocused(input);
	}

	@Override
	void arrange() {
		int right = left + CONTENT_WIDTH;
		shareButton.setPosition(right - BUTTON, top);
		hudButton.setPosition(right - 2 * BUTTON - GAP, top);
		int y = top + BUTTON + GAP;
		boolean invited = inviter() != null;
		acceptButton.setVisible(invited);
		declineButton.setVisible(invited);
		if (invited) {
			declineButton.setPosition(right - 44 - 2, y + 2);
			acceptButton.setPosition(right - 2 * 44 - 4, y + 2);
			y += BUTTON + GAP;
		}
		input.setPosition(left, y);
		addButton.setPosition(right - BUTTON, y);
		y += BUTTON + GAP;
		list.updateSizeAndPosition(CONTENT_WIDTH, bottom - y, left, y);
	}

	@Override
	void refresh() {
		arrange();
		Board board = session.board();
		List<TodoItem> doing = board.items(TodoItem.State.DOING);
		List<TodoItem> open = board.items(TodoItem.State.OPEN);
		List<TodoItem> done = board.items(TodoItem.State.DONE);
		// ja: 新しく足したものと、終えたばかりのものを上に出す。
		Map<String, ItemRow> next = new HashMap<>();
		List<Row> rows = new ArrayList<>();
		doing.reversed().forEach(item -> rows.add(rowFor(item, next)));
		open.reversed().forEach(item -> rows.add(rowFor(item, next)));
		if (!done.isEmpty()) {
			rows.add(new DoneHeader(done.size()));
			done.reversed().forEach(item -> rows.add(rowFor(item, next)));
		}
		itemRows = next;
		list.setRows(rows);
	}

	/** ja: 変わっていない行は使い回し、編集中の文字を失わないようにする。 */
	private ItemRow rowFor(TodoItem item, Map<String, ItemRow> next) {
		ItemRow row = itemRows.get(item.id());
		boolean edit = item.id().equals(editing);
		String note = session.board().note(item.id());
		if (row == null || edit != (row.editor != null) || !edit && !(row.item.equals(item) && row.noteText.equals(note))) {
			row = new ItemRow(item, note, edit);
		}
		next.put(item.id(), row);
		return row;
	}

	private void startEditing(String id) {
		editing = id;
		refresh();
		ItemRow row = itemRows.get(editing);
		setFocused(list);
		list.setFocused(row);
		row.setFocused(row.editor);
	}

	private void stopEditing(boolean save) {
		String id = editing;
		if (id == null) {
			return;
		}
		String text = itemRows.get(id) == null ? "" : itemRows.get(id).editor.getValue();
		editing = null;
		if (save) {
			session.setText(id, text);
		}
		refresh();
		setFocused(input);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (editing != null && (event.isEscape() || event.isConfirmation())) {
			stopEditing(!event.isEscape());
			return true;
		}
		if (event.isConfirmation() && getFocused() == input) {
			addItem();
			return true;
		}
		return super.keyPressed(event);
	}

	@Override
	public void tick() {
		if (nextToEdit != null) {
			String id = nextToEdit;
			nextToEdit = null;
			stopEditing(true);
			if (itemRows.containsKey(id)) {
				startEditing(id);
			}
		}
		ItemRow row = editing == null ? null : itemRows.get(editing);
		if (editing != null && (row == null || !row.editor.isFocused() || getFocused() != list)) {
			stopEditing(true);
		}
	}

	@Override
	public void removed() {
		if (editing != null) {
			stopEditing(true);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title, left, top + 6, WHITE);
		extractMembers(graphics);
		String inviter = inviter();
		if (inviter != null) {
			int y = acceptButton.getY() - 2;
			graphics.outline(left, y, CONTENT_WIDTH, BUTTON, GOLD);
			PlayerFaces.extract(graphics, inviter, left + 4, y + 4, FACE, WHITE);
			Component text = Component.translatable("shared-todo.invite.banner", inviter);
			graphics.textRenderer().acceptScrolling(text, left + 20, left + 20, acceptButton.getX() - 4, y, y + BUTTON);
		}
		if (list.children().isEmpty()) {
			int y = (list.getY() + list.getBottom()) / 2;
			graphics.centeredText(font, Component.translatable("shared-todo.empty"), width / 2, y - 10, GRAY);
			graphics.centeredText(font, Component.translatable("shared-todo.empty.hint"), width / 2, y + 2, DARK_GRAY);
		}
	}

	private void extractMembers(GuiGraphicsExtractor graphics) {
		int x = hudButton.getX() - GAP - FACE;
		int limit = left + font.width(title) + GAP;
		for (String name : session.board().membersExcept(session.self())) {
			if (x < limit) {
				break;
			}
			PlayerFaces.extract(graphics, name, x, top + 4, FACE, session.isConnected(name) ? WHITE : 0x60FFFFFF);
			if (graphics.mouseX() >= x && graphics.mouseX() < x + FACE && graphics.mouseY() >= top + 4 && graphics.mouseY() < top + 4 + FACE) {
				graphics.setTooltipForNextFrame(Component.literal(name), graphics.mouseX(), graphics.mouseY());
			}
			x -= FACE + 2;
		}
	}

	private final class ItemRow extends Row {
		private static final int CHECKBOX = 17;
		private static final int DELETE_SIZE = 14;
		private static final int DOING_SIZE = 16;
		private static final int NOTE_SIZE = 16;
		private static final int FACES_WIDTH = PlayerFaces.rowWidth(FACE);
		private static final int TEXT_LEFT = CHECKBOX + 6;
		private static final int TEXT_WIDTH = CONTENT_WIDTH - 8 - TEXT_LEFT - DOING_SIZE - NOTE_SIZE - FACES_WIDTH - DELETE_SIZE - 20;

		private final TodoItem item;
		private final String noteText;
		private final IconButton checkbox;
		private final @Nullable EditBox editor;
		private final AbstractWidget body;
		private final DoingButton doing;
		private final NoteButton note;
		private final AssigneesButton assignees;
		private final IconButton delete;

		ItemRow(TodoItem item, String noteText, boolean edit) {
			super(item.id(), Math.max(1, edit ? 1 : lines(item).size()) * LINE + 12);
			this.item = item;
			this.noteText = noteText;
			checkbox = add(new IconButton(CHECKBOX, CHECKBOX, false, () -> item.isDone() ? CHECKED : UNCHECKED,
					Component.translatable(item.isDone() ? "shared-todo.item.reopen" : "shared-todo.item.finish", item.text()),
					() -> session.toggleDone(item.id())));
			if (edit) {
				editor = new EditBox(font, TEXT_WIDTH + 4, 18, Component.translatable("shared-todo.item.edit", item.text()));
				editor.setMaxLength(TodoItem.MAX_TEXT);
				editor.setValue(item.text());
				body = add(editor);
			} else {
				editor = null;
				body = add(new TextButton(item));
			}
			doing = add(new DoingButton(item));
			doing.setVisible(!item.isDone());
			note = add(new NoteButton(item, noteText));
			assignees = add(new AssigneesButton(item));
			delete = add(new IconButton(DELETE_SIZE, DELETE_SIZE, false, () -> DELETE,
					Component.translatable("shared-todo.item.delete", item.text()), () -> session.delete(item.id())));
		}

		private static List<FormattedCharSequence> lines(TodoItem item) {
			Component text = item.isDone()
					? Component.literal(item.text()).withStyle(ChatFormatting.STRIKETHROUGH)
					: Component.literal(item.text());
			return Minecraft.getInstance().font.split(text, TEXT_WIDTH);
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			boolean active = hovered || isFocused();
			if (active) {
				graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight() - 1, 0x18FFFFFF);
			}
			if (item.isDoing()) {
				graphics.fill(getX(), getY(), getX() + 1, getY() + getHeight() - 1, GOLD);
			}
			int middle = getY() + (getHeight() - 1) / 2;
			int right = getX() + getWidth();
			place(checkbox, getX() + 2, middle - CHECKBOX / 2, graphics);
			place(body, getX() + TEXT_LEFT, middle - body.getHeight() / 2, graphics);
			// ja: 置き場所は毎回決める。描かないだけでも、キーボードでの移動先としては生きている。
			assignees.setPosition(right - DELETE_SIZE - 2 - 6 - FACES_WIDTH, middle - FACE / 2);
			note.setPosition(assignees.getX() - 4 - NOTE_SIZE, middle - NOTE_SIZE / 2);
			doing.setPosition(note.getX() - 2 - DOING_SIZE, middle - DOING_SIZE / 2);
			delete.setPosition(right - DELETE_SIZE - 2, middle - DELETE_SIZE / 2);
			if (active || item.isDoing()) {
				doing.extractRenderState(graphics);
			}
			if (active || !noteText.isEmpty()) {
				note.extractRenderState(graphics);
			}
			if (active || !item.assignees().isEmpty()) {
				assignees.extractRenderState(graphics);
			}
			if (active) {
				delete.extractRenderState(graphics);
			}
		}
	}

	private final class TextButton extends AbstractButton {
		private final TodoItem item;
		private final List<FormattedCharSequence> lines;

		TextButton(TodoItem item) {
			super(0, 0, ItemRow.TEXT_WIDTH, ItemRow.lines(item).size() * LINE, Component.translatable("shared-todo.item.edit", item.text()));
			this.item = item;
			this.lines = ItemRow.lines(item);
		}

		@Override
		public void onPress(InputWithModifiers event) {
			// ja: クリックの処理は、最後に押された行へフォーカスを移す。行を差し替えるのはその後にする。
			nextToEdit = item.id();
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics) {
			int color = item.isDone() ? DARK_GRAY : isFocused() ? GOLD : WHITE;
			for (int i = 0; i < lines.size(); i++) {
				graphics.text(font, lines.get(i), getX(), getY() + 1 + i * LINE, color);
			}
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	private final class DoingButton extends AbstractButton {
		private final TodoItem item;

		DoingButton(TodoItem item) {
			super(0, 0, ItemRow.DOING_SIZE, ItemRow.DOING_SIZE,
					Component.translatable(item.isDoing() ? "shared-todo.item.pause" : "shared-todo.item.start", item.text()));
			this.item = item;
			setTooltip(Tooltip.create(Component.translatable(item.isDoing() ? "shared-todo.item.pause.hint" : "shared-todo.item.start.hint")));
		}

		@Override
		public void onPress(InputWithModifiers event) {
			session.toggleDoing(item.id());
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics) {
			DoingIcon.extract(graphics, item.isDoing(), getX(), getY(), width, isHighlighted() || item.isDoing() ? WHITE : 0x90FFFFFF);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	private final class NoteButton extends AbstractButton {
		private static final Identifier BOOK = Identifier.withDefaultNamespace("textures/item/writable_book.png");

		private final TodoItem item;
		private final boolean empty;

		NoteButton(TodoItem item, String note) {
			super(0, 0, ItemRow.NOTE_SIZE, ItemRow.NOTE_SIZE,
					Component.translatable(note.isEmpty() ? "shared-todo.note.add" : "shared-todo.note.open", item.text()));
			this.item = item;
			this.empty = note.isEmpty();
			setTooltip(Tooltip.create(empty ? Component.translatable("shared-todo.note.add.hint") : Component.literal(note)));
		}

		@Override
		public void onPress(InputWithModifiers event) {
			minecraft.gui.setScreen(new NoteScreen(TodoScreen.this, session, item.id()));
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics) {
			graphics.blit(GuiPipeline.TEXTURED, BOOK, getX(), getY(), 0, 0, width, height, 16, 16, 16, 16,
					isHighlighted() || !empty ? WHITE : 0x90FFFFFF);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	private final class AssigneesButton extends AbstractButton {
		private final TodoItem item;

		AssigneesButton(TodoItem item) {
			super(0, 0, ItemRow.FACES_WIDTH, FACE, label(item));
			this.item = item;
			setTooltip(Tooltip.create(getMessage()));
		}

		private static Component label(TodoItem item) {
			return item.assignees().isEmpty()
					? Component.translatable("shared-todo.assign.title")
					: Component.translatable("shared-todo.item.assigned", String.join(", ", item.assignees()));
		}

		@Override
		public void onPress(InputWithModifiers event) {
			minecraft.gui.setScreen(new AssignScreen(TodoScreen.this, session, item.id()));
		}

		@Override
		protected void extractContents(GuiGraphicsExtractor graphics) {
			if (item.assignees().isEmpty()) {
				graphics.blitSprite(GuiPipeline.TEXTURED, ASSIGN.get(true, isHighlighted()), getRight() - 14, getY() - 2, 16, 16);
				return;
			}
			if (isHighlighted()) {
				int faces = Math.min(item.assignees().size(), 3) * (FACE + 1) - 1;
				graphics.outline(getRight() - faces - 1, getY() - 1, faces + 2, FACE + 2, WHITE);
			}
			PlayerFaces.extractRow(graphics, item.assignees(), getRight(), getY(), FACE, item.isDone() ? 0x80FFFFFF : WHITE);
		}

		@Override
		protected void updateWidgetNarration(NarrationElementOutput output) {
			defaultButtonNarrationText(output);
		}
	}

	private final class DoneHeader extends Row {
		private final Component label;
		private final Button clear;

		DoneHeader(int count) {
			super("done", 22);
			label = Component.translatable("shared-todo.done", count);
			clear = add(Button.builder(Component.translatable("shared-todo.done.clear"), button -> session.deleteDone()).size(56, 16)
					.tooltip(Component.translatable("shared-todo.done.clear.hint")).build());
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			int y = getY() + 7;
			graphics.text(font, label, getX() + 2, y, GRAY);
			int buttonX = getX() + getWidth() - clear.getWidth();
			graphics.horizontalLine(getX() + 6 + font.width(label), buttonX - 5, y + 4, 0x40FFFFFF);
			place(clear, buttonX, getY() + 3, graphics);
		}
	}
}
