# AGENTS.md

本文件写给在本仓库里改代码的 AI 代理（以及新加入的开发者）。**动手前先读完第 4、7 节**；改完必须按第 6 节自检。面向玩家的说明见 [README.md](README.md)。

---

## 1. 项目定位 + 技术栈

- **一句话定位**：Minecraft 1.21.11 Fabric **纯客户端**模组，把 Carpet 假人控制、Carpet 设置、AllMusic 点歌、指令任务、指令库做成了游戏内 GUI；所有功能通过发原版/服务端指令实现，服务端不需要安装本模组。
- **语言 / 框架 / 版本**
  - Java 21（`options.release = 21`），源码 Tab 缩进
  - Gradle Wrapper **9.9.4**（`gradlew.bat` / `gradlew`），Fabric Loom **1.20.2**
  - Fabric Loader `0.19.5`，Minecraft `1.21.11`，Mojang 官方映射（`loom.officialMojangMappings()`）
  - Fabric API `0.141.6+1.21.11`
  - 编译期可选联动：MaLiLib `0.27.21`、Litematica `0.26.17`、MiniHUD `0.38.17`、Tweakeroo `0.27.16`、ItemScroller `0.30.8`（正式 jar 不打包）
  - 包名 `com.cvc.client`，mod id `carpet-visual-control`，产物 `build/libs/carpet-visual-control-0.1.0.jar`
- **包管理 / 构建工具**：项目自带的 Gradle Wrapper（`gradlew.bat` / `gradlew`），**没有** npm / pnpm / pip 等。
- **运行环境要求**：**构建用 JVM 必须是 Java 25**（Fabric Loom 1.20.2 要求；`gradle.properties` 的 `org.gradle.java.home` 已写死 `C:/Users/21140/.gradle/jdks/jdk-25.0.5.1+2`），编译产物字节码为 Java 21；游戏运行需要 Java 21+。

---

## 2. 目录结构与关键文件地图

```text
masa-ui/
├── build.gradle                      # 构建配置：Loom、依赖版本、splitEnvironmentSourceSets
├── settings.gradle                   # rootProject.name = 'carpet-visual-control'（决定 jar 前缀）
├── gradle.properties                 # MC/Fabric/依赖版本、org.gradle.java.home
├── gradle/wrapper/                   # Gradle Wrapper（腾讯云镜像 gradle-9.9.4）
├── src/
│   ├── main/resources/fabric.mod.json          # mod 元数据：id、入口、mixins、依赖
│   └── client/
│       ├── resources/carpet-visual-control.client.mixins.json # 客户端 Mixin 配置（仅 CameraMixin）
│       ├── resources/assets/carpet-visual-control/rules.json   # Carpet 规则名称/分类/可选项数据
│       └── java/com/cvc/client/
│           ├── CvcClient.java               # ★ 入口：注册按键 K、tick 钩子、聊天消息分发
│           ├── ConfigPaths.java             # 配置目录 config/cvc 与旧目录迁移
│           ├── mixin/CameraMixin.java          # 假人视角控制用的相机 Mixin
│           ├── fakeplayer/FakePlayerStore.java # 假人名字/前缀/在线状态、/player 与 /playerManager 指令封装
│           ├── carpet/CarpetRuleStore.java     # Carpet 规则数据（分组、搜索、可选项）
│           ├── carpet/CarpetStateStore.java    # 规则当前值、收藏、锁定、查询状态、聊天回复解析
│           ├── music/AllMusicStore.java        # 点歌：搜索/队列解析、整页点歌状态机、音源自动识别
│           ├── task/TaskStore.java             # 指令任务：持久化、快捷键映射、顺序执行器
│           ├── command/CommandLibrary.java     # 从服务端指令树自动收集其他 mod 指令并缓存
│           ├── control/BotViewState.java       # 假人视角隐藏/边界提示状态
│           ├── control/FreeCamBotController.java # 假人出窍控制：同步相机、按键 → 指令
│           └── ui/
│               ├── CvcScreen.java           # 主界面（继承 MaLiLib GuiBase，可挂到配置下拉栏）
│               ├── FakePlayerScreen.java       # 假人控制页
│               ├── ActionsScreen.java          # 假人更多操作页
│               ├── SpawnAtScreen.java          # 坐标上线次级页
│               ├── CarpetSettingsScreen.java   # Carpet 设置页（三栏布局模板）
│               ├── AllMusicScreen.java         # 点歌页
│               ├── TaskScreen.java             # 指令任务页
│               └── CommandLibraryScreen.java   # 指令库页（仿 Carpet 设置三栏）
├── reference/sources/                # 本地参考源码（已 .gitignore，不参与编译）
└── build/                            # 构建输出（已 .gitignore）
```

