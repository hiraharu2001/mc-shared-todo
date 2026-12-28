package io.github.hiraharu2001.sharedtodo.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ja: 1 回の接続のあいだ、メンバーのクライアントと直接やり取りしてリストをそろえる。
 * サーバーには何も置けない前提なので、変更はその場にいるメンバーへ送り、
 * いなかった人とは次に居合わせたときに hello → have → 差分の順で突き合わせる。
 */
public final class ShareSession {
	/** ja: バニラのサーバーは 1 コマンドごとに 20 を足し、毎 tick 1 を引き、200 に達すると切断する。 */
	private static final int TICKS_PER_MESSAGE = 30;
	private static final int MAX_BURST = 3;

	private static final int POLL_TICKS = 10;
	private static final int HELLO_AFTER_JOIN = 40;
	/** ja: 後から来た人は自分から hello を送ってくる。届かなかったときだけこちらから送る。 */
	private static final int HELLO_TO_LATECOMER = 300;

	private static final Pattern NAME = Pattern.compile("\\w{1,16}");
	private static final Pattern INVITE = Pattern.compile("([0-9a-z]{1,5})\\.([0-9a-z]{1,5})");
	private static final Pattern HAVE = Pattern.compile("(\\d{1,3})/(\\d{1,3}):(.*)");

	public interface Port {
		/** ja: 自分を含むオンラインのプレイヤー名。 */
		Set<String> online();

		void send(String player, String message);
	}

	public interface Listener {
		void changed();

		void invited(String from);

		void removed(String by);
	}

	private record Invite(int inviterRev, int inviteeRev) {
	}

	private static final class Outbox {
		final Deque<String> controls = new ArrayDeque<>();
		final Set<String> dirtyKeys = new LinkedHashSet<>();
	}

	private static final class HaveParts {
		int total;
		final Map<Integer, String> parts = new HashMap<>();
	}

	private final String self;
	private final Board board;
	private final Port port;
	private final Listener listener;

	private final Map<String, Invite> invites = new LinkedHashMap<>();
	private final Set<String> connected = new HashSet<>();
	private final Set<String> greeted = new HashSet<>();
	private final Set<String> refused = new HashSet<>();
	private final Map<String, Long> helloAt = new HashMap<>();
	private final Map<String, HaveParts> haves = new HashMap<>();
	private final Map<String, Outbox> outboxes = new LinkedHashMap<>();
	private Set<String> lastOnline;
	private long now;
	private double tokens = MAX_BURST;

	public ShareSession(String self, Board board, Port port, Listener listener) {
		this.self = self;
		this.board = board;
		this.port = port;
		this.listener = listener;
	}

	public Board board() {
		return board;
	}

	public String self() {
		return self;
	}

	public boolean isConnected(String name) {
		return connected.contains(name);
	}

	public Collection<String> pendingInvites() {
		return invites.keySet();
	}

	/** ja: 通信文と /msg の宛先に、そのまま書ける名前か。 */
	public static boolean isPlainName(String name) {
		return NAME.matcher(name).matches();
	}

	public TodoItem add(String rawText) {
		String text = TodoItem.cleanText(rawText);
		if (text.isEmpty()) {
			return null;
		}
		TodoItem item = new TodoItem(board.newItemId(), 1, System.currentTimeMillis(), TodoItem.State.OPEN, List.of(), text);
		publish(item);
		return item;
	}

	public void setText(String id, String rawText) {
		TodoItem item = board.item(id);
		String text = TodoItem.cleanText(rawText);
		if (item != null && !text.isEmpty() && !text.equals(item.text())) {
			publish(item.next(item.state(), item.assignees(), text));
		}
	}

	public void toggleDone(String id) {
		TodoItem item = board.item(id);
		if (item != null) {
			publish(item.next(item.isDone() ? TodoItem.State.OPEN : TodoItem.State.DONE, item.assignees(), item.text()));
		}
	}

	/** ja: 担当がいない項目に取りかかったら、その人を担当にする。 */
	public void toggleDoing(String id) {
		TodoItem item = board.item(id);
		if (item == null) {
			return;
		}
		if (item.isDoing()) {
			publish(item.next(TodoItem.State.OPEN, item.assignees(), item.text()));
		} else {
			publish(item.next(TodoItem.State.DOING, item.assignees().isEmpty() ? List.of(self) : item.assignees(), item.text()));
		}
	}

	public void toggleAssignee(String id, String name) {
		TodoItem item = board.item(id);
		if (item == null || !isPlainName(name)) {
			return;
		}
		List<String> assignees = new ArrayList<>(item.assignees());
		if (!assignees.remove(name)) {
			if (assignees.size() >= TodoItem.MAX_ASSIGNEES) {
				return;
			}
			assignees.add(name);
		}
		publish(item.next(item.state(), assignees, item.text()));
	}

	public void delete(String id) {
		TodoItem item = board.item(id);
		if (item != null) {
			publish(item.next(TodoItem.State.DELETED, List.of(), ""));
		}
	}

