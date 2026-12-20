import Foundation

enum Source: String, Codable, CaseIterable, Identifiable {
    case wall = "Wallhaven", pixiv = "Pixiv"
    var id: String { rawValue }
    var host: String { self == .wall ? "wallhaven.cc" : "www.pixiv.net" }
    var home: URL { URL(string: "https://" + host + "/")! }
    var login: URL {
        URL(string: self == .wall ? "login" : "login.php?ref=wwwtop_accounts_index&lang=zh", relativeTo: home)!.absoluteURL
    }
}

struct AppError: LocalizedError {
    let message: String
    var errorDescription: String? { message }
    init(_ message: String) { self.message = message }
    static let expired = AppError("登录已失效，请重新登录")
}

// Pixiv sometimes sends the same field as a number in one feed and a string in another.
typealias JSON = [String: Any]
extension Dictionary where Key == String, Value == Any {
    func string(_ keys: String...) -> String {
        for key in keys {
            if let s = self[key] as? String, !s.isEmpty { return s }
            if let n = self[key] as? NSNumber { return n.stringValue }
        }
        return ""
    }
    func int(_ key: String) -> Int { Int(string(key)) ?? 0 }
    func flag(_ key: String) -> Bool { ["1", "true"].contains(string(key).lowercased()) }
    func obj(_ key: String) -> JSON { self[key] as? JSON ?? [:] }
    func rows(_ key: String) -> [JSON] { self[key] as? [JSON] ?? [] }
    func strings(_ key: String) -> [String] { self[key] as? [String] ?? [] }
}

extension String {
    var clean: String { trimmingCharacters(in: .whitespacesAndNewlines) }
    func captures(_ pattern: String) -> [String] {
        guard let regex = try? NSRegularExpression(pattern: pattern, options: [.caseInsensitive]) else { return [] }
        return regex.matches(in: self, range: NSRange(startIndex..., in: self)).compactMap {
            guard $0.numberOfRanges > 1, let range = Range($0.range(at: 1), in: self) else { return nil }
            return String(self[range])
        }
    }
    func pixivID(_ path: String) throws -> String {
        if let id = clean.captures("^(?:.*/\(path)/)?([0-9]+)(?:[/?#].*)?$").first { return id }
        throw AppError("请输入有效的 Pixiv ID 或对应的网页链接")
    }
}

struct Picture: Codable, Hashable {
    var preview: String
    var original: String
    init(_ preview: String, _ original: String) {
        self.preview = preview.isEmpty ? original : preview
        self.original = original
    }
    init(_ urls: JSON) {
        self.init(urls.string("regular", "small"), urls.string("original"))
    }
}

struct Work: Codable, Identifiable, Hashable {
    let source: Source
    let number: String
    var id: String { "\(source.rawValue):\(number)" }
    var web: URL { source.home.appendingPathComponent(source == .wall ? "w/\(number)" : "artworks/\(number)") }
    var width = 0, height = 0, views = 0, stars = 0, bytes = 0
    var rank = 0, count = 1
    var title = "", author = "", authorID = "", created = "", category = "", grade = ""
    var colors = [String](), tags = [String]()
    var thumb = ""
    var picture = Picture("", "")
    var bookmarked = false, masked = false, ai = false
    var restricted: Bool { masked || !["sfw", "全年龄"].contains(grade) }
    var resolution: String { width > 0 ? "\(width) × \(height)" : "未知分辨率" }
    var label: String { title.isEmpty ? resolution : title }
    var ratio: Double { width > 0 && height > 0 ? Double(width) / Double(height) : 0.75 }

    init?(wall json: JSON) {
        guard let n = json.string("id").captures("^([a-z0-9]{6})$").first else { return nil }
        source = .wall // Wallhaven's "source" field is a third-party attribution URL.
        number = n
        width = json.int("dimension_x")
        height = json.int("dimension_y")
        bytes = json.int("file_size")
        views = json.int("views")
        stars = json.int("favorites")
        created = json.string("created_at")
        author = json.obj("uploader").string("username")
        category = ["general":"综合", "anime":"动漫", "people":"人物"][json.string("category")] ?? json.string("category")
        grade = json.string("purity")
        colors = json.strings("colors")
        tags = json.rows("tags").map { $0.string("name") }.filter { !$0.isEmpty }
        let thumbs = json.obj("thumbs")
        thumb = thumbs.string("large", "original", "small")
        picture = Picture(thumbs.string("original", "large", "small"), json.string("path"))
    }