**改代码时一定会用到的位置**

- 入口 / 全局 tick / 消息监听：[src/client/java/com/cvc/client/CvcClient.java](src/client/java/com/cvc/client/CvcClient.java)
- 所有全局状态与持久化都在 `*Store.java`；界面只读写 Store，不直接发包（例外：`CarpetSettingsScreen` 直接调 `FakePlayerStore.sendCommand`）
- 三栏布局参考实现：[src/client/java/com/cvc/client/ui/CarpetSettingsScreen.java](src/client/java/com/cvc/client/ui/CarpetSettingsScreen.java)
- 运行时数据文件（不在仓库内，位于游戏实例目录）：
  - `config/cvc/tasks.json`：指令任务与快捷键
  - `config/cvc/allmusic.json`：上次选择的点歌音源
  - `config/cvc/fake_players/<服务器key>.json`：假人列表、前缀、上次页面/选中假人
  - `config/cvc/commands/<服务器key>.json`：自动同步的指令库
  - `config/cvc/carpet_states.json`、`carpet_favorites.json`：Carpet 规则状态与收藏

---

## 3. 常用命令（最重要）

所有命令在 `masa-ui/` 目录下执行（或加 `-p <masa-ui路径>`）。

| 场景 | 命令 | 说明 |
| --- | --- | --- |
| 安装/更新依赖 | `.\gradlew.bat build --refresh-dependencies` | 一般不需要；首次构建会自动下载 Loom、Minecraft、Fabric API、Masa 模组 |
| 构建 mod jar | `.\gradlew.bat build --console=plain` | **最常用**。产出 `build/libs/carpet-visual-control-0.1.0.jar` 和 `-sources.jar` |
| 清理后完整重建 | `.\gradlew.bat clean build --console=plain` | 改过 `build.gradle`、`fabric.mod.json`、资源或怀疑缓存问题时用 |
| 只编译验证（快） | `.\gradlew.bat compileClientJava --console=plain` | 只检查客户端 Java 编译，不打包 |
| 启动开发客户端 | `.\gradlew.bat runClient` | Loom 启动装有本 mod 的 1.21.11 开发客户端 |
| 查看可用任务 | `.\gradlew.bat tasks` | 确认 Loom 注册的任务名 |
| 部署到本机游戏实例 | `Copy-Item build\libs\carpet-visual-control-0.1.0.jar "D:\shutiaoshe\PCL2\.minecraft\versions\1.21.11生电\mods\carpet-visual-control-0.1.0.jar" -Force` | 本机 PCL2 实例路径；复制需要关闭沙箱或用 `dangerouslyDisableSandbox: true`。**先关游戏**，并确保 mods 里无旧 jar |
| 查找编译报错 | `.\gradlew.bat build --console=plain 2>&1 \| Select-String -Pattern "\.java:\d+"` | 快速定位 Java 编译错误行号（Windows PowerShell 5 不支持 `&&`，用 `;`） |

**执行顺序**

1. 改代码 → `.\gradlew.bat build --console=plain`，看到 `BUILD SUCCESSFUL`。
2. 复制新 jar 覆盖 mods 里的 jar。
3. 提醒用户**重启游戏**并手动验证；**AI 不要自己启动 Minecraft**。
4. 本项目没有 codegen 步骤，没有 test / lint / format / typecheck 任务。

---

## 4. 代码规范与风格约束

**命名与组织**

