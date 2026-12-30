# 悬浮窗搜题

当前版本 **v1.1.0**。截屏 → AI 作答 → 自动点击。独立 Android 应用。

![首页](docs/screenshots/home.png)

## 功能

- **悬浮球**：点一下截屏，DeepSeek 给出答案；可选自动点击。
- **三种模式**：普通（悬浮球 + 完整答案卡）、极简（纯灰小球 + 紧凑答案卡）、隐蔽（长按状态栏，底部横幅）。
- **多题型**：单选、多选、判断（含无文字 ✓/× 按钮、横向「对 错」「✓ x」、A/B 并排）、填空/简答混合。
- **首次设置向导**：同意免责声明 → 填写 DeepSeek API Key → 开启权限 → 完成。
- **完整条款**：用户协议 9 节 + 悬浮窗搜题免责声明 7 节（含权限、数据、费用与合规），向导与设置内均可滚动阅读。
- **检查更新**：默认启动时检查（可关）；有新版本时应用内下载并调起安装。
- **快捷方式**：一键添加桌面快捷方式；Android 13+ 可直接请求添加通知栏快捷开关，旧版本提示手动添加。
- **交互动画**：页面滑入淡入、向导步骤切换、分段/开关切换、状态文本、弹窗缩放淡入、按钮按压缩放等。

## 下载 / 使用

1. 从 [Releases](https://github.com/jntm233-jntm/floating-solver/releases) 下载最新 APK 安装。
2. 首次打开按向导操作：登录 [DeepSeek 开放平台](https://platform.deepseek.com/api_keys) 创建 API Key，粘贴到 App；按提示开启悬浮窗、无障碍权限（通知可选）。
3. 回到首页点「开启悬浮窗搜题」，首次允许屏幕录制授权。
4. 在任意页面点悬浮球即可搜题（极简模式点小灰球；隐蔽模式长按状态栏）。
5. 首页「快捷方式」或 设置 → 快捷方式：添加到桌面 / 添加通知栏开关；向导完成页也会提示。

**账户余额**：DeepSeek API 按量计费，余额为 0 无法作答；建议充值 **1–2 元**，足够使用一学期。

## 权限

| 权限 | 用途 |
| --- | --- |
| 悬浮窗 | 显示悬浮球与答案卡 |
| 无障碍 | 自动点击选项（仅读取当前页面选项并点击，不上传页面内容） |
| 屏幕录制 | 搜题时截取当前屏幕；截图只在本机压缩后发送给 DeepSeek |
| 通知 | 保持前台服务运行（可选） |
| 安装未知应用 | 仅检查更新下载新版本后调起系统安装器时使用 |

## 检查更新

- 更新源：本仓库的 GitHub Releases「latest」。
- 设置 → 更新：可开关「启动时检查更新」，也可手动「检查更新」。
- 有新版本：应用内下载 APK（GitHub API 资产 → ghproxy 镜像 → GitHub 原链接自动回退，按 Release 的 SHA-256 校验）→ 自动调起系统安装器；首次需允许「安装未知应用」，返回后自动继续安装。
- 启动检查失败会自动重试 3 次；已实测：v1.0.0 应用内升级到 v1.0.1/v1.0.2，v1.0.4 启动时自动提示并升级到 v1.0.5。
- 发布新版本：递增 `versionCode` / `versionName`，打 release 包，创建 Release（tag 如 `v1.0.1`），上传文件名含 `release` 的 `.apk` 资产即可。更新说明保持简洁，只写一句可见变化。

## 构建

```powershell
# JDK 17+，Android SDK 36
.\gradlew.bat :app:testDebugUnitTest :app:assembleRelease
```

- 源码不包含签名密钥与 `local.properties`。本地发布签名：把 keystore 放到 `keystore/solver-release.jks`（alias `solver`，密码可用环境变量 `SOLVER_STORE_PASSWORD` / `SOLVER_KEY_PASSWORD`）；没有 keystore 时 `assembleDebug` 可直接构建。
- 单测 35 项全部通过：提示词/答案解析/自动点击分组 + 更新解析与版本比较。

## 更新日志

见 [CHANGELOG.md](CHANGELOG.md)。描述保持简洁：一条一句话，只写用户能感知的变化。

## 验证（模拟器）

- 向导 4 步、完整协议/免责声明、首页与设置、检查更新（启动自动 + 手动）、应用内下载校验与安装、桌面快捷方式固定、通知栏开关添加、启动搜题与悬浮球搜题均已实测。

## 说明与限制

- 仅供个人学习辅助，请遵守学校与考试规则。
- 自动点击受页面无障碍结构影响；识别不到时请手动点选。横屏/便签横向选项按字符位置估算落点，可能有几像素偏差。
- 无余额、Key 失效或网络不可用时无法作答。

## 截图

| 首次向导 | DeepSeek Key | 权限 | 首页 |
| --- | --- | --- | --- |
| ![欢迎](docs/screenshots/onboarding.png) | ![Key](docs/screenshots/deepseek-key.png) | ![权限](docs/screenshots/permissions.png) | ![首页](docs/screenshots/home.png) |

![检查更新](docs/screenshots/update.png)

![用户协议与免责声明](docs/screenshots/legal.png)
