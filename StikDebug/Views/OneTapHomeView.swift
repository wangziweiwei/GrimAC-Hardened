//
//  OneTapHomeView.swift
//  StikDebug / OneJIT
//
//  Liquid Glass one-tap JIT home screen for iOS 27.
//

import SwiftUI
import UIKit
import UniformTypeIdentifiers

// MARK: - Theme

private enum OneJITTheme {
    static let cyan = Color(red: 0.28, green: 0.86, blue: 1.00)
    static let blue = Color(red: 0.25, green: 0.52, blue: 1.00)
    static let violet = Color(red: 0.63, green: 0.42, blue: 1.00)
    static let pink = Color(red: 1.00, green: 0.38, blue: 0.72)
    static let mint = Color(red: 0.28, green: 0.95, blue: 0.72)
    static let amber = Color(red: 1.00, green: 0.76, blue: 0.30)
    static let coral = Color(red: 1.00, green: 0.42, blue: 0.38)
}

// MARK: - Liquid Glass building blocks

private struct GlassCardModifier: ViewModifier {
    var cornerRadius: CGFloat = 30
    var tint: Color = .clear

    @ViewBuilder
    func body(content: Content) -> some View {
        if #available(iOS 26.0, *) {
            let glass: Glass = tint == .clear
                ? .regular
                : .regular.tint(tint.opacity(0.14))
            content
                .glassEffect(glass, in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous))
        } else {
            content
                .background(
                    .ultraThinMaterial,
                    in: RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                )
                .overlay(
                    RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
                        .strokeBorder(Color.white.opacity(0.12), lineWidth: 1)
                )
        }
    }
}

private extension View {
    func oneJITGlassCard(cornerRadius: CGFloat = 30, tint: Color = .clear) -> some View {
        modifier(GlassCardModifier(cornerRadius: cornerRadius, tint: tint))
    }
}

private struct PressableButtonStyle: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.95 : 1)
            .animation(.spring(response: 0.28, dampingFraction: 0.7), value: configuration.isPressed)
    }
}

private struct AuroraBackground: View {
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var drift = false

    var body: some View {
        ZStack {
            Color(red: 0.015, green: 0.025, blue: 0.065)
                .ignoresSafeArea()

            blob(colors: [OneJITTheme.cyan.opacity(0.55), .clear])
                .frame(width: 460, height: 460)
                .offset(x: drift ? -130 : -50, y: drift ? -300 : -230)

            blob(colors: [OneJITTheme.violet.opacity(0.55), .clear])
                .frame(width: 480, height: 480)
                .offset(x: drift ? 150 : 80, y: drift ? -120 : -200)

            blob(colors: [OneJITTheme.pink.opacity(0.32), .clear])
                .frame(width: 420, height: 420)
                .offset(x: drift ? -100 : -10, y: drift ? 340 : 420)

            blob(colors: [OneJITTheme.blue.opacity(0.35), .clear])
                .frame(width: 420, height: 420)
                .offset(x: drift ? 130 : 40, y: drift ? 420 : 500)
        }
        .onAppear {
            guard !reduceMotion else { return }
            withAnimation(.easeInOut(duration: 10).repeatForever(autoreverses: true)) {
                drift = true
            }
        }
    }

    private func blob(colors: [Color]) -> some View {
        Circle()
            .fill(
                RadialGradient(
                    colors: colors,
                    center: .center,
                    startRadius: 8,
                    endRadius: 210
                )
            )
            .blur(radius: 12)
    }
}

// MARK: - Home

struct OneTapHomeView: View {
    @ObservedObject private var tunnel = TunnelManager.shared
    @ObservedObject private var mounting = MountingProgress.shared
    @StateObject private var apps = InstalledAppsViewModel()
    @StateObject private var logs = LogManager.shared
    @StateObject private var pairingService = OnDevicePairingService.shared

    @AppStorage("oneTapBundleID") private var selectedBundleID: String = ""
    @AppStorage("oneTapAppName") private var selectedAppName: String = ""
    @AppStorage(UserDefaults.Keys.confirmExternalJITRequests) private var confirmExternalJITRequests = true

    @State private var isRunning = false
    @State private var didSucceed = false
    @State private var statusMessage = "点一下圆形按钮，自动完成连接、挂载与 JIT 注入"
    @State private var showToast = false
    @State private var toastText = ""
    @State private var toastIsError = false
    @State private var toastWork: DispatchWorkItem?

    @State private var showPairingMenu = false
    @State private var showPairingPicker = false
    @State private var showOnDevicePairing = false
    @State private var showLoopbackSetup = false
    @State private var showAppPicker = false
    @State private var showConsole = false
    @State private var showShortcutGuide = false
    @State private var pendingLiveContainerApp: InstalledAppListItem?
    @State private var pendingExternalBundleID: String?
    @State private var pendingExternalAppName: String = ""
    @State private var scriptRunModel: RunJSViewModel?

    @State private var isRedownloadingDDI = false
    @State private var ddiProgress: Double = 0
    @State private var ddiStatusText = ""

    private var ownBundleID: String {
        Bundle.main.bundleIdentifier ?? "com.stik.stikdebug"
    }

    private var selectableApps: [InstalledAppListItem] {
        apps.debuggableItems.filter { $0.bundleID != ownBundleID }
    }

    private var currentApp: InstalledAppListItem? {
        if let match = selectableApps.first(where: { $0.bundleID == selectedBundleID }) {
            return match
        }
        if !selectedBundleID.isEmpty {
            return InstalledAppListItem(bundleID: selectedBundleID, name: selectedAppName)
        }
        return nil
    }

    private var pairingExists: Bool {
        FileManager.default.fileExists(atPath: PairingFileStore.url.path)
    }

    private var connectionReady: Bool {
        tunnel.isConnected && mounting.coolisMounted
    }

