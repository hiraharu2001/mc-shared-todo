package io.github.hiraharu2001.sharedtodo.core;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ja: /msg の本文として送る通信文。mod を入れていない人の画面や、チャットの通報・フィルターにもそのまま載るため、
 * 項目の文面は暗号化も圧縮もせず読める形で書く。
 */
final class Wire {
	static final String PREFIX = "[TODO] ";
	static final int MAX_MESSAGE = 256;

	private static final Pattern TOKEN = Pattern.compile(
			"([☐▶☑✕])([^‹›]*)‹([0-9a-z]{5})\\.([0-9a-z]{1,5})\\.([0-9a-z]{1,8})(?:\\.(\\w{1,16}(?:,\\w{1,16})*))?›"
					+ "|‹([+-])(\\w{1,16})\\.([0-9a-z]{1,5})›"
					+ "|‹(hello|hi|have|invite):([^‹›]*)›");

	sealed interface Token permits Data, Control {
	}

	record Data(Entry entry) implements Token {
	}

	record Control(String verb, String argument) implements Token {
		String encode() {
			return "‹" + verb + ":" + argument + "›";
		}
	}

	private Wire() {
	}

	static List<Token> parse(String message) {
		List<Token> tokens = new ArrayList<>();
		if (!message.startsWith(PREFIX)) {
			return tokens;
		}
		Matcher m = TOKEN.matcher(message);
		while (m.find()) {
			if (m.group(1) != null) {
				String text = m.group(2).strip();
				List<String> assignees = m.group(6) == null ? List.of() : List.of(m.group(6).split(","));
				if (text.equals(TodoItem.cleanText(text)) && assignees.size() <= TodoItem.MAX_ASSIGNEES) {
					tokens.add(new Data(new TodoItem(m.group(3), Integer.parseInt(m.group(4), 36), Long.parseLong(m.group(5), 36),
							TodoItem.State.ofMark(m.group(1)), assignees, text)));
				}
			} else if (m.group(7) != null) {
				tokens.add(new Data(new Member(m.group(8), Integer.parseInt(m.group(9), 36), m.group(7).equals("+"))));
			} else {
				tokens.add(new Control(m.group(10), m.group(11)));
			}
		}
		return tokens;
	}

	/** ja: 手持ちの項目と版の一覧。1 通に収まらなければ分け、何通中の何通目かを付ける。 */
	static List<String> encodeHave(Board board) {
		int budget = MAX_MESSAGE - PREFIX.length() - "‹have:999/999:›".length();
		List<String> chunks = new ArrayList<>();
		StringBuilder chunk = new StringBuilder();
		for (Entry entry : board.entries()) {
			String part = entry.key() + "." + entry.stamp();
			if (!chunk.isEmpty() && chunk.length() + 1 + part.length() > budget) {
				chunks.add(chunk.toString());
				chunk.setLength(0);
			}
			chunk.append(chunk.isEmpty() ? "" : ",").append(part);
		}
		chunks.add(chunk.toString());
		List<String> out = new ArrayList<>();
		for (int i = 0; i < chunks.size(); i++) {
			out.add(new Control("have", (i + 1) + "/" + chunks.size() + ":" + chunks.get(i)).encode());
		}
		return out;
	}
}
