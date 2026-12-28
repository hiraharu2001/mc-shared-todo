package io.github.hiraharu2001.sharedtodo.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.hiraharu2001.sharedtodo.core.FakeServer.Player;
import java.util.List;
import org.junit.jupiter.api.Test;

class ShareSessionTest {
	private final FakeServer server = new FakeServer();

	private void share(Player from, Player to) {
		from.session.invite(to.name, "一緒に使いませんか？");
		server.run(200);
		assertEquals(List.of(from.name), to.invitedBy);
		to.session.accept(from.name);
		server.run(400);
	}

	private static void assertSame(Player... players) {
		for (Player player : players) {
			assertEquals(players[0].board.digest(), player.board.digest(), player.name);
		}
	}

	@Test
	void 招待を受けるとふたりのリストが合わさる() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		a.session.add("木を集める");
		b.session.add("羊を連れてくる");
		share(a, b);
		assertEquals(List.of("木を集める", "羊を連れてくる"), a.open());
		assertSame(a, b);
		assertTrue(a.session.isConnected("Bob") && b.session.isConnected("Alice"));
	}

	@Test
	void 変更はその場で相手に届く() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("ネザーに行く").id();
		server.run(60);
		b.session.toggleDoing(id);
		server.run(60);
		assertTrue(a.board.item(id).isDoing());
		assertEquals(List.of("Bob"), a.board.item(id).assignees());
		b.session.toggleDone(id);
		server.run(60);
		assertTrue(a.board.item(id).isDone());
		a.session.deleteDone();
		server.run(60);
		assertTrue(b.board.items(TodoItem.State.DONE).isEmpty());
		assertSame(a, b);
	}

	@Test
	void 担当は何人でも付け外しでき作業中にしても変わらない() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("屋根").id();
		a.session.toggleAssignee(id, "Bob");
		a.session.toggleAssignee(id, "Alice");
		server.run(100);
		b.session.toggleDoing(id);
		server.run(100);
		b.session.toggleDoing(id);
		server.run(100);
		assertEquals(List.of("Alice", "Bob"), b.board.item(id).assignees());
		assertTrue(b.board.item(id).isOpen());
		b.session.toggleAssignee(id, "Alice");
		server.run(100);
		assertEquals(List.of("Bob"), a.board.item(id).assignees());
		assertSame(a, b);
	}

	@Test
	void 担当が上限まで付いた長い項目も一通に収まる() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("あ".repeat(TodoItem.MAX_TEXT)).id();
		for (int i = 0; i < TodoItem.MAX_ASSIGNEES + 1; i++) {
			a.session.toggleAssignee(id, "Player_Name_123" + i);
		}
		server.run(200);
		assertEquals(TodoItem.MAX_ASSIGNEES, b.board.item(id).assignees().size());
		assertSame(a, b);
	}

	@Test
	void 前の版で保存した項目も読める() {
		Board board = Board.fromLines(List.of("☐ 木を集める ‹abcde.2.mjq3k9zz.Steve›"));
		assertEquals(List.of("Steve"), board.item("abcde").assignees());
	}

	@Test
	void 招待を受けるまでは何も渡さない() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		a.session.add("ひみつ");
		a.session.invite("Bob", "どうぞ");
		server.run(400);
		assertTrue(b.open().isEmpty());
		assertTrue(server.log.stream().noneMatch(line -> line.contains("ひみつ")));
	}

	@Test
	void メンバーでない人の書き込みは無視する() {
		Player a = server.join("Alice", new Board());
		assertTrue(a.session.receive("Mallory", "[TODO] ☐ いたずら ‹abcde.1.1›"));
		assertTrue(a.session.receive("Mallory", "[TODO] ‹+Mallory.9›"));
		assertTrue(a.open().isEmpty());
		assertFalse(a.board.isMember("Mallory"));
	}

	@Test
	void ふつうの会話は横取りしない() {
		Player a = server.join("Alice", new Board());
		assertFalse(a.session.receive("Bob", "[TODO] 牛乳を買う"));
		assertFalse(a.session.receive("Bob", "☐ 木 ‹abcde.1.1›"));
	}

	@Test
	void 不在のあいだの変更は次に会ったときにそろう() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String shared = a.session.add("最初の項目").id();
		server.run(60);

		server.quit(b);
		server.run(20);
		a.session.toggleDone(shared);
		a.session.add("Bob がいない間の項目");
		server.run(100);
		server.quit(a);

		b = server.join("Bob", b.board);
		server.run(100);
		b.session.add("Alice がいない間の項目");
		server.run(100);

		a = server.join("Alice", a.board);
		server.run(400);
		assertSame(a, b);
		assertEquals(List.of("Alice がいない間の項目", "Bob がいない間の項目"), a.open());
		assertTrue(b.board.item(shared).isDone());
	}

	@Test
	void 不在のあいだに同じ項目を別々に直しても食い違わない() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("元の文").id();
		server.run(60);
		server.quit(b);
		server.run(20);
		a.session.setText(id, "Alice の文");
		b.session.setText(id, "Bob の文");
		b = server.join("Bob", b.board);
		server.run(400);
		assertSame(a, b);
	}

	@Test
	void 三人目を招くと全員が互いにつながる() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		Player c = server.join("Carol", new Board());
		share(a, b);
		share(b, c);
		String id = c.session.add("Carol の項目").id();
		server.run(200);
		assertEquals("Carol の項目", a.board.item(id).text());
		assertTrue(a.session.isConnected("Carol"));
		assertSame(a, b, c);
	}

	@Test
	void 大量の項目でもキックされずにそろう() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		for (int i = 0; i < 80; i++) {
			a.session.add("とても長い名前の項目".repeat(5) + i);
			b.session.add("item " + i);
		}
		share(a, b);
		server.run(3000);
		assertEquals(160, a.open().size());
		assertSame(a, b);
	}

	@Test
	void そろっていれば再会のあいさつは一往復で済む() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		a.session.add("項目");
		share(a, b);
		server.quit(b);
		server.run(20);
		server.log.clear();
		server.join("Bob", b.board);
		server.run(600);
		assertEquals(2, server.log.size(), server.log.toString());
	}

	@Test
	void 抜けたら以後の変更は届かず手元の項目は残る() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		a.session.add("共有中の項目");
		share(a, b);
		b.session.leave();
		server.run(60);
		assertFalse(a.board.isMember("Bob"));
		a.session.add("抜けた後の項目");
		server.run(200);
		assertEquals(List.of("共有中の項目"), b.open());
	}

	@Test
	void 不在のあいだに外された人も次に会ったときに知る() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		server.quit(b);
		server.run(20);
		a.session.remove("Bob");
		a.session.add("外した後の項目");
		b = server.join("Bob", b.board);
		server.run(400);
		assertEquals(List.of("Alice"), b.removedBy);
		assertTrue(b.open().isEmpty());
		assertTrue(b.board.membersExcept("Bob").isEmpty());
	}

	@Test
	void 抜けた後も招き直せる() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		b.session.leave();
		server.run(100);
		b.invitedBy.clear();
		share(a, b);
		b.session.add("戻ってきた");
		server.run(100);
		assertEquals(List.of("戻ってきた"), a.open());
		assertSame(a, b);
	}

	@Test
	void 相手がデータを失っても招き直せば元に戻る() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		a.session.add("残っている項目");
		share(a, b);
		server.quit(b);
		server.run(20);
		b = server.join("Bob", new Board());
		server.run(100);
		b.session.invite("Alice", "もう一度");
		server.run(400);
		assertTrue(a.invitedBy.isEmpty());
		assertEquals(List.of("残っている項目"), b.open());
		assertSame(a, b);
	}

	@Test
	void modを入れていない相手には招待が一通だけ読める形で届く() {
		Player a = server.join("Alice", new Board());
		server.online.put("Vanilla", new Player("Vanilla", new Board()));
		a.session.invite("Vanilla", "一緒に使いませんか？");
		server.run(1000);
		assertEquals(1, server.log.size());
		assertTrue(server.log.getFirst().startsWith("Alice>Vanilla [TODO] 一緒に使いませんか？"));
	}

	@Test
	void 保存して読み直しても同じリストになる() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		a.session.toggleDone(a.session.add("終わった項目").id());
		String shared = a.session.add("担当のある項目").id();
		a.session.toggleAssignee(shared, "Bob");
		a.session.toggleDoing(shared);
		a.session.delete(a.session.add("消した項目").id());
		share(a, b);
		a.session.invite("Carol", "どうぞ");
		Board loaded = Board.fromLines(a.board.toLines());
		assertEquals(a.board.digest(), loaded.digest());
		assertEquals(a.board.invited(), loaded.invited());
	}

	@Test
	void 送れない文字は入力の時点で取り除く() {
		assertEquals("＠a を倒す", TodoItem.cleanText("  @a  を§倒‹›す\n"));
		assertEquals(TodoItem.MAX_TEXT, TodoItem.cleanText("あ".repeat(200)).length());
		String emoji = TodoItem.cleanText("a" + "🐑".repeat(60));
		assertFalse(Character.isHighSurrogate(emoji.charAt(emoji.length() - 1)));
	}
}
