package io.github.hiraharu2001.sharedtodo.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.PlayerFaceExtractor;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.entity.player.PlayerSkin;

final class PlayerFaces {
	private PlayerFaces() {
	}

	static void extract(GuiGraphicsExtractor graphics, String name, int x, int y, int size, int color) {
		ClientPacketListener connection = Minecraft.getInstance().getConnection();
		PlayerInfo info = connection == null ? null : connection.getPlayerInfo(name);
		PlayerSkin skin = info == null ? DefaultPlayerSkin.get(UUIDUtil.createOfflinePlayerUUID(name)) : info.getSkin();
		PlayerFaceExtractor.extractRenderState(graphics, skin, x, y, size, color);
	}
}
