import SwiftUI

@main
struct WallhavenApp: App {
    @StateObject private var library = Library()
    @StateObject private var api = API()
    @StateObject private var downloads = Downloads()
    @AppStorage("theme") private var theme = "system"
    @Environment(\.scenePhase) private var phase

    var body: some Scene {
        WindowGroup {
            Group {
                if ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] == nil {
                    content
                } else { Color.clear }
            }
            .environmentObject(library)
            .environmentObject(api)
            .environmentObject(downloads)
            .preferredColorScheme(theme == "system" ? nil : theme == "dark" ? .dark : .light)
        }
    }

    private var content: some View {
        TabView(selection: $library.tab) {
            stack(0) { Browser(search: false) }.tabItem { Label("榜单", systemImage: "flame.fill") }.tag(0)
            stack(1) { Browser(search: true) }.tabItem { Label("搜索", systemImage: "magnifyingglass") }.tag(1)
            stack(2) { FavoritesView() }.tabItem { Label("收藏", systemImage: "heart.fill") }.tag(2)
            stack(3) { SettingsView() }.tabItem { Label("设置", systemImage: "gearshape.fill") }.tag(3)
        }
        .task { await api.restore() }
        .onChange(of: phase, initial: true) { _, value in if value == .active { downloads.reconcile() } }
        .sheet(item: $library.login) { source in LoginView(source: source) }
        .alert("提示", isPresented: Binding(get: {
            !library.warning.isEmpty || !downloads.message.isEmpty || !api.sessionNotice.isEmpty
        }, set: { _ in
            library.warning = ""; downloads.message = ""; api.sessionNotice = ""
        })) {
            Button("知道了", role: .cancel) {}
        } message: { Text([library.warning, downloads.message, api.sessionNotice].filter { !$0.isEmpty }.joined(separator: "\n")) }
    }

    private func stack<Content: View>(_ index: Int, @ViewBuilder root: () -> Content) -> some View {
        NavigationStack(path: $library.paths[index]) {
            root()
                .navigationDestination(for: Route.self) { route in
                    switch route {
                    case .detail(let work): DetailView(seed: work)
                    case .similar(let work): SimilarView(work: work)
                    case .history: HistoryView()
                    case .downloads: DownloadsView()
                    case .logs: LogView()
                    }
                }
        }
    }
}

struct Chip: View {
    let title: String
    var active = false
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            Text(title).font(.subheadline.weight(.medium)).lineLimit(1)
                .padding(.horizontal, 14).frame(minHeight: 35)
                .foregroundStyle(active ? Color.white : Color.primary)
                .background(active ? Color.accentColor : Color.secondary.opacity(0.11), in: Capsule())
        }.buttonStyle(.plain).accessibilityAddTraits(active ? .isSelected : [])
    }
}

struct Ribbon<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        ScrollView(.horizontal) { HStack(spacing: 7) { content }.padding(.horizontal, 14) }.scrollIndicators(.hidden)
    }
}

struct WorkGrid: View {
    let items: [Work]
    var badges = false
    var confirm = false
    @AppStorage("fullCards") private var full = true
    @Environment(\.horizontalSizeClass) private var size
    @EnvironmentObject private var library: Library
    @State private var removal: Removal?

    private func ratio(_ item: Work) -> CGFloat {
        full ? max(0.1, item.ratio) : min(1.85, max(0.62, item.ratio))
    }
    private var columns: [[Work]] {
        let count = size == .regular ? 4 : 2
        var buckets = Array(repeating: [Work](), count: count)
        var heights = Array(repeating: CGFloat.zero, count: count)
        for item in items {
            let index = heights.indices.min { heights[$0] < heights[$1] } ?? 0
            buckets[index].append(item)
            heights[index] += 1 / ratio(item)
        }
        return buckets
    }
    var body: some View {
        let groups = columns
        HStack(alignment: .top, spacing: 7) {
            ForEach(groups.indices, id: \.self) { index in
                LazyVStack(spacing: 7) {
                    ForEach(groups[index]) { work in card(work) }
                }.frame(maxWidth: .infinity)
            }
        }
        .padding(.horizontal, 9)
        .sheet(item: $removal) { RemovalView(action: $0) }
    }

