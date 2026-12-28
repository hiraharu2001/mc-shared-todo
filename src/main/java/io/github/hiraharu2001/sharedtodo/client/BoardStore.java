package io.github.hiraharu2001.sharedtodo.client;

import com.mojang.logging.LogUtils;
import io.github.hiraharu2001.sharedtodo.core.Board;
import io.github.hiraharu2001.sharedtodo.mixin.ReportingContextAccessor;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.chat.report.ReportEnvironment;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

final class BoardStore {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final Path DIR = FabricLoader.getInstance().getConfigDir().resolve("shared-todo");
	private static final Path HUD_HIDDEN = DIR.resolve("hud-hidden");
	private static final Path HUD_SCALE = DIR.resolve("hud-scale");

	private BoardStore() {
	}

	static Path fileForCurrentWorld(Minecraft minecraft) {
		String key = worldKey(minecraft);
		String safe = key.replaceAll("[^A-Za-z0-9._-]", "_");
		// ja: 日本語のワールド名などは置き換えると区別が付かなくなるため、元の名前のハッシュを添える。
		String name = safe.equals(key) ? safe : safe + "-" + Integer.toHexString(key.hashCode());
		return DIR.resolve("boards").resolve(name + ".txt");
	}

	private static String worldKey(Minecraft minecraft) {
		if (minecraft.getSingleplayerServer() != null) {
			return "local-" + minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT).normalize().getFileName();
		}
		ReportEnvironment environment = ((ReportingContextAccessor) (Object) minecraft.getReportingContext()).sharedTodo$environment();
		if (environment.server() instanceof ReportEnvironment.Server.Realm realm) {
			return "realm-" + realm.realmId();
		}
		ServerData server = minecraft.getCurrentServer();
		if (server == null) {
			return "unknown";
		}
		// ja: LAN に公開したワールドのポートは毎回変わる。
		return server.isLan() ? "lan-" + server.name : "server-" + server.ip;
	}

	static Board load(Path file) {
		if (Files.exists(file)) {
			try {
				return Board.fromLines(Files.readAllLines(file));
			} catch (IOException e) {
				LOGGER.error("Failed to read {}", file, e);
			}
		}
		return new Board();
	}

	static void save(Path file, Board board) {
		write(file, board.toLines());
	}

	static boolean isHudHidden() {
		return Files.exists(HUD_HIDDEN);
	}

	static void setHudHidden(boolean hidden) {
		if (hidden) {
			write(HUD_HIDDEN, List.of());
			return;
		}
		try {
			Files.deleteIfExists(HUD_HIDDEN);
		} catch (IOException e) {
			LOGGER.error("Failed to delete {}", HUD_HIDDEN, e);
		}
	}

	static int hudScale() {
		if (Files.exists(HUD_SCALE)) {
			try {
				return Math.clamp(Integer.parseInt(Files.readString(HUD_SCALE).strip()), TodoHud.MIN_SCALE, TodoHud.MAX_SCALE);
			} catch (IOException | NumberFormatException e) {
				LOGGER.error("Failed to read {}", HUD_SCALE, e);
			}
		}
		return 100;
	}

	static void setHudScale(int percent) {
		write(HUD_SCALE, List.of(Integer.toString(percent)));
	}

	private static void write(Path file, List<String> lines) {
		try {
			Files.createDirectories(file.getParent());
			Path temp = file.resolveSibling(file.getFileName() + ".tmp");
			Files.write(temp, lines);
			Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException e) {
			LOGGER.error("Failed to write {}", file, e);
		}
	}
}
