package io.github.hiraharu2001.sharedtodo.core;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ja: 1 回の接続のあいだ、メンバーのクライアントと直接やり取りしてリストをそろえる。
 * サーバーには何も置けず、送った通信文がフィルターで捨てられることもある。
 * そのため、相手から受領が返るまでの変更を相手ごとに覚えておき、届くまで送り直す。
 */
public final class ShareSession {
	/** ja: バニラのサーバーは 1 コマンドごとに 20 を足し、毎 tick 1 を引き、200 に達すると切断する。 */
	private static final int TICKS_PER_MESSAGE = 30;
	private static final int MAX_BURST = 3;

	private static final int POLL_TICKS = 10;
	private static final int HELLO_AFTER_JOIN = 40;
	/** ja: 後から来た人は自分から hello を送ってくる。届かなかったときだけこちらから送る。 */
	private static final int HELLO_TO_LATECOMER = 300;
	private static final int HELLO_RETRY = 200;
	private static final int MAX_HELLOS = 3;

	/** ja: 相手も送信を絞っているため、受領が返るまでに数秒かかることがある。 */
	private static final int ACK_TIMEOUT = 300;
	private static final int MAX_TRIES = 8;
	private static final int MAX_SILENCE = 4;
	private static final int MAX_BATCH = 32;

	private static final Pattern NAME = Pattern.compile("\\w{1,16}");
	private static final Pattern INVITE = Pattern.compile("(\\d{1,7}) (\\d{1,7})");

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

	/** ja: digest は送る時点の内容で作り直す。 */
	private record Control(String verb, String argument, int tries) {
		static final String RAW = "";

		boolean carriesDigest() {
			return verb.equals("hello") || verb.equals("hi") || verb.equals("check");
		}
	}

	private static final class Packet {
		final String peer;
		final List<Control> controls = new ArrayList<>();
		final Map<String, String> stamps = new HashMap<>();
		int number;
		long sentAt;
		boolean settled;

		Packet(String peer) {
			this.peer = peer;
		}
	}

	private static final class Peer {
		final Deque<Control> controls = new ArrayDeque<>();
		final Map<String, Integer> failures = new HashMap<>();
		Packet inFlight;
		int lastNumber = ThreadLocalRandom.current().nextInt(100, 900);
		int batch = MAX_BATCH;
		int silence;
		int hellos;
		long helloAt = -1;
		boolean verify;
		boolean resentAll;

		void restart() {
			failures.clear();
			inFlight = null;
			batch = MAX_BATCH;
			silence = 0;
			resentAll = false;
		}

		boolean isBlocked(String key) {
			return failures.getOrDefault(key, 0) >= MAX_TRIES;
		}
	}

	private final String self;
	private final Board board;
	private final Port port;
	private final Listener listener;

