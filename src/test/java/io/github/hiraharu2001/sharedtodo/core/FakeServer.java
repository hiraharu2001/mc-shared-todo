package io.github.hiraharu2001.sharedtodo.core;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** ja: /msg を届けるだけのサーバー。バニラと同じ基準で、連投と長文を失敗にする。 */
final class FakeServer {
	final Map<String, Player> online = new TreeMap<>();
	final List<String> log = new ArrayList<>();
	private final Map<String, Integer> spam = new HashMap<>();
	private final List<Runnable> inFlight = new ArrayList<>();

	static final class Player implements ShareSession.Listener {
		final String name;
		final Board board;
		ShareSession session;
		final List<String> invitedBy = new ArrayList<>();
		final List<String> removedBy = new ArrayList<>();

		Player(String name, Board board) {
			this.name = name;
			this.board = board;
		}

		List<String> open() {
			return board.items(TodoItem.State.OPEN).stream().map(TodoItem::text).sorted().toList();
		}

		@Override
		public void changed() {
		}

		@Override
		public void invited(String from) {
			invitedBy.add(from);
		}

		@Override
		public void removed(String by) {
			removedBy.add(by);
		}
	}

	Player join(String name, Board board) {
		Player player = new Player(name, board);
		player.session = new ShareSession(name, board, new ShareSession.Port() {
			@Override
			public Set<String> online() {
				return Set.copyOf(online.keySet());
			}

			@Override
			public void send(String to, String message) {
				deliver(name, to, message);
			}
		}, player);
		online.put(name, player);
		return player;
	}

	void quit(Player player) {
		online.remove(player.name);
	}

	private void deliver(String from, String to, String message) {
		if (message.length() > 256) {
			throw new AssertionError("too long: " + message.length());
		}
		if (spam.merge(from, 20, Integer::sum) >= 200) {
			throw new AssertionError(from + " was kicked for spam");
		}
		log.add(from + ">" + to + " " + message);
		inFlight.add(() -> {
			Player receiver = online.get(to);
			if (receiver != null && receiver.session != null) {
				receiver.session.receive(from, message);
			}
		});
	}

	void run(int ticks) {
		for (int i = 0; i < ticks; i++) {
			List<Runnable> arriving = List.copyOf(inFlight);
			inFlight.clear();
			arriving.forEach(Runnable::run);
			for (Player player : List.copyOf(online.values())) {
				if (player.session != null) {
					player.session.tick();
				}
			}
			spam.replaceAll((name, count) -> Math.max(0, count - 1));
		}
	}
}
