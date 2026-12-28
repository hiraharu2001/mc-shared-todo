package io.github.hiraharu2001.sharedtodo.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.sun.net.httpserver.HttpServer;
import io.github.hiraharu2001.sharedtodo.core.ShareSession;
import io.github.hiraharu2001.sharedtodo.core.TodoItem;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;

public final class SharedTodoGameTest implements FabricClientGameTest {
	private static final String LINK = "https://ja.minecraft.wiki/w/%E9%9A%8E%E6%AE%B5";
	private static final String LONG_NOTE = "掘る場所の候補\n" + LINK + "?a=@b#c\n" + "Y -59 あたりを、溶岩に気を付けて掘る。".repeat(10);
	private static final int PORT = 25599;
	private static final int FILTER_PORT = 25598;
	private static final int OTHER_PLAYER_TIMEOUT = 20 * 180;
	private static final int SYNC_TIMEOUT = 20 * 90;

	@Override
	public void runTest(ClientGameTestContext context) {
		context.runOnClient(minecraft -> {
			minecraft.options.guiScale().set(3);
			minecraft.getLanguageManager().setSelected("ja_jp");
			minecraft.reloadResourcePacks();
		});
		context.waitFor(minecraft -> minecraft.gui.overlay() == null, SYNC_TIMEOUT);
		switch (System.getProperty("shared-todo.test.role", "")) {
			case "Host" -> host(context);
			case "Guest" -> guest(context);
			default -> solo(context);
		}
	}

	private static void solo(ClientGameTestContext context) {
		try (var world = context.worldBuilder().create()) {
			world.getConnection().waitForChunksRender();
			context.getInput().pressKey(InputConstants.KEY_J);
			context.waitForScreen(TodoScreen.class);
			context.takeScreenshot("solo-empty");
			for (String text : List.of("拠点に屋根を付ける", "羊を 2 匹連れてくる", "ネザー要塞を探してブレイズロッドを 10 本集めたら醸造台を作って、みんなの分のポーションを用意する", "ダイヤを掘る")) {
				type(context, text);
			}
			context.runOnClient(minecraft -> {
				session().toggleDone(id("羊を 2 匹連れてくる"));
				session().toggleDoing(id("ダイヤを掘る"));
				for (String name : List.of("Alex", "Steve", "Kai", "Zuri")) {
					session().toggleAssignee(id("拠点に屋根を付ける"), name);
				}
			});
			context.waitTicks(3);
			context.takeScreenshot("solo-list");

			// ja: 文字をクリックして書き直し、Enter で確定する。
			clickText(context, "ダイヤを掘る");
			context.waitTicks(3);
			context.takeScreenshot("solo-edit");
			context.getInput().typeChars("（Y -59）");
			context.getInput().pressKey(InputConstants.KEY_RETURN);
			waitUntil(context, session -> open(session).contains("ダイヤを掘る（Y -59）"));

			context.runOnClient(minecraft -> minecraft.gui.setScreen(new AssignScreen((TodoScreen) minecraft.gui.screen(), session(), id("拠点に屋根を付ける"))));
			context.waitTicks(3);
			clickWidget(context, widget -> widget.getMessage().equals(Component.translatable("shared-todo.assign.remove", "Kai")));
			context.waitTicks(3);
			context.takeScreenshot("solo-assign");
			check(context.computeOnClient(minecraft -> !session().board().item(id("拠点に屋根を付ける")).assignees().contains("Kai")), "担当から外れない");
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitForScreen(TodoScreen.class);

			note(context);

			// ja: Esc は編集だけを取り消し、画面は閉じない。
			clickText(context, "ダイヤを掘る（Y -59）");
			context.waitTicks(3);
			context.getInput().typeChars("取り消す文字");
			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(3);
			check(context.computeOnClient(minecraft -> minecraft.gui.screen() instanceof TodoScreen), "Esc で画面まで閉じた");
			check(context.computeOnClient(minecraft -> open(session()).contains("ダイヤを掘る（Y -59）")), "Esc で編集が取り消されない");

			context.getInput().pressKey(InputConstants.KEY_ESCAPE);
			context.waitTicks(3);
			context.takeScreenshot("solo-hud");

			context.setScreen(() -> new HudScreen(null));
			context.waitTicks(3);
			context.takeScreenshot("solo-hud-settings");
			// ja: つまみの右端を押すと最大になる。
			click(context, 16 + 150 - 5, context.computeOnClient(minecraft -> minecraft.getWindow().getGuiScaledHeight()) - 16 - 86 + 50);
			context.waitTicks(3);
			check(SharedTodoClient.hudScale() == TodoHud.MAX_SCALE, "大きさが最大にならない: " + SharedTodoClient.hudScale());
			context.takeScreenshot("solo-hud-max");
			context.getInput().pressKey(InputConstants.KEY_LEFT);
			context.waitTicks(3);
			check(SharedTodoClient.hudScale() == TodoHud.MAX_SCALE - 10, "キーで大きさが変わらない: " + SharedTodoClient.hudScale());
			context.runOnClient(minecraft -> SharedTodoClient.setHudScale(TodoHud.MIN_SCALE));
			context.setScreen(() -> null);
			context.waitTicks(3);
			context.takeScreenshot("solo-hud-min");
			check(BoardStore.hudScale() == TodoHud.MIN_SCALE, "大きさが保存されない");
		}
		context.waitTicks(5);
	}

