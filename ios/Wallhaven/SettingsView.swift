import SwiftUI

enum Release {
    static let repository = "https://github.com/Zero-zl-0/Wallhaven-android"
    static let installed = Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "2.3.0"
    struct Update: Identifiable {
        let version: String
        let link: URL
        var id: String { version }
    }

    static func newer(_ releases: [JSON], than version: String) -> Update? {
        releases.compactMap { release -> Update? in
            guard !release.flag("draft"), !release.flag("prerelease"),
                  let tag = release.string("tag_name").captures(#"^ios-v([0-9]+\.[0-9]+\.[0-9]+)$"#).first,
                  tag.compare(version, options: .numeric) == .orderedDescending,
                  let url = release.rows("assets").map({ $0.string("browser_download_url") }).first(where: {
                      $0.hasPrefix(repository + "/releases/download/ios-v" + tag + "/") && $0.hasSuffix(".ipa")
                  }), let link = URL(string: url) else { return nil }
            return Update(version: tag, link: link)
        }.max { $0.version.compare($1.version, options: .numeric) == .orderedAscending }
    }

    static func check() async throws -> Update? {
        let url = URL(string: "https://api.github.com/repos/Zero-zl-0/Wallhaven-android/releases?per_page=100")!
        let (data, response) = try await URLSession.shared.data(from: url)
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              let releases = try JSONSerialization.jsonObject(with: data) as? [JSON] else { throw AppError("无法获取 GitHub 发布记录") }
        return newer(releases, than: installed)
    }
}

struct SettingsView: View {
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var api: API
    @EnvironmentObject private var downloads: Downloads
    @AppStorage("theme") private var theme = "system"
    @AppStorage("source") private var source = Source.wall
    @AppStorage("fullCards") private var full = true
    @AppStorage("match") private var match = true
    @State private var removal: Removal?
    @State private var logout: Source?
    @State private var cacheSize = Images.disk.currentDiskUsage
    @State private var update: Release.Update?
    @State private var checking = false

    private var screen: String {
        let size = UIScreen.main.nativeBounds.size
        return "\(Int(size.width)) × \(Int(size.height))"
    }
    private var diagnostic: String {
        let device = UIDevice.current
        return "Wallhaven & Pixiv \(Release.installed) · \(device.model) · \(device.systemName) \(device.systemVersion) · \(screen)"
    }

    var body: some View {
        Form {
            appearance
            ForEach(Source.allCases) { item in accountSection(item) }
            storage
            about
        }
        .navigationTitle("设置")
        .sheet(item: $removal) { RemovalView(action: $0) }
        .alert("退出登录？", isPresented: Binding(get: { logout != nil }, set: { if !$0 { logout = nil } }), presenting: logout) { value in
            Button("退出", role: .destructive) { Task { await api.logout(value) } }
            Button("取消", role: .cancel) {}
        } message: { Text("将清除本机的 \($0.id) 网站会话，账号里的收藏和关注不受影响。") }
        .sheet(item: $update) { item in
            VStack(spacing: 20) {
                Text("发现 iOS v\(item.version)").font(.title2.bold())
                Text("下载 IPA 后，使用原来的签名工具和相同的应用标识重新签名安装。").foregroundStyle(.secondary)
                Link("下载 IPA", destination: item.link).buttonStyle(.borderedProminent)
                Link("查看发布说明", destination: URL(string: "\(Release.repository)/releases/tag/ios-v\(item.version)")!)
            }.padding().presentationDetents([.medium])
        }
        .onAppear { cacheSize = Images.disk.currentDiskUsage }
    }

    private var appearance: some View {
        Section("外观与图片源") {
            Picker("外观", selection: $theme) {
                Text("跟随系统").tag("system")
                Text("浅色").tag("light")
                Text("深色").tag("dark")
            }.pickerStyle(.segmented)
            Picker("当前分区", selection: $source) {
                ForEach(Source.allCases) { Text($0.id).tag($0) }
            }
            Toggle("卡片显示完整图片", isOn: $full)
            Toggle("壁纸榜单适配本机比例", isOn: $match)
            LabeledContent("屏幕尺寸", value: screen)
        }
    }

