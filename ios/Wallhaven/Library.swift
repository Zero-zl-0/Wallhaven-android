import SwiftUI

struct CollectionData: Codable {
    var favorites = [Work]()
    var history = [Work]()
    var searches = [Source:[String]]()

    mutating func remember(_ work: Work) {
        history.removeAll { $0.id == work.id }
        history.insert(work, at: 0)
        if history.count > 200 { history.removeLast(history.count - 200) }
        if let index = favorites.firstIndex(where: { $0.id == work.id }) { favorites[index] = work }
    }

    mutating func record(_ word: String, _ source: Source) {
        if word.clean.isEmpty { return }
        let others = searches[source, default: []].filter { $0.caseInsensitiveCompare(word.clean) != .orderedSame }
        searches[source] = [word.clean] + others.prefix(11)
    }

    func tags(hide: Bool) -> [(String,Int)] {
        var counts = [String:Int]()
        for work in favorites where work.source == .wall && (!hide || !work.restricted) {
            for name in Set(work.tags) { counts[name, default: 0] += 1 }
        }
        return Array(counts.map { ($0.key, $0.value) }.sorted { lhs, rhs in
            if lhs.1 == rhs.1 { return lhs.0 < rhs.0 }
            return lhs.1 > rhs.1
        }.prefix(10))
    }
}

enum Route: Hashable {
    case detail(Work), similar(Work), history, downloads, logs
}

struct SearchJump: Equatable {
    let id = UUID()
    let source: Source
    let term: String
    var mode = "keyword"
}

@MainActor
final class Library: ObservableObject {
    static var directory: URL { URL.applicationSupportDirectory.appendingPathComponent("Library", isDirectory: true) }
    private let file = Library.directory.appendingPathComponent("works.json")
    @Published var data = CollectionData() { didSet { save() } }
    @Published var tab = 0
    @Published var paths = Array(repeating: [Route](), count: 4)
    @Published var jump: SearchJump?
    @Published var login: Source?
    @Published var warning = ""
    private var refreshing = false
    private var canSave = true

    init() {
        do {
            try FileManager.default.createDirectory(at: Self.directory, withIntermediateDirectories: true)
            if FileManager.default.fileExists(atPath: file.path) {
                data = try JSONDecoder().decode(CollectionData.self, from: Data(contentsOf: file))
            }
        } catch {
            canSave = false
            warning = "本地资料读取失败，已暂停覆盖原文件。请重启后重试。"
        }
    }

    private func save() {
        guard canSave else { return }
        do { try JSONEncoder().encode(data).write(to: file, options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }
        catch { warning = "本地资料保存失败，请检查剩余空间" }
    }

    func open(_ route: Route) { paths[tab].append(route) }
    func search(_ source: Source, _ term: String, mode: String = "keyword") {
        paths[tab] = []
        paths[1] = []
        UserDefaults.standard.set(source.id, forKey: "source")
        jump = SearchJump(source: source, term: term, mode: mode)
        tab = 1
    }
    func liked(_ work: Work) -> Bool { data.favorites.contains { $0.id == work.id } }
    func like(_ work: Work) {
        if liked(work) { data.favorites.removeAll { $0.id == work.id } }
        else { data.favorites.insert(work, at: 0) }
    }
    func fillTags(_ api: API) async {
        guard !refreshing else { return }
        refreshing = true
        defer { refreshing = false }
        for work in data.favorites where work.source == .wall && work.tags.isEmpty {
            if Task.isCancelled { return }
            if let full = try? await api.detail(.wall, work.number),
               let index = data.favorites.firstIndex(where: { $0.id == work.id }) {
                data.favorites[index] = full
            }
            try? await Task.sleep(for: .seconds(1))
        }
    }
}

enum Removal: Identifiable {
    case one(Work), favorites, history
    var id: String {
        switch self {
        case .one(let work): return work.id
        case .favorites: return "favorites"
        case .history: return "history"
        }
    }
    var steps: Int {
        switch self {
        case .one: return 2
        case .favorites: return 3
        case .history: return 1
        }
    }
    var title: String {
        switch self {
        case .one: return "取消本地收藏"
        case .favorites: return "清空全部本地收藏"
        case .history: return "清空浏览历史"
        }
    }
}

struct RemovalView: View {
    let action: Removal
    @EnvironmentObject private var library: Library
    @Environment(\.dismiss) private var dismiss
    @State private var step = 1
    var body: some View {
        VStack(spacing: 18) {
            Text(action.title).font(.title3.bold())
            if case .one(let work) = action { Text(work.label).lineLimit(2) }
            if case .favorites = action { Text("共 \(library.data.favorites.count) 张，包括隐藏的作品") }
            Text(step == 1 ? "只影响这台设备，账号里的收藏和相册不受影响。" :
                    (step == action.steps ? "最后确认，删除后无法恢复。" : "此操作无法撤销，确定继续吗？"))
                .font(.subheadline).foregroundStyle(.secondary)
            HStack(spacing: 24) {
                Button("取消") { dismiss() }
                Button(role: .destructive) {
                    guard step == action.steps else { step += 1; return }
                    switch action {
                    case .one(let work): library.data.favorites.removeAll { $0.id == work.id }
                    case .favorites: library.data.favorites = []
                    case .history: library.data.history = []
                    }
                    dismiss()
                } label: {
                    Text(step == action.steps ? "确认删除" : "继续（\(step)/\(action.steps)）")
                }.buttonStyle(.borderedProminent)
            }
        }.padding().presentationDetents([.height(310)])
    }
}