	private final Map<String, Invite> invites = new LinkedHashMap<>();
	private final Set<String> connected = new HashSet<>();
	private final Set<String> refused = new HashSet<>();
	private final Map<String, Peer> peers = new LinkedHashMap<>();
	private final Map<String, Packet> recentlySent = new LinkedHashMap<>() {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, Packet> eldest) {
			return size() > 16;
		}
	};
	private Packet lastEcho;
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

	/** ja: 何度送っても捨てられ、いまのところ相手に届いていない記録の数。 */
	public int undelivered(String name) {
		Peer peer = peers.get(name);
		return peer == null || !board.isMember(name) ? 0 : (int) board.pendingFor(name).stream().filter(peer::isBlocked).count();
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

	/** ja: 空文字を渡すとメモを消す。 */
	public void setNote(String id, String rawText) {
		String text = NotePart.cleanText(rawText);
		if (board.item(id) == null || text.equals(board.note(id))) {
			return;
		}
		NotePart head = board.notePart(id, 0);
		int nonce = ThreadLocalRandom.current().nextInt(NotePart.MAX_NONCE + 1);
		NotePart.split(id, head == null ? 1 : head.rev() + 1, nonce, text).forEach(this::publish);
	}

	public void delete(String id) {
		TodoItem item = board.item(id);
		if (item != null) {
			publish(item.next(TodoItem.State.DELETED, List.of(), ""));
			setNote(id, "");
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
		String token = Wire.control("invite", me.rev() + " " + (known == null ? 0 : known.rev()));
		enqueue(name, Control.RAW, TodoItem.cleanText(message) + " " + token);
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
			Member removed = new Member(name, member.rev() + 1, false);
			publish(removed);
			forget(name);
			if (lastOnline != null && lastOnline.contains(name)) {
				enqueue(name, Control.RAW, Wire.encode(removed));
			}
		}
		listener.changed();
	}

	public void leave() {
		Member me = board.member(self);
		if (me == null) {
			return;
		}
		Member left = new Member(self, me.rev() + 1, false);
		Set<String> audience = Set.copyOf(connected);
		board.merge(left);
		detach();
		for (String name : audience) {
			enqueue(name, Control.RAW, Wire.encode(left));
		}
	}

	public void tick() {
		if (now % POLL_TICKS == 0) {
			pollOnline();
			dropSilentPackets();
		}
		now++;
		tokens = Math.min(MAX_BURST, tokens + 1.0 / TICKS_PER_MESSAGE);
		if (tokens >= 1 && sendNext()) {
			tokens--;
		}
	}

	/** ja: この mod の通信文なら処理して true を返す。 */
	public boolean receive(String from, String message) {
		List<Wire.Token> received = Wire.parse(message);
		for (Wire.Token token : received) {
			switch (token) {
				case Wire.Control(String verb, String argument) -> onControl(from, verb, argument);
				case Wire.Data(Entry entry) -> onEntry(from, entry);
			}
		}
		return !received.isEmpty();
	}

	/**
	 * ja: フィルターで一部が伏せられた通信文を受け取った。取り込むと伏せ字のままほかの人へ広まるため、
	 * 中身は使わずに、届かなかったことだけを送り手へ返す。
	 */
	public void receiveMasked(String from, String masked) {
		for (Wire.Token token : Wire.parse(masked)) {
			if (token instanceof Wire.Control(String verb, String argument) && verb.equals("n") && board.isMember(from)) {
				enqueue(from, "no", argument);
			}
		}
	}

	/** ja: 自分の発言が、サーバーから控えとして返ってきた。この mod の通信文なら true を返す。 */
	public boolean onEcho(String message) {
		lastEcho = recentlySent.remove(message);
		return isWireMessage(message);
	}

	/** ja: 直前の控えが相手に届かなかったと、サーバーが知らせてきた。この mod の通信文のことなら true を返す。 */
	public boolean onFiltered() {
		Packet packet = lastEcho;
		lastEcho = null;
		if (packet == null) {
			return false;
		}
		fail(packet);
		return true;
	}

	public static boolean isWireMessage(String message) {
		return !Wire.parse(message).isEmpty();
	}

	private void onControl(String from, String verb, String argument) {
		if (verb.equals("invite")) {
			onInvite(from, argument);
			return;
		}
		if (verb.equals("hello") || verb.equals("hi")) {
			onGreeting(from, argument, verb.equals("hello"));
			return;
		}
		if (!board.isMember(from)) {
			return;
		}
		Peer peer = peer(from);
		switch (verb) {
			case "n" -> enqueue(from, "ok", argument);
			case "ok" -> {
				if (isInFlight(peer, argument)) {
					onDelivered(from, peer);
				}
			}
			case "no" -> {
				if (isInFlight(peer, argument)) {
					fail(peer.inFlight);
				}
			}
			case "check" -> onCheck(from, peer, argument);
			case "all" -> resendAll(from, peer);
			default -> {
			}
		}
	}

	private static boolean isInFlight(Peer peer, String number) {
		return peer.inFlight != null && number.equals(Integer.toString(peer.inFlight.number));
	}

	private void onInvite(String from, String argument) {
		Matcher m = INVITE.matcher(argument);
		if (!m.matches()) {
			return;
		}
		Invite invite = new Invite(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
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
		board.markAllPending(inviter);
		board.invited().remove(inviter);
		invites.remove(inviter);
		hello(inviter);
		listener.changed();
	}

	private void onGreeting(String from, String digest, boolean reply) {
		if (board.invited().remove(from)) {
			activate(from, 1);
			board.markAllPending(from);
		}
		if (!board.isMember(from)) {
			refuse(from);
			return;
		}
		Peer peer = peer(from);
		connected.add(from);
		peer.restart();
		peer.hellos = 0;
		peer.helloAt = -1;
		if (reply) {
			enqueue(from, "hi", "");
		}
		peer.verify = !Wire.matchesDigest(digest, board.digest());
		if (!peer.verify) {
			board.pendingFor(from).clear();
		}
		listener.changed();
	}

	/** ja: 抜けた・外されたことを知らずに話しかけてきた相手へ、その記録を返す。 */
	private void refuse(String from) {
		Member me = board.member(self);
		Member record = me != null && !me.active() ? me : board.member(from);
		if (record != null && refused.add(from)) {
			enqueue(from, Control.RAW, Wire.encode(record));
		}
	}

	private void onDelivered(String from, Peer peer) {
		Packet packet = peer.inFlight;
		packet.settled = true;
		peer.inFlight = null;
		peer.silence = 0;
		peer.batch = Math.min(MAX_BATCH, peer.batch * 2);
		Set<String> pending = board.pendingFor(from);
		packet.stamps.forEach((key, stamp) -> {
			peer.failures.remove(key);
			Entry entry = board.get(key);
			if (entry == null || entry.stamp().equals(stamp)) {
				pending.remove(key);
			}
		});
		listener.changed();
	}

	/** ja: 送り終えた相手が、そろったかを尋ねてきた。どちらにも未達がないのに違えば、覚えが壊れているので送り直す。 */
	private void onCheck(String from, Peer peer, String digest) {
		if (Wire.matchesDigest(digest, board.digest())) {
			board.pendingFor(from).clear();
			listener.changed();
		} else if (board.pendingFor(from).isEmpty() && !peer.resentAll) {
			enqueue(from, "all", "");
			resendAll(from, peer);
		}
	}

	private void resendAll(String name, Peer peer) {
		if (!peer.resentAll) {
			peer.resentAll = true;
			board.markAllPending(name);
		}
	}

	private void onEntry(String from, Entry entry) {
		if (!board.isMember(from) || !board.merge(entry)) {
			return;
		}
		if (entry instanceof Member member && !member.active()) {
			if (member.name().equals(self)) {
				detach();
				listener.removed(from);
				return;
			}
			forget(member.name());
		}
		board.pendingFor(from).remove(entry.key());
		for (String name : board.membersExcept(self)) {
			// ja: つながっている人へは変更した本人が送る。いない人へは、先に会った人が伝える。
			if (!name.equals(from) && !connected.contains(name)) {
				board.pendingFor(name).add(entry.key());
			}
		}
		listener.changed();
	}

	private void forget(String name) {
		connected.remove(name);
		peers.remove(name);
		board.forgetPending(name);
	}

	private void detach() {
		board.forgetMembersExcept(self);
		connected.clear();
		peers.clear();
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
		for (String name : board.membersExcept(self)) {
			board.pendingFor(name).add(entry.key());
			if (peers.get(name) instanceof Peer peer) {
				peer.failures.remove(entry.key());
			}
		}
		listener.changed();
	}

	private void hello(String name) {
		Peer peer = peer(name);
		peer.hellos++;
		peer.helloAt = -1;
		enqueue(name, "hello", "");
	}

	private Peer peer(String name) {
		return peers.computeIfAbsent(name, key -> new Peer());
	}

	private void enqueue(String name, String verb, String argument) {
		peer(name).controls.add(new Control(verb, argument, 0));
	}

	private void pollOnline() {
		Set<String> online = port.online();
		boolean someoneLeft = connected.retainAll(online);
		refused.retainAll(online);
		peers.keySet().retainAll(online);
		boolean inviterLeft = invites.keySet().retainAll(online);
		for (String name : board.membersExcept(self)) {
			if (!online.contains(name) || connected.contains(name)) {
				continue;
			}
			Peer peer = peer(name);
			if (peer.helloAt < 0) {
				peer.helloAt = now + (peer.hellos > 0 ? HELLO_RETRY : helloDelay(name));
			} else if (peer.helloAt <= now && peer.hellos < MAX_HELLOS) {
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

	private void dropSilentPackets() {
		for (var entry : List.copyOf(peers.entrySet())) {
			Peer peer = entry.getValue();
			if (peer.inFlight == null || now - peer.inFlight.sentAt < ACK_TIMEOUT) {
				continue;
			}
			fail(peer.inFlight);
			if (++peer.silence >= MAX_SILENCE) {
				// ja: 相手の mod が応えなくなった。改めて hello から始める。
				peer.restart();
				connected.remove(entry.getKey());
				listener.changed();
			}
		}
	}

	/** ja: 届かなかった記録を小さく分けて送り直す。1 件だけでも捨てられ続けるなら、その文面が原因なので諦める。 */
	private void fail(Packet packet) {
		Peer peer = peers.get(packet.peer);
		if (packet.settled || peer == null) {
			return;
		}
		packet.settled = true;
		for (Control control : packet.controls.reversed()) {
			if (control.tries() + 1 < MAX_TRIES) {
				peer.controls.addFirst(new Control(control.verb(), control.argument(), control.tries() + 1));
			}
		}
		if (peer.inFlight != packet) {
			return;
		}
		peer.inFlight = null;
		if (packet.stamps.size() > 1) {
			peer.batch = packet.stamps.size() / 2;
			return;
		}
		packet.stamps.keySet().forEach(key -> peer.failures.merge(key, 1, Integer::sum));
		listener.changed();
	}

	private boolean sendNext() {
		Set<String> online = port.online();
		for (String name : List.copyOf(peers.keySet())) {
			// ja: 抜けた直後の相手へ /msg を送ると、チャット欄にエラーが出る。
			if (!online.contains(name)) {
				continue;
			}
			Peer peer = peers.remove(name);
			peers.put(name, peer);
			Packet packet = new Packet(name);
			String message = pack(packet, peer);
			if (message != null) {
				packet.sentAt = now;
				recentlySent.put(message, packet);
				port.send(name, message);
				return true;
			}
		}
		return false;
	}

	private String pack(Packet packet, Peer peer) {
		StringBuilder message = new StringBuilder(Wire.PREFIX);
		List<String> keys = sendableKeys(packet.peer, peer);
		if (keys.isEmpty() && peer.verify && peer.inFlight == null && connected.contains(packet.peer) && board.pendingFor(packet.peer).isEmpty()) {
			peer.verify = false;
			peer.controls.add(new Control("check", "", 0));
		}
		while (!peer.controls.isEmpty()) {
			Control control = peer.controls.peek();
			String argument = control.carriesDigest() ? Wire.encodeDigest(board.digest()) : control.argument();
			if (!append(message, control.verb().equals(Control.RAW) ? argument : Wire.control(control.verb(), argument))) {
				break;
			}
			packet.controls.add(peer.controls.poll());
		}
		if (peer.controls.isEmpty() && !keys.isEmpty()) {
			packAll(message, packet, peer, keys);
		}
		return message.length() == Wire.PREFIX.length() ? null : message.toString();
	}

	private void packAll(StringBuilder message, Packet packet, Peer peer, List<String> keys) {
		int start = message.length();
		if (!append(message, Wire.control("n", Integer.toString(peer.lastNumber + 1)))) {
			return;
		}
		for (String key : keys) {
			Entry entry = board.get(key);
			if (packet.stamps.size() >= peer.batch || !append(message, Wire.encode(entry))) {
				break;
			}
			packet.stamps.put(key, entry.stamp());
		}
		if (packet.stamps.isEmpty()) {
			message.setLength(start);
			return;
		}
		packet.number = ++peer.lastNumber;
		peer.inFlight = packet;
	}

	private List<String> sendableKeys(String name, Peer peer) {
		if (!connected.contains(name) || peer.inFlight != null) {
			return List.of();
		}
		return board.pendingFor(name).stream()
				.filter(key -> board.get(key) != null && !peer.isBlocked(key))
				.sorted(Comparator.comparingInt(key -> peer.failures.getOrDefault(key, 0)))
				.toList();
	}

	private static boolean append(StringBuilder message, String part) {
		int space = message.length() > Wire.PREFIX.length() ? 1 : 0;
		if (message.length() + space + part.length() > Wire.MAX_MESSAGE) {
			return false;
		}
		message.append(space == 1 ? " " : "").append(part);
		return true;
	}
}