    private var supportsOnDevicePairing: Bool {
        if #available(iOS 27.0, *) { return true }
        return false
    }

    private var accentColor: Color {
        if didSucceed { return OneJITTheme.mint }
        if tunnel.lastError != nil && !isRunning { return OneJITTheme.coral }
        return OneJITTheme.cyan
    }

    // MARK: Body

    var body: some View {
        NavigationStack {
            ZStack {
                AuroraBackground()

                ScrollView(showsIndicators: false) {
                    VStack(spacing: 18) {
                        header
                        heroSection
                        readinessCard
                        targetAppCard
                        quickToolsCard
                        recentLogsCard
                    }
                    .padding(.horizontal, 20)
                    .padding(.top, 10)
                    .padding(.bottom, 40)
                }

                if showToast {
                    VStack {
                        Spacer()
                        toastView
                            .padding(.bottom, 24)
                    }
                    .transition(.move(edge: .bottom).combined(with: .opacity))
                    .allowsHitTesting(false)
                }
            }
            .toolbar(.hidden, for: .navigationBar)
            .onAppear(perform: bootstrap)
            .onReceive(apps.$debuggableItems) { items in
                autoSelectIfNeeded(items)
            }
            .onChange(of: tunnel.isConnected) { _, connected in
                if connected { apps.refreshAppLists() }
            }
            .onOpenURL { url in
                handleExternalURL(url)
            }
            .onReceive(NotificationCenter.default.publisher(for: .intentJSScriptReady)) { notification in
                if let model = notification.userInfo?["model"] as? RunJSViewModel {
                    scriptRunModel = model
                }
            }
            .confirmationDialog(
                "外部请求：为「\(pendingExternalAppName)」开启 JIT",
                isPresented: Binding(
                    get: { pendingExternalBundleID != nil },
                    set: { presented in
                        if !presented { pendingExternalBundleID = nil }
                    }
                ),
                titleVisibility: .visible
            ) {
                Button("开启 JIT") {
                    guard let bundle = pendingExternalBundleID else { return }
                    let item = InstalledAppListItem(bundleID: bundle, name: pendingExternalAppName)
                    pendingExternalBundleID = nil
                    selectApp(item)
                    if item.name.localizedCaseInsensitiveContains("LiveContainer") {
                        pendingLiveContainerApp = item
                    } else {
                        runOneTapFlow(for: item)
                    }
                }
                Button("取消", role: .cancel) {
                    pendingExternalBundleID = nil
                }
            }
            .sheet(item: $scriptRunModel) { model in
                NavigationStack {
                    RunJSView(model: model)
                        .toolbar {
                            ToolbarItem(placement: .topBarTrailing) {
                                Button("完成") { scriptRunModel = nil }
                            }
                        }
                }
            }
            .fileImporter(
                isPresented: $showPairingPicker,
                allowedContentTypes: PairingFileStore.supportedContentTypes,
                onCompletion: handlePairingImport
            )
            .confirmationDialog("配对文件", isPresented: $showPairingMenu, titleVisibility: .visible) {
                Button(supportsOnDevicePairing ? "本机配对（iOS 27）" : "配对文件说明") {
                    if supportsOnDevicePairing {
                        showOnDevicePairing = true
                    } else {
                        showPairingPicker = true
                    }
                }
                Button("导入配对文件") {
                    showPairingPicker = true
                }
                if pairingExists {
                    Button("删除配对文件", role: .destructive) {
                        deletePairingFile()
                    }
                }
                Button("取消", role: .cancel) {}
            }
            .sheet(isPresented: $showLoopbackSetup) {
                LoopbackVPNSetupView()
            }
            .sheet(isPresented: $showOnDevicePairing) {
                NavigationStack {
                    OnDevicePairingView(service: pairingService)
                        .toolbar {
                            ToolbarItem(placement: .cancellationAction) {
                                Button("关闭") { showOnDevicePairing = false }
                            }
                        }
                }
            }
            .sheet(isPresented: $showConsole) {
                ConsoleLogsView()
            }
            .sheet(isPresented: $showAppPicker) {
                AppPickerSheet(
                    items: selectableApps,
                    selectedBundleID: selectedBundleID
                ) { item in
                    selectApp(item)
                }
            }
            .sheet(isPresented: $showShortcutGuide) {
                ShortcutGuideSheet()
            }
            .alert(item: $pendingLiveContainerApp) { item in
                Alert(
                    title: Text("为 LiveContainer 开启 JIT？"),
                    message: Text("为 LiveContainer 内的应用开启 JIT 需要配置多 LiveContainer：请在 LiveContainer 设置里把 JIT 启动器设为「JIT 一键通」，并为目标应用打开「Run with JIT」，之后从 LiveContainer 正常启动即可。"),
                    primaryButton: .default(Text("仍然继续")) {
                        runOneTapFlow(for: item)
                    },
                    secondaryButton: .cancel(Text("取消"))
                )
            }
        }
    }

    // MARK: Header

    private var header: some View {
        HStack(alignment: .center, spacing: 12) {
            VStack(alignment: .leading, spacing: 4) {
                Text("ONEJIT  •  LIQUID GLASS")
                    .font(.system(size: 10.5, weight: .heavy, design: .rounded))
                    .tracking(1.5)
                    .foregroundStyle(Color.white.opacity(0.5))
                Text("JIT 一键通")
                    .font(.system(size: 33, weight: .heavy, design: .rounded))
                    .foregroundStyle(.white)
            }
            Spacer(minLength: 4)
            statusChip
        }
        .padding(.top, 4)
    }

