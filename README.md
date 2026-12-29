# Carpet Visual Control（Minecraft 26.x 多版本工程）

Minecraft 26.1 之后各稳定正式版的 Fabric **纯客户端**工程，提供假人控制、假人视角控制、Carpet 设置、AllMusic 点歌、指令任务和指令库。Minecraft 1.21.11 的维护版本位于 [`LTS/1.21.11` 分支](https://github.com/RayanceKing/carpet-visual-control/tree/LTS/1.21.11)。

## 支持的稳定版本与产物

已逐个版本实际编译打包，产物位于 `dist/`（文件名带 `+mc<版本>`，`fabric.mod.json` 中也限定了精确的 Minecraft 版本范围）：

| Minecraft | 产物 | Fabric API | MaLiLib | Tweakeroo |
| --- | --- | --- | --- | --- |
| 26.1 | `carpet-visual-control-0.1.0+mc26.1.jar` | `0.145.1+26.1` | `0.28.14` | `0.28.12` |
| 26.1.1 | `carpet-visual-control-0.1.0+mc26.1.1.jar` | `0.145.4+26.1.1` | `0.28.14` | `0.28.12` |
| 26.1.2 | `carpet-visual-control-0.1.0+mc26.1.2.jar` | `0.155.5+26.1.2` | `0.28.14` | `0.28.12` |
| 26.2 | `carpet-visual-control-0.1.0+mc26.2.jar` | `0.161.2+26.2` | `0.29.8` | `0.29.7` |
| 26.3 | `carpet-visual-control-0.1.0+mc26.3.jar` | `0.170.0+26.3` | `0.30.4` | `0.30.3` |
| 26.4 | `carpet-visual-control-0.1.0+mc26.4.jar` | `0.169.4+26.4` | `0.31.0` | `0.31.1` |
| 26.4.1 | `carpet-visual-control-0.1.0+mc26.4.1.jar` | `0.170.1+26.4.1` | `0.31.2` | `0.31.3` |

说明：

- **26.1 / 26.1.1 的 Masa 依赖**：masa maven 没有单独发布 26.1 / 26.1.1 的 MaLiLib / Tweakeroo 制品，构建时使用 `malilib-fabric-26.1.2:0.28.14` 与 `tweakeroo-fabric-26.1.2:0.28.12`（其 `fabric.mod.json` 声明 `minecraft ~26.1`，覆盖 26.1.x）。Minecraft 本体与 Fabric API 仍分别按 26.1 / 26.1.1 实际版本编译验证。
- **其他联动模组**：Carpet、carpet-org-addition、AllMusic 都通过服务端指令与 Tab 补全交互，本模组不直接链接它们的类，服务端对应版本正常提供指令即可；Litematica / MiniHUD / ItemScroller 只在主界面显示版本号，不参与编译，安装与 MC 版本匹配的版本即可。Tweakeroo 的假人视角控制按各版本制品编译。
- **AllMusic 可选**：客户端未安装 `allmusic_client` 时，主界面的点歌入口会自动隐藏；安装后显示。点歌功能仍需服务器提供对应的 AllMusic 指令。
- **Carpet 规则发现**：进入服务器后扫描服务端 Brigadier 指令树，识别 `/carpet` 及提供 `setDefault` / `removeDefault` 的规则管理器，再用 Tab 补全发现 Carpet 原生分类、规则 ID 与选项。分类规则仅在点击对应分类时按需查询；查询规则时解析服务端返回的描述、Tags、当前值和选项。扩展规则通过所属管理器命令查询或设置；没有统一 API 元数据的规则以 ID 显示。自动发现阶段只请求补全，不发送探测聊天命令。
- **游戏运行要求**：Java 25+（Minecraft 26.x 要求），Fabric Loader >= 0.19.5，Fabric API 使用上表对应版本（或同版本更新版本）。

## 构建

需要 **JDK 25** 运行 Gradle。请确保 `JAVA_HOME` 指向 JDK 25，或在终端中使用对应的 Java 25。默认构建 26.4.1，用 `-Pminecraft_version` 切换目标版本：

```powershell
# 单个版本
.\gradlew.bat build "-Pminecraft_version=26.4.1" --console=plain
# 产物：build\libs\carpet-visual-control-0.1.0+mc26.4.1.jar

# 批量构建 7 个稳定版
foreach ($v in @("26.1","26.1.1","26.1.2","26.2","26.3","26.4","26.4.1")) {
    .\gradlew.bat build "-Pminecraft_version=$v" --console=plain
}
```

只编译检查（更快）：`.\gradlew.bat compileClientJava "-Pminecraft_version=26.2" --console=plain`

## GitHub Actions

- 分支 push 自动构建默认目标 `26.4.1`，并将 jar 与 SHA-256 sidecar 保存为 Actions artifact。
- 手动运行 `Build and release` 可选择任意受支持的 Minecraft 版本。
- 推送 `v*` tag 时构建全部 7 个目标版本；若该 tag 尚无 Release 则创建，否则替换该 tag Release 中同名产物。Release 附带各 jar 的 `.sha256` 和汇总 `SHA256SUMS.txt`。

## 多版本兼容实现

26.x 官方 jar 不再混淆，使用 Loom 的新插件 `net.fabricmc.fabric-loom`，无需 mappings；`build.gradle` 按 `minecraft_version` 选择对应的 Fabric API 和 Masa 制品版本。

各版本客户端 API 差异集中在三处，源码用轻量条件块 `//#if ... / //#else / //#endif` 标记，Gradle 任务 `preprocessSources` 在编译前生成对应源码到 `build/generated/preprocessed/`（不会改动 `src/`）：

| 条件 | 生效版本 | 差异 |
| --- | --- | --- |
| `MC262` | 26.2+ | `Minecraft.screen` 字段移除，改用 `Minecraft.gui.screen()` |
| `MC263` | 26.3+ | `InputConstants.Type.KEYBOARD`、`KEY_LGUI/RGUI`、`InputConstants.isKeyDown(int)`；鼠标轮询改用 LWJGL SDL（`SDLMouse`），不再有 GLFW |
| `MC264` | 26.4+ | `Screen`/`AbstractWidget` 单参 `extractRenderState`/`extractWidgetRenderState`；`CommandSuggestions.extractRenderState(GuiGraphicsExtractor)`；指令补全改为 `SuggestionBox`/`SuggestionContext`（见 `command/CommandCompat.java`）；`AbstractWidget.setVisible()`；MaLiLib 按钮回调返回 `boolean`；Fabric HUD 元素单参回调 |

其他适配点：

- `fabric.mod.json` 通过 Gradle `expand` 注入 `version` 与精确的 `minecraft` 版本范围；Mixin 兼容级别为 `JAVA_25`，Java 编译目标为 25。
- `LocalPlayer.displayClientMessage(msg, true)` 改为 `sendOverlayMessage(msg)`。
- `EditBox.setFilter` 在 26.x 已移除：输入过滤改为在 responder 中校验，非法输入不再写入数据。
- 快捷键注册使用 Fabric 的 `KeyMappingHelper.registerKeyMapping(...)`。

## 配置目录

本地数据统一保存在 `config/cvc/`（任务、首页布局、点歌设置、假人列表、指令库缓存、Carpet 状态/收藏）；首次启动时 `ConfigPaths.migrateLegacy()` 会自动把旧的 `config/masaui/` 迁移或合并过来，不会丢失旧配置。

## 未进游戏验证

以上构建均通过各目标版本的实际依赖编译与打包验证；**未在游戏内逐个版本运行验证**。进游戏后建议重点检查：

1. 按 `K` 打开界面、各二级页面布局与点击/拖动是否正常（26.4+ 渲染签名改动最大）。
2. Carpet 设置自动发现、指令库同步与 Tab 补全（26.4+ 走 `SuggestionBox`，依赖反射读取 `CommandBox.dispatcher`）。
3. Tweakeroo 假人出窍控制（26.3+ 鼠标/键盘用 SDL 与新版 `InputConstants`）。
4. 26.1 / 26.1.1 上 MaLiLib / Tweakeroo 0.28.x 是否正常运行（它们由 Masa 按 26.1.2 构建，声明兼容 `~26.1`）。
