package io.github.hiraharu2001.sharedtodo.client;

import io.github.hiraharu2001.sharedtodo.core.Board;
import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

final class ShareScreen extends PanelScreen {
	private static final int BUTTON_HEIGHT = 20;

	private final TodoScreen parent;
	private RowList list;
	private Button leaveButton;
	private Button backButton;

	ShareScreen(TodoScreen parent, ShareSession session) {
		super(Component.translatable("shared-todo.share.title"), session);
		this.parent = parent;
	}

	@Override
	protected void init() {
		list = addRenderableWidget(new RowList(minecraft));
		leaveButton = addRenderableWidget(Button.builder(Component.translatable("shared-todo.share.leave"), button -> session.leave())
				.size((CONTENT_WIDTH - GAP) / 2, BUTTON_HEIGHT).tooltip(Component.translatable("shared-todo.share.leave.hint")).build());
		backButton = addRenderableWidget(Button.builder(CommonComponents.GUI_BACK, button -> onClose())
				.size((CONTENT_WIDTH - GAP) / 2, BUTTON_HEIGHT).build());
		repositionElements();
	}

	@Override
	void arrange() {
		int listTop = top + 28;
		list.updateSizeAndPosition(CONTENT_WIDTH, bottom - BUTTON_HEIGHT - GAP - listTop, left, listTop);
		leaveButton.setPosition(left, bottom - BUTTON_HEIGHT);
		backButton.setPosition(left + CONTENT_WIDTH - backButton.getWidth(), bottom - BUTTON_HEIGHT);
	}

	@Override
	void refresh() {
		Board board = session.board();
		List<String> members = board.membersExcept(session.self());
		Set<String> others = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
		others.addAll(board.invited());
		for (PlayerInfo player : minecraft.player.connection.getListedOnlinePlayers()) {
			others.add(player.getProfile().name());
		}
		others.removeAll(members);
		others.remove(session.self());
		List<Row> rows = new ArrayList<>();
		members.forEach(name -> rows.add(new PlayerRow(name)));
		others.forEach(name -> rows.add(new PlayerRow(name)));
		list.setRows(rows);
		leaveButton.active = !members.isEmpty();
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.text(font, title, left, top + 2, WHITE);
		graphics.text(font, Component.translatable("shared-todo.share.hint"), left, top + 14, GRAY);
		if (list.children().isEmpty()) {
			graphics.centeredText(font, Component.translatable("shared-todo.share.alone"), width / 2, (list.getY() + list.getBottom()) / 2 - 4, GRAY);
		}
	}

	private final class PlayerRow extends Row {
		private static final int FACE = 16;

		private final String name;
		private final Component status;
		private final int statusColor;
		private final Button action;

		PlayerRow(String name) {
			super(name, 26);
			this.name = name;
			boolean online = minecraft.player.connection.getPlayerInfo(name) != null;
			if (session.board().isMember(name)) {
				boolean connected = session.isConnected(name);
				int undelivered = session.undelivered(name);
				status = undelivered > 0
						? Component.translatable("shared-todo.share.undelivered", undelivered)
						: Component.translatable(connected ? "shared-todo.share.connected" : online ? "shared-todo.share.waiting" : "shared-todo.share.offline");
				statusColor = undelivered > 0 ? GOLD : connected ? GREEN : DARK_GRAY;
				action = button("shared-todo.share.remove", () -> session.remove(name));
			} else if (session.board().invited().contains(name)) {
				status = Component.translatable("shared-todo.share.invited");
				statusColor = GOLD;
				action = button("gui.cancel", () -> session.remove(name));
			} else {
				status = Component.translatable("shared-todo.share.online");
				statusColor = DARK_GRAY;
				action = button("shared-todo.share.invite",
						() -> session.invite(name, Component.translatable("shared-todo.invite.message").getString()));
				action.active = ShareSession.isPlainName(name);
			}
			add(action);
		}

		private static Button button(String key, Runnable onPress) {
			return Button.builder(Component.translatable(key), button -> onPress.run()).size(60, 18).build();
		}

		@Override
		public void extractContent(GuiGraphicsExtractor graphics, boolean hovered) {
			PlayerFaces.extract(graphics, name, getX() + 2, getY() + 5, FACE, WHITE);
			graphics.text(font, name, getX() + FACE + 8, getY() + 4, WHITE);
			graphics.text(font, status, getX() + FACE + 8, getY() + 14, statusColor);
			place(action, getX() + getWidth() - action.getWidth(), getY() + 4, graphics);
		}
	}
}