    private var statusChip: some View {
        HStack(spacing: 7) {
            Circle()
                .fill(statusColor)
                .frame(width: 8, height: 8)
            Text(statusText)
                .font(.system(size: 12, weight: .bold, design: .rounded))
                .foregroundStyle(.white)
        }
        .padding(.horizontal, 12)
        .padding(.vertical, 8)
        .oneJITGlassCard(cornerRadius: 22, tint: statusColor)
    }

    private var statusColor: Color {
        if isRunning { return OneJITTheme.cyan }
        if connectionReady { return OneJITTheme.mint }
        if tunnel.lastError != nil { return OneJITTheme.coral }
        if tunnel.isStarting { return OneJITTheme.amber }
        return Color.white.opacity(0.45)
    }

    private var statusText: String {
        if isRunning { return "进行中" }
        if connectionReady { return "已就绪" }
        if tunnel.lastError != nil, !tunnel.isStarting { return "需检查" }
        if tunnel.isStarting { return "连接中" }
        return "待连接"
    }

    // MARK: Hero

    private var heroSection: some View {
        VStack(spacing: 12) {
            ZStack {
                Circle()
                    .fill(
                        RadialGradient(
                            colors: [accentColor.opacity(isRunning ? 0.55 : 0.34), .clear],
                            center: .center,
                            startRadius: 30,
                            endRadius: 150
                        )
                    )
                    .frame(width: 280, height: 280)

                Circle()
                    .strokeBorder(
                        AngularGradient(
                            colors: [
                                OneJITTheme.cyan,
                                OneJITTheme.violet,
                                OneJITTheme.pink,
                                OneJITTheme.cyan
                            ],
                            center: .center
                        ),
                        lineWidth: 3
                    )
                    .frame(width: 194, height: 194)
                    .opacity(0.85)
                    .rotationEffect(.degrees(isRunning ? 360 : 0))
                    .animation(
                        isRunning
                            ? .linear(duration: 2.2).repeatForever(autoreverses: false)
                            : .default,
                        value: isRunning
                    )

                Button(action: handleHeroTap) {
                    heroButtonLabel
                        .frame(width: 174, height: 174)
                        .background(
                            Circle().fill(
                                LinearGradient(
                                    colors: [
                                        accentColor.opacity(0.92),
                                        OneJITTheme.blue.opacity(0.82)
                                    ],
                                    startPoint: .topLeading,
                                    endPoint: .bottomTrailing
                                )
                            )
                        )
                        .overlay(
                            Circle()
                                .strokeBorder(Color.white.opacity(0.4), lineWidth: 1)
                        )
                        .overlay(
                            Circle()
                                .fill(
                                    LinearGradient(
                                        colors: [Color.white.opacity(0.28), .clear],
                                        startPoint: .top,
                                        endPoint: .center
                                    )
                                )
                                .allowsHitTesting(false)
                        )
                        .shadow(color: accentColor.opacity(0.55), radius: 26, x: 0, y: 12)
                        .contentShape(Circle())
                }
                .buttonStyle(PressableButtonStyle())
                .disabled(isRunning)
                .accessibilityLabel("一键开启 JIT")
                .accessibilityValue(connectionReady ? "已就绪" : "未就绪")
            }
            .frame(height: 246)

            Text(statusMessage)
                .font(.system(size: 14, weight: .semibold, design: .rounded))
                .foregroundStyle(Color.white.opacity(0.74))
                .multilineTextAlignment(.center)
                .lineSpacing(3)
                .padding(.horizontal, 12)
                .animation(.easeInOut(duration: 0.2), value: statusMessage)
        }
        .padding(.vertical, 2)
    }

    private var heroButtonLabel: some View {
        VStack(spacing: 7) {
            if isRunning {
                ProgressView()
                    .controlSize(.large)
                    .tint(.white)
            } else {
                Image(systemName: didSucceed ? "checkmark" : "bolt.fill")
                    .font(.system(size: 42, weight: .heavy))
            }
            Text(heroButtonTitle)
                .font(.system(size: 18, weight: .heavy, design: .rounded))
                .multilineTextAlignment(.center)
            Text(didSucceed ? "JIT ENABLED" : "ONE TAP JIT")
                .font(.system(size: 9.5, weight: .heavy, design: .rounded))
                .tracking(1.4)
                .foregroundStyle(Color.white.opacity(0.7))
        }
        .foregroundStyle(.white)
    }

    private var heroButtonTitle: String {
        if isRunning { return "处理中…" }
        if didSucceed { return "已开启" }
        return "一键开启 JIT"
    }

    // MARK: Readiness card

    private enum CheckState {
        case ok, busy, warn, idle

        var color: Color {
            switch self {
            case .ok: return OneJITTheme.mint
            case .busy: return OneJITTheme.amber
            case .warn: return OneJITTheme.coral
            case .idle: return Color.white.opacity(0.45)
            }
        }
    }