- 分层：`store`（状态/持久化）、`ui`（Screen）、`mixin`、`control`；界面类以 `Screen` 结尾，存储类以 `Store` 结尾。
- 常量全大写下划线（`COLOR_WHITE`、`PANEL_W`）；界面内部控件类用 `private class XxxEntry extends AbstractWidget`。
- 注释使用**中文**；类头 Javadoc 说明页面/模块职责；涉及 1.21.11 API 兼容点要写清原因。
- 文件编码 UTF-8，缩进用 **Tab**。

**界面硬规范**

- 二级页面统一半透明全屏背景 `graphics.fill(0, 0, this.width, this.height, 0xB0000000)`，**不画**面板边框。
- `Screen.render()` 里**禁止调用 `renderBackground()`**（1.21.11 会自动渲染背景，重复调用会崩溃/重影）。
- 二级页面面板统一 `460 x 256`，`ox = Math.max(2, (width - 460) / 2)`，`oy = Math.max(2, (height - 256) / 2)`。
- 所有二级页面「返回」按钮统一放在面板左下角：`(ox + 8, oy + PANEL_H - 20, 44, 18)`。
- 列表/控件重建只在数据变化时进行；不要在 `render` 里增删控件。
- 所有 `Screen.isPauseScreen()` 返回 `false`；`onClose()` 里 `FakePlayerStore.setLastPage(...)` 记住页面。

**明确禁止**

- 禁止改成非纯客户端 mod（`environment` 必须保持 `client`），禁止新增要求服务端装本 mod 才能工作的逻辑。
- 禁止把 Minecraft / Fabric API / MaLiLib / Litematica / MiniHUD / Tweakeroo / ItemScroller 打包进正式 jar。
- 禁止在 `render`/`tick` 中高频写磁盘，或做无意义的拷贝/大对象分配。
- 禁止直接访问不可见/私有字段（如 `Minecraft.connection` 不可访问，必须用 `client.getConnection()`）。
- 禁止修改 `config/cvc/` 数据格式却不做向后兼容（新字段缺失要有默认值，参考 `fake_players.json` → `fake_players/<key>.json` 的迁移）。
- 禁止绕过 Store 在 Screen 里写新的持久化逻辑，或新增重复的指令发送工具。
- 禁止擅自解除「整页点歌期间锁定其他操作」等用户明确要求的业务规则。

**提交信息（如使用 Git）**

Conventional Commits：

```text
feat: 假人列表优先显示在线假人
fix: 修复组合键快捷键无法触发
refactor: 提取二级页面公共返回按钮布局
docs: 补充 README / AGENTS
```

---

## 5. 架构与数据流说明

### 调用关系

```text
CvcClient.onInitializeClient()
├── 注册 MaLiLib 配置界面工厂 -> CvcScreen
├── 注册按键 K（openMenuKey）：按 FakePlayerStore.getLastPage() 打开 main/fake/carpet/music/tasks/library
├── ClientTickEvents.END_CLIENT_TICK
│   ├── TaskStore.tick(client)           # 快捷键消费 + 任务步骤顺序发送
│   ├── CommandLibrary.tick(client)       # 指令树 hash 变化时重新扫描并写 commands/<key>.json
│   ├── FakePlayerStore.tickAutoDetect()  # 识别在线假人、反推服务器假人前缀
│   ├── FakePlayerStore.tickBackpackCheck()
│   ├── AllMusicStore.tick(client)        # 自动识别音源 + 整页点歌状态机
│   └── FreeCamBotController.tick()       # 仅 Tweakeroo 已安装且控制中才执行
├── ClientReceiveMessageEvents.GAME / CHAT
│   └── FakePlayerStore / CarpetStateStore / AllMusicStore.handleServerMessage(component)
└── HudElementRegistry：假人视角边界提示 HUD
```

### 状态流转

