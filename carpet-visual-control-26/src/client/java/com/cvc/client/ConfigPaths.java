package com.cvc.client;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import net.fabricmc.loader.api.FabricLoader;

/**
 * 统一配置目录：config/cvc。
 * 启动时把旧版 config/masaui 里的数据自动迁移过来，避免升级后丢失任务、假人列表与规则状态。
 */
public final class ConfigPaths {
	private static final Path CONFIG_DIR = FabricLoader.getInstance().getConfigDir().resolve("cvc");
	/** 旧版配置目录名，仅用于迁移 */
	private static final Path LEGACY_DIR = FabricLoader.getInstance().getConfigDir().resolve("masaui");

	private ConfigPaths() {
	}

	public static Path configDir() {
		return CONFIG_DIR;
	}

	/** 旧目录不存在时直接忽略；新目录没有时整体移动，否则只补齐新目录缺失的文件 */
	public static void migrateLegacy() {
		try {
			if (!Files.isDirectory(LEGACY_DIR)) {
				return;
			}
			if (!Files.exists(CONFIG_DIR)) {
				try {
					Files.move(LEGACY_DIR, CONFIG_DIR);
					CvcClient.LOGGER.info("[CVC] 已将旧配置目录 config/masaui 迁移为 config/cvc");
					return;
				} catch (IOException e) {
					Files.createDirectories(CONFIG_DIR);
				}
			}
			try (Stream<Path> walk = Files.walk(LEGACY_DIR)) {
				walk.filter(Files::isRegularFile).forEach(src -> {
					Path dst = CONFIG_DIR.resolve(LEGACY_DIR.relativize(src).toString());
					if (Files.exists(dst)) {
						return;
					}
					try {
						Files.createDirectories(dst.getParent());
						Files.copy(src, dst);
					} catch (IOException e) {
						CvcClient.LOGGER.warn("[CVC] 迁移旧配置失败 {}: {}", src.getFileName(), e.getMessage());
					}
				});
			}
			CvcClient.LOGGER.info("[CVC] 已将旧配置目录 config/masaui 合并到 config/cvc");
		} catch (IOException e) {
			CvcClient.LOGGER.warn("[CVC] 迁移旧配置目录失败: {}", e.getMessage());
		}
	}
}
