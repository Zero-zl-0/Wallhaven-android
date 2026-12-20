import XCTest
import SwiftUI
import WebKit
@testable import Wallhaven

private final class FixtureProtocol: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool { true }
    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }
    override func stopLoading() {}
    override func startLoading() {
        let url = request.url!
        let body: String
        let query = URLComponents(url: url, resolvingAgainstBaseURL: false)?.queryItems ?? []
        func value(_ name: String) -> String? { query.first { $0.name == name }?.value }
        switch url.path {
        case "/api/v1/search" where value("page") == "2" && value("seed") == "abc":
            body = #"{"data":[{"id":"abcd00","purity":"sfw"}],"meta":{"last_page":2}}"#
        case "/api/v1/search" where value("page") == "1":
            body = #"{"data":[{"id":"abcd01","purity":"sfw"},{"id":"abcd02","purity":"nsfw"}],"meta":{"last_page":2,"seed":"abc"}}"#
        case "/ranking.php" where value("mode") == "original" && value("content") == "all":
            body = #"{"contents":[{"illust_id":"71","rank":1},{"illust_id":"72","is_masked":true}],"rank_total":300}"#
        case "/ajax/illust/71":
            body = #"{"body":{"illustId":71,"title":"Sea","pageCount":2,"tags":{"tags":[{"tag":"sky"}]}}}"#
        case "/ajax/illust/71/pages":
            body = #"{"body":[{"urls":{"original":"https://i.pximg.net/1.jpg"}},{"urls":{"original":"https://i.pximg.net/2.png"}}]}"#
        case "/ajax/user/self":
            body = #"{"userData":{"self":{"id":45,"name":"test"}}}"#
        case "/ajax/user/extra":
            body = #"{"body":{"following":5,"followers":2}}"#
        case "/ajax/user/45/illusts/bookmarks" where value("offset") == "48":
            body = #"{"body":{"works":[{"id":"71"}],"total":49}}"#
        case "/":
            body = #"<a href="/user/test"></a><a href="/auth/logout">Logout</a>"#
        case "/settings/account":
            body = #"<input value="0123456789abcdef0123456789abcdef" readonly="readonly">"#
        case "/favorites":
            body = #"<a href="/auth/logout"></a><a href="/w/abc123"></a><a href="/w/abc123"></a>"#
        default:
            client?.urlProtocol(self, didFailWithError: URLError(.badURL))
            return
        }
        let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: nil, headerFields: nil)!
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: Data(body.utf8))
        client?.urlProtocolDidFinishLoading(self)
    }
}

final class ServiceTests: XCTestCase {
    @MainActor private func makeAPI() -> API {
        let config = URLSessionConfiguration.ephemeral
        config.protocolClasses = [FixtureProtocol.self]
        return API(store: .nonPersistent(), configuration: config)
    }

    @MainActor func testWallPages() async throws {
        let api = makeAPI()
        let query = Query(source: .wall, rank: "random")
        let page = try await api.load(query, page: 1, previous: nil)
        XCTAssertEqual(page.items.map(\.number), ["abcd01"])
        XCTAssertTrue(page.more)
        let second = try await api.load(query, page: 2, previous: page)
        XCTAssertEqual(second.items.map(\.number), ["abcd00"])
        XCTAssertFalse(second.more)
    }

    @MainActor func testRankExcludesMaskedWorksAndReadsRealOriginals() async throws {
        let api = makeAPI()
        let page = try await api.load(Query(source: .pixiv, rank: "original"), page: 1, previous: nil)
        XCTAssertEqual(page.items.map(\.number), ["71"])
        XCTAssertTrue(page.more)
        let detail = try await api.detail(.pixiv, "71")
        XCTAssertEqual(detail.tags, ["sky"])
        let images = try await api.pictures(detail)
        XCTAssertEqual(images.map(\.original), ["https://i.pximg.net/1.jpg","https://i.pximg.net/2.png"])
    }

    @MainActor func testAccountsAndCloudPaging() async throws {
        let api = makeAPI()
        defer { api.expire(.wall); api.expire(.pixiv) }
        try await api.validate(.wall)
        XCTAssertTrue(api.canNSFW)
        let ids = try await api.cloudIDs { _ in }
        XCTAssertEqual(ids, ["abc123"])
        try await api.validate(.pixiv)
        XCTAssertEqual(api.accounts[.pixiv]?.name, "test")
        let page = try await api.load(Query(source: .pixiv, rank: "bookmarks"), page: 2, previous: nil)
        XCTAssertEqual(page.items.map(\.number), ["71"])
        XCTAssertFalse(page.more)
        await api.logout(.pixiv)
        XCTAssertFalse(api.hasPixiv)
        XCTAssertTrue(api.canNSFW)
    }

    @MainActor func testMainScreensRender() async throws {
        let api = makeAPI()
        let library = Library()
        let downloads = Downloads()
        let screens = [AnyView(Browser(search: false)), AnyView(Browser(search: true)), AnyView(FavoritesView()),
                       AnyView(SettingsView()), AnyView(DownloadsView()), AnyView(HistoryView()),
                       AnyView(FilterView(draft: WallFilter(), allowed: false, apply: { _ in }))]
        for screen in screens {
            let host = UIHostingController(rootView: NavigationStack { screen }
                .environmentObject(api).environmentObject(library).environmentObject(downloads))
            host.view.frame = CGRect(x: 0, y: 0, width: 390, height: 844)
            host.view.layoutIfNeeded()
            XCTAssertGreaterThan(host.view.subviews.count, 0)
        }
    }
}
