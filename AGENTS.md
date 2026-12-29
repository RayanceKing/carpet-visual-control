# AGENTS.md

本文件适用于 `26.x` 分支。`1.21.11` 的代码和版本说明维护在 `LTS/1.21.11` 分支；两条分支都在仓库根目录保存对应版本的单独 Gradle 工程。

## 项目与构建

- Minecraft 26.1、26.1.1、26.1.2、26.2、26.3、26.4、26.4.1；Fabric 纯客户端模组。
- 构建用 JDK 25，编译目标 Java 25。不要添加开发机专属的 `org.gradle.java.home` 路径。
- 使用项目自带的 Gradle Wrapper；构建前确认当前分支为 `26.x`，并在仓库根目录执行：

```sh
./gradlew build -Pminecraft_version=26.4.1 --console=plain
```

切换目标时将 `minecraft_version` 改为 `gradle.properties` / `build.gradle` 支持的正式版本。更多版本、依赖和兼容信息见 [README.md](README.md)。

## 源码职责

- `src/main/resources/fabric.mod.json`：mod 元数据。
- `src/client/java/com/cvc/client/CvcClient.java`：客户端入口、按键与生命周期事件。
- `carpet/`、`fakeplayer/`、`music/`、`task/`、`command/`：功能状态与业务逻辑。
- `control/`、`mixin/`：假人视角控制和客户端相机接入。
- `home/`：首页布局状态。
- `ui/`：游戏界面；状态和持久化逻辑放在对应 Store，不在 Screen 中另建存储实现。
- `src/client/resources/`：客户端 Mixin 配置、规则和语言资源。

跨 Minecraft 版本的 API 条件集中使用源码标记 `//#if MC262`、`//#if MC263`、`//#if MC264`，由 `preprocessSources` 生成编译输入；不要修改生成目录中的源码。

## 代码约定

- Java 源码使用 Tab 缩进，文件编码 UTF-8；注释使用中文，仅为非显然逻辑补充注释。
- 保持纯客户端定位；所有服务器交互通过现有服务端指令，不要求服务端安装本模组。
- 不要将 Minecraft、Fabric API 或 MaLiLib 等依赖打包进正式 jar。
- 不要在 `render` / `tick` 中高频写磁盘；配置变更沿用对应 Store 的持久化路径。
- 修改后至少执行目标版本的 Gradle `build` 并确认 `BUILD SUCCESSFUL`。项目当前没有自动化测试、lint 或格式化任务；不要自行启动 Minecraft 做验证。
- 不提交 `build/`、`.gradle/`、`reference/` 等生成或本地文件。
