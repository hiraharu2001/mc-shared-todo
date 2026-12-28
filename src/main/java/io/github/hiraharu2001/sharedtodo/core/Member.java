package io.github.hiraharu2001.sharedtodo.core;

/** ja: active が false の記録は「抜けた・外された」ことをほかのメンバーへ伝えるために残す。 */
public record Member(String name, int rev, boolean active) implements Entry {
	static String keyOf(String name) {
		return "+" + name;
	}

	@Override
	public String key() {
		return keyOf(name);
	}

	@Override
	public String encode() {
		return "‹" + (active ? "+" : "-") + name + "." + Integer.toString(rev, 36) + "›";
	}
}
