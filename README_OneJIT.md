# OneJIT · JIT 一键通（iOS 27 / Liquid Glass）

基于开源项目 [StikDebug](https://github.com/StikDebug/StikDebug) 3.4.0 的 JIT 引擎，重做了整套主界面：**液态玻璃（Liquid Glass）+ 大圆角卡片 + 一按即开的 JIT 流程**。

> 本仓库是一个可直接构建出 **未签名 IPA** 的完整 Xcode 工程（Xcode 27 / iOS 27 SDK），内置 GitHub Actions 工作流，推送后自动产出 `OneJIT.ipa`。

---

## 功能亮点

- **一键开启 JIT**：点一下中央玻璃圆钮，自动按顺序完成「检查配对文件 → 建立回环隧道 → 挂载开发者磁盘映像(DDI) → 注入 JIT」。全程有实时状态与日志。
- **Liquid Glass 界面**：iOS 26/27 原生 `glassEffect` 玻璃卡片、动态极光背景、大圆角、可交互按压反馈；低版本自动降级为毛玻璃材质。
- **连接检查卡片**：配对文件 / 回环 VPN / 设备隧道 / 开发者磁盘映像 四项状态一眼可见，每项都带修复按钮。
- **iOS 27 本机配对**：直接在 App 内生成配对文件，无需电脑（复用 StikDebug 的 OnDevicePairingService）。
- **DDI 管理**：内置重新下载开发者磁盘映像，带进度条。
- **目标应用选择**：自动列出带 `get-task-allow` 的侧载应用，横向胶囊快速切换，默认优先选中 Prisma II，支持搜索全部应用。
- **生态兼容**：
  - 完整保留 `stikdebug://enable-jit?bundle-id=...` URL Scheme（LiveContainer 等外部调起可用）；
  - 保留 `Enable JIT` App Intent，可在「快捷指令」里直接搜索本应用创建一键动作；
  - 内置 QuickJIT 快捷指令引导页；
  - 兼容 LiveContainer 多容器提示与脚本（TXM 设备）执行界面。
- **快捷工具**：回环 VPN 设置（Clash Mi + loopback.yaml）、本机配对、快捷指令引导、实时日志控制台。
- **新图标**：程序化生成的液态玻璃闪电图标（1024×1024，AppIcon）。

## 目录结构（新增/改动）

| 路径 | 说明 |
|---|---|
| `StikDebug/Views/OneTapHomeView.swift` | 全新的 Liquid Glass 主页（核心） |
| `StikDebug/App/AppFeature.swift` | 首页改为 `OneTapHomeView()`，标签名「一键」 |
| `StikDebug/App/StikDebugApp.swift` | 全局深色模式，保证玻璃质感一致 |
| `StikDebug/Assets.xcassets/AppIcon.appiconset/` | 新 App 图标 |
| `StikDebug/Info.plist` | 显示名「JIT 一键通」，Bundle 名 OneJIT |
| `.github/workflows/build_ipa.yml` | 自动构建并上传 `OneJIT-<sha>.ipa` |

其余 StikDebug 引擎（Rust idevice、DDI、配对、脚本、工具页）原样保留。

---

## 构建 IPA（二选一）

### 方式 A：GitHub Actions 自动构建（推荐，无需 Mac）

1. 在 GitHub 新建一个空仓库（Public 或 Private 均可）。
2. 把本目录全部文件上传/推送到该仓库任意分支。
3. 打开仓库 **Actions → Build OneJIT IPA → Run workflow**（或直接 push 即触发）。
4. 等待 `xcode-27` runner 完成，在该次运行页面底部 **Artifacts** 下载 `OneJIT-xxxxxxx.ipa`。
5. 用 SideStore / AltStore / 自签名工具签名安装（未签名 IPA 不能直接装）。

> 工作流使用 `runs-on: xcode-27` 与 `setup-xcode 27.1`，与上游 StikDebug 保持一致。

### 方式 B：本地 Mac + Xcode 27

```bash
xcodebuild clean archive \
  -project StikDebug.xcodeproj \
  -scheme "StikDebug" \
  -configuration Debug \
  -archivePath build/OneJIT.xcarchive \
  -sdk iphoneos \
  -destination 'generic/platform=iOS' \
  ONLY_ACTIVE_ARCH=NO \
  CODE_SIGN_IDENTITY="" CODE_SIGNING_REQUIRED=NO CODE_SIGNING_ALLOWED=NO

cp -R build/OneJIT.xcarchive/Products/Applications/StikDebug.app .
mkdir Payload && cp -R StikDebug.app Payload/
zip -r OneJIT.ipa Payload
```

---

## 首次使用

1. 用 SideStore（或同类工具）安装 `OneJIT.ipa`，确认目标应用（如 Prisma II）也由同一种侧载方式安装（带 `get-task-allow`）。
2. 打开 App →「配对」：
   - **iOS 27**：选「本机配对（iOS 27）」，按引导在「设置 → 隐私与安全性 → 开发者模式」里点 Pair with OneJIT；
   - 低版本：点「导入配对文件」导入电脑生成的 `.mobiledevicepairing` / `.plist`。
3. 打开开发者模式：设置 → 隐私与安全性 → 开发者模式（首次需重启）。
4. 点「回环 VPN」：安装 Clash Mi 并导入 `loopback.yaml`，在 Clash Mi 中选中 loopback.yaml 并打开 VPN（同一时间只能开一个 VPN，关闭其他代理/VPN）。
5. 保持 Wi-Fi 连接，回到 App 等「连接检查」四项变绿。
6. 选好目标应用，点中央「一键开启 JIT」。
7. 之后每次只需打开 App 点一下；DDI 没挂载时可在卡片上点「重下」。

## 常见问题

- **一直卡在 Preparing Developer Disk Image**：DDI 从 GitHub 下载，网络需能访问 GitHub；连 Wi-Fi + 回环 VPN 正常后点「重下」。
- **JIT failed / 连接超时**：优先检查是否被其他 VPN/代理抢占了 VPN 通道；只保留 Clash Mi 的 loopback 配置。
- **开发者模式未开启**：隧道能连但无法挂载 DDI，检查「设置 → 隐私与安全性 → 开发者模式」。
- **iOS 26/27 TXM 设备**：启用时自动套用已分配脚本（`universal.js`），脚本输出窗口会弹出；可在 StikDebug 原有「Tools → Scripts」里分配。
- **iOS < 17.4**：不支持（JIT 需要 iOS 17.4+ 的 Remotepairing 服务）。

## 致谢与许可

- 引擎与底层实现：[StikDebug](https://github.com/StikDebug/StikDebug)（GPL-3.0，本工程保留原 LICENSE）
- 回环配置：`loopback.yaml`（来自 StikDebug）
- 本工程仅为界面整合与二次开发，不提供任何签名证书；请自行用合法方式签名安装。
