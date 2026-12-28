package io.github.hiraharu2001.sharedtodo.client;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;

/** ja: メモの文面から URL を探し、押せるリンクにする。 */
final class NoteText {
	private static final Pattern URL = Pattern.compile("https?://[\\x21-\\x7e]+");
	private static final Style LINK = Style.EMPTY.withColor(0x6FB7FF).withUnderlined(true);

	private NoteText() {
	}

	static Component withLinks(String text) {
		MutableComponent out = Component.empty();
		Matcher m = URL.matcher(text);
		int from = 0;
		while (m.find()) {
			String url = trimTail(m.group());
			try {
				URI uri = new URI(url);
				if (uri.getHost() == null) {
					continue;
				}
				out.append(text.substring(from, m.start()));
				out.append(Component.literal(url).withStyle(LINK.withClickEvent(new ClickEvent.OpenUrl(uri))));
				from = m.start() + url.length();
			} catch (URISyntaxException e) {
				// ja: URL として読めないものは、ただの文字として出す。
			}
		}
		return out.append(text.substring(from));
	}

	/** ja: 文の終わりの記号は URL に含めない。閉じ括弧は、URL の中で開いていれば含める。 */
	private static String trimTail(String url) {
		int end = url.length();
		while (end > 0) {
			char last = url.charAt(end - 1);
			boolean unopened = last == ')' && url.substring(0, end).chars().filter(c -> c == '(').count()
					< url.substring(0, end).chars().filter(c -> c == ')').count();
			if (".,;:!?'\"]>".indexOf(last) < 0 && !unopened) {
				break;
			}
			end--;
		}
		return url.substring(0, end);
	}
}
