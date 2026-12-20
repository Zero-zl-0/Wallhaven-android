import Combine
import Foundation

extension API {
    func load(_ query: Query, page: Int, previous: Page?) async throws -> Page {
        if let work = query.similar {
            var filter = WallFilter()
            filter.orientation = "any"
            filter.sorting = "relevance"
            if work.restricted { filter.ratings.insert("Sketchy") }
            if work.grade == "nsfw" && canNSFW { filter.ratings.insert("NSFW") }
            var result = Page(items: [], caption: "这张图没有标签")
            for limit in [4, 3, 1] where work.tags.count >= min(limit, 3) || (limit == 3 && work.tags.count == 2) {
                filter.tags = Set(work.tags.prefix(limit))
                filter.colors = []
                if limit == 4, let color = work.colors.first {
                    filter.colors.insert(color.replacingOccurrences(of: "#", with: ""))
                }
                let selected = previous?.similarFilter ?? filter
                result = try await wallPage(selected, "", query.aspect, page, nil)
                result.items.removeAll { $0.id == work.id }
                result.caption = selected.tags.sorted().joined(separator: " · ") + (selected.colors.isEmpty ? "" : " · 主色")
                result.similarFilter = selected
                if page > 1 || result.total >= 12 { break }
            }
            return result
        }
        if query.source == .wall {
            var filter = query.wall
            if !query.rank.isEmpty {
                filter.sorting = query.rank
                filter.orientation = query.match ? "device" : "any"
            }
            var result = try await wallPage(filter, query.word, query.aspect, page, previous?.seed)
            if query.match && !query.rank.isEmpty {
                result.items.sort { abs($0.ratio - query.aspect) < abs($1.ratio - query.aspect) }
            }
            return result
        }
        return try await pixivPage(query, page, previous)
    }

    private func wallPage(_ filter: WallFilter, _ word: String, _ aspect: Double, _ page: Int, _ seed: String?) async throws -> Page {
        var params = filter.parameters(word: word, aspect: aspect, hasKey: canNSFW)
        params["page"] = String(page)
        if filter.sorting == "random", let seed, !seed.isEmpty { params["seed"] = seed }
        if filter.ratings.contains("NSFW"), canNSFW { params["apikey"] = accounts[.wall]?.apiKey }
        let response = try await json(.wall, "/api/v1/search", params)
        let meta = response.obj("meta")
        guard response["data"] is [JSON] else { throw AppError("无法读取壁纸列表") }
        let works = response.rows("data").compactMap(Work.init(wall:)).filter {
            $0.grade != "nsfw" || (filter.ratings.contains("NSFW") && canNSFW)
        }
        return Page(items: filter.apply(works), more: page < meta.int("last_page"), total: meta.int("total"), seed: meta.string("seed"))
    }

    private func pixivPage(_ query: Query, _ page: Int, _ previous: Page?) async throws -> Page {
        let rank = query.rank
        let adult = hasPixiv && (rank.isEmpty ? query.adult : rank.hasSuffix("_r18"))
        func parse(_ rows: [JSON]) -> [Work] {
            rows.compactMap(Work.init(pixiv:)).filter { !$0.masked && (adult || !$0.restricted) }
        }
        let p = String(page)
        if rank == "bookmarks" {
            guard let user = accounts[.pixiv]?.id else { throw AppError.expired }
            let result = try await json(.pixiv, "/ajax/user/\(user)/illusts/bookmarks", [
                "tag":"", "offset":String((page-1)*48), "limit":"48", "rest":"show", "lang":"zh"])
            let body = result.obj("body")
            let items = body.rows("works").compactMap(Work.init(pixiv:)).filter { !$0.masked }
            return Page(items: items, more: page * 48 < body.int("total"), total: body.int("total"))
        }
        if rank == "following" {
            guard hasPixiv else { throw AppError.expired }
            let root = try await json(.pixiv, "/ajax/follow_latest/illust", ["mode":"all", "p":p, "lang":"zh"])
            let body = root.obj("body")
            let rows = body.obj("thumbnails").rows("illust")
            return Page(items: parse(rows), more: !rows.isEmpty && !body.obj("page").flag("isLastPage"))
        }
        if !rank.isEmpty {
            guard !rank.hasSuffix("_r18") || adult else { throw AppError.expired }
            let root = try await json(.pixiv, "/ranking.php", [
                "mode":rank, "content":rank == "original" ? "all" : "illust", "format":"json", "p":p, "lang":"zh"])
            guard root["contents"] is [JSON] else { throw AppError("排行榜返回格式异常") }
            return Page(items: parse(root.rows("contents")), more: page * 50 < root.int("rank_total"), total: root.int("rank_total"))
        }
        let word = query.word.clean
        guard !word.isEmpty else { return Page(items: []) }
        if query.mode == "artwork" {
            let item = try await detail(.pixiv, word.pixivID("artworks"))
            return Page(items: adult || !item.restricted ? [item] : [])
        }
        if query.mode == "author" {
            let author = try word.pixivID("users")
            return try await authorPage(author, query.category, page, previous, adult)
        }
        let (endpoint, type, key): (String,String,String)
        switch query.category {
        case "illust": (endpoint, type, key) = ("illustrations", "illust_and_ugoira", "illust")
        case "manga": (endpoint, type, key) = ("manga", "manga", "manga")
        default: (endpoint, type, key) = ("artworks", "all", "illustManga")
        }
        guard let encoded = word.addingPercentEncoding(withAllowedCharacters: .alphanumerics),
              ![".", ".."].contains(word) else { throw AppError("请输入有效的标签") }
        let root = try await json(.pixiv, "/ajax/search/\(endpoint)/\(encoded)", [
            "word":word, "order":query.order, "mode":adult ? "r18" : "all", "p":p,
            "s_mode":"s_tag_full", "type":type, "lang":"zh"])
        let body = root.obj("body")
        let result = body.obj(key)
        let translations = body.obj("tagTranslation")
        let tags = body.strings("relatedTags").prefix(14).map { tag -> (String,String) in
            let zh = translations.obj(tag).string("zh")
            return (tag, zh.isEmpty ? tag : zh)
        }
        return Page(items: parse(result.rows("data")), more: page < result.int("lastPage"),
                    total: result.int("total"), related: tags)
    }

