package io.github.hiraharu2001.sharedtodo.core;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** ja: プレイヤー間で突き合わせる最小単位。版番号が大きいほうを採用する。 */
public sealed interface Entry permits TodoItem, NotePart, Member {
	Pattern ITEM_LINE = Pattern.compile("([☐▶☑✕])([^‹›]*)‹([1-9a-z][0-9a-z]{4})\\.([0-9a-z]{1,5})\\.([0-9a-z]{1,8})(?:\\.(\\w{1,16}(?:,\\w{1,16})*))?›");
	Pattern MEMBER_LINE = Pattern.compile("‹([+-])(\\w{1,16})\\.([0-9a-z]{1,5})›");

	Pattern NOTE_LINE = Pattern.compile("✎ ([^‹›]*) ‹([1-9a-z][0-9a-z]{4})\\.([0-9a-z]{1,5})\\.([0-9a-z]{1,4})\\.(\\d)/(\\d)›");

	static Entry decode(String line) {
		Matcher note = NOTE_LINE.matcher(line);
		if (note.matches()) {
			NotePart part = new NotePart(note.group(2), Integer.parseInt(note.group(3), 36), Integer.parseInt(note.group(4), 36),
					Integer.parseInt(note.group(5)), Integer.parseInt(note.group(6)), NotePart.fromLine(note.group(1)));
			return part.isValid() ? part : null;
		}
		Matcher item = ITEM_LINE.matcher(line);
		if (item.matches()) {
			return new TodoItem(item.group(3), Integer.parseInt(item.group(4), 36), Long.parseLong(item.group(5), 36),
					TodoItem.State.ofMark(item.group(1)), item.group(6) == null ? List.of() : List.of(item.group(6).split(",")), item.group(2).strip());
		}
		Matcher member = MEMBER_LINE.matcher(line);
		return member.matches() ? new Member(member.group(2), Integer.parseInt(member.group(3), 36), member.group(1).equals("+")) : null;
	}

	String key();

	int rev();

	/** ja: 保存ファイルでの書き方。版の比較にも使う。 */
	String encode();

	default boolean supersedes(Entry other) {
		if (other == null || rev() != other.rev()) {
			return other == null || rev() > other.rev();
		}
		// ja: 同じ版番号で内容が割れたとき、全員が同じ側を選ぶための決め方。
		return encode().compareTo(other.encode()) > 0;
	}

	/** ja: 送った版がいまも最新かを見分ける印。版番号が同じでも、内容が違えば変わる。 */
	default String stamp() {
		String hash = Integer.toString(Math.floorMod(encode().hashCode(), 36 * 36 * 36), 36);
		return Integer.toString(rev(), 36) + "0".repeat(3 - hash.length()) + hash;
	}
}
