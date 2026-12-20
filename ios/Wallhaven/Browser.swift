import SwiftUI

struct Browser: View {
    let search: Bool
    @AppStorage("source") private var source = Source.wall
    @AppStorage("match") private var match = true
    @AppStorage("pixivAdult") private var adult = false
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var api: API
    @StateObject private var feed = Feed()
    @State private var wallRank = "toplist"
    @State private var pixivRank = "daily"
    @State private var wallWord = ""
    @State private var pixivWord = ""
    @State private var input = ""
    @State private var mode = "keyword"
    @State private var category = "all"
    @State private var order = "date_d"
    @State private var filter = WallFilter()
    @State private var filtering = false
    @State private var scrolled = false
    @FocusState private var focused: Bool
    private let wallRanks = [("toplist","热门"),("date_added","最新上传"),("random","随机"),("views","浏览最多"),("favorites","收藏最多")]
    private var pixivRanks: [(String,String)] {
        var ranks = [("daily","日榜"),("weekly","周榜"),("monthly","月榜"),("rookie","新人榜"),("original","原创榜")]
        if api.hasPixiv {
            ranks.insert(("following","关注"), at: 0)
            ranks += [("daily_r18","R-18 日榜"),("weekly_r18","R-18 周榜")]
        }
        return ranks
    }

    private func query(_ size: CGSize) -> Query {
        let rank = pixivRanks.contains { $0.0 == pixivRank } ? pixivRank : "daily"
        var q = Query(source: source)
        // Use physical screen proportions, independent of keyboard and navigation bars.
        let screen = UIScreen.main.nativeBounds.size
        let portrait = min(screen.width, screen.height) / max(screen.width, screen.height)
        q.aspect = size.width > size.height ? 1 / portrait : portrait
        if search {
            q.word = source == .wall ? wallWord : pixivWord
            if source == .wall { q.wall = filter }
            else {
                q.mode = mode
                q.category = category
                q.order = order
                q.adult = adult && api.hasPixiv
            }
        } else {
            q.rank = source == .wall ? wallRank : rank
            q.match = match
        }
        q.account = api.accounts[source]?.id ?? ""
        return q
    }

    private func results(_ q: Query) -> some View {
        let emptyQuery = q.word.isEmpty && search && source == .pixiv
        return ScrollView {
            LazyVStack(spacing: 12) {
                Color.clear.frame(height: 1).id("start")
                    .onAppear { scrolled = false }.onDisappear { scrolled = true }
                if search { searchHeader }
                else { rankHeader }
                FeedResults(feed: feed, prompt: emptyQuery ? "输入标签或 ID 开始搜索" : "没有匹配的作品")
            }
        }.scrollDismissesKeyboard(.immediately)
    }

    private func browser(_ q: Query) -> some View {
        ScrollViewReader { reader in
            results(q)
                .overlay(alignment: .bottomTrailing) {
                    if scrolled {
                        Button("回到顶部", systemImage: "arrow.up") {
                            withAnimation { reader.scrollTo("start", anchor: .top) }
                        }.labelStyle(.iconOnly).font(.headline).frame(width: 46, height: 46)
                            .background(.regularMaterial, in: Circle()).shadow(radius: 4).padding()
                    }
                }
                .refreshable { feed.start(q, api, refresh: true) }
                .onChange(of: q, initial: true) { _, new in
                    feed.start(new, api)
                    reader.scrollTo("start", anchor: .top)
                }
                .toolbar {
                    ToolbarItem(placement: .topBarLeading) {
                        Text(search ? "搜索" : "榜单").font(.title2.bold())
                    }
                    ToolbarItem(placement: .principal) {
                        Picker("图片源", selection: $source) {
                            ForEach(Source.allCases) { Text($0.id).tag($0) }
                        }.pickerStyle(.segmented).frame(maxWidth: 215)
                    }
                    ToolbarItem(placement: .topBarTrailing) {
                        Button("刷新", systemImage: "arrow.clockwise") {
                            reader.scrollTo("start", anchor: .top)
                            feed.start(q, api, refresh: true)
                        }
                    }
                }
        }
    }

    var body: some View {
        GeometryReader { proxy in browser(query(proxy.size)) }
        .ignoresSafeArea(.keyboard, edges: .bottom)
        .navigationBarTitleDisplayMode(.inline)
        .onChange(of: source, initial: true) { _, value in input = value == .wall ? wallWord : pixivWord }
        .onChange(of: library.jump, initial: true) { _, jump in
            guard search, let jump else { return }
            source = jump.source
            mode = jump.mode
            if source == .pixiv { category = "all" }
            submit(jump.term, source: jump.source)
            library.jump = nil
        }
        .onChange(of: api.canNSFW) { _, allowed in
            if !allowed {
                filter.ratings.remove("NSFW")
                if filter.ratings.isEmpty { filter.ratings = ["SFW"] }
            }
        }
        .onChange(of: api.hasPixiv) { _, allowed in if !allowed { pixivRank = "daily" } }
        .sheet(isPresented: $filtering) {
            FilterView(draft: filter, allowed: api.canNSFW) { filter = $0 }
        }
    }

