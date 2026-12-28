package io.github.hiraharu2001.sharedtodo.client;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.component.ResolvableProfile;

final class PlayerFaces {
	private static final int MAX_FACES = 3;

	private PlayerFaces() {
	}

	static int rowWidth(int size) {
		return MAX_FACES * (size + 1) - 1;
	}

	/** ja: right を右端として顔を並べる。多すぎる分は人数で示す。 */
	static void extractRow(GuiGraphicsExtractor graphics, List<String> names, int right, int y, int size, int color) {
		boolean overflow = names.size() > MAX_FACES;
		int shown = overflow ? MAX_FACES - 1 : names.size();
		int x = right - (overflow ? MAX_FACES : shown) * (size + 1) + 1;
		for (String name : names.subList(0, shown)) {
			extract(graphics, name, x, y, size, color);
			x += size + 1;
		}
		if (overflow) {
			Font font = Minecraft.getInstance().font;
			graphics.text(font, "+" + (names.size() - shown), x, y + (size - 8) / 2, color);
		}
	}

	static void extract(GuiGraphicsExtractor graphics, String name, int x, int y, int size, int color) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		PlayerInfo info = connection == null ? null : connection.getPlayerInfo(name);
		// ja: 抜けた人のスキンはサーバーから届かないため、名前を手がかりに Mojang から取り寄せる。
		PlayerSkin skin = info != null ? info.getSkin()
				: Minecraft.getInstance().playerSkinRenderCache().getOrDefault(ResolvableProfile.createUnresolved(name)).playerSkin();
		PlayerFaceExtractor.extractRenderState(graphics, skin, x, y, size, color);
	}
}
