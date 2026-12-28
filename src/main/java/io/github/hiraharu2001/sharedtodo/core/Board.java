package io.github.hiraharu2001.sharedtodo.core;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ThreadLocalRandom;
import java.util.zip.CRC32;

/** ja: 1 つのワールドのやることリストと、それを共有しているメンバー。 */
public final class Board {
	private static final String INVITED = "invited ";
	private static final String PENDING = "pending ";

	private final Map<String, Entry> entries = new TreeMap<>();
	private final Map<String, Set<String>> pending = new TreeMap<>();
	private final Set<String> invited = new TreeSet<>();

	/** ja: 保存ファイルの中身。1 行に 1 件。 */
	public List<String> toLines() {
		List<String> lines = new ArrayList<>();
		entries.values().forEach(entry -> lines.add(entry.encode()));
		invited.forEach(name -> lines.add(INVITED + name));
		pending.forEach((name, keys) -> lines.add((PENDING + name + " " + String.join(" ", keys)).strip()));
		return lines;
	}

	public static Board fromLines(List<String> lines) {
		Board board = new Board();
		for (String line : lines) {
			Entry entry = Entry.decode(line);
			if (entry != null) {
				board.merge(entry);
			} else if (line.startsWith(INVITED)) {
				board.invited.add(line.substring(INVITED.length()));
			} else if (line.startsWith(PENDING)) {
				List<String> words = List.of(line.substring(PENDING.length()).split(" "));
				board.pending.put(words.getFirst(), new TreeSet<>(words.subList(1, words.size())));
			}
		}
		board.pending.values().forEach(keys -> keys.retainAll(board.entries.keySet()));
		return board;
	}

	/** ja: その相手が受け取ったと確かめられていない記録。記録のないメンバーには、すべてを未達として扱う。 */
	Set<String> pendingFor(String name) {
		return pending.computeIfAbsent(name, key -> new TreeSet<>(entries.keySet()));
	}

	void markAllPending(String name) {
		pending.put(name, new TreeSet<>(entries.keySet()));
	}

	void forgetPending(String name) {
		pending.remove(name);
	}

	public Collection<Entry> entries() {
		return Collections.unmodifiableCollection(entries.values());
	}

	/** ja: 招待を送り、まだ参加していない相手。 */
	public Set<String> invited() {
		return invited;
	}

	public Entry get(String key) {
		return entries.get(key);
	}

	public TodoItem item(String id) {
		return entries.get(id) instanceof TodoItem item ? item : null;
	}

	public Member member(String name) {
		return entries.get(Member.keyOf(name)) instanceof Member member ? member : null;
	}

	public boolean isMember(String name) {
		Member member = member(name);
		return member != null && member.active();
	}

	public List<String> membersExcept(String self) {
		List<String> names = new ArrayList<>();
		for (Entry entry : entries.values()) {
			if (entry instanceof Member member && member.active() && !member.name().equals(self)) {
				names.add(member.name());
			}
		}
		return names;
	}

	public List<TodoItem> items(TodoItem.State state) {
		List<TodoItem> items = new ArrayList<>();
		for (Entry entry : entries.values()) {
			if (entry instanceof TodoItem item && item.state() == state) {
				items.add(item);
			}
		}
		items.sort(Comparator.comparingLong(TodoItem::created).thenComparing(TodoItem::id));
		return items;
	}

	/** ja: 項目のメモ。無ければ空文字。分割された残りがまだ届いていなければ、届いている先頭だけを返す。 */
	public String note(String itemId) {
		NotePart head = notePart(itemId, 0);
		if (head == null) {
			return "";
		}
		StringBuilder text = new StringBuilder(head.text());
		for (int i = 1; i < head.total(); i++) {
			NotePart part = notePart(itemId, i);
			if (part == null || part.compareVersion(head) != 0) {
				return text.append("…").toString();
			}
			text.append(part.text());
		}
		return text.toString();
	}

	NotePart notePart(String itemId, int index) {
		return entries.get(NotePart.keyOf(itemId, index)) instanceof NotePart part ? part : null;
	}

	public boolean merge(Entry entry) {
		if (!entry.supersedes(entries.get(entry.key()))) {
			return false;
		}
		if (entry instanceof NotePart part) {
			NotePart head = notePart(part.itemId(), 0);
			if (part.index() > 0 && head != null && head.compareVersion(part) > 0) {
				return false;
			}
			if (part.index() == 0) {
				dropOldNoteParts(part);
			}
		}
		entries.put(entry.key(), entry);
		return true;
	}

	private void dropOldNoteParts(NotePart head) {
		for (int i = 1; i < NotePart.MAX_PARTS; i++) {
			NotePart part = notePart(head.itemId(), i);
			if (part != null && head.compareVersion(part) > 0) {
				entries.remove(part.key());
				pending.values().forEach(keys -> keys.remove(part.key()));
			}
		}
	}

	void forgetMembersExcept(String self) {
		entries.values().removeIf(entry -> entry instanceof Member member && !member.name().equals(self));
		invited.clear();
		pending.clear();
	}

	String newItemId() {
		String id;
		do {
			id = Integer.toString(ThreadLocalRandom.current().nextInt(36 * 36 * 36 * 36, 36 * 36 * 36 * 36 * 36), 36);
		} while (entries.containsKey(id));
		return id;
	}

	int digest() {
		CRC32 crc = new CRC32();
		for (Entry entry : entries.values()) {
			crc.update((entry.key() + "." + entry.stamp() + ",").getBytes(StandardCharsets.UTF_8));
		}
		return (int) crc.getValue();
	}
}