    private var rankHeader: some View {
        Ribbon {
            if source == .wall {
                Chip(title: match ? "适配本机" : "全部比例", active: match) { match.toggle() }
                ForEach(wallRanks, id: \.0) { value, title in
                    Chip(title: title, active: wallRank == value) { wallRank = value }
                }
            } else {
                ForEach(pixivRanks, id: \.0) { value, title in
                    Chip(title: title, active: pixivRank == value) { pixivRank = value }
                }
            }
        }.id(source)
    }

    private func submit(_ value: String, source target: Source) {
        focused = false
        input = value.clean
        if target == .wall { wallWord = value.clean } else { pixivWord = value.clean }
        if !value.clean.isEmpty { library.data.record(value, target) }
    }

    private var placeholder: String {
        if source == .wall { return "关键词或标签" }
        if mode == "author" { return "作者 ID 或主页链接" }
        return mode == "artwork" ? "作品 ID 或链接" : "Pixiv 标签"
    }

    @ViewBuilder private var searchHeader: some View {
        HStack {
            HStack {
                Image(systemName: "magnifyingglass").foregroundStyle(.secondary)
                TextField(placeholder, text: $input)
                    .autocorrectionDisabled().textInputAutocapitalization(.never)
                    .focused($focused).submitLabel(.search).onSubmit { submit(input, source: source) }
                    .onChange(of: input) { old, value in
                        if value.isEmpty && !old.isEmpty {
                            if source == .wall { wallWord = "" } else { pixivWord = "" }
                        }
                    }
                if !input.isEmpty {
                    Button("清除", systemImage: "xmark.circle.fill") { submit("", source: source) }
                        .labelStyle(.iconOnly).foregroundStyle(.secondary)
                }
            }.padding(11).background(Color(uiColor: .secondarySystemFill), in: Capsule())
            Button("搜索") { submit(input, source: source) }.fontWeight(.semibold)
        }.padding(.horizontal, 14)
        if source == .wall { wallOptions } else { pixivOptions }
        if focused || input.isEmpty {
            let history = library.data.searches[source] ?? []
            if !history.isEmpty {
                Ribbon {
                    Text("最近").font(.caption).foregroundStyle(.secondary)
                    ForEach(history, id: \.self) { term in Chip(title: term) { submit(term, source: source) } }
                    Button("清空") { library.data.searches[source] = [] }
                }
            }
        }
    }

    private var wallOptions: some View {
        Ribbon {
            Button { focused = false; filtering = true } label: {
                Label("筛选", systemImage: filter == WallFilter() ? "slider.horizontal.3" : "line.3.horizontal.decrease.circle.fill")
            }.font(.subheadline.bold()).padding(.trailing, 6)
            ForEach(["综合","动漫","人物"], id: \.self) { name in
                Chip(title: name, active: filter.categories.contains(name)) {
                    filter.categories.toggleSelection(name, keepOne: true)
                }
            }
        }
    }

    @ViewBuilder private var pixivOptions: some View {
        Picker("搜索方式", selection: $mode) {
            Text("关键词").tag("keyword")
            Text("作品 ID").tag("artwork")
            Text("作者 ID").tag("author")
        }.pickerStyle(.segmented).padding(.horizontal, 14)
        Ribbon {
            if mode != "artwork" {
                ForEach([("all","全部"),("illust","插画"),("manga","漫画")], id: \.0) { key, title in
                    Chip(title: title, active: category == key) { category = key }
                }
            }
            if mode == "keyword" {
                Chip(title: "最新", active: order == "date_d") { order = "date_d" }
                Chip(title: "热门", active: order == "popular_d") { order = "popular_d" }
            }
            if api.hasPixiv { Chip(title: "R-18", active: adult) { adult.toggle() } }
        }
        if let related = feed.last?.related, !related.isEmpty, mode == "keyword" {
            Ribbon {
                ForEach(related, id: \.0) { name, title in
                    Chip(title: "#" + title) { submit(name, source: .pixiv) }
                }
            }
        }
    }
}

extension Set where Element == String {
    mutating func toggleSelection(_ value: String, keepOne: Bool = false) {
        if !contains(value) { insert(value) }
        else if !keepOne || count > 1 { remove(value) }
    }
}

