# Carpet Visual Control

Minecraft 1.21.11 Fabric **纯客户端**模组：把 Carpet 假人控制、Carpet 规则设置、AllMusic 点歌、指令任务与指令库集中为游戏内图形界面。所有操作通过发送原版 / 服务端指令生效，对服务端无额外要求。

## 功能

- **假人控制**：假人列表（在线优先）、上线 / 离线 / 保存位置上线、坐标上线、左键 / 右键动作、打开背包、保存假人状态；需要服务端装有 Carpet 与 carpet-org-addition。
- **假人视角控制**：借助 Tweakeroo 灵魂出窍视角直接操控假人移动、视角、攻击、使用、背包、快捷栏（需要客户端安装 Tweakeroo）。
- **Carpet 设置**：17 个分类筛选、搜索、一键查询规则状态、设置 / 查询 / 锁定（setDefault）/ 收藏、规则可选项按钮。
- **点歌**：AllMusic 搜索、结果点歌、队列刷新与插队、整页点歌、歌单操作、HUD 控制；音源自动识别服务器已加载的音乐 API。
- **指令任务**：可视化编排多条指令任务，支持发送间隔、关联假人、一键填充模板、步骤排序、可绑定单键或 Ctrl / Shift / Alt 组合键。
- **指令库**：自动读取服务器同步的指令树，收集原版以外的其他模组指令及用法，支持分组、搜索、查看详情并一键填入任务。

整套界面按 `K` 打开，进入哪个页面由上次关闭界面时所在的页面决定（主界面 / 假人控制 / Carpet 设置 / 点歌 / 指令任务 / 指令库）。

## 环境要求

- Minecraft `1.21.11`
- Fabric Loader `>= 0.19.5`
- Fabric API `0.141.6+1.21.11`（或兼容版本）
- 游戏运行 Java 21+

### 服务端 / 联动模组

| 需求 | 模组 | 说明 |
| --- | --- | --- |
| 假人 | Carpet | `/player` 系列指令 |
| 假人列表 / 保存位置 | carpet-org-addition | `/playerManager` 指令（指令不可用时界面会提示） |
| 点歌 | AllMusic 客户端 + 服务端（含音乐 API） | `/music` 系列指令 |
| 假人视角控制（可选） | Tweakeroo | 未安装时「出窍控制」不可用 |
| 配置菜单集成（可选） | MaLiLib | 主界面可注册到 MaLiLib 配置切换下拉栏 |

## Minecraft 26.x 多版本

Minecraft 26.1 之后各稳定正式版（26.1、26.1.1、26.1.2、26.2、26.3、26.4、26.4.1）的适配在独立工程 [`../masa-ui-26`](../masa-ui-26/README.md) 中维护，已构建的对应版本 jar 位于 `../masa-ui-26/dist/`。本文档仍对应 1.21.11 版本。

## 构建

需要 **JDK 25** 运行 Gradle（项目里的 `gradle.properties` 已写死本机 JDK 25 路径，换机器时改 `org.gradle.java.home`）。项目自带 Gradle Wrapper，无需单独安装 Gradle。

```powershell
# Windows
.\gradlew.bat build --console=plain

# macOS / Linux
./gradlew build --console=plain
```

产物：`build/libs/carpet-visual-control-0.1.0.jar`（`-sources.jar` 为源码包）。

## 安装

1. 关闭游戏。
2. 将 `build/libs/carpet-visual-control-0.1.0.jar` 复制到游戏实例的 `mods/` 目录（确保里面没有旧版本的同名 jar）。
3. 启动游戏，进入世界后按 `K` 打开界面。

## 数据与配置

所有本地数据保存在游戏实例的 `config/cvc/` 下，不依赖网络服务（首次启动会自动把旧的 `config/masaui/` 目录迁移过来）：

| 文件 | 内容 |
| --- | --- |
| `tasks.json` | 指令任务与快捷键 |
| `allmusic.json` | 上次选择的点歌音源 |
| `fake_players/<服务器key>.json` | 当前服务器/存档的假人列表、假人前缀、上次页面与选中假人 |
| `commands/<服务器key>.json` | 自动同步的指令库 |
| `carpet_states.json` / `carpet_favorites.json` | Carpet 规则状态与收藏 |

## 目录结构

```text
src/main/resources/fabric.mod.json        # mod 元数据与入口
src/client/java/com/cvc/client/
├── CvcClient.java                     # 客户端入口：按键 K、tick、聊天消息分发
├── fakeplayer/FakePlayerStore.java       # 假人数据与 /player 指令封装
├── carpet/                               # Carpet 规则数据与状态
├── music/AllMusicStore.java              # 点歌状态与音源自动识别
├── task/TaskStore.java                   # 指令任务与快捷键
├── command/CommandLibrary.java           # 指令库自动同步
├── control/FreeCamBotController.java     # 假人视角控制
└── ui/                                   # 各页面 Screen
```

更详细的开发说明、命令、规范与注意事项见 [AGENTS.md](AGENTS.md)。

## 常见问题

- **按钮点了没反应 / 指令无效**：确认服务端已安装对应模组（Carpet / carpet-org-addition / AllMusic）且玩家有权限。
- **组合键会和原版键冲突**：任务快捷键仍占用基础键，绑到原版已用按键（如 `Ctrl+Q`）时会同时触发原版动作，建议避开。
- **假人列表不显示前缀**：假人前缀由在线假人自动反推，需要列表里已有假人名字且假人当前在线。
- **点歌页 API 按钮只有「默认」**：进服后会自动识别服务器音源；若服务器 AllMusic 不支持 Tab 补全或被拦截，会退回备用音源列表。

## 许可

MIT