    private func authorPage(_ id: String, _ category: String, _ page: Int, _ previous: Page?, _ adult: Bool) async throws -> Page {
        var ids = previous?.authorWorks ?? []
        var caption = previous?.caption ?? ""
        if page == 1 {
            let profile = try await json(.pixiv, "/ajax/user/\(id)", ["full":"1", "lang":"zh"]).obj("body")
            let fans = max(profile.int("follower"), profile.int("followers"))
            caption = "\(profile.string("name")) · ID \(id) · 关注 \(profile.int("following")) · 粉丝 \(fans)"
            let data = try await json(.pixiv, "/ajax/user/\(id)/profile/all", ["lang":"zh"]).obj("body")
            for kind in ["illust", "manga"] where category == "all" || kind == category {
                let keys = data.obj(kind == "illust" ? "illusts" : "manga").keys
                ids += keys.filter { Int($0) != nil }.map { (kind, $0) }
            }
            ids.sort { (Int($0.1) ?? 0) > (Int($1.1) ?? 0) }
        }
        let slice = ids.dropFirst((page - 1) * 30).prefix(30)
        var works = [String:Work]()
        for (kind, group) in Dictionary(grouping: slice, by: { $0.0 }) {
            let params = group.map { "ids%5B%5D=\($0.1)" }.joined(separator: "&")
            let path = "/ajax/user/\(id)/profile/illusts?work_category=\(kind)&is_first_page=\(page == 1 ? 1 : 0)&lang=zh&\(params)"
            let raw = try await json(.pixiv, path).obj("body").obj("works")
            for (number, value) in raw {
                guard var body = value as? JSON else { continue }
                body["id"] = number
                if let item = Work(pixiv: body), !item.masked, adult || !item.restricted { works[number] = item }
            }
        }
        return Page(items: slice.compactMap { works[$0.1] }, more: page * 30 < ids.count, total: ids.count, caption: caption, authorWorks: ids)
    }
}

@MainActor
final class Feed: ObservableObject {
    @Published var items = [Work]()
    @Published var busy = false
    @Published var failure = ""
    @Published var last: Page?
    @Published var number = 0
    private var generation = UUID()
    private var query: Query?
    private var job: Task<Void,Never>?
    var more: Bool { last?.more == true }

    func start(_ query: Query, _ api: API, refresh: Bool = false) {
        if self.query == query && !refresh { return }
        job?.cancel()
        generation = UUID()
        self.query = query
        items = []
        last = nil
        number = 0
        busy = false
        next(api)
    }

    func next(_ api: API) {
        guard !busy, let query, number == 0 || more else { return }
        let token = generation
        let page = number + 1
        busy = true
        failure = ""
        job = Task {
            defer { if token == generation { busy = false } }
            do {
                let result = try await api.load(query, page: page, previous: last)
                guard token == generation else { return }
                var known = Set(items.map(\.id))
                items += result.items.filter { known.insert($0.id).inserted }
                last = result
                number = page
            } catch {
                if token == generation { failure = error.localizedDescription }
            }
        }
    }
}