    private var readinessCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Label("连接检查", systemImage: "waveform.path.ecg")
                    .font(.system(size: 15, weight: .heavy, design: .rounded))
                    .foregroundStyle(.white)
                Spacer()
                Button {
                    refreshConnection()
                } label: {
                    Image(systemName: "arrow.clockwise")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(.white.opacity(0.8))
                        .frame(width: 32, height: 32)
                        .background(Circle().fill(Color.white.opacity(0.1)))
                }
                .buttonStyle(.plain)
                .accessibilityLabel("刷新连接状态")
            }

            checklistRow(
                icon: "doc.badge.plus",
                title: "配对文件",
                subtitle: pairingSubtitle,
                state: pairingExists ? .ok : .warn,
                actionTitle: "配对",
                action: { showPairingMenu = true }
            )

            Divider().overlay(Color.white.opacity(0.08))

            checklistRow(
                icon: "shield.lefthalf.filled",
                title: "回环 VPN",
                subtitle: vpnSubtitle,
                state: vpnState,
                actionTitle: "设置",
                action: { showLoopbackSetup = true }
            )

            Divider().overlay(Color.white.opacity(0.08))

            checklistRow(
                icon: "cable.connector",
                title: "设备隧道",
                subtitle: tunnelSubtitle,
                state: tunnelState,
                actionTitle: "重试",
                action: { refreshConnection() }
            )

            Divider().overlay(Color.white.opacity(0.08))

            checklistRow(
                icon: "externaldrive.badge.checkmark",
                title: "开发者磁盘映像",
                subtitle: ddiSubtitle,
                state: ddiState,
                actionTitle: isRedownloadingDDI ? "" : "重下",
                action: { redownloadDeveloperDiskImage() }
            )

            if isRedownloadingDDI {
                VStack(alignment: .leading, spacing: 6) {
                    ProgressView(value: max(0, min(ddiProgress, 1)))
                        .tint(OneJITTheme.cyan)
                    Text(ddiStatusText.isEmpty ? "正在下载 DDI…" : ddiStatusText)
                        .font(.system(size: 11, weight: .medium, design: .rounded))
                        .foregroundStyle(Color.white.opacity(0.55))
                }
            }

            if tunnel.lastError != nil, !tunnel.isStarting, !isRunning {
                diagnosisView
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .oneJITGlassCard(tint: OneJITTheme.cyan)
    }

    private var pairingSubtitle: String {
        pairingExists ? "已导入配对文件" : "尚未导入 · iOS 27 可本机直接配对"
    }

    private var vpnState: CheckState {
        if tunnel.isConnected { return .ok }
        if tunnel.isStarting || tunnel.isRetrying { return .busy }
        if let problem = tunnel.lastDiagnosis?.problem {
            switch problem {
            case .noVPN, .vpnUnresponsive, .loopbackInterrupted:
                return .warn
            default:
                break
            }
        }
        return .idle
    }

    private var vpnSubtitle: String {
        if tunnel.isConnected { return "回环隧道工作正常" }
        if tunnel.isStarting { return "正在等待回环通道…" }
        return "在 Clash Mi 中启用 loopback.yaml"
    }

    private var tunnelState: CheckState {
        if tunnel.isConnected { return .ok }
        if tunnel.isStarting || tunnel.isRetrying { return .busy }
        if tunnel.lastError != nil { return .warn }
        return .idle
    }

    private var tunnelSubtitle: String {
        if tunnel.isConnected { return "本机调试服务已连接" }
        if tunnel.isStarting { return "正在连接本机调试服务…" }
        if let diagnosis = tunnel.lastDiagnosis, tunnel.lastError != nil {
            return diagnosis.title
        }
        return "等待回环 VPN 与配对文件"
    }

    private var ddiState: CheckState {
        if mounting.coolisMounted { return .ok }
        if mounting.isMounting { return .busy }
        if tunnel.isConnected { return .warn }
        return .idle
    }

    private var ddiSubtitle: String {
        if mounting.coolisMounted { return "已挂载，可以注入 JIT" }
        if mounting.isMounting { return "正在挂载开发者磁盘映像…" }
        if tunnel.isConnected { return "尚未挂载，可尝试重新下载" }
        return "连接设备后自动准备"
    }

    @ViewBuilder
    private var diagnosisView: some View {
        if let error = tunnel.lastError {
            VStack(alignment: .leading, spacing: 8) {
                HStack(alignment: .top, spacing: 8) {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(OneJITTheme.coral)
                    VStack(alignment: .leading, spacing: 3) {
                        if let diagnosis = tunnel.lastDiagnosis {
                            Text(diagnosis.title)
                                .font(.system(size: 12.5, weight: .bold, design: .rounded))
                                .foregroundStyle(.white)
                            Text(diagnosis.message)
                                .font(.system(size: 11.5, weight: .medium, design: .rounded))
                                .foregroundStyle(Color.white.opacity(0.62))
                                .fixedSize(horizontal: false, vertical: true)
                        } else {
                            Text("Code \(error.code): \(error.localizedDescription)")
                                .font(.system(size: 11.5, weight: .medium, design: .rounded))
                                .foregroundStyle(Color.white.opacity(0.62))
                                .fixedSize(horizontal: false, vertical: true)
                        }
                    }
                }

                if tunnel.lastDiagnosis?.canConnectVPN == true {
                    Button {
                        showLoopbackSetup = true
                    } label: {
                        Text("打开回环 VPN 设置")
                            .font(.system(size: 12, weight: .bold, design: .rounded))
                            .foregroundStyle(.white)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(Capsule().fill(OneJITTheme.amber.opacity(0.25)))
                    }
                    .buttonStyle(.plain)
                }
            }
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(Color.white.opacity(0.06))
            )
        }
    }

    private func checklistRow(
        icon: String,
        title: String,
        subtitle: String,
        state: CheckState,
        actionTitle: String,
        action: @escaping () -> Void
    ) -> some View {
        HStack(spacing: 12) {
            ZStack {
                RoundedRectangle(cornerRadius: 13, style: .continuous)
                    .fill(state.color.opacity(0.18))
                    .frame(width: 40, height: 40)
                Image(systemName: icon)
                    .font(.system(size: 16, weight: .semibold))
                    .foregroundStyle(state.color)
            }

            VStack(alignment: .leading, spacing: 3) {
                Text(title)
                    .font(.system(size: 14, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)
                Text(subtitle)
                    .font(.system(size: 11.5, weight: .medium, design: .rounded))
                    .foregroundStyle(Color.white.opacity(0.58))
                    .lineLimit(2)
            }

            Spacer(minLength: 4)

            if state == .busy {
                ProgressView()
                    .controlSize(.small)
                    .tint(.white)
            } else if !actionTitle.isEmpty {
                Button(actionTitle, action: action)
                    .font(.system(size: 12, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)
                    .padding(.horizontal, 11)
                    .padding(.vertical, 7)
                    .background(Capsule().fill(Color.white.opacity(0.12)))
                    .buttonStyle(.plain)
            }
        }
    }

    // MARK: Target app card

    private var targetAppCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            HStack {
                Label("目标应用", systemImage: "app.badge.checkmark")
                    .font(.system(size: 15, weight: .heavy, design: .rounded))
                    .foregroundStyle(.white)
                Spacer()
                Button {
                    showAppPicker = true
                } label: {
                    Text("全部应用")
                        .font(.system(size: 12, weight: .bold, design: .rounded))
                        .foregroundStyle(.white.opacity(0.85))
                        .padding(.horizontal, 11)
                        .padding(.vertical, 7)
                        .background(Capsule().fill(Color.white.opacity(0.1)))
                }
                .buttonStyle(.plain)
            }

            if let app = currentApp {
                selectedAppRow(app)
            } else {
                VStack(alignment: .leading, spacing: 6) {
                    Text("尚未选择目标应用")
                        .font(.system(size: 14, weight: .bold, design: .rounded))
                        .foregroundStyle(.white)
                    Text("连接成功后会自动列出带 get-task-allow 的侧载应用。")
                        .font(.system(size: 11.5, weight: .medium, design: .rounded))
                        .foregroundStyle(Color.white.opacity(0.58))
                }
            }

            if !selectableApps.isEmpty {
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 10) {
                        ForEach(selectableApps) { item in
                            appChip(item)
                        }
                    }
                    .padding(.vertical, 2)
                }
                .scrollClipDisabled()
            }

            Text("只列出带 get-task-allow 权限的侧载应用；App Store 应用无法开启 JIT。")
                .font(.system(size: 11, weight: .medium, design: .rounded))
                .foregroundStyle(Color.white.opacity(0.45))
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .oneJITGlassCard(tint: OneJITTheme.violet)
    }

    private func selectedAppRow(_ app: InstalledAppListItem) -> some View {
        HStack(spacing: 13) {
            GlyphBadge(name: app.name, size: 48)
            VStack(alignment: .leading, spacing: 3) {
                Text(app.name)
                    .font(.system(size: 17, weight: .heavy, design: .rounded))
                    .foregroundStyle(.white)
                Text(app.bundleID)
                    .font(.system(size: 10.5, weight: .medium, design: .monospaced))
                    .foregroundStyle(Color.white.opacity(0.5))
                    .lineLimit(1)
                    .truncationMode(.middle)
            }
            Spacer(minLength: 4)
            if connectionReady {
                Image(systemName: "checkmark.seal.fill")
                    .font(.system(size: 20))
                    .foregroundStyle(OneJITTheme.mint)
            }
        }
        .padding(12)
        .background(
            RoundedRectangle(cornerRadius: 20, style: .continuous)
                .fill(Color.white.opacity(0.07))
        )
    }

    private func appChip(_ item: InstalledAppListItem) -> some View {
        let isSelected = item.bundleID == selectedBundleID
        return Button {
            selectApp(item)
        } label: {
            HStack(spacing: 8) {
                GlyphBadge(name: item.name, size: 26)
                Text(item.name)
                    .font(.system(size: 12.5, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)
                    .lineLimit(1)
            }
            .padding(.leading, 6)
            .padding(.trailing, 12)
            .padding(.vertical, 6)
            .background(
                Capsule().fill(
                    isSelected
                        ? OneJITTheme.violet.opacity(0.32)
                        : Color.white.opacity(0.08)
                )
            )
            .overlay(
                Capsule().strokeBorder(
                    isSelected ? OneJITTheme.violet.opacity(0.9) : Color.white.opacity(0.1),
                    lineWidth: 1
                )
            )
        }
        .buttonStyle(PressableButtonStyle())
    }

    // MARK: Quick tools

    private var quickToolsCard: some View {
        VStack(alignment: .leading, spacing: 14) {
            Label("快捷工具", systemImage: "square.grid.2x2.fill")
                .font(.system(size: 15, weight: .heavy, design: .rounded))
                .foregroundStyle(.white)

            LazyVGrid(
                columns: [
                    GridItem(.flexible(), spacing: 12),
                    GridItem(.flexible(), spacing: 12)
                ],
                spacing: 12
            ) {
                toolButton(
                    title: "回环 VPN",
                    icon: "network",
                    color: OneJITTheme.cyan
                ) {
                    showLoopbackSetup = true
                }

                toolButton(
                    title: supportsOnDevicePairing ? "本机配对" : "导入配对",
                    icon: "iphone.and.arrow.forward",
                    color: OneJITTheme.violet
                ) {
                    if supportsOnDevicePairing {
                        showOnDevicePairing = true
                    } else {
                        showPairingPicker = true
                    }
                }

                toolButton(
                    title: "快捷指令",
                    icon: "sparkles",
                    color: OneJITTheme.pink
                ) {
                    showShortcutGuide = true
                }

                toolButton(
                    title: "运行日志",
                    icon: "terminal",
                    color: OneJITTheme.mint
                ) {
                    showConsole = true
                }
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .oneJITGlassCard(tint: OneJITTheme.pink)
    }

    private func toolButton(
        title: String,
        icon: String,
        color: Color,
        action: @escaping () -> Void
    ) -> some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 10) {
                Image(systemName: icon)
                    .font(.system(size: 20, weight: .semibold))
                    .foregroundStyle(color)
                Text(title)
                    .font(.system(size: 13, weight: .bold, design: .rounded))
                    .foregroundStyle(.white)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
            .background(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .fill(Color.white.opacity(0.07))
            )
            .overlay(
                RoundedRectangle(cornerRadius: 20, style: .continuous)
                    .strokeBorder(Color.white.opacity(0.1), lineWidth: 1)
            )
        }
        .buttonStyle(PressableButtonStyle())
    }

    // MARK: Recent logs

    private var recentLogsCard: some View {
        let entries = Array(logs.logs.suffix(3))
        return VStack(alignment: .leading, spacing: 12) {
            HStack {
                Label("最近动态", systemImage: "text.alignleft")
                    .font(.system(size: 15, weight: .heavy, design: .rounded))
                    .foregroundStyle(.white)
                Spacer()
                Button("全部") {
                    showConsole = true
                }
                .font(.system(size: 12, weight: .bold, design: .rounded))
                .foregroundStyle(.white.opacity(0.75))
            }

            if entries.isEmpty {
                Text("暂无日志")
                    .font(.system(size: 12, weight: .medium, design: .rounded))
                    .foregroundStyle(Color.white.opacity(0.5))
            } else {
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(entries) { entry in
                        HStack(alignment: .top, spacing: 8) {
                            Circle()
                                .fill(logColor(entry.type))
                                .frame(width: 6, height: 6)
                                .padding(.top, 5)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(entry.message)
                                    .font(.system(size: 11.5, weight: .medium, design: .rounded))
                                    .foregroundStyle(Color.white.opacity(0.78))
                                    .lineLimit(2)
                                Text(entry.timestamp.formatted(date: .omitted, time: .standard))
                                    .font(.system(size: 9.5, weight: .medium, design: .monospaced))
                                    .foregroundStyle(Color.white.opacity(0.38))
                            }
                        }
                    }
                }
            }
        }
        .padding(18)
        .frame(maxWidth: .infinity, alignment: .leading)
        .oneJITGlassCard(tint: OneJITTheme.blue)
    }

    private func logColor(_ type: LogManager.LogEntry.LogType) -> Color {
        switch type {
        case .error: return OneJITTheme.coral
        case .warning: return OneJITTheme.amber
        case .info: return OneJITTheme.mint
        case .debug: return OneJITTheme.cyan
        }
    }

    // MARK: Toast

    private var toastView: some View {
        HStack(spacing: 9) {
            Image(systemName: toastIsError ? "exclamationmark.triangle.fill" : "checkmark.circle.fill")
                .font(.system(size: 14, weight: .bold))
                .foregroundStyle(toastIsError ? OneJITTheme.coral : OneJITTheme.mint)
            Text(toastText)
                .font(.system(size: 12.5, weight: .semibold, design: .rounded))
                .foregroundStyle(.white)
                .lineLimit(2)
                .multilineTextAlignment(.leading)
        }
        .padding(.horizontal, 16)
        .padding(.vertical, 12)
        .frame(maxWidth: 340)
        .oneJITGlassCard(cornerRadius: 22, tint: toastIsError ? OneJITTheme.coral : OneJITTheme.mint)
        .shadow(color: Color.black.opacity(0.35), radius: 18, y: 8)
        .padding(.horizontal, 20)
    }

    private func showToastMessage(_ text: String, error: Bool = false) {
        toastWork?.cancel()
        toastText = text
        toastIsError = error
        withAnimation(.spring(response: 0.38, dampingFraction: 0.82)) {
            showToast = true
        }
        let work = DispatchWorkItem {
            withAnimation(.easeOut(duration: 0.22)) {
                showToast = false
            }
        }
        toastWork = work
        DispatchQueue.main.asyncAfter(deadline: .now() + 3.4, execute: work)
    }

    // MARK: Actions

    private func bootstrap() {
        if pairingExists && !tunnel.isConnected && !tunnel.isStarting {
            startTunnelInBackground(showErrorUI: false)
        }
        autoSelectIfNeeded(apps.debuggableItems)
    }

    private func autoSelectIfNeeded(_ items: [InstalledAppListItem]) {
        let candidates = items.filter { $0.bundleID != ownBundleID }
        guard !candidates.isEmpty else { return }
        if !selectedBundleID.isEmpty,
           candidates.contains(where: { $0.bundleID == selectedBundleID }) {
            return
        }
        let preferred = candidates.first(where: {
            $0.name.localizedCaseInsensitiveContains("Prisma")
        }) ?? candidates.first
        if let preferred {
            selectedBundleID = preferred.bundleID
            selectedAppName = preferred.name
        }
    }

    private func selectApp(_ item: InstalledAppListItem) {
        selectedBundleID = item.bundleID
        selectedAppName = item.name
        didSucceed = false
        Haptics.selection()
        if !isRunning {
            statusMessage = "目标应用：\(item.name)，点一下圆形按钮即可开启 JIT"
        }
    }

    private func refreshConnection() {
        Haptics.light()
        if pairingExists {
            tunnel.restart()
        } else {
            showPairingMenu = true
        }
        if tunnel.isConnected {
            apps.refreshAppLists()
        }
    }

    private func handleHeroTap() {
        guard !isRunning else { return }
        guard pairingExists else {
            statusMessage = "缺少配对文件，请先完成配对"
            showPairingMenu = true
            return
        }
        guard let app = currentApp ?? selectableApps.first else {
            showToastMessage("没有可开启 JIT 的侧载应用，请先用 SideStore 安装目标应用", error: true)
            return
        }
        if app.bundleID == ownBundleID {
            showToastMessage("不能为「JIT 一键通」自身开启 JIT", error: true)
            return
        }
        selectApp(app)
        if app.name.localizedCaseInsensitiveContains("LiveContainer") {
            pendingLiveContainerApp = app
            return
        }
        runOneTapFlow(for: app)
    }

    private func runOneTapFlow(for app: InstalledAppListItem) {
        guard !isRunning else { return }
        isRunning = true
        didSucceed = false
        statusMessage = "正在通过回环 VPN 连接本机调试服务…"
        Haptics.medium()
        LogManager.shared.addInfoLog("OneJIT: one-tap started for \(app.bundleID)")

        startTunnelInBackground(showErrorUI: false)
        if tunnel.isConnected && !mounting.coolisMounted {
            MountingProgress.shared.pubMount()
        }

        Task { @MainActor in
            let ready = await waitUntilReady()
            guard ready else {
                isRunning = false
                UINotificationFeedbackGenerator().notificationOccurred(.error)
                showToastMessage(statusMessage, error: true)
                return
            }

            statusMessage = "正在为「\(app.name)」注入 JIT…"
            let outcome = await enableJIT(for: app)
            isRunning = false

            if let error = outcome.error {
                didSucceed = false
                statusMessage = "开启失败：\(error.localizedDescription)"
                UINotificationFeedbackGenerator().notificationOccurred(.error)
                showToastMessage("JIT 开启失败", error: true)
                LogManager.shared.addErrorLog("OneJIT failed: \(error.localizedDescription)")
            } else {
                didSucceed = true
                statusMessage = "已为「\(app.name)」开启 JIT"
                UINotificationFeedbackGenerator().notificationOccurred(.success)
                showToastMessage("JIT 已开启 · \(app.name)")
                LogManager.shared.addInfoLog("OneJIT: JIT enabled for \(app.bundleID)")
            }
        }
    }

    private func waitUntilReady() async -> Bool {
        let started = Date()
        let overallDeadline = started.addingTimeInterval(45)
        var connectedAt: Date?
        var requestedMount = false

        while Date() < overallDeadline {
            if tunnel.isConnected && mounting.coolisMounted {
                return true
            }

            if let error = tunnel.lastError, !tunnel.isStarting {
                let message = tunnel.lastDiagnosis?.message ?? error.localizedDescription
                statusMessage = "连接失败：\(message)"
                return false
            }

            if tunnel.isConnected {
                if connectedAt == nil { connectedAt = Date() }
                if let connectedAt, Date().timeIntervalSince(connectedAt) > 26 {
                    statusMessage = "开发者磁盘映像（DDI）未能挂载。请确认开发者模式已开启，然后点「重下」重新下载 DDI。"
                    return false
                }
                if !mounting.isMounting && !requestedMount {
                    requestedMount = true
                    MountingProgress.shared.pubMount()
                }
                statusMessage = mounting.isMounting
                    ? "正在挂载开发者磁盘映像（DDI）…"
                    : "正在准备开发者磁盘映像（DDI）…"
            } else if !tunnel.isStarting {
                startTunnelInBackground(showErrorUI: false)
                statusMessage = "正在通过回环 VPN 连接本机调试服务…"
            } else {
                statusMessage = "正在通过回环 VPN 连接本机调试服务…"
            }

            try? await Task.sleep(nanoseconds: 250_000_000)
        }

        statusMessage = "设备连接或 DDI 没有在限定时间内就绪。请确认回环 VPN 已连接、开发者模式已开启，然后重试。"
        return false
    }

    private func enableJIT(for app: InstalledAppListItem) async -> JITExecution.Outcome {
        await withCheckedContinuation { (continuation: CheckedContinuation<JITExecution.Outcome, Never>) in
            DispatchQueue.global(qos: .userInitiated).async {
                let outcome = JITExecution.run(bundleID: app.bundleID) { _ in }
                continuation.resume(returning: outcome)
            }
        }
    }

    private func redownloadDeveloperDiskImage() {
        guard !isRedownloadingDDI else { return }
        isRedownloadingDDI = true
        ddiProgress = 0
        ddiStatusText = "正在准备下载…"
        Haptics.light()

        Task { @MainActor in
            do {
                try await redownloadDDI { progress, message in
                    Task { @MainActor in
                        ddiProgress = progress
                        ddiStatusText = message
                    }
                }
                isRedownloadingDDI = false
                ddiStatusText = ""
                showToastMessage("DDI 重新下载完成")
                if tunnel.isConnected {
                    MountingProgress.shared.pubMount()
                }
            } catch {
                isRedownloadingDDI = false
                ddiStatusText = ""
                showToastMessage("DDI 下载失败：\(error.localizedDescription)", error: true)
            }
        }
    }

    private func handlePairingImport(_ result: Result<URL, Error>) {
        switch result {
        case .success(let url):
            do {
                try PairingFileStore.importFromPicker(url)
                markTunnelDisconnected()
                startTunnelInBackground(showErrorUI: false)
                NotificationCenter.default.post(name: .pairingFileImported, object: nil)
                AlertPresenter.dismissPresentedAlert()
                showToastMessage("配对文件已导入")
            } catch {
                showToastMessage("导入失败：\(error.localizedDescription)", error: true)
            }
        case .failure(let error):
            showToastMessage("选择文件失败：\(error.localizedDescription)", error: true)
        }
    }

    private func handleExternalURL(_ url: URL) {
        guard let host = url.host()?.lowercased() else { return }
        let components = URLComponents(url: url, resolvingAgainstBaseURL: false)
        let queryItems = components?.queryItems ?? []

        func value(_ names: [String]) -> String? {
            for name in names {
                if let raw = queryItems.first(where: {
                    $0.name.caseInsensitiveCompare(name) == .orderedSame
                })?.value {
                    let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
                    if !trimmed.isEmpty { return trimmed }
                }
            }
            return nil
        }

        switch host {
        case "enable-jit":
            guard let bundle = value(["bundle-id", "bundleID", "bundle_id", "bundleId"]),
                  bundle != ownBundleID else { return }
            let name = apps.displayName(for: bundle) ?? bundle
            if confirmExternalJITRequests {
                pendingExternalAppName = name
                pendingExternalBundleID = bundle
            } else {
                let item = InstalledAppListItem(bundleID: bundle, name: name)
                selectApp(item)
                if name.localizedCaseInsensitiveContains("LiveContainer") {
                    pendingLiveContainerApp = item
                } else {
                    runOneTapFlow(for: item)
                }
            }
        case "launch-app":
            if let bundle = value(["bundle-id", "bundleID", "bundle_id", "bundleId"]) {
                apps.launchWithoutDebug(bundleID: bundle) { _ in }
            }
        default:
            break
        }
    }

    private func deletePairingFile() {
        do {
            try PairingFileStore.remove()
            markTunnelDisconnected()
            showToastMessage("配对文件已删除")
        } catch {
            showToastMessage("删除失败：\(error.localizedDescription)", error: true)
        }
    }
}

