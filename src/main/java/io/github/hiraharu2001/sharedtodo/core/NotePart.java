package io.github.hiraharu2001.sharedtodo.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * ja: 項目に付けたメモの一部分。長いメモは 1 通に収まらないため、分けて別々の記録として送る。
 * nonce は書き込みごとの乱数で、同時に書かれた 2 つのメモの断片が混ざるのを防ぐ。
 */
public record NotePart(String itemId, int rev, int nonce, int index, int total, String text) implements Entry {
	public static final int MAX_NOTE = 600;
	static final int MAX_NONCE = 0xFFFF;
	static final int MAX_PARTS = 5;
	static final int MAX_PART = 180;
	/** ja: 切れ目は、なるべく空白や改行に合わせる。そのために手前へ戻ってよい文字数。 */
	private static final int BREAK_WINDOW = 40;

	static final String MARK = "✎";
	private static final char NEWLINE = '⏎';

	static String keyOf(String itemId, int index) {
		return itemId + "/" + index;
	}

	@Override
	public String key() {
		return keyOf(itemId, index);
	}

	int compareVersion(NotePart other) {
		return rev != other.rev ? Integer.compare(rev, other.rev) : Integer.compare(nonce, other.nonce);
	}

	@Override
	public boolean supersedes(Entry other) {
		if (other instanceof NotePart part && compareVersion(part) != 0) {
			return compareVersion(part) > 0;
		}
		return Entry.super.supersedes(other);
	}

	@Override
	public String encode() {
		return String.format(Locale.ROOT, "%s %s ‹%s.%s.%s.%d/%d›", MARK, toLine(text), itemId,
				Integer.toString(rev, 36), Integer.toString(nonce, 36), index, total);
	}

	/** ja: 改行はチャットで送れない。"@" は、OP が送るとセレクターとして展開される。 */
	static String toLine(String text) {
		return text.replace('\n', NEWLINE).replace('@', '＠');
	}

	static String fromLine(String line) {
		return line.replace(NEWLINE, '\n').replace('＠', '@');
	}

	boolean isValid() {
		return index >= 0 && index < total && total <= MAX_PARTS && nonce <= MAX_NONCE
				&& text.length() <= MAX_PART && text.equals(removeUnsendable(text));
	}

	private static String removeUnsendable(String raw) {
		StringBuilder out = new StringBuilder();
		raw.replace("\r\n", "\n").codePoints().forEach(c -> {
			if (c == '§' || c == '‹' || c == '›' || c == NEWLINE || c != '\n' && Character.isISOControl(c)) {
				return;
			}
			out.appendCodePoint(c == '＠' ? '@' : c);
		});
		return out.toString();
	}

	public static String cleanText(String raw) {
		String text = removeUnsendable(raw).strip();
		return text.length() <= MAX_NOTE ? text : text.substring(0, safeEnd(text, MAX_NOTE)).strip();
	}

	private static int safeEnd(String text, int end) {
		return Character.isHighSurrogate(text.charAt(end - 1)) ? end - 1 : end;
	}

	static List<NotePart> split(String itemId, int rev, int nonce, String text) {
		List<String> chunks = new ArrayList<>();
		String rest = text;
		while (rest.length() > MAX_PART) {
			int end = safeEnd(rest, MAX_PART);
			for (int i = end; i > end - BREAK_WINDOW; i--) {
				if (Character.isWhitespace(rest.charAt(i - 1))) {
					end = i;
					break;
				}
			}
			chunks.add(rest.substring(0, end));
			rest = rest.substring(end);
		}
		chunks.add(rest);
		List<NotePart> parts = new ArrayList<>();
		for (int i = 0; i < chunks.size(); i++) {
			parts.add(new NotePart(itemId, rev, nonce, i, chunks.size(), chunks.get(i)));
		}
		return parts;
	}
}
