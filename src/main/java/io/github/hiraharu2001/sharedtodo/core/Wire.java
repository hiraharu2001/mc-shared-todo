package io.github.hiraharu2001.sharedtodo.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ja: /msg の本文として送る通信文。mod を入れていない人の画面や、チャットの通報・フィルターにもそのまま載るため、
 * 項目の文面は暗号化も圧縮もせず読める形で書く。
 */
final class Wire {
	static final String PREFIX = "[TODO] ";
	static final int MAX_MESSAGE = 256;

	/**
	 * ja: 番号類に使う文字。Realms のフィルターは、英数字の羅列に単語や電話番号を見つけると通信文ごと捨てる。
	 * 母音と、母音の代わりに読まれる数字を避け、単語に見えにくくする。
	 */
	private static final String DIGITS = "cdhjlmnqrvwxz268";
	private static final int ID_DIGITS = 7;
	private static final int TIME_DIGITS = 11;
	private static final int NONCE_DIGITS = 4;

	private static final Pattern TOKEN = Pattern.compile(
			"([☐▶☑✕])([^‹›]*)‹([" + DIGITS + "]{20,26})(?: (\\w{1,16}(?:,\\w{1,16})*))?›"
					+ "|‹([+-])(\\w{1,16}) (\\d{1,7})›"
					+ "|‹(hello|hi|check|all|invite|n|ok|no)(?: ([^‹›]*))?›"
					+ "|✎ ([^‹›]*) ‹([" + DIGITS + "]{13,17}) (\\d)/(\\d)›");

	sealed interface Token permits Data, Control {
	}

	record Data(Entry entry) implements Token {
	}

	record Control(String verb, String argument) implements Token {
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
				TodoItem item = item(m.group(1), m.group(2).strip(), decodeNumber(m.group(3)), m.group(4));
				if (item != null) {
					tokens.add(new Data(item));
				}
			} else if (m.group(5) != null) {
				tokens.add(new Data(new Member(m.group(6), Integer.parseInt(m.group(7)), m.group(5).equals("+"))));
			} else if (m.group(8) != null) {
				tokens.add(new Control(m.group(8), m.group(9) == null ? "" : m.group(9)));
			} else {
				NotePart part = notePart(m.group(10), decodeNumber(m.group(11)), Integer.parseInt(m.group(12)), Integer.parseInt(m.group(13)));
				if (part.itemId().length() == 5 && part.isValid()) {
					tokens.add(new Data(part));
				}
			}
		}
		return tokens;
	}

	private static TodoItem item(String mark, String text, String hex, String names) {
		String id = Long.toString(Long.parseLong(hex.substring(0, ID_DIGITS), 16), 36);
		long created = Long.parseLong(hex.substring(ID_DIGITS, ID_DIGITS + TIME_DIGITS), 16);
		int rev = Integer.parseInt(hex.substring(ID_DIGITS + TIME_DIGITS), 16);
		List<String> assignees = names == null ? List.of() : List.of(names.split(","));
		if (id.length() != 5 || !text.equals(TodoItem.cleanText(text)) || assignees.size() > TodoItem.MAX_ASSIGNEES) {
			return null;
		}
		return new TodoItem(id, rev, created, TodoItem.State.ofMark(mark), assignees, text);
	}

	private static NotePart notePart(String line, String hex, int number, int total) {
		String id = Long.toString(Long.parseLong(hex.substring(0, ID_DIGITS), 16), 36);
		int nonce = Integer.parseInt(hex.substring(ID_DIGITS, ID_DIGITS + NONCE_DIGITS), 16);
		int rev = Integer.parseInt(hex.substring(ID_DIGITS + NONCE_DIGITS), 16);
		return new NotePart(id, rev, nonce, number - 1, total, NotePart.fromLine(line));
	}

	static String encode(Entry entry) {
		return switch (entry) {
			case NotePart part -> {
				String hex = String.format(Locale.ROOT, "%07x%04x%x", Long.parseLong(part.itemId(), 36), part.nonce(), part.rev());
				yield NotePart.MARK + " " + NotePart.toLine(part.text()) + " ‹" + encodeNumber(hex) + " " + (part.index() + 1) + "/" + part.total() + "›";
			}
			case Member member -> "‹" + (member.active() ? "+" : "-") + member.name() + " " + member.rev() + "›";
			case TodoItem item -> {
				String hex = String.format(Locale.ROOT, "%07x%011x%x", Long.parseLong(item.id(), 36), item.created(), item.rev());
				yield item.state().mark + (item.text().isEmpty() ? "" : " " + item.text()) + " ‹" + encodeNumber(hex)
						+ (item.assignees().isEmpty() ? "" : " " + String.join(",", item.assignees())) + "›";
			}
		};
	}

	static String control(String verb, String argument) {
		return "‹" + verb + (argument.isEmpty() ? "" : " " + argument) + "›";
	}

	static String encodeDigest(int digest) {
		return encodeNumber(String.format(Locale.ROOT, "%08x", digest));
	}

	static boolean matchesDigest(String encoded, int digest) {
		return encoded.matches("[" + DIGITS + "]{9}") && decodeNumber(encoded).equals(String.format(Locale.ROOT, "%08x", digest));
	}

	/** ja: 送るたびに見た目が変わるようにし、たまたま単語に見えて捨てられても、送り直せば通るようにする。 */
	private static String encodeNumber(String hex) {
		int salt = ThreadLocalRandom.current().nextInt(16);
		StringBuilder out = new StringBuilder().append(DIGITS.charAt(salt));
		for (int i = 0; i < hex.length(); i++) {
			out.append(DIGITS.charAt(Character.digit(hex.charAt(i), 16) ^ mask(salt, i)));
		}
		return out.toString();
	}

	private static String decodeNumber(String encoded) {
		int salt = DIGITS.indexOf(encoded.charAt(0));
		StringBuilder out = new StringBuilder();
		for (int i = 0; i < encoded.length() - 1; i++) {
			out.append(Character.forDigit(DIGITS.indexOf(encoded.charAt(i + 1)) ^ mask(salt, i), 16));
		}
		return out.toString();
	}

	private static int mask(int salt, int index) {
		return ((salt + 1) * (index + 3) * 0x9E3779B1) >>> 28;
	}
}
