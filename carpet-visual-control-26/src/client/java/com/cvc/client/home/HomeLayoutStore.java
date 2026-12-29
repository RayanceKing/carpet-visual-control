package com.cvc.client.home;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import net.fabricmc.loader.api.FabricLoader;

import com.cvc.client.CvcClient;

/**
 * 首页按钮位置布局：
 * 位置按按钮 id 保存（内置入口 fake/carpet/music/tasks/library，任务按钮为 task:<id>），
 * 持久化到 config/cvc/home_layout.json。
 */
public final class HomeLayoutStore {
	public static final class Pos {
		public int x;
		public int y;
		/** 按钮宽度；0 或缺失时由界面使用默认宽度 */
		public int w;
	}

	private static final class Data {
		Map<String, Pos> positions = new LinkedHashMap<>();
	}

	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path FILE = FabricLoader.getInstance().getConfigDir()
			.resolve("cvc").resolve("home_layout.json");

	private static final Map<String, Pos> positions = new LinkedHashMap<>();
	private static boolean loaded = false;

	private HomeLayoutStore() {
	}

	private static void ensureLoaded() {
		if (loaded) {
			return;
		}
		loaded = true;
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE, StandardCharsets.UTF_8)) {
			Data d = GSON.fromJson(reader, Data.class);
			if (d != null && d.positions != null) {
				for (Map.Entry<String, Pos> e : d.positions.entrySet()) {
					if (e.getKey() != null && e.getValue() != null) {
						positions.put(e.getKey(), e.getValue());
					}
				}
			}
		} catch (IOException | RuntimeException e) {
			CvcClient.LOGGER.warn("[CVC] 读取首页布局失败: {}", e.getMessage());
		}
	}

	/** 取某个按钮保存的位置和宽度 [x, y, w]；没有保存过返回 null */
	public static synchronized int[] get(String key) {
		ensureLoaded();
		Pos p = positions.get(key);
		return p == null ? null : new int[]{ p.x, p.y, p.w };
	}

	public static synchronized void put(String key, int x, int y, int width) {
		ensureLoaded();
		Pos p = positions.computeIfAbsent(key, k -> new Pos());
		p.x = x;
		p.y = y;
		p.w = width;
	}

	public static synchronized void save() {
		ensureLoaded();
		try {
			Files.createDirectories(FILE.getParent());
			Data d = new Data();
			d.positions = new LinkedHashMap<>(positions);
			try (Writer writer = Files.newBufferedWriter(FILE, StandardCharsets.UTF_8)) {
				GSON.toJson(d, writer);
			}
		} catch (IOException e) {
			CvcClient.LOGGER.warn("[CVC] 保存首页布局失败: {}", e.getMessage());
		}
	}
}
