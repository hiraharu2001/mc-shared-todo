package io.github.hiraharu2001.sharedtodo.core;

/** ja: プレイヤー間で突き合わせる最小単位。版番号が大きいほうを採用する。 */
public sealed interface Entry permits TodoItem, Member {
	String key();

	int rev();

	String encode();

	default boolean supersedes(Entry other) {
		if (other == null || rev() != other.rev()) {
			return other == null || rev() > other.rev();
		}
		// ja: 同じ版番号で内容が割れたとき、全員が同じ側を選ぶための決め方。
		return encode().compareTo(other.encode()) > 0;
	}

	/** ja: 版番号が同じでも内容が違うことを、本文を送らずに見分けるための印。 */
	default String stamp() {
		String hash = Integer.toString(Math.floorMod(encode().hashCode(), 36 * 36 * 36), 36);
		return Integer.toString(rev(), 36) + "0".repeat(3 - hash.length()) + hash;
	}
}
