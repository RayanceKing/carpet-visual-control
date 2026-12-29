# AGENTS.md

本文件适用于统一多版本的 `26.x` 主开发分支。当前工程在同一 Gradle 工程中维护 Minecraft 1.21.11 与 26.x；旧 `LTS/1.21.11` 分支保留为迁移前的回滚副本，不在该分支单独开发功能。

## 项目与构建

- 支持版本清单位于 `minecraft_versions.json`，新增或移除版本时同步维护 `version.gradle` 中对应的 API、依赖和 Minecraft 范围映射。
- 使用项目自带的 Gradle Wrapper；运行 Gradle 使用 JDK 25。1.21.11 编译目标为 Java 21，26.x 编译目标为 Java 25。不要添加开发机专属的 `org.gradle.java.home` 路径。
- 在仓库根目录构建单个目标或所有目标：

```sh
./gradlew :1.21.11:build --console=plain
./gradlew :26.4.1:build --console=plain
./gradlew build --console=plain
```

- 子工程产物位于 `versions/<minecraft-version>/build/libs/`。版本号优先取当前 `HEAD` 精确匹配的 `vMAJOR.MINOR.PATCH[-prerelease]` tag（去掉 `v`）；无匹配 tag 时回退到 `gradle.properties` 的 `mod_version`。
- 修改后至少执行受影响目标的 Gradle `build` 并确认 `BUILD SUCCESSFUL`。项目当前没有自动化测试、lint 或格式化任务；不要自行启动 Minecraft 做验证。

## 源码职责

- `minecraft_versions.json`：受支持版本清单，Gradle settings 与 GitHub Actions 读取此文件。
- `settings.gradle`：按版本清单配置 `versions/<版本>` 子工程。
- `version.gradle`：每个目标共用的依赖、Java 目标、资源展开和源码预处理配置。
- `src/main/resources/fabric.mod.json`：mod 元数据。
- `src/client/java/com/cvc/client/CvcClient.java`：客户端入口、按键与生命周期事件。
- `src/client/java/com/cvc/client/` 下的 `carpet/`、`fakeplayer/`、`music/`、`task/`、`command/`：功能状态与业务逻辑。
- `control/`、`mixin/`：假人视角控制和客户端相机接入。
- `home/`：首页布局状态。
- `ui/`：游戏界面；状态和持久化逻辑放在对应 Store，不在 Screen 中另建存储实现。
- `src/client/resources/`：客户端 Mixin 配置、规则和语言资源。

跨 Minecraft 版本的 API 条件集中使用源码标记 `//#if MC12111`、`//#if MC262`、`//#if MC263`、`//#if MC264`，由 `preprocessSources` 生成编译输入；不要修改各版本 `build/generated/` 中的源码。

## 代码约定

- Java 源码使用 Tab 缩进，文件编码 UTF-8；注释使用中文，仅为非显然逻辑补充注释。
- 保持纯客户端定位；所有服务器交互通过现有服务端指令，不要求服务端安装本模组。
- 不要将 Minecraft、Fabric API 或 MaLiLib 等依赖打包进正式 jar。
- 不要在 `render` / `tick` 中高频写磁盘；配置变更沿用对应 Store 的持久化路径。
- 不提交 `build/`、`.gradle/`、`reference/` 等生成或本地文件。
