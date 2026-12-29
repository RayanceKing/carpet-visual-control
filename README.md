# Carpet Visual Control

Minecraft 1.21.11 and 26.x Fabric **client-only** mod. It provides fake-player controls, camera controls, Carpet settings, AllMusic controls, command tasks, and a command library. The versions share one source tree; Gradle creates one subproject per Minecraft version and preprocesses API-specific code during the build.

## Supported versions

The supported version list is maintained in [`minecraft_versions.json`](./minecraft_versions.json).

| Minecraft | Fabric API | MaLiLib | Tweakeroo |
| --- | --- | --- | --- |
| 1.21.11 | `0.141.6+1.21.11` | `0.27.21` | `0.27.16` |
| 26.1 | `0.145.1+26.1` | `0.28.14`* | `0.28.12`* |
| 26.1.1 | `0.145.4+26.1.1` | `0.28.14`* | `0.28.12`* |
| 26.1.2 | `0.155.5+26.1.2` | `0.28.14` | `0.28.12` |
| 26.2 | `0.161.2+26.2` | `0.29.8` | `0.29.7` |
| 26.3 | `0.170.0+26.3` | `0.30.4` | `0.30.3` |
| 26.4 | `0.169.4+26.4` | `0.31.0` | `0.31.1` |
| 26.4.1 | `0.170.1+26.4.1` | `0.31.2` | `0.31.3` |

`*` Masa does not publish separate 26.1 / 26.1.1 builds of MaLiLib and Tweakeroo. These targets use the 26.1.2 artifacts, which declare compatibility with `~26.1`.

Carpet, carpet-org-addition, and AllMusic are accessed through server commands and do not need to be installed on the client for the mod to load. AllMusic UI entries are shown only when its client mod is installed. Litematica, MiniHUD, and ItemScroller are optional and only shown in the mod information screen.

## Build

Use the included Gradle Wrapper and JDK 25 to run builds. The 1.21.11 subproject compiles to Java 21 bytecode; 26.x targets compile to Java 25 bytecode.

```sh
# Build one Minecraft version
./gradlew :1.21.11:build --console=plain
./gradlew :26.4.1:build --console=plain

# Build all supported versions
./gradlew build --console=plain
```

Each version's jar is written to `versions/<minecraft-version>/build/libs/` and named `carpet-visual-control-<mod-version>+mc<minecraft-version>.jar`.

## Versioning and releases

- The `mod_version` property in `gradle.properties` is the fallback for builds that are not at a version tag.
- When `HEAD` exactly matches a tag in the form `vMAJOR.MINOR.PATCH` (optionally followed by a prerelease suffix), the leading `v` is removed and the tag value becomes `mod_version`.
- The final jar version adds the target Minecraft version, for example `1.2.3+mc26.4.1`.
- GitHub Actions builds all versions on pushes to `26.x` and on tag pushes. Tag builds upload each jar and its SHA-256 checksum to the corresponding/latest GitHub Release. Manual runs can build one version or all versions.

## Multi-version layout

```text
minecraft_versions.json       Supported-version list
src/main/                      Shared mod metadata and resources
src/client/                    Shared client source and resources
versions/<minecraft-version>/  Per-version Gradle subproject entry point
version.gradle                 Shared build, dependency, and preprocessing logic
```

API differences are marked in shared Java files with `//#if MC12111`, `//#if MC262`, `//#if MC263`, and `//#if MC264` conditions. The `preprocessSources` task writes generated sources into each subproject's `build/generated/preprocessed/`; edit the files under `src/`, not generated output.

Minecraft 26.1+ uses Fabric Loom's unremapped plugin and does not require mappings. The 1.21.11 target uses the remap plugin and official Mojang mappings. All versions use the same common source, with targeted preprocessing for differences such as key registration, overlay messages, screen APIs, and rendering signatures.

## Configuration and licensing

User data is stored in `config/cvc/`. On first launch, legacy `config/masaui/` data is migrated or merged by `ConfigPaths.migrateLegacy()`.

This project is licensed under the GNU Affero General Public License v3.0; see [LICENSE](./LICENSE).