    init?(pixiv json: JSON) {
        guard let n = json.string("illust_id", "illustId", "id").captures("^([0-9]+)$").first else { return nil }
        source = .pixiv
        number = n
        title = json.string("illustTitle", "title")
        author = json.string("userName", "user_name")
        authorID = json.string("userId", "user_id")
        width = json.int("width")
        height = json.int("height")
        views = max(json.int("viewCount"), json.int("view_count"))
        stars = json.int("bookmarkCount")
        rank = json.int("rank")
        count = max(1, json.int("pageCount"), json.int("illust_page_count"))
        category = [1:"漫画", 2:"动图"][max(json.int("illustType"), json.int("illust_type"))] ?? "插画"
        ai = json.int("aiType") == 2
        created = json.string("createDate").replacingOccurrences(of: "T", with: " ")
        if json.int("illust_upload_timestamp") > 0 {
            created = Date(timeIntervalSince1970: Double(json.int("illust_upload_timestamp"))).formatted()
        }
        masked = json.flag("is_masked") || json.flag("isMasked")
        let age = max(json.int("xRestrict"), json.obj("illust_content_type").int("sexual"))
        grade = age >= 2 ? "R-18G" : ((age > 0 || masked) ? "R-18" : "全年龄")
        bookmarked = json["bookmarkData"] is JSON
        tags = json.strings("tags") + json.obj("tags").rows("tags").map { $0.string("tag") }.filter { !$0.isEmpty }
        let urls = json.obj("urls")
        thumb = json.string("url")
        if thumb.isEmpty { thumb = urls.string("small", "thumb", "regular") }
        picture = Picture(urls)
        if picture.preview.isEmpty {
            picture.preview = thumb
                .replacingOccurrences(of: #"^https://i\.pximg\.net/c/[^/]+/"#, with: "https://i.pximg.net/", options: .regularExpression)
                .replacingOccurrences(of: "/custom-thumb/", with: "/img-master/")
                .replacingOccurrences(of: #"_(custom|square)\d+\."#, with: "_master1200.", options: .regularExpression)
        }
    }
}

struct WallFilter: Equatable {
    static let portrait = "9x16,10x16,9x18,9x19,9x20,9x21,9x22,9x24,3x4,2x3,3x5,7x10"
    static let landscape = "16x9,16x10,21x9,32x9,4x3,3x2,2x1"
    var include = "", exclude = "", sorting = "date_added", order = "desc", period = "1M"
    var orientation = "device", resolution = "", width = "", height = ""
    var categories: Set<String> = ["综合", "动漫", "人物"]
    var ratings: Set<String> = ["SFW"]
    var ratios = Set<String>(), colors = Set<String>(), tags = Set<String>()
    var megabytes = 0, days = 0

    func parameters(word: String, aspect: Double, hasKey: Bool) -> [String:String] {
        func words(_ text: String) -> [String] {
            text.split { $0.isWhitespace || $0 == "," || $0 == "，" }.map(String.init)
        }
        let required = (tags.sorted() + words(include)).map { "+" + $0 }
        let unwanted = words(exclude).map { "-" + $0 }
        let query = (required + unwanted + [word.clean]).joined(separator: " ").clean
        var levels = ratings
        if !hasKey { levels.remove("NSFW") }
        func bits(_ list: [String], _ set: Set<String>, _ fallback: String) -> String {
            let mask = list.map { set.contains($0) ? "1" : "0" }.joined()
            return mask == "000" ? fallback : mask
        }
        let orientations = ["device": aspect < 1 ? Self.portrait : Self.landscape,
                            "portrait": Self.portrait, "landscape": Self.landscape, "square": "1x1"]
        let custom = (Int(width) ?? 0) > 0 && (Int(height) ?? 0) > 0
        return ["q": query, "sorting":sorting, "order":order, "topRange":sorting == "toplist" ? period : "",
                "categories":bits(["综合","动漫","人物"], categories, "111"),
                "purity":bits(["SFW","Sketchy","NSFW"], levels, "100"),
                "atleast":custom ? "\(width)x\(height)" : resolution,
                "ratios":orientations[orientation] ?? ratios.sorted().joined(separator: ","),
                "colors":colors.sorted().joined(separator: ",")].filter { !$0.value.isEmpty }
    }

    func apply(_ works: [Work], now: Date = Date()) -> [Work] {
        let formatter = DateFormatter()
        formatter.locale = Locale(identifier: "en_US_POSIX")
        formatter.timeZone = TimeZone(secondsFromGMT: 0)
        formatter.dateFormat = "yyyy-MM-dd HH:mm:ss"
        return works.filter { work in
            if work.bytes < megabytes * 1048576 { return false }
            if days > 0, let date = formatter.date(from: work.created) {
                return now.timeIntervalSince(date) <= Double(days) * 86400
            }
            return true
        }
    }
}

struct Query: Equatable {
    var source: Source
    var rank: String = ""
    var word = ""
    var wall = WallFilter()
    var mode = "keyword", category = "all", order = "date_d"
    var adult = false, match = true
    var aspect: Double = 0.5
    var similar: Work?
    var account = ""
}

struct Page {
    var items: [Work]
    var more = false
    var total = 0
    var seed = ""
    var related: [(String,String)] = []
    var caption = ""
    var authorWorks: [(String,String)] = []
    var similarFilter: WallFilter?
}

struct Account: Equatable {
    var id: String
    var name: String
    var summary = ""
    var apiKey = ""
}