	/** ja: Realms のチャットフィルターの代わり。3 通に 1 通を丸ごと捨てさせる。 */
	private static HttpServer startFilter(AtomicInteger dropped) {
		try {
			AtomicInteger received = new AtomicInteger();
			HttpServer filter = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), FILTER_PORT), 0);
			filter.createContext("/", exchange -> {
				exchange.getRequestBody().readAllBytes();
				boolean drop = exchange.getRequestURI().getPath().endsWith("chat") && received.incrementAndGet() % 3 == 0;
				if (drop) {
					dropped.incrementAndGet();
				}
				byte[] body = ("{\"response\":" + !drop + "}").getBytes(StandardCharsets.UTF_8);
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			filter.start();
			return filter;
		} catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

	private static void note(ClientGameTestContext context) {
		String item = "拠点に屋根を付ける";
		clickWidget(context, widget -> widget.getMessage().equals(Component.translatable("shared-todo.note.add", item)));
		context.waitForScreen(NoteScreen.class);
		context.getInput().typeChars("屋根の形はこれを参考にする");
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.getInput().typeChars(LINK + " （階段の並べ方）");
		context.waitTicks(3);
		context.takeScreenshot("solo-note-edit");
		context.clickScreenButton("shared-todo.note.save");
		context.waitTicks(3);
		context.takeScreenshot("solo-note");
		check(context.computeOnClient(minecraft -> session().board().note(id(item))).equals("屋根の形はこれを参考にする\n" + LINK + " （階段の並べ方）"), "メモが保存されない");

		// ja: 2 行目の先頭にある URL を押すと、バニラの確認画面が開く。
		double[] link = context.computeOnClient(minecraft -> {
			PanelScreen.Row row = rows(minecraft).findFirst().orElseThrow();
			return new double[] {row.getX() + 20, row.getY() + 4 + 9 + 4};
		});
		click(context, link[0], link[1]);
		context.waitForScreen(ConfirmLinkScreen.class);
		context.waitTicks(3);
		context.takeScreenshot("solo-note-link");
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitForScreen(NoteScreen.class);
		context.getInput().pressKey(InputConstants.KEY_ESCAPE);
		context.waitForScreen(TodoScreen.class);
		hover(context, widget -> widget.getMessage().equals(Component.translatable("shared-todo.note.open", item)));
		context.waitTicks(3);
		context.takeScreenshot("solo-note-hover");
	}

	private static void host(ClientGameTestContext context) {
		AtomicInteger dropped = new AtomicInteger();
		HttpServer filter = startFilter(dropped);
		try {
			host(context, dropped);
		} finally {
			filter.stop(0);
		}
	}

	private static void host(ClientGameTestContext context, AtomicInteger dropped) {
		Properties properties = new Properties();
		properties.setProperty("text-filtering-config", "{\"apiServer\":\"http://localhost:" + FILTER_PORT + "\",\"apiKey\":\"test\"}");
		properties.setProperty("max-players", "2");
		properties.setProperty("white-list", "false");
		properties.setProperty("server-port", Integer.toString(PORT));
		try (var server = context.worldBuilder().createServer(properties); var connection = server.connect()) {
			connection.waitForChunksRender();
			context.runOnClient(minecraft -> {
				session().add("拠点に屋根を付ける");
				session().add("ダイヤを掘る");
			});
			context.waitFor(minecraft -> minecraft.getConnection().getPlayerInfo("Guest") != null, OTHER_PLAYER_TIMEOUT);
			server.runOnServer(minecraft -> {
				ServerPlayer player = minecraft.getPlayerList().getPlayerByName("Host");
				ClientInformation old = player.clientInformation();
				player.updateOptions(new ClientInformation(old.language(), old.viewDistance(), old.chatVisibility(), old.chatColors(),
						old.modelCustomisation(), old.mainHand(), true, old.allowsListing(), old.particleStatus()));
			});

			context.getInput().pressKey(InputConstants.KEY_J);
			context.waitForScreen(TodoScreen.class);
			context.runOnClient(minecraft -> minecraft.gui.setScreen(new ShareScreen((TodoScreen) minecraft.gui.screen(), session())));
			context.waitTicks(3);
			screenshotWithoutToasts(context, "host-share-before");
			clickRowButton(context, "shared-todo.share.invite");
			context.waitTicks(3);
			screenshotWithoutToasts(context, "host-share-invited");
			waitUntil(context, session -> session.isConnected("Guest"));
			waitUntil(context, session -> open(session).contains("羊を連れてくる"));
			context.waitTicks(3);
			screenshotWithoutToasts(context, "host-share-connected");

			context.runOnClient(minecraft -> {
				session().toggleAssignee(id("ダイヤを掘る"), "Host");
				session().toggleAssignee(id("ダイヤを掘る"), "Guest");
				session().setNote(id("ダイヤを掘る"), LONG_NOTE);
			});
			waitUntil(context, session -> session.board().items(TodoItem.State.DONE).stream().anyMatch(item -> item.text().equals("拠点に屋根を付ける")));
			waitUntil(context, session -> session.board().items(TodoItem.State.DOING).stream().anyMatch(item -> item.assignees().equals(List.of("Guest"))));
			context.runOnClient(minecraft -> minecraft.gui.setScreen(new TodoScreen(session())));
			context.waitTicks(3);
			screenshotWithoutToasts(context, "host-list");
			context.runOnClient(minecraft -> minecraft.gui.setScreen(null));
			context.waitTicks(3);
			screenshotWithoutToasts(context, "host-hud-and-chat");

			// ja: 相手がいったん抜けているあいだの変更が、戻ったときに届くことを確かめる。
			context.waitFor(minecraft -> minecraft.getConnection().getPlayerInfo("Guest") == null, SYNC_TIMEOUT);
			context.runOnClient(minecraft -> session().add("留守中に足した項目"));
			waitUntil(context, session -> open(session).contains("届いたよ"), OTHER_PLAYER_TIMEOUT);
			check(dropped.get() > 0, "フィルターが 1 通も捨てていない");
			screenshotWithoutToasts(context, "host-after-reunion");
			context.runOnClient(minecraft -> session().leave());
			context.waitFor(minecraft -> minecraft.getConnection().getPlayerInfo("Guest") == null, SYNC_TIMEOUT);
		}
		context.waitTicks(5);
	}

	private static void guest(ClientGameTestContext context) {
		connect(context);
		context.runOnClient(minecraft -> session().add("羊を連れてくる"));
		waitUntil(context, session -> session.pendingInvites().contains("Host"), OTHER_PLAYER_TIMEOUT);
		context.waitTicks(20);
		context.takeScreenshot("guest-toast");
		context.getInput().pressKey(InputConstants.KEY_J);
		context.waitForScreen(TodoScreen.class);
		context.waitTicks(3);
		screenshotWithoutToasts(context, "guest-banner");
		context.clickScreenButton("shared-todo.invite.accept");
		waitUntil(context, session -> open(session).contains("ダイヤを掘る"));
		waitUntil(context, session -> session.board().item(id("ダイヤを掘る")).assignees().equals(List.of("Guest", "Host")));
		waitUntil(context, session -> session.board().note(id("ダイヤを掘る")).equals(LONG_NOTE));
		context.runOnClient(minecraft -> {
			session().toggleDone(id("拠点に屋根を付ける"));
			session().toggleDoing(id("羊を連れてくる"));
		});
		context.waitTicks(100);
		screenshotWithoutToasts(context, "guest-list");
		context.runOnClient(minecraft -> minecraft.gui.setScreen(null));
		context.waitTicks(3);
		screenshotWithoutToasts(context, "guest-hud-and-chat");

		disconnect(context);
		context.waitTicks(60);
		connect(context);
		check(context.computeOnClient(minecraft -> session().board().isMember("Host")), "入り直したら共有相手を忘れた");
		waitUntil(context, session -> open(session).contains("留守中に足した項目"));
		context.runOnClient(minecraft -> session().add("届いたよ"));
		waitUntil(context, session -> !session.board().isMember("Host"));
		disconnect(context);
		context.waitTicks(5);
	}

	private static void screenshotWithoutToasts(ClientGameTestContext context, String name) {
		context.runOnClient(minecraft -> minecraft.gui.toastManager().clear());
		context.waitTick();
		context.takeScreenshot(name);
	}

	private static void connect(ClientGameTestContext context) {
		for (int attempt = 0; attempt < 60; attempt++) {
			context.runOnClient(minecraft -> {
				ServerData data = new ServerData("test", "localhost:" + PORT, ServerData.Type.OTHER);
				ConnectScreen.startConnecting(new TitleScreen(), minecraft, ServerAddress.parseString(data.ip), data, false, null);
			});
			for (int i = 0; i < 60; i++) {
				context.waitTick();
				if (context.computeOnClient(minecraft -> session() != null && minecraft.player != null && minecraft.gui.screen() == null)) {
					return;
				}
			}
		}
		throw new AssertionError("サーバーにつながらない");
	}

	private static void disconnect(ClientGameTestContext context) {
		context.runOnClient(minecraft -> minecraft.disconnectFromWorld(Component.literal("bye")));
		context.waitFor(minecraft -> minecraft.level == null);
		context.setScreen(TitleScreen::new);
	}

	private static void type(ClientGameTestContext context, String text) {
		context.getInput().typeChars(text);
		context.getInput().pressKey(InputConstants.KEY_RETURN);
		context.waitTick();
	}

	private static void click(ClientGameTestContext context, double guiX, double guiY) {
		moveTo(context, guiX, guiY);
		context.getInput().pressMouse(1);
	}

	private static void moveTo(ClientGameTestContext context, double guiX, double guiY) {
		double scale = context.computeOnClient(minecraft -> (double) minecraft.getWindow().getScreenWidth() / minecraft.getWindow().getGuiScaledWidth());
		context.getInput().setCursorPos(guiX * scale, guiY * scale);
		context.waitTick();
	}

	/** ja: clickScreenButton は一覧の行に入っているボタンを探さない。 */
	private static void clickRowButton(ClientGameTestContext context, String translationKey) {
		Component label = Component.translatable(translationKey);
		clickWidget(context, widget -> widget.getMessage().equals(label));
	}

	private static void clickText(ClientGameTestContext context, String text) {
		Component label = Component.translatable("shared-todo.item.edit", text);
		clickWidget(context, widget -> widget.getMessage().equals(label));
	}

	private static Stream<PanelScreen.Row> rows(Minecraft minecraft) {
		return minecraft.gui.screen().children().stream()
				.filter(PanelScreen.RowList.class::isInstance)
				.flatMap(list -> ((PanelScreen.RowList) list).children().stream());
	}

	private static void clickWidget(ClientGameTestContext context, Predicate<AbstractWidget> target) {
		hover(context, target);
		context.getInput().pressMouse(1);
	}

	private static void hover(ClientGameTestContext context, Predicate<AbstractWidget> target) {
		double[] center = context.computeOnClient(minecraft -> rows(minecraft)
				.flatMap(row -> row.children().stream())
				.map(AbstractWidget.class::cast)
				.filter(target)
				.map(widget -> new double[] {widget.getX() + widget.getWidth() / 2.0, widget.getY() + widget.getHeight() / 2.0})
				.findFirst().orElseThrow());
		moveTo(context, center[0], center[1]);
	}

	private static ShareSession session() {
		return SharedTodoClient.session();
	}

	private static List<String> open(ShareSession session) {
		return Stream.of(TodoItem.State.DOING, TodoItem.State.OPEN)
				.flatMap(state -> session.board().items(state).stream()).map(TodoItem::text).toList();
	}

	private static String id(String text) {
		return session().board().entries().stream()
				.filter(entry -> entry instanceof TodoItem item && item.text().equals(text))
				.findFirst().orElseThrow().key();
	}

	private static void waitUntil(ClientGameTestContext context, Predicate<ShareSession> condition) {
		waitUntil(context, condition, SYNC_TIMEOUT);
	}

	private static void waitUntil(ClientGameTestContext context, Predicate<ShareSession> condition, int timeout) {
		context.waitFor(minecraft -> session() != null && condition.test(session()), timeout);
	}

	private static void check(boolean condition, String message) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}
