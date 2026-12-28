package io.github.hiraharu2001.sharedtodo.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.toasts.SystemToast;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import org.jspecify.annotations.Nullable;

public final class SharedTodoClient implements ClientModInitializer {
	private static final SystemToast.SystemToastId TOAST = new SystemToast.SystemToastId();
	private static final KeyMapping OPEN = new KeyMapping("key.shared-todo.open", InputConstants.KEY_J, KeyMapping.Category.MULTIPLAYER);

	private static @Nullable ShareSession session;
	private static @Nullable Path file;
	private static boolean changed;
	private static boolean hudHidden;
	private static int hudScale = 100;

	static @Nullable ShareSession session() {
		return session;
	}

	static boolean isHudHidden() {
		return hudHidden;
	}

	static void toggleHud() {
		hudHidden = !hudHidden;
		BoardStore.setHudHidden(hudHidden);
	}

	/** ja: プレイ中の表示の大きさ（%）。 */
	static int hudScale() {
		return hudScale;
	}

	static void setHudScale(int percent) {
		hudScale = percent;
	}

	@Override
	public void onInitializeClient() {
		hudHidden = BoardStore.isHudHidden();
		hudScale = BoardStore.hudScale();
		KeyMappingHelper.registerKeyMapping(OPEN);
		HudElementRegistry.attachElementAfter(VanillaHudElements.SCOREBOARD, Identifier.fromNamespaceAndPath("shared-todo", "list"), new TodoHud());
		ClientPlayConnectionEvents.JOIN.register((listener, sender, minecraft) -> open(listener, minecraft));
		ClientPlayConnectionEvents.DISCONNECT.register((listener, minecraft) -> close());
		ClientTickEvents.END_CLIENT_TICK.register(SharedTodoClient::tick);
		ClientReceiveMessageEvents.ALLOW_CHAT.register((shown, message, sender, type, time) ->
				message == null || sender == null || !consume(sender.name(), message));
		ClientReceiveMessageEvents.ALLOW_GAME.register((message, overlay) ->
				session == null || !isFilteredNotice(message) || !session.onFiltered());
	}

	private static void open(ClientPacketListener connection, Minecraft minecraft) {
		close();
		String self = minecraft.player.getGameProfile().name();
		file = BoardStore.fileForCurrentWorld(minecraft);
		session = new ShareSession(self, BoardStore.load(file), new ShareSession.Port() {
			@Override
			public Set<String> online() {
				Set<String> names = new HashSet<>();
				for (PlayerInfo player : connection.getOnlinePlayers()) {
					names.add(player.getProfile().name());
				}
				return names;
			}

			@Override
			public void send(String player, String message) {
				connection.sendCommand("msg " + player + " " + message);
			}
		}, new ShareSession.Listener() {
			@Override
			public void changed() {
				changed = true;
			}

			@Override
			public void invited(String from) {
				toast(Component.translatable("shared-todo.toast.invited", from),
						Component.translatable("shared-todo.toast.invited.hint", OPEN.getTranslatedKeyMessage()));
				changed = true;
			}

			@Override
			public void removed(String by) {
				toast(Component.translatable("shared-todo.toast.removed"), Component.translatable("shared-todo.toast.removed.hint", by));
			}
		});
	}

	private static void toast(Component title, Component message) {
		SystemToast.addOrUpdate(Minecraft.getInstance().gui.toastManager(), TOAST, title, message);
	}

	private static void close() {
		if (session != null) {
			BoardStore.save(file, session.board());
			session = null;
		}
	}

	private static void tick(Minecraft minecraft) {
		if (session == null) {
			return;
		}
		session.tick();
		while (OPEN.consumeClick()) {
			if (minecraft.gui.screen() == null) {
				// ja: 招待のトーストが、返事をするボタンに重なる。
				SystemToast.forceHide(minecraft.gui.toastManager(), TOAST);
				minecraft.gui.setScreen(new TodoScreen(session));
			}
		}
		if (changed) {
			changed = false;
			BoardStore.save(file, session.board());
			if (minecraft.gui.screen() instanceof PanelScreen screen) {
				screen.refresh();
			}
		}
	}

	private static boolean consume(String sender, PlayerChatMessage message) {
		if (session == null) {
			return false;
		}
		String content = message.signedContent();
		if (sender.equals(session.self())) {
			return session.onEcho(content);
		}
		if (!ShareSession.isWireMessage(content)) {
			return false;
		}
		if (message.filterMask().isEmpty()) {
			session.receive(sender, content);
		} else {
			session.receiveMasked(sender, message.filterMask().apply(content));
		}
		return true;
	}

	/** ja: 送った通信文がフィルターで捨てられたという、サーバーからの知らせ。 */
	private static boolean isFilteredNotice(Component message) {
		return message.getContents() instanceof TranslatableContents contents && contents.getKey().equals("chat.filtered_full");
	}
}