- 界面 `init()` 创建控件，`tick()` 读 Store → 对比本地签名（如 `taskSig`、`groupSig`、`queueSig`）→ 有变化才重建内部控件。
- 点击按钮调用 Store 方法：修改内存状态 → 必要时写 `config/cvc/*.json` → `FakePlayerStore.sendCommand()` 发指令。
- 服务端回复统一从 `ClientReceiveMessageEvents.GAME/CHAT` 进各 Store 的 `handleServerMessage`，由文本解析或点击事件驱动后续动作（翻页、批量点歌、规则状态更新）。
- `AllMusicStore` 整页点歌是显式状态机（`batchState` 1–6），在 `tick(client)` 按时间推进；`FreeCamBotController` 读取 GLFW 按键/鼠标状态，转成 `/player` 指令。

### 新增功能改动清单模板

以「新增一个页面 / 功能」为例：

1. `xxx/XxxStore.java`：状态、持久化（如需）、`tick(client)`、`handleServerMessage`。
2. `ui/XxxScreen.java`：参照 `CarpetSettingsScreen` 做 460x256 布局，返回按钮放左下角，`init` 里 `FakePlayerStore.setLastPage("xxx")`。
3. `ui/CvcScreen.java`：主界面加入口按钮。
4. `CvcClient.java`：K 键回跳分支 + tick 钩子 + 消息监听（如需要）。
5. 新指令写法放进 `FakePlayerStore`（`/player`、`/playerManager`）或对应 Store，不要散落在界面里。
6. 按第 6 节自检并部署。

### 外部依赖与本地模拟

- 无数据库、无 HTTP 服务、无第三方 API 客户端；全部依赖 Minecraft 客户端 API 和**服务端指令**。
- 联动的服务端指令：
  - **Carpet**：`/player <完整名> spawn/stop/kill/attack/use/move/sneak/sprint/jump/look at/hotbar/inventory`，`/carpet <rule> [value]`、`/carpet setDefault`、`/carpet removeDefault`。
  - **carpet-org-addition**：`/playerManager list all`（客户端自动跟随翻页按钮）、`/playerManager spawn/save`。
  - **AllMusic**：`/music search/select/nextpage/lastpage/list/...`、`/music searchapi <音源id> <关键词>`。
- 本地调试：`.\gradlew.bat runClient` 启动开发客户端，连本地或测试服务器；没有内置 mock 层。

---

## 6. 测试与验证方式

- **当前无自动化测试**（没有 `src/test`，`build.gradle` 未配置 JUnit / checkstyle / spotless / format），也没有 lint/format/typecheck 命令。
- **AI 改完代码后的自检步骤**：
  1. `.\gradlew.bat build --console=plain 2>&1 | Select-String -Pattern "\.java:\d+|BUILD|FAILED|错误"` —— 必须 `BUILD SUCCESSFUL`，失败按行号修。
  2. 确认产物更新：`Get-Item build\libs\carpet-visual-control-0.1.0.jar`。
  3. 得到允许后复制 jar 到游戏 `mods/`，并提醒用户重启游戏。
  4. 回复中明确写「未进游戏验证」，列出需要人工检查的点。
- **以下改动必须重点手动验证**（后续可补单元测试）：
  - 各 Store 的聊天行解析、`TaskStore.formatKey/parseKeyBind` 组合键解析、指令库树展开、AllMusic 音源识别与整页点歌状态机。
  - 任何 `Screen` 布局/坐标改动（遮挡、返回按钮对齐、文本溢出）。
  - 配置读写/迁移逻辑（`fake_players` 分服务器迁移、旧字段兼容）。
- 如后续引入测试：只对纯解析/纯函数写 JUnit（不启动 Minecraft），放 `src/test/java`，在 `build.gradle` 加 `testImplementation` 后执行 `.\gradlew.bat test`。

---

## 7. 已知坑与注意事项

### 环境与构建

- **`gradle.properties` 的 `org.gradle.java.home` 写死了本机 JDK 25 路径**（`C:/Users/21140/.gradle/jdks/jdk-25.0.5.1+2`），换机器/JDK 要改这一行。Loom 1.20.2 需要 Java 25 跑 Gradle，尽管编译目标是 Java 21。
- 代码多/少一个大括号时，javac 可能报 `-source 21 中不支持 隐式声明的类`、`需要 class、interface、enum 或 record`、`压缩源文件不应有程序包声明` —— 实际是类末尾大括号不匹配，不是 Java 版本问题（之前真实踩过）。
- 游戏开着时 mods 里的旧 jar 会被锁定：新 jar 通常可覆盖，但**同时存在两个本 mod 的 jar 会冲突**，必须关游戏后清掉旧文件。
- 不要提交 `build/`、`.gradle/`、`reference/`。

