package io.github.hiraharu2001.sharedtodo.core;

import java.util.Locale;

/** ja: assignee は担当者のプレイヤー名。担当がいなければ空文字。created は作成時刻（epoch ミリ秒）で、並び順に使う。 */
public record TodoItem(String id, int rev, long created, State state, String assignee, String text) implements Entry {
	public static final int MAX_TEXT = 60;

	public enum State {
		OPEN("☐"),
		DONE("☑"),
		DELETED("✕");

		final String mark;

		State(String mark) {
			this.mark = mark;
		}

		static State ofMark(String mark) {
			for (State state : values()) {
				if (state.mark.equals(mark)) {
					return state;
				}
			}
			throw new IllegalArgumentException(mark);
		}
	}

	@Override
	public String key() {
		return id;
	}

	public boolean isOpen() {
		return state == State.OPEN;
	}

	public boolean isDone() {
		return state == State.DONE;
	}

	TodoItem next(State state, String assignee, String text) {
		return new TodoItem(id, rev + 1, created, state, assignee, text);
	}

	@Override
	public String encode() {
		String body = text.isEmpty() ? "" : " " + text;
		String tail = assignee.isEmpty() ? "" : "." + assignee;
		return String.format(Locale.ROOT, "%s%s ‹%s.%s.%s%s›", state.mark, body, id,
				Integer.toString(rev, 36), Long.toString(created, 36), tail);
	}

	/** ja: チャットで送れない文字と、通信文の区切りに使う文字を取り除く。 */
	public static String cleanText(String raw) {
		StringBuilder out = new StringBuilder();
		raw.codePoints().forEach(c -> {
			if (c == '§' || c == '‹' || c == '›' || Character.isISOControl(c)) {
				return;
			}
			// ja: OP が送ると、/msg は "@a" などをセレクターとして展開する。
			out.appendCodePoint(c == '@' ? '＠' : c);
		});
		String text = out.toString().strip().replaceAll("\\s+", " ");
		if (text.length() <= MAX_TEXT) {
			return text;
		}
		int end = Character.isHighSurrogate(text.charAt(MAX_TEXT - 1)) ? MAX_TEXT - 1 : MAX_TEXT;
		return text.substring(0, end).strip();
	}
}