// MARK: - Glyph badge

private struct GlyphBadge: View {
    let name: String
    let size: CGFloat

    private var palette: [Color] {
        let palettes: [[Color]] = [
            [OneJITTheme.cyan, OneJITTheme.blue],
            [OneJITTheme.violet, OneJITTheme.pink],
            [OneJITTheme.mint, OneJITTheme.cyan],
            [OneJITTheme.amber, OneJITTheme.coral],
            [OneJITTheme.pink, OneJITTheme.violet]
        ]
        let scalarTotal = name.unicodeScalars.reduce(0) { $0 + Int($1.value) }
        return palettes[abs(scalarTotal) % palettes.count]
    }

    private var initial: String {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        return trimmed.isEmpty ? "A" : String(trimmed.prefix(1)).uppercased()
    }

    var body: some View {
        ZStack {
            RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
                .fill(
                    LinearGradient(
                        colors: palette,
                        startPoint: .topLeading,
                        endPoint: .bottomTrailing
                    )
                )
            Text(initial)
                .font(.system(size: size * 0.44, weight: .heavy, design: .rounded))
                .foregroundStyle(.white)
        }
        .frame(width: size, height: size)
        .overlay(
            RoundedRectangle(cornerRadius: size * 0.28, style: .continuous)
                .strokeBorder(Color.white.opacity(0.25), lineWidth: 1)
        )
    }
}