### Minecraft 1.21.11 API 兼容点

- 不要访问 `Minecraft.connection` 字段；统一用 `client.getConnection()`；`getCommands()` 返回 `CommandDispatcher<ClientSuggestionProvider>`。
- 1.21.11 没有 `Screen.hasControlDown()` 等静态方法；事件对象实现 `InputWithModifiers`，用实例方法 `event.hasControlDown()/hasShiftDown()/hasAltDown()`。
- 组合键快捷键：`Task.key` 存 `ctrl+shift+alt?+基础键名`（如 `ctrl+shift+key.keyboard.g`）；`KeyMapping` 仍注册在基础键上，绑到原版键（如 `Ctrl+Q`）可能顺带触发原版动作。
- `KeyMapping.setKey(...)` 后必须调用 `KeyMapping.resetMapping()`；废弃映射设为 `InputConstants.UNKNOWN`。
- `CommandSuggestions` 构造参数固定 `(mc, screen, editBox, font, false, false, 1, 10, true, -805306368)`；`updateCommandInfo()` 必须在 `init()` 和 EditBox responder 里各调一次，不能在 `render` 里调。
- `Screen.render` 不能再调 `renderBackground()`。
- `InputConstants.getKey(KeyEvent)` 取按键；鼠标用 `InputConstants.Type.MOUSE.getOrCreate(event.button()).getName()`。
- `mouseScrolled` 第 4 个参数是 `scrollY`；`keyPressed(KeyEvent)` 拦截逻辑放最前面判断 `event.isEscape()`。
- `CameraEntity.getCamera()` 用于 Tweakeroo 自由视角；`FreeCamBotController` 的 tick 必须在 Tweakeroo 之后执行（见 `CvcClient` 的 `CLIENT_STARTED` 监听）。

### 业务与配置

- **没有 `.env` / 环境变量**；数据都在游戏实例 `config/cvc/` 下，按服务器/存档 key 隔离（旧版单一 `fake_players.json` 首次进入会自动迁移并改名为 `.bak`；启动时由 `ConfigPaths.migrateLegacy()` 把旧目录 `config/masaui/` 整体迁移或合并到 `config/cvc/`）。
- 假人前缀（如 `bot_`）自动识别：从在线玩家与已知假人基础名反推以 `_`/`-` 结尾的前缀，再把带前缀的在线玩家加入列表；`resolveName` 拼完整名，上线指令用 `spawnBaseName` 去前缀。
- AllMusic 音源不写死：进服后通过 `ClientSuggestionProvider` 请求 `"music searchapi "` 的 Tab 补全自动拿到服务端已加载音源 id（如 `netapi`、`qqmusic`），4 秒 × 3 次失败后退回备用列表。日志出现 `自动识别服务器音源失败` 时检查服务端是否装了支持 Tab 的 AllMusic 或被权限/插件拦截补全。
- 整页点歌进行中会**锁定所有其他操作**，有意设计；退出/关屏不会中止批量流程，`AllMusicStore.tick` 会继续推进。
- `FakePlayerStore.getNames()` 按「在线优先、其次离线」返回（组内保持原顺序）；假人页默认选中名、任务页「关联假人」默认值、指令库「填入任务」默认假人都依赖此顺序。
- `CommandLibrary` 把不在原版命令名单里的顶层指令都视为其他 mod 指令；新增原版 1.21.11 指令时记得更新 `VANILLA_COMMANDS`，否则会被错误归入指令库。
- `FreeCamBotController` 强依赖 Tweakeroo（`FeatureToggle.TWEAK_FREE_CAMERA`）；没装时 `startControl` 返回失败提示，tick 跳过。
