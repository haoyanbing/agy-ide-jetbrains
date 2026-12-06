# agy-ide-jetbrains

IntelliJ Platform IDE（IntelliJ IDEA、GoLand、WebStorm、PyCharm、CLion 等）的 **AGY IDE** 桥接插件：配合 Antigravity CLI 插件 [**agy-ide**](https://github.com/haoyanbing/agy-ide)，将编辑器中实时选中的代码和光标位置同步给 `agy` CLI 会话。

## 核心功能

- **实时捕获选区与光标**：监听编辑器选区、光标与文档变化（文档编辑 100ms 防抖），直接读取内存中的最新文本（无需先保存文件）；未划选文本时自动降级同步光标所在行号。
- **底部状态栏极简线条图标**：在 IDE 底部状态栏显示单色 AGY 线条图标（适配浅色/深色主题），通过线条形态一眼识别服务状态：
  - **常规线条**：本地桥接服务运行中
  - **淡化线条 + `||`**：选区同步已暂停
  - **淡化线条 + 斜杠**：服务已关闭
  - 悬停查看端口与当前同步文件，点击打开快捷菜单（查看当前同步的 `文件名:行号`、暂停/恢复同步、打开设置）。
- **本地安全隔离**：
  - HTTP 服务严格绑定 `127.0.0.1` 随机空闲端口，零第三方运行时依赖。
  - 每次启动生成 32 字节随机 `X-Auth-Token` 常量时间鉴权，发现文件 `~/.agy-ide/instances/<pid>.json` 仅本用户可读写（`0600`），IDE 关闭时自动清理。
  - 默认仅同步当前打开项目目录内的文件，支持配置选区截断上限（默认 500 行 / 20KB）。
- **广泛兼容**：基于 `com.intellij.modules.platform`，兼容 IntelliJ Platform **2024.2 及以上版本**（已验证至 2026.3）。

## 前置要求

1. **IntelliJ Platform 2024.2+**（如 IntelliJ IDEA / GoLand / WebStorm / PyCharm）。
2. 已在终端侧安装配套 AGY CLI 插件：[**agy-ide**](https://github.com/haoyanbing/agy-ide)。

## 安装方法

### 方式一：本地打包后从磁盘安装

需要 JDK 21 环境：

```bash
git clone https://github.com/haoyanbing/agy-ide-jetbrains.git
cd agy-ide-jetbrains

# 标准构建（基于 IntelliJ Platform 2024.2.5 SDK）
./gradlew test buildPlugin

# 或者直接复用本机已安装的 IDEA 极速构建（macOS 示例）
./gradlew test buildPlugin -PlocalIdePath="/Applications/IntelliJ IDEA.app"
```

构建完成后会在 `build/distributions/` 下生成插件安装包（`agy-ide-jetbrains-<version>.zip`）：

1. 打开 IntelliJ IDEA → **Settings / Preferences → Plugins**
2. 点击右上角 **⚙️ → Install Plugin from Disk...**
3. 选择 `build/distributions/agy-ide-jetbrains-<version>.zip` 并重启 IDE
4. 重启后底部状态栏出现单色 AGY 线条图标即表示桥接服务已就绪

## 配置说明

在 **Settings → Tools → AGY IDE** 中可调整以下 3 项配置（端口全程自动分配，无需手动设置）：

- **Enable local AGY CLI bridge server**：启用或关闭本地桥接服务
- **Max selection lines / Max selection size (KB)**：单次选区截断上限（默认 `500` 行 / `20` KB）
- **Allow syncing files outside the open project directory**：是否允许同步项目目录外的文件（默认关闭）

本地通信协议见 [docs/protocol.md](docs/protocol.md)。

## 开源协议

[MIT](LICENSE)
