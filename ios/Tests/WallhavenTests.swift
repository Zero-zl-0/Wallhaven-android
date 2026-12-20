import XCTest
import WebKit
@testable import Wallhaven

final class WallhavenTests: XCTestCase {
    func testSourcesAndStorage() throws {
        let wall = try XCTUnwrap(Work(wall: ["id":"123456", "source":"https://external.example/", "purity":"sfw",
                                              "tags":[["name":"blue"]]]))
        let pixiv = try XCTUnwrap(Work(pixiv: ["id":123456, "pageCount":"3", "title":"鱼"]))
        XCTAssertEqual(wall.source, .wall)
        XCTAssertEqual(pixiv.count, 3)
        XCTAssertNotEqual(wall.id, pixiv.id)
        XCTAssertNotEqual(SavedPhoto.key(pixiv, 0), SavedPhoto.key(pixiv, 1))
        var state = CollectionData()
        state.favorites = [wall, pixiv]
        XCTAssertEqual(state.tags(hide: true).first?.0, "blue")
        for id in 0...201 { state.remember(try XCTUnwrap(Work(pixiv: ["id":id]))) }
        state.remember(pixiv)
        state.remember(pixiv)
        XCTAssertEqual(state.history.count, 200)
        XCTAssertEqual(state.history.filter { $0.id == pixiv.id }.count, 1)
        for id in 0...20 { state.record(String(id), .wall) }
        state.record("cat", .pixiv)
        state.record("Cat", .pixiv)
        let copy = try JSONDecoder().decode(CollectionData.self, from: JSONEncoder().encode(state))
        XCTAssertEqual(copy.searches[.wall]?.count, 12)
        XCTAssertEqual(copy.searches[.pixiv], ["Cat"])
        XCTAssertEqual(copy.favorites.count, 2)
    }

    @MainActor func testFilters() async throws {
        var filter = WallFilter()
        filter.ratings = ["NSFW"]
        filter.tags = ["blue"]
        filter.exclude = "night，red"
        filter.categories = ["动漫"]
        filter.width = "720"
        filter.height = "1280"
        let params = filter.parameters(word: "海", aspect: 0.5, hasKey: false)
        XCTAssertEqual(params["purity"], "100")
        XCTAssertEqual(params["categories"], "010")
        XCTAssertEqual(params["q"], "+blue -night -red 海")
        XCTAssertEqual(params["atleast"], "720x1280")
        XCTAssertEqual(params["ratios"], WallFilter.portrait)
        XCTAssertEqual(filter.parameters(word: "", aspect: 2, hasKey: true)["purity"], "001")
        let url = try API.url(.wall, "/api/v1/search", params)
        XCTAssertTrue(url.absoluteString.contains("%2Bblue"))
        XCTAssertThrowsError(try API.url(.wall, "https://other.example/", [:]))
        filter.megabytes = 2
        let work = try XCTUnwrap(Work(wall: ["id":"123abc", "file_size":1048576]))
        XCTAssertTrue(filter.apply([work]).isEmpty)
    }

    func testPixiv() throws {
        let image = "https://i.pximg.net/c/250x250_80_a2/custom-thumb/img/1_p0_custom1200.jpg"
        let work = try XCTUnwrap(Work(pixiv: ["illust_id":"123", "is_masked":true, "illust_page_count":"2", "url":image]))
        XCTAssertTrue(work.restricted)
        XCTAssertEqual(work.picture.preview, "https://i.pximg.net/img-master/img/1_p0_master1200.jpg")
        XCTAssertEqual(try Images.request(image).value(forHTTPHeaderField: "Referer"), "https://www.pixiv.net/")
        XCTAssertThrowsError(try Images.request("https://pximg.net.example.com/abc"))
        XCTAssertEqual(try "https://www.pixiv.net/users/123?ref=a".pixivID("users"), "123")
        XCTAssertThrowsError(try "https://www.pixiv.net/users/123".pixivID("artworks"))
    }

    func testUpdateIgnoresAndroidAndPrereleases() {
        let url = Release.repository + "/releases/download/ios-v2.10.0/app.ipa"
        let release: JSON = ["tag_name":"ios-v2.10.0", "assets":[["browser_download_url":url]]]
        var preview = release
        preview["prerelease"] = true
        XCTAssertNil(Release.newer([preview, ["tag_name":"v3.0.0"]], than:"2.3.0"))
        XCTAssertEqual(Release.newer([release], than: "2.9.9")?.link.absoluteString, url)
        XCTAssertNil(Release.newer([release], than:"2.10.0"))
    }
}