struct FilterView: View {
    @State var draft: WallFilter
    let allowed: Bool
    let apply: (WallFilter) -> Void
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var library: Library
    @AppStorage("hide") private var hide = true
    private let palette = [
        "660000","990000","cc0000","663300","996600","cc9900",
        "336600","669900","99cc00","003366","336699","0066cc",
        "663366","993399","9900cc","006666","009999","00cccc",
        "000000","333333","666666","999999","cccccc","ffffff"
    ]

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Button("恢复默认筛选") { draft = WallFilter() }
                    TextField("必须包含的词，用空格或逗号分隔", text: $draft.include)
                    TextField("排除的词", text: $draft.exclude)
                }
                let tags = library.data.tags(hide: hide).map { $0.0 }
                if !tags.isEmpty { choices("收藏中的常用标签", tags, $draft.tags) }
                choices("分类", ["综合","动漫","人物"], $draft.categories, keepOne: true)
                choices("分级", allowed ? ["SFW","Sketchy","NSFW"] : ["SFW","Sketchy"], $draft.ratings, keepOne: true)
                sortSection
                sizeSection
                colorSection
                Section("在搜索结果中过滤") {
                    Picker("文件大小", selection: $draft.megabytes) {
                        Text("不限").tag(0)
                        ForEach([1,2,5,10], id: \.self) { Text("≥ \($0) MB").tag($0) }
                    }
                    Picker("上传时间", selection: $draft.days) {
                        Text("不限").tag(0)
                        ForEach([1,7,30,365], id: \.self) { Text("近 \($0) 天").tag($0) }
                    }
                }
            }
            .navigationTitle("高级筛选").navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("取消") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) { Button("应用") { apply(draft); dismiss() } }
            }
        }
    }

    private var sortSection: some View {
        Section("排序") {
            Picker("排序方式", selection: $draft.sorting) {
                Text("最新上传").tag("date_added")
                Text("热门排行").tag("toplist")
                Text("关键词相关").tag("relevance")
                Text("随机").tag("random")
                Text("浏览最多").tag("views")
                Text("收藏最多").tag("favorites")
            }
            if draft.sorting == "toplist" {
                Picker("排行周期", selection: $draft.period) {
                    ForEach(["1d","3d","1w","1M","3M","6M","1y"], id: \.self) { Text($0).tag($0) }
                }
            }
            Picker("顺序", selection: $draft.order) {
                Text("降序").tag("desc")
                Text("升序").tag("asc")
            }.pickerStyle(.segmented)
        }
    }

    @ViewBuilder private var sizeSection: some View {
        Section("尺寸") {
            Picker("方向", selection: $draft.orientation) {
                Text("适配本机").tag("device")
                Text("竖屏").tag("portrait")
                Text("横屏").tag("landscape")
                Text("方形").tag("square")
                Text("全部 / 自选比例").tag("any")
            }
            Picker("最低分辨率", selection: $draft.resolution) {
                Text("不限").tag("")
                Text("1080P").tag("1920x1080")
                Text("2K").tag("2560x1440")
                Text("4K").tag("3840x2160")
            }
            HStack {
                TextField("自定义宽度", text: $draft.width)
                Text("×")
                TextField("自定义高度", text: $draft.height)
            }.keyboardType(.numberPad)
        }
        if draft.orientation == "any" {
            choices("自选比例", ["16x9","16x10","21x9","9x16","10x16","9x20","1x1","3x4"], $draft.ratios)
        }
    }

    private var colorSection: some View {
        Section("主色 · 可多选") {
            LazyVGrid(columns: Array(repeating: GridItem(.flexible()), count: 6), spacing: 10) {
                ForEach(palette, id: \.self) { hex in
                    Button {
                        draft.colors.toggleSelection(hex)
                    } label: {
                        Circle().fill(Color(hex: hex)).frame(height: 35)
                            .overlay(Circle().stroke(.secondary.opacity(0.25)))
                            .overlay {
                                if draft.colors.contains(hex) {
                                    Image(systemName: "checkmark.circle.fill").foregroundStyle(.white,.black)
                                }
                            }
                    }.buttonStyle(.plain).accessibilityLabel(hex)
                }
            }
            if !draft.colors.isEmpty { Button("清除主色") { draft.colors = [] } }
        }
    }

    private func choices(_ title: String, _ names: [String], _ selection: Binding<Set<String>>, keepOne: Bool = false) -> some View {
        Section(title) {
            LazyVGrid(columns: [GridItem(.adaptive(minimum: 85))]) {
                ForEach(names, id: \.self) { name in
                    Chip(title: name, active: selection.wrappedValue.contains(name)) {
                        selection.wrappedValue.toggleSelection(name, keepOne: keepOne)
                    }
                }
            }
        }
    }
}

extension Color {
    init(hex: String) {
        let v = Int(hex.replacingOccurrences(of: "#", with: ""), radix: 16) ?? 0
        self.init(red: Double(v >> 16 & 255)/255, green: Double(v >> 8 & 255)/255, blue: Double(v & 255)/255)
    }
}