	public void deleteDone() {
		for (TodoItem item : board.items(TodoItem.State.DONE)) {
			delete(item.id());
		}
	}

	/** ja: message は、mod を入れていない相手にもそのまま見える招待文。 */
	public void invite(String name, String message) {
		if (!isPlainName(name) || name.equals(self)) {
			return;
		}
		Member me = activate(self, 1);
		Member known = board.member(name);
		board.invited().add(name);
		String token = new Wire.Control("invite", rev36(me.rev()) + "." + rev36(known == null ? 0 : known.rev())).encode();
		outbox(name).controls.add(TodoItem.cleanText(message) + " " + token);
		listener.changed();
	}

	public void accept(String from) {
		Invite invite = invites.remove(from);
		if (invite != null) {
			join(from, invite);
		}
	}

	public void decline(String from) {
		invites.remove(from);
		listener.changed();
	}

	/** ja: 招待の取り消しと、メンバーを外す操作を兼ねる。 */
	public void remove(String name) {
		board.invited().remove(name);
		Member member = board.member(name);
		if (member != null && member.active()) {
			publish(new Member(name, member.rev() + 1, false));
			connected.remove(name);
		}
		listener.changed();
	}

	public void leave() {
		Member me = board.member(self);
		if (me == null) {
			return;
		}
		Member left = new Member(self, me.rev() + 1, false);
		outboxes.clear();
		for (String peer : connected) {
			outbox(peer).controls.add(left.encode());
		}
		board.merge(left);
		detach();
	}

	public void tick() {
		if (now % POLL_TICKS == 0) {
			pollOnline();
		}
		now++;
		tokens = Math.min(MAX_BURST, tokens + 1.0 / TICKS_PER_MESSAGE);
		if (tokens >= 1 && sendNext()) {
			tokens--;
		}
	}

	/** ja: この mod の通信文なら処理して true を返す。 */
	public boolean receive(String from, String message) {
		var received = Wire.parse(message);
		for (Wire.Token token : received) {
			switch (token) {
				case Wire.Control(String verb, String argument) when verb.equals("invite") -> onInvite(from, argument);
				case Wire.Control(String verb, String argument) when verb.equals("have") -> onHave(from, argument);
				case Wire.Control(String verb, String argument) -> onGreeting(from, argument, verb.equals("hello"));
				case Wire.Data(Entry entry) -> onEntry(from, entry);
			}
		}
		return !received.isEmpty();
	}

	/** ja: 自分が送った通信文が、サーバーから控えとして返ってきたものかを見分ける。 */
	public static boolean isWireMessage(String message) {
		return !Wire.parse(message).isEmpty();
	}

	private void onInvite(String from, String argument) {
		Matcher m = INVITE.matcher(argument);
		if (!m.matches()) {
			return;
		}
		Invite invite = new Invite(Integer.parseInt(m.group(1), 36), Integer.parseInt(m.group(2), 36));
		// ja: 互いに招待し合った場合と、相手がデータを失って招待し直した場合は、改めて尋ねない。
		if (board.isMember(from) || board.invited().contains(from)) {
			join(from, invite);
		} else if (invites.put(from, invite) == null) {
			listener.invited(from);
		}
	}

	private void join(String inviter, Invite invite) {
		Member me = board.member(self);
		int myRev = Math.max(me == null ? 0 : me.rev(), invite.inviteeRev()) + 1;
		publish(new Member(self, myRev, true));
		activate(inviter, invite.inviterRev());
		board.invited().remove(inviter);
		invites.remove(inviter);
		hello(inviter);
		listener.changed();
	}

	private void onGreeting(String from, String digest, boolean reply) {
		if (board.invited().remove(from)) {
			activate(from, 1);
		}
		if (!board.isMember(from)) {
			refuse(from);
			return;
		}
		connected.add(from);
		greeted.add(from);
		helloAt.remove(from);
		String mine = board.digest();
		if (reply) {
			outbox(from).controls.add(new Wire.Control("hi", mine).encode());
		}
		if (!mine.equals(digest)) {
			haves.remove(from);
			outbox(from).controls.addAll(Wire.encodeHave(board));
		}
		listener.changed();
	}

	/** ja: 抜けた・外されたことを知らずに話しかけてきた相手へ、その記録を返す。 */
	private void refuse(String from) {
		Member me = board.member(self);
		Member them = board.member(from);
		if ((me == null || me.active()) && them == null || !refused.add(from)) {
			return;
		}
		if (me != null && !me.active()) {
			outbox(from).controls.add(me.encode());
		} else if (them != null) {
			outbox(from).controls.add(them.encode());
		}
	}

