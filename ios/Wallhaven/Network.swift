import Foundation
import WebKit

@MainActor
final class Diagnostics: ObservableObject {
    static let shared = Diagnostics()
    struct Entry: Identifiable {
        let id = UUID()
        let text: String
        let error: Bool
    }
    @Published var entries = [Entry]()
    func write(_ text: String, error: Bool = false) {
        let time = Date().formatted(date: .omitted, time: .standard)
        entries.insert(Entry(text: "\(time)  \(text)", error: error), at: 0)
        if entries.count > 500 { entries.removeLast() }
    }
}

private final class SameOrigin: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse, newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        let original = task.originalRequest?.url
        let valid = request.url?.scheme == "https" && original?.host == request.url?.host && original?.port == request.url?.port
        completionHandler(valid ? request : nil)
    }
}

@MainActor
final class API: ObservableObject {
    static let desktop = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.5 Safari/605.1.15"
    private let session: URLSession
    let store: WKWebsiteDataStore
    @Published var accounts: [Source:Account] = [:]
    @Published var sessionNotice = ""
    @Published var bookmarkRevision = 0
    var canNSFW: Bool { !(accounts[.wall]?.apiKey.isEmpty ?? true) }
    var hasPixiv: Bool { accounts[.pixiv] != nil }
    var revisions: [Source:Int] = [:]

    init(store: WKWebsiteDataStore = .default(), configuration: URLSessionConfiguration = .ephemeral) {
        self.store = store
        configuration.httpCookieStorage = nil
        configuration.httpShouldSetCookies = false
        configuration.urlCache = nil
        configuration.timeoutIntervalForRequest = 30
        session = URLSession(configuration: configuration, delegate: SameOrigin(), delegateQueue: nil)
    }

    static func url(_ source: Source, _ path: String, _ parameters: [String:String]) throws -> URL {
        guard var parts = URLComponents(string: path, relativeTo: source.home)?.url?.absoluteURL,
              parts.host == source.host, parts.scheme == "https", parts.port == nil, parts.user == nil, parts.password == nil
        else { throw AppError("无效的请求地址") }
        if !parameters.isEmpty {
            var components = URLComponents(url: parts, resolvingAgainstBaseURL: true)!
            components.queryItems = parameters.sorted { $0.key < $1.key }.map { URLQueryItem(name: $0.key, value: $0.value) }
            components.percentEncodedQuery = components.percentEncodedQuery?.replacingOccurrences(of: "+", with: "%2B")
            guard let result = components.url else { throw AppError("参数格式错误") }
            parts = result
        }
        return parts
    }