// MARK: - App picker

private struct AppPickerSheet: View {
    let items: [InstalledAppListItem]
    let selectedBundleID: String
    let onSelect: (InstalledAppListItem) -> Void

    @Environment(\.dismiss) private var dismiss
    @State private var query = ""

    private var filtered: [InstalledAppListItem] {
        query.isEmpty ? items : items.filter { $0.matches(query) }
    }

    var body: some View {
        NavigationStack {
            List(filtered) { item in
                Button {
                    onSelect(item)
                    dismiss()
                } label: {
                    HStack(spacing: 12) {
                        GlyphBadge(name: item.name, size: 34)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.name)
                                .font(.system(size: 15, weight: .semibold, design: .rounded))
                            Text(item.bundleID)
                                .font(.system(size: 10.5, weight: .medium, design: .monospaced))
                                .foregroundStyle(.secondary)
                        }
                        Spacer(minLength: 4)
                        if item.bundleID == selectedBundleID {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundStyle(OneJITTheme.cyan)
                        }
                    }
                }
                .foregroundStyle(.primary)
            }
            .searchable(text: $query, prompt: "搜索应用或 Bundle ID")
            .navigationTitle("选择目标应用")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
            }
        }
    }
}

// MARK: - Shortcut guide

private struct ShortcutGuideSheet: View {
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL

    private let quickJITURL = URL(string: "https://www.icloud.com/shortcuts/51cdf01b8a004839a413c0f78a1e13db")!

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(alignment: .leading, spacing: 16) {
                    Text("把一键 JIT 放进快捷指令")
                        .font(.system(size: 22, weight: .heavy, design: .rounded))

                    stepRow(
                        number: "1",
                        title: "添加 QuickJIT 快捷指令",
                        detail: "点击下方按钮，用 Safari 打开 iCloud 链接并添加到「快捷指令」App。"
                    )
                    stepRow(
                        number: "2",
                        title: "或使用本应用内置动作",
                        detail: "在快捷指令 App 中搜索「JIT 一键通」，选择内置的 Enable JIT 动作，无需任何额外链接。"
                    )
                    stepRow(
                        number: "3",
                        title: "绑定到控制中心 / 桌面",
                        detail: "把快捷指令设为轻点背面、控制中心或主屏图标，随时一键触发。"
                    )

                    Button {
                        openURL(quickJITURL)
                    } label: {
                        Label("打开 QuickJIT 快捷指令链接", systemImage: "sparkles")
                            .font(.system(size: 14, weight: .bold, design: .rounded))
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 14)
                            .background(
                                RoundedRectangle(cornerRadius: 18, style: .continuous)
                                    .fill(LinearGradient(colors: [OneJITTheme.violet, OneJITTheme.pink], startPoint: .topLeading, endPoint: .bottomTrailing))
                            )
                            .foregroundStyle(.white)
                    }
                    .buttonStyle(PressableButtonStyle())
                }
                .padding(22)
            }
            .navigationTitle("快捷指令")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                }
            }
        }
    }

    private func stepRow(number: String, title: String, detail: String) -> some View {
        HStack(alignment: .top, spacing: 12) {
            Text(number)
                .font(.system(size: 14, weight: .heavy, design: .rounded))
                .foregroundStyle(.white)
                .frame(width: 28, height: 28)
                .background(Circle().fill(OneJITTheme.cyan.opacity(0.35)))
            VStack(alignment: .leading, spacing: 4) {
                Text(title)
                    .font(.system(size: 14, weight: .bold, design: .rounded))
                Text(detail)
                    .font(.system(size: 12, weight: .medium, design: .rounded))
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

#if DEBUG
struct OneTapHomeView_Previews: PreviewProvider {
    static var previews: some View {
        OneTapHomeView()
            .preferredColorScheme(.dark)
    }
}
#endif