    private func card(_ work: Work) -> some View {
        let liked = library.liked(work)
        let url = full && work.source == .pixiv && !work.picture.preview.isEmpty ? work.picture.preview : work.thumb
        return Color(uiColor: .secondarySystemFill)
            .aspectRatio(ratio(work), contentMode: .fit)
            .overlay { RemoteImage(address: url, fill: !full) }
            .overlay(alignment: .bottomLeading) {
                VStack(alignment: .leading, spacing: 2) {
                    Text(work.label).font(.caption.bold()).lineLimit(1)
                    if work.source == .pixiv && !work.author.isEmpty {
                        Text(work.author).font(.caption2).lineLimit(1)
                    }
                }.foregroundStyle(.white).padding(9).frame(maxWidth: .infinity, alignment: .leading)
                    .background(LinearGradient(colors: [.clear,.black.opacity(0.7)], startPoint: .top, endPoint: .bottom))
                    .allowsHitTesting(false)
            }
            .contentShape(Rectangle())
            .onTapGesture { library.open(.detail(work)) }
            .accessibilityLabel(work.label)
            .accessibilityAddTraits(.isButton)
            .overlay(alignment: .topLeading) {
                VStack(alignment: .leading, spacing: 3) {
                    if badges { badge(work.source.id) }
                    if work.rank > 0 { badge("#\(work.rank)") }
                    if work.count > 1 { badge("\(work.count) 页") }
                    if work.restricted { badge(work.grade.uppercased()) }
                }.padding(8).allowsHitTesting(false)
            }
            .overlay(alignment: .topTrailing) {
                Button {
                    if confirm && liked { removal = .one(work) }
                    else { library.like(work) }
                } label: {
                    Image(systemName: liked ? "heart.fill" : "heart")
                        .font(.subheadline.bold()).foregroundStyle(liked ? Color.pink : Color.white)
                        .frame(width: 31, height: 31).background(.black.opacity(0.35), in: Circle())
                        .frame(width: 46, height: 46).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityLabel(liked ? "取消收藏" : "收藏")
            }
            .clipShape(RoundedRectangle(cornerRadius: 15, style: .continuous))
            .sensoryFeedback(.selection, trigger: liked)
    }

    private func badge(_ text: String) -> some View {
        Text(text).font(.caption2.bold()).foregroundStyle(.white)
            .padding(.horizontal, 6).padding(.vertical, 3).background(.black.opacity(0.48), in: Capsule())
    }
}

struct FeedResults: View {
    @ObservedObject var feed: Feed
    @EnvironmentObject private var api: API
    var hide = false
    var prompt = "没有匹配的作品"

    var body: some View {
        let items = feed.items.filter { !hide || !$0.restricted }
        if let page = feed.last, !page.caption.isEmpty {
            Text(page.caption).font(.footnote).foregroundStyle(.secondary).padding(.horizontal)
        }
        if hide && items.count != feed.items.count {
            Text("已隐藏 \(feed.items.count - items.count) 张限制级作品").font(.footnote).foregroundStyle(.secondary)
        }
        if !items.isEmpty { WorkGrid(items: items) }
        if feed.busy {
            ProgressView().padding()
        } else if !feed.failure.isEmpty {
            VStack(spacing: 10) {
                Text(feed.failure).foregroundStyle(.secondary)
                Button("重试") { feed.next(api) }.buttonStyle(.bordered)
            }.padding()
        } else if feed.more {
            Button("加载更多") { feed.next(api) }
                .padding().id(feed.number).onAppear { if !items.isEmpty && feed.last?.items.isEmpty == false { feed.next(api) } }
        } else if items.isEmpty {
            ContentUnavailableView(prompt, systemImage: "photo.on.rectangle.angled")
        } else {
            Text("已加载 \(items.count) 张").font(.footnote).foregroundStyle(.secondary).padding()
        }
    }
}

struct SimilarView: View {
    let work: Work
    @StateObject private var feed = Feed()
    @EnvironmentObject private var api: API
    var body: some View {
        let query = Query(source: .wall, similar: work)
        ScrollView {
            LazyVStack(spacing: 12) { FeedResults(feed: feed) }
        }
        .navigationTitle("更多类似").navigationBarTitleDisplayMode(.inline)
        .onAppear { feed.start(query, api) }
        .refreshable { feed.start(query, api, refresh: true) }
    }
}