	private void onHave(String from, String argument) {
		Matcher m = HAVE.matcher(argument);
		if (!board.isMember(from) || !m.matches()) {
			return;
		}
		int index = Integer.parseInt(m.group(1));
		int total = Integer.parseInt(m.group(2));
		HaveParts have = haves.computeIfAbsent(from, name -> new HaveParts());
		if (index == 1 || have.total != total) {
			have.parts.clear();
			have.total = total;
		}
		have.parts.put(index, m.group(3));
		if (have.parts.size() < total) {
			return;
		}
		haves.remove(from);
		Map<String, String> theirs = new HashMap<>();
		for (String part : String.join(",", have.parts.values()).split(",")) {
			int dot = part.indexOf('.');
			if (dot > 0) {
				theirs.put(part.substring(0, dot), part.substring(dot + 1));
			}
		}
		for (Entry entry : board.entries()) {
			String stamp = theirs.get(entry.key());
			if (stamp == null || !stamp.equals(entry.stamp()) && revOf(stamp) <= entry.rev()) {
				outbox(from).dirtyKeys.add(entry.key());
			}
		}
	}

	private static int revOf(String stamp) {
		try {
			return Integer.parseInt(stamp.substring(0, stamp.length() - 3), 36);
		} catch (IndexOutOfBoundsException | NumberFormatException e) {
			return 0;
		}
	}

	private void onEntry(String from, Entry entry) {
		if (!board.isMember(from) || !board.merge(entry)) {
			return;
		}
		if (entry instanceof Member member && !member.active()) {
			if (member.name().equals(self)) {
				outboxes.clear();
				detach();
				listener.removed(from);
				return;
			}
			connected.remove(member.name());
		}
		listener.changed();
	}

	private void detach() {
		board.forgetMembersExcept(self);
		connected.clear();
		greeted.clear();
		helloAt.clear();
		haves.clear();
		listener.changed();
	}

	private Member activate(String name, int minRev) {
		Member known = board.member(name);
		int rev = known == null ? minRev : Math.max(minRev, known.active() ? known.rev() : known.rev() + 1);
		Member member = new Member(name, rev, true);
		if (known == null || member.supersedes(known)) {
			publish(member);
		}
		return board.member(name);
	}

	private void publish(Entry entry) {
		board.merge(entry);
		for (String peer : connected) {
			outbox(peer).dirtyKeys.add(entry.key());
		}
		listener.changed();
	}

	private void hello(String name) {
		greeted.add(name);
		helloAt.remove(name);
		outbox(name).controls.add(new Wire.Control("hello", board.digest()).encode());
	}

	private Outbox outbox(String name) {
		return outboxes.computeIfAbsent(name, key -> new Outbox());
	}

	private void pollOnline() {
		Set<String> online = port.online();
		boolean someoneLeft = connected.retainAll(online);
		greeted.retainAll(online);
		refused.retainAll(online);
		helloAt.keySet().retainAll(online);
		haves.keySet().retainAll(online);
		outboxes.keySet().retainAll(online);
		boolean inviterLeft = invites.keySet().retainAll(online);
		for (String name : board.membersExcept(self)) {
			if (!online.contains(name) || greeted.contains(name)) {
				continue;
			}
			long due = helloAt.computeIfAbsent(name, key -> now + helloDelay(key));
			if (due <= now) {
				hello(name);
			}
		}
		if (someoneLeft || inviterLeft || !online.equals(lastOnline)) {
			listener.changed();
		}
		lastOnline = Set.copyOf(online);
	}

	private int helloDelay(String name) {
		if (lastOnline == null) {
			return HELLO_AFTER_JOIN;
		}
		if (!lastOnline.contains(name)) {
			return HELLO_TO_LATECOMER;
		}
		// ja: 居合わせた 2 人が同時に互いを知ったとき、片方だけが先に話しかけるようにする。
		return self.compareTo(name) < 0 ? 20 : 100;
	}

	private boolean sendNext() {
		for (String peer : List.copyOf(outboxes.keySet())) {
			Outbox box = outboxes.remove(peer);
			String message = pack(box);
			if (!box.controls.isEmpty() || !box.dirtyKeys.isEmpty()) {
				outboxes.put(peer, box);
			}
			if (message != null) {
				port.send(peer, message);
				return true;
			}
		}
		return false;
	}

	private String pack(Outbox box) {
		StringBuilder message = new StringBuilder(Wire.PREFIX);
		while (!box.controls.isEmpty() && message.length() + 1 + box.controls.peek().length() <= Wire.MAX_MESSAGE) {
			append(message, box.controls.poll());
		}
		if (box.controls.isEmpty()) {
			var keys = box.dirtyKeys.iterator();
			while (keys.hasNext()) {
				Entry entry = board.get(keys.next());
				if (entry != null) {
					String encoded = entry.encode();
					if (message.length() + 1 + encoded.length() > Wire.MAX_MESSAGE) {
						break;
					}
					append(message, encoded);
				}
				keys.remove();
			}
		}
		return message.length() == Wire.PREFIX.length() ? null : message.toString();
	}

	private static void append(StringBuilder message, String part) {
		if (message.length() > Wire.PREFIX.length()) {
			message.append(' ');
		}
		message.append(part);
	}

	private static String rev36(int rev) {
		return Integer.toString(rev, 36);
	}
}