    func request(_ source: Source, _ path: String, _ params: [String:String] = [:],
                 html: Bool = false, validating: Bool = false, csrf: String? = nil,
                 referer: String? = nil, form: [String:String]? = nil) async throws -> Data {
        let url = try Self.url(source, path, params)
        let revision = revisions[source, default: 0]
        var req = URLRequest(url: url)
        req.setValue(Self.desktop, forHTTPHeaderField: "User-Agent")
        req.setValue(html ? "text/html" : "application/json, text/plain, */*", forHTTPHeaderField: "Accept")
        req.setValue("zh-CN,zh;q=0.9,ja;q=0.8,en;q=0.7", forHTTPHeaderField: "Accept-Language")
        req.setValue(referer ?? source.home.absoluteString, forHTTPHeaderField: "Referer")
        if let token = csrf {
            req.setValue(token, forHTTPHeaderField: "X-CSRF-TOKEN")
            req.setValue("XMLHttpRequest", forHTTPHeaderField: "X-Requested-With")
        }
        if let form {
            req.httpMethod = "POST"
            req.setValue("application/x-www-form-urlencoded", forHTTPHeaderField: "Content-Type")
            req.httpBody = try Self.url(source, "/", form).query.map { Data($0.utf8) }
        }
        let webSession = (validating || accounts[source] != nil) && !path.hasPrefix("/api/v1/")
        if webSession {
            let cookies = await store.httpCookieStore.allCookies().filter { cookie in
                let domain = cookie.domain.trimmingCharacters(in: CharacterSet(charactersIn: "."))
                return (source.host == domain || (domain == "pixiv.net" && source == .pixiv))
                    && url.path.hasPrefix(cookie.path) && (cookie.expiresDate ?? .distantFuture) > Date()
            }
            for (name, value) in HTTPCookie.requestHeaderFields(with: cookies) { req.setValue(value, forHTTPHeaderField: name) }
        }
        // Never log URLs, search terms, cookie headers or server response bodies.
        let label = "\(source.rawValue) · \(req.httpMethod ?? "GET") \(url.pathComponents.prefix(2).last ?? "/")"
        do {
            try Task.checkCancellation()
            guard revision == revisions[source, default: 0] else { throw CancellationError() }
            let (data, response) = try await session.data(for: req)
            guard revision == revisions[source, default: 0] else { throw CancellationError() }
            guard let http = response as? HTTPURLResponse else { throw AppError("网络响应无效") }
            if http.statusCode == 401 || (http.url?.path.contains("/login") == true && webSession) {
                if webSession { expire(source) }
                throw AppError.expired
            }
            switch http.statusCode {
            case 200...299: break
            case 403: throw AppError("请求被拒绝，请检查账号权限或在官网完成验证")
            case 404: throw AppError("找不到内容，作品可能已删除或设为私密")
            case 429: throw AppError("请求太频繁，请稍后重试")
            default: throw AppError("服务器返回 HTTP \(http.statusCode)")
            }
            if webSession, let headers = http.allHeaderFields as? [String:String] {
                for cookie in HTTPCookie.cookies(withResponseHeaderFields: headers, for: url) {
                    guard revision == revisions[source, default: 0] else { throw CancellationError() }
                    await store.httpCookieStore.setCookie(cookie)
                }
            }
            Diagnostics.shared.write("\(label) · HTTP \(http.statusCode)")
            return data
        } catch {
            if !Task.isCancelled { Diagnostics.shared.write("\(label) · 请求失败 \((error as NSError).code)", error: true) }
            throw error
        }
    }

    func json(_ source: Source, _ path: String, _ params: [String:String] = [:], validating: Bool = false) async throws -> JSON {
        let data = try await request(source, path, params, validating: validating)
        guard let object = (try? JSONSerialization.jsonObject(with: data)) as? JSON else {
            Diagnostics.shared.write("\(source.rawValue) · 返回格式异常", error: true)
            throw AppError("服务未返回有效数据，请检查网络或网站验证")
        }
        if object.flag("error") {
            Diagnostics.shared.write("\(source.rawValue) · 接口拒绝请求", error: true)
            let message = object.string("message")
            if ["login", "ログイン", "登录"].contains(where: { message.lowercased().contains($0) }) {
                expire(source)
                throw AppError.expired
            }
            throw AppError(message.isEmpty ? "接口拒绝请求，请检查登录状态" : String(message.prefix(160)))
        }
        return object
    }

    func detail(_ source: Source, _ id: String) async throws -> Work {
        if source == .wall {
            var params = [String:String]()
            if let key = accounts[.wall]?.apiKey, !key.isEmpty { params["apikey"] = key }
            let result = try await json(.wall, "/api/v1/w/\(id)", params)
            if let item = Work(wall: result.obj("data")), item.number == id { return item }
        } else {
            let result = try await json(.pixiv, "/ajax/illust/\(id)", ["lang":"zh"])
            if let item = Work(pixiv: result.obj("body")), item.number == id, !item.masked,
               !item.restricted || hasPixiv { return item }
        }
        throw AppError("暂时无法查看作品，请检查账号权限")
    }

    func pictures(_ item: Work) async throws -> [Picture] {
        guard item.source == .pixiv, item.count > 1 else { return [item.picture] }
        let json = try await json(.pixiv, "/ajax/illust/\(item.number)/pages", ["lang":"zh"])
        let pages = json.rows("body").map { Picture($0.obj("urls")) }
        guard pages.count == item.count, !pages.contains(where: { $0.original.isEmpty }) else {
            throw AppError("未取得完整分页，请重试")
        }
        return pages
    }
}