    private func accountSection(_ item: Source) -> some View {
        Section(item.id + " 账号") {
            if let account = api.accounts[item] {
                VStack(alignment: .leading, spacing: 4) {
                    Text("@\(account.name)").font(.headline)
                    Text(account.summary).font(.footnote).foregroundStyle(.secondary)
                }
                Button("刷新登录状态", systemImage: "arrow.clockwise") {
                    Task {
                        do { try await api.validate(item); library.warning = "已刷新登录状态" }
                        catch { library.warning = error.localizedDescription }
                    }
                }
                Button("退出登录", role: .destructive) { logout = item }
            } else {
                Button("登录 \(item.id)", systemImage: "person.crop.circle") { library.login = item }
                Text(item == .wall ? "登录后可读取账号收藏、同步本地壁纸和使用账号分级筛选。" :
                        "登录后可看关注新作、账号允许的 R-18 内容及公开收藏。")
                    .font(.footnote).foregroundStyle(.secondary)
            }
            Link(destination: item.home) { Label("打开 \(item.host)", systemImage: "safari") }
        }
    }

    private var storage: some View {
        Section {
            NavigationLink(value: Route.downloads) {
                Label("已下载图片 · \(downloads.saved.count)", systemImage: "arrow.down.circle")
            }
            NavigationLink(value: Route.history) {
                Label("浏览历史 · \(library.data.history.count)", systemImage: "clock")
            }
            Button("清理图片缓存 · \(ByteCountFormatter.string(fromByteCount: Int64(cacheSize), countStyle: .file))") {
                Images.disk.removeAllCachedResponses()
                Images.cache.removeAllObjects()
                cacheSize = 0
            }
            Button("清空浏览历史", role: .destructive) { removal = .history }.disabled(library.data.history.isEmpty)
            Button("清空本地收藏", role: .destructive) { removal = .favorites }.disabled(library.data.favorites.isEmpty)
        } header: { Text("本机资料") } footer: {
            Text("原图保存到系统照片。授予完整访问权限可按图源归入 Wallhaven 和 Pixiv 相簿。")
        }
    }

    @ViewBuilder private var about: some View {
        Section("诊断") {
            NavigationLink(value: Route.logs) { Label("运行日志", systemImage: "doc.text.magnifyingglass") }
            Button("复制诊断信息", systemImage: "doc.on.doc") {
                UIPasteboard.general.string = diagnostic
                library.warning = "已复制版本、设备、系统和屏幕信息"
            }
            Link("反馈问题", destination: URL(string: Release.repository + "/issues")!)
        }
        Section("关于") {
            LabeledContent("Wallhaven & Pixiv", value: "v\(Release.installed)")
            Button(checking ? "检查中…" : "检查更新", systemImage: "arrow.down.app") {
                checking = true
                Task {
                    defer { checking = false }
                    do {
                        update = try await Release.check()
                        if update == nil { library.warning = "没有发现更新的 iOS 版本" }
                    } catch { library.warning = error.localizedDescription }
                }
            }.disabled(checking)
            Link("作者 · Zero-zl-0", destination: URL(string: "https://github.com/Zero-zl-0")!)
            Link("源代码与发布记录", destination: URL(string: Release.repository)!)
            DisclosureGroup("开源组件与致谢") {
                Text("iOS 版使用 Swift、SwiftUI、WebKit 和 PhotoKit，使用 XcodeGen 生成工程。感谢 Wallhaven 与 Pixiv 社区的创作者。")
                Link("XcodeGen · MIT", destination: URL(string: "https://github.com/yonaskolb/XcodeGen")!)
            }
            Text("第三方浏览工具，需能访问对应网站及图片域名。作品版权归原作者所有，请遵守网站规则，未经许可请勿转载或商用。")
                .font(.footnote).foregroundStyle(.secondary)
        }
    }
}

struct LogView: View {
    @ObservedObject private var log = Diagnostics.shared
    @State private var errors = false
    @State private var keyword = ""
    var body: some View {
        let visible = log.entries.filter {
            (!errors || $0.error) && (keyword.isEmpty || $0.text.localizedCaseInsensitiveContains(keyword))
        }
        let text = visible.map(\.text).joined(separator: "\n")
        List {
            Toggle("只看错误", isOn: $errors)
            ForEach(visible) { entry in
                Text(entry.text).font(.system(.footnote, design: .monospaced))
                    .foregroundStyle(entry.error ? Color.red : Color.primary).textSelection(.enabled)
            }
        }.navigationTitle("运行日志").navigationBarTitleDisplayMode(.inline)
            .searchable(text: $keyword, prompt: "筛选日志")
            .toolbar {
                Button("复制", systemImage: "doc.on.doc") { UIPasteboard.general.string = text }
                ShareLink(item: text)
                Button("清空", systemImage: "trash") { log.entries = [] }
            }
    }
}
