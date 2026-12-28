package io.github.hiraharu2001.sharedtodo.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.hiraharu2001.sharedtodo.core.FakeServer.Player;
import java.util.ArrayList;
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
		assertTrue(a.session.receive("Mallory", Wire.PREFIX + Wire.encode(new TodoItem("abcde", 1, 1, TodoItem.State.OPEN, List.of(), "いたずら"))));
		assertTrue(a.session.receive("Mallory", Wire.PREFIX + Wire.encode(new Member("Mallory", 9, true))));
		assertTrue(a.open().isEmpty());
		assertFalse(a.board.isMember("Mallory"));
	}

	@Test
	void ふつうの会話は横取りしない() {
		Player a = server.join("Alice", new Board());
		assertFalse(a.session.receive("Bob", "[TODO] 牛乳を買う"));
		assertFalse(a.session.receive("Bob", Wire.encode(new Member("Bob", 1, true))));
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
	void 通信文が次々に捨てられても不在のあいだの変更が届く() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		for (int i = 0; i < 10; i++) {
			a.session.delete(a.session.add("消した項目 " + i).id());
		}
		server.run(600);
		server.quit(b);
		server.run(20);
		a.session.add("Bob がいない間の項目");
		a.session.add("もう 1 件");
		server.run(100);

		// ja: 3 通に 1 通を、内容しだいで捨てる。
		server.filter = message -> message.hashCode() % 3 == 0;
		b = server.join("Bob", b.board);
		server.run(4000);
		assertSame(a, b);
		assertEquals(List.of("Bob がいない間の項目", "もう 1 件"), b.open());
	}

	@Test
	void 再会時には不在のあいだに変えた項目だけを送る() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		a.session.add("前からある項目");
		server.run(100);
		server.quit(b);
		server.run(20);
		a.session.add("Bob がいない間の項目");
		server.log.clear();
		b = server.join("Bob", b.board);
		server.run(1000);
		assertSame(a, b);
		assertTrue(server.log.stream().noneMatch(line -> line.contains("前からある項目")), server.log.toString());
	}

	@Test
	void 文面そのものが通らない項目は諦めてほかの項目を届ける() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		server.filter = message -> message.contains("禁句");
		a.session.add("禁句を含む項目");
		String fixed = a.session.add("禁句その 2").id();
		a.session.add("ふつうの項目");
		server.run(3000);
		assertEquals(List.of("ふつうの項目"), b.open());
		assertEquals(2, a.session.undelivered("Bob"));

		int sent = server.log.size();
		server.run(3000);
		assertEquals(sent, server.log.size());

		a.session.setText(fixed, "書き直した項目");
		server.run(300);
		assertEquals(List.of("ふつうの項目", "書き直した項目"), b.open());
		assertEquals(1, a.session.undelivered("Bob"));
	}

	@Test
	void 一部が伏せ字になった通信文は取り込まず送り直してもらう() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		server.mask = message -> message.replace("禁句", "##");
		a.session.add("禁句を含む項目");
		a.session.add("ふつうの項目");
		server.run(3000);
		assertEquals(List.of("ふつうの項目"), b.open());
		assertEquals(1, a.session.undelivered("Bob"));
	}

	@Test
	void 応答が途絶えたら送るのをやめて次のあいさつで再開する() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		ShareSession frozen = b.session;
		b.session = null;
		a.session.add("固まっている間の項目");
		server.run(6000);
		assertFalse(a.session.isConnected("Bob"));
		int sent = server.log.size();
		server.run(3000);
		assertEquals(sent, server.log.size());

		server.quit(b);
		server.run(20);
		b = server.join("Bob", frozen.board());
		server.run(600);
		assertSame(a, b);
	}

	@Test
	void 前の版から引き継いだ食い違いも直る() {
		List<String> common = List.of("‹+Alice.1›", "‹+Bob.1›", "☐ 前からある項目 ‹aaaaa.1.my70p990›");
		List<String> ahead = new ArrayList<>(common);
		ahead.add("☐ 届いていなかった項目 ‹bbbbb.1.my70p991›");
		Player a = server.join("Alice", Board.fromLines(ahead));
		Player b = server.join("Bob", Board.fromLines(common));
		server.run(600);
		assertEquals(2, b.open().size());
		assertSame(a, b);
	}

	@Test
	void 未達の覚えが失われていても最後の確認で直る() {
		List<String> lines = List.of("‹+Alice.1›", "‹+Bob.1›");
		Board ahead = Board.fromLines(lines);
		Player a = server.join("Alice", ahead);
		a.session.add("項目");
		ahead.pendingFor("Bob").clear();
		Board behind = Board.fromLines(lines);
		behind.pendingFor("Alice").clear();
		Player b = server.join("Bob", behind);
		server.run(1500);
		assertEquals(List.of("項目"), b.open());
		assertSame(a, b);
	}

	@Test
	void 会えなかった人の変更は先に会った人が伝える() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		Player c = server.join("Carol", new Board());
		share(a, b);
		share(a, c);
		server.quit(c);
		server.run(20);
		a.session.add("Alice が足した項目");
		server.run(100);
		server.quit(a);
		c = server.join("Carol", c.board);
		server.run(600);
		assertEquals(List.of("Alice が足した項目"), c.open());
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
	void 改行とURLを含む長いメモがそのまま届く() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("建築").id();
		String url = "https://ja.minecraft.wiki/w/" + "%E3%83%97".repeat(25) + "?a=1&b=2#top";
		String note = "参考 @someone\n" + url + "\n\n" + "屋根はオークの階段で  2 段にする。".repeat(12);
		a.session.setNote(id, note);
		server.run(600);
		assertEquals(note, b.board.note(id));
		assertSame(a, b);
	}

	@Test
	void メモは書き直しても消しても古い断片が残らない() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("項目").id();
		a.session.setNote(id, "長いメモ".repeat(120));
		server.run(600);
		b.session.setNote(id, "短いメモ");
		server.run(300);
		assertEquals("短いメモ", a.board.note(id));
		assertSame(a, b);
		a.session.delete(id);
		server.run(300);
		assertEquals("", b.board.note(id));
		assertTrue(b.board.toLines().stream().noneMatch(line -> line.contains("メモ")));
		assertSame(a, b);
	}

	@Test
	void 不在のあいだに双方が書いたメモは混ざらずどちらかにそろう() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("項目").id();
		server.run(100);
		server.quit(b);
		server.run(20);
		String fromAlice = "あ".repeat(500);
		String fromBob = "い".repeat(300);
		a.session.setNote(id, fromAlice);
		b.session.setNote(id, fromBob);
		server.filter = message -> message.hashCode() % 4 == 0;
		b = server.join("Bob", b.board);
		server.run(4000);
		assertSame(a, b);
		assertTrue(List.of(fromAlice, fromBob).contains(a.board.note(id)), a.board.note(id));
	}

	@Test
	void メモを書いても項目の変更とぶつからない() {
		Player a = server.join("Alice", new Board());
		Player b = server.join("Bob", new Board());
		share(a, b);
		String id = a.session.add("項目").id();
		server.run(100);
		a.session.setNote(id, "メモ");
		b.session.toggleDoing(id);
		server.run(200);
		assertTrue(a.board.item(id).isDoing());
		assertEquals("メモ", b.board.note(id));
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
		a.session.setNote(shared, "1 行目\n  https://example.com/@me  \n".repeat(15));
		a.session.invite("Carol", "どうぞ");
		Board loaded = Board.fromLines(a.board.toLines());
		assertEquals(a.board.digest(), loaded.digest());
		assertEquals(a.board.invited(), loaded.invited());
		assertEquals(a.board.note(shared), loaded.note(shared));
	}

	@Test
	void 送れない文字は入力の時点で取り除く() {
		assertEquals("＠a を倒す", TodoItem.cleanText("  @a  を§倒‹›す\n"));
		assertEquals(TodoItem.MAX_TEXT, TodoItem.cleanText("あ".repeat(200)).length());
		String emoji = TodoItem.cleanText("a" + "🐑".repeat(60));
		assertFalse(Character.isHighSurrogate(emoji.charAt(emoji.length() - 1)));
	}
}
