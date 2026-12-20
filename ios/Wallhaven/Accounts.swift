import SwiftUI
import WebKit

extension API {
    func restore() async {
        for source in Source.allCases where UserDefaults.standard.bool(forKey: "session." + source.id) {
            do { try await validate(source) }
            catch {
                sessionNotice = "\(source.id) · \(error.localizedDescription)"
                Diagnostics.shared.write("\(source.id) · 会话校验失败", error: true)
            }
        }
    }

    func validate(_ source: Source) async throws {
        let revision = revisions[source, default: 0]
        let account: Account
        if source == .pixiv {
            let root = try await json(.pixiv, "/ajax/user/self", validating: true)
            let data = root.obj("userData")
            let user = data["self"] is JSON ? data.obj("self") : data
            guard let id = user.string("id", "userId").captures("^([0-9]+)$").first else {
                expire(source)
                throw AppError.expired
            }
            var summary = "ID \(id)"
            if let extra = try? await json(.pixiv, "/ajax/user/extra", validating: true).obj("body"), !extra.isEmpty {
                summary += " · 关注 \(extra.int("following")) · 粉丝 \(extra.int("followers"))"
            }
            let name = user.string("name", "userName")
            account = Account(id: id, name: name.isEmpty ? id : name, summary: summary)
        } else {
            let html = try await wallHTML("/", validating: true)
            guard html.contains("/auth/logout") else {
                expire(source)
                throw AppError.expired
            }
            let settings = try await wallHTML("/settings/account", validating: true)
            let key = settings.captures(#"<input\b(?=[^>]*\breadonly)[^>]*\bvalue=["']([A-Za-z0-9]{32})["']"#).first ?? ""
            let name = settings.captures(#"<input\b(?=[^>]*(?:name|id)=["']username["'])[^>]*value=["']([^"']+)"#).first
                ?? html.components(separatedBy: "/auth/logout").first?.captures(#"/user/([a-z0-9_-]+)"#).last ?? "Wallhaven"
            account = Account(id: name, name: name, summary: key.isEmpty ? "未读取到 API Key" : "已启用账号 API Key", apiKey: key)
        }
        try Task.checkCancellation()
        guard revisions[source, default: 0] == revision else { throw CancellationError() }
        accounts[source] = account
        UserDefaults.standard.set(true, forKey: "session." + source.id)
        sessionNotice = ""
        Diagnostics.shared.write("\(source.id) · 登录成功")
    }

    func expire(_ source: Source) {
        revisions[source, default: 0] += 1
        if accounts.removeValue(forKey: source) != nil {
            sessionNotice = "\(source.id) · \(AppError.expired.message)"
        }
        UserDefaults.standard.removeObject(forKey: "session." + source.id)
        if source == .pixiv { UserDefaults.standard.set(false, forKey: "pixivAdult") }
    }

    func logout(_ source: Source) async {
        expire(source)
        sessionNotice = ""
        let types = WKWebsiteDataStore.allWebsiteDataTypes()
        let domain = source == .wall ? "wallhaven.cc" : "pixiv.net"
        let records = await store.dataRecords(ofTypes: types)
        let selected = records.filter { $0.displayName == domain || $0.displayName.hasSuffix("." + domain) }
        await store.removeData(ofTypes: types, for: selected)
        Diagnostics.shared.write("\(source.id) · 退出登录")
    }

    private func wallHTML(_ path: String, validating: Bool = false) async throws -> String {
        guard validating || accounts[.wall] != nil else { throw AppError.expired }
        let data = try await request(.wall, path, html: true, validating: validating)
        let html = String(decoding: data, as: UTF8.self)
        if html.contains("_cf_chl_opt") || html.contains("Just a moment") { throw AppError("请在登录页完成网站验证") }
        if !validating && (html.contains("name=\"password\"") || !html.contains("/auth/logout")) {
            expire(.wall)
            throw AppError.expired
        }
        return html
    }

    func cloudIDs(progress: (String) -> Void) async throws -> [String] {
        var ids = [String]()
        var seen = Set<String>()
        for page in 1...20 {
            let html = try await wallHTML("/favorites?page=\(page)")
            let added = html.captures(#"/w/([a-z0-9]{6})\b"#).filter { seen.insert($0).inserted }
            if added.isEmpty { break }
            ids += added
            progress("第 \(page) 页 · 已找到 \(ids.count) 张")
            if ids.count >= 300 { break }
        }
        return Array(ids.prefix(300))
    }

    func syncFavorite(_ work: Work) async throws {
        guard work.source == .wall else { return }
        let path = "/w/" + work.number
        let html = try await wallHTML(path)
        if html.contains("remove-fav") { return }
        guard let token = html.captures(#"<meta\b(?=[^>]*name=["']csrf-token["'])[^>]*content=["']([^"']+)"#).first
        else { throw AppError("无法读取收藏表单，请重新登录") }
        let link = html.captures(#"<a\b(?=[^>]*class=["'][^"']*add-fav)[^>]*href=["']([^"']+)"#).first?
            .replacingOccurrences(of: "&amp;", with: "&")
        var params = ["wallHashid":work.number, "_token":token]
        if let link, let url = URLComponents(string: link),
           url.path == "/favorites/add", let collection = url.queryItems?.first(where: { $0.name == "collectionId" })?.value {
            params["collectionId"] = collection
        }
        let result = try await request(.wall, "/favorites/add", params, csrf: token, referer: work.web.absoluteString)
        if let body = (try? JSONSerialization.jsonObject(with: result)) as? JSON,
           body.flag("error") || (body["success"] != nil && !body.flag("success")) {
            throw AppError("网站拒绝了收藏请求")
        }
        let check = try await wallHTML(path)
        guard check.contains("remove-fav") else { throw AppError("未能确认收藏结果") }
    }
}

@MainActor
final class CloudFavorites: ObservableObject {
    @Published var items = [Work]()
    @Published var progress = ""
    @Published var message = ""
    @Published var busy = false
    @Published var skipped = 0
    private var ids = [String]()
    private var index = 0
    var more: Bool { index < ids.count }
    var count: Int { ids.count }

    func load(_ api: API, reset: Bool) async {
        guard !busy else { return }
        busy = true
        defer { busy = false; progress = "" }
        do {
            if reset {
                items = []
                message = ""
                skipped = 0
                index = 0
                ids = []
                ids = try await api.cloudIDs { progress = $0 }
            }
            let end = min(ids.count, index + 24)
            while index < end {
                try Task.checkCancellation()
                progress = "读取详情 \(index + 1) / \(ids.count)"
                do { items.append(try await api.detail(.wall, ids[index])) }
                catch {
                    try Task.checkCancellation()
                    skipped += 1
                    Diagnostics.shared.write("Wallhaven · 收藏详情加载失败", error: true)
                }
                index += 1
                if index < end { try await Task.sleep(for: .milliseconds(200)) }
            }
        } catch { if !Task.isCancelled { message = error.localizedDescription } }
    }

    func sync(_ local: [Work], api: API) async {
        guard !busy, let account = api.accounts[.wall] else { return }
        busy = true
        var success = 0, failed = 0
        let pending = local.filter { $0.source == .wall && !ids.contains($0.number) }
        for (offset, work) in pending.enumerated() {
            guard api.accounts[.wall] == account, !Task.isCancelled else { break }
            progress = "同步 \(offset + 1) / \(pending.count)"
            do {
                try await api.syncFavorite(work)
                success += 1
            } catch {
                failed += 1
                Diagnostics.shared.write("Wallhaven · 无法确认云端收藏", error: true)
            }
            try? await Task.sleep(for: .milliseconds(900))
        }
        progress = ""
        busy = false
        if success > 0 && api.accounts[.wall] == account { await load(api, reset: true) }
        message = pending.isEmpty ? "没有需要同步的 Wallhaven 作品" : "已同步 \(success) 张，未确认 \(failed) 张"
    }
}

struct LoginView: View {
    let source: Source
    @EnvironmentObject private var api: API
    @Environment(\.dismiss) private var dismiss
    @State private var status = ""
    @State private var checking = false
    @State private var refresh = 0
    var body: some View {
        NavigationStack {
            VStack(spacing: 6) {
                Text(status.isEmpty ? "请在 \(source.host) 官网登录，应用仅使用网站会话。" : status)
                    .font(.footnote).foregroundStyle(.secondary).padding(.horizontal)
                Website(store: api.store, address: source.login, failure: { status = $0 }) { web in
                    guard let url = web.url, url.host == source.host, !url.path.contains("login") else { return }
                    check(automatic: true)
                }.id(refresh)
            }
            .navigationTitle(source.id).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("关闭") { dismiss() } }
                ToolbarItemGroup(placement: .primaryAction) {
                    Button("刷新", systemImage: "arrow.clockwise") { refresh += 1 }
                    Button(checking ? "检查中…" : "检查登录") { check(automatic: false) }.disabled(checking)
                }
            }
        }
    }
    private func check(automatic: Bool) {
        guard !checking else { return }
        checking = true
        Task {
            defer { checking = false }
            do { try await api.validate(source); dismiss() }
            catch { if !automatic { status = error.localizedDescription } }
        }
    }
}

struct Website: UIViewRepresentable {
    let store: WKWebsiteDataStore
    let address: URL
    let failure: (String) -> Void
    let ready: (WKWebView) -> Void
    func makeCoordinator() -> Coordinator { Coordinator(self) }
    func makeUIView(context: Context) -> WKWebView {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = store
        let web = WKWebView(frame: .zero, configuration: config)
        web.navigationDelegate = context.coordinator
        web.load(URLRequest(url: address))
        return web
    }
    func updateUIView(_ web: WKWebView, context: Context) { context.coordinator.owner = self }
    final class Coordinator: NSObject, WKNavigationDelegate {
        var owner: Website
        init(_ owner: Website) { self.owner = owner }
        func webView(_ web: WKWebView, didFinish navigation: WKNavigation!) { owner.ready(web) }
        func webView(_ web: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            owner.failure(error.localizedDescription)
        }
        func webView(_ web: WKWebView, didFail navigation: WKNavigation!, withError error: Error) {
            owner.failure(error.localizedDescription)
        }
        func webView(_ web: WKWebView, decidePolicyFor action: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            if action.targetFrame?.isMainFrame == false { decisionHandler(.allow); return }
            let url = action.request.url
            let host = url?.host ?? ""
            let domain = owner.address.host == Source.wall.host ? "wallhaven.cc" : "pixiv.net"
            let trusted = url?.scheme == "https" && (host == domain || host.hasSuffix("." + domain))
            decisionHandler(trusted ? .allow : .cancel)
            if !trusted { owner.failure("请使用站内登录方式") }
        }
    }
}

struct BookmarkSheet: View {
    let work: Work
    let completed: () -> Void
    @EnvironmentObject private var api: API
    @Environment(\.dismiss) private var dismiss
    @State private var started = false
    @State private var error = ""
    var body: some View {
        VStack(spacing: 20) {
            if error.isEmpty {
                ProgressView("正在收藏到 Pixiv…")
                Website(store: api.store, address: work.web, failure: { error = $0 }) { web in
                    guard !started else { return }
                    started = true
                    Task { await save(web) }
                }.frame(width: 1, height: 1).allowsHitTesting(false)
            } else {
                Text(error)
                Link("在原站收藏", destination: work.web)
            }
            Button("关闭") { dismiss() }
        }.padding().presentationDetents([.medium])
    }

    // Run the same-origin request inside the artwork page, like the Android WebView.
    private func save(_ web: WKWebView) async {
        guard web.url?.host == Source.pixiv.host, let account = api.accounts[.pixiv] else {
            error = AppError.expired.message
            return
        }
        do {
            let result = try await web.callAsyncJavaScript("""
                if (location.origin !== 'https://www.pixiv.net') return false;
                const me = await (await fetch('/ajax/user/self')).json();
                if (!me.userData || !me.token) return false;
                const user = me.userData.self || me.userData;
                if (String(user.id || user.userId) !== uid) return false;
                const response = await fetch('/ajax/illusts/bookmarks/add', {
                  method:'POST', headers:{'content-type':'application/json','x-csrf-token':me.token,'x-user-id':uid},
                  body:JSON.stringify({illust_id:artwork,restrict:0,comment:'',tags:[]})
                });
                return response.ok && (await response.json()).error === false;
                """, arguments: ["artwork":work.number,"uid":account.id], in: nil, contentWorld: .defaultClient)
            guard result as? Bool == true else { throw AppError("收藏失败，请检查登录状态") }
            api.bookmarkRevision += 1
            completed()
            dismiss()
        } catch {
            self.error = "收藏失败，请检查登录状态或在原站重试"
            Diagnostics.shared.write("Pixiv · 收藏失败", error: true)
        }
    }
}
