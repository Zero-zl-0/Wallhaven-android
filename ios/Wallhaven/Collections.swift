import SwiftUI
import Photos

struct FavoritesView: View {
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var api: API
    @AppStorage("hide") private var hide = true
    @State private var section = 0
    @State private var filter: Source?
    @State private var removal: Removal?
    @StateObject private var bookmarks = Feed()
    @StateObject private var cloud = CloudFavorites()
    @State private var confirmSync = false

    var body: some View {
        ScrollView {
            LazyVStack(spacing: 12) {
                Picker("收藏位置", selection: $section) {
                    Text("本地").tag(0)
                    Text("账号").tag(1)
                    Text("Pixiv").tag(2)
                }.pickerStyle(.segmented).padding(.horizontal)
                if section == 0 {
                    local
                } else {
                    let source: Source = section == 1 ? .wall : .pixiv
                    if let account = api.accounts[source] {
                        Text("\(source.id) · @\(account.name)").font(.subheadline).foregroundStyle(.secondary)
                        if section == 1 { wallCloud }
                        else {
                            FeedResults(feed: bookmarks, hide: hide, prompt: "还没有可显示的 Pixiv 公开收藏")
                                .onAppear { loadBookmarks(false) }
                        }
                    } else {
                        ContentUnavailableView("登录后查看账号收藏", systemImage: "person.crop.circle")
                        Button("登录 \(source.id)") { library.login = source }.buttonStyle(.borderedProminent)
                    }
                }
            }.padding(.top, 10)
        }
        .navigationTitle("收藏").navigationBarTitleDisplayMode(.inline)
        .task(id: section) {
            if section == 0 { await library.fillTags(api) }
        }
        .onChange(of: api.bookmarkRevision) { _, _ in loadBookmarks(true) }
        .onChange(of: api.accounts) { _, _ in
            if section == 2 { loadBookmarks(true) }
        }
        .toolbar {
            ToolbarItem(placement: .topBarLeading) {
                Button(hide ? "显示限制级" : "隐藏限制级", systemImage: hide ? "eye.slash" : "eye") { hide.toggle() }
            }
            ToolbarItemGroup(placement: .topBarTrailing) {
                if section == 0 {
                    Button("清空收藏", systemImage: "trash", role: .destructive) { removal = .favorites }
                        .disabled(library.data.favorites.isEmpty)
                } else if section == 1 && api.accounts[.wall] != nil {
                    Button("同步本地收藏", systemImage: "icloud.and.arrow.up") { confirmSync = true }.disabled(cloud.busy)
                    Button("刷新", systemImage: "arrow.clockwise") { Task { await cloud.load(api, reset: true) } }.disabled(cloud.busy)
                } else if section == 2 && api.hasPixiv {
                    Button("刷新", systemImage: "arrow.clockwise") { loadBookmarks(true) }
                }
            }
        }
        .sheet(item: $removal) { RemovalView(action: $0) }
        .confirmationDialog("同步到 Wallhaven 账号？", isPresented: $confirmSync, titleVisibility: .visible) {
            Button("同步本地 Wallhaven 收藏") { Task { await cloud.sync(library.data.favorites, api: api) } }
        } message: { Text("只添加账号中缺少的 Wallhaven 作品，包括本地隐藏的收藏。") }
    }

    private func loadBookmarks(_ force: Bool) {
        guard let user = api.accounts[.pixiv]?.id else { return }
        bookmarks.start(Query(source: .pixiv, rank: "bookmarks", account: user), api, refresh: force)
    }

    @ViewBuilder private var local: some View {
        Ribbon {
            Chip(title: "全部", active: filter == nil) { filter = nil }
            ForEach(Source.allCases) { source in
                Chip(title: source.id, active: filter == source) { filter = source }
            }
        }
        let tags = library.data.tags(hide: hide)
        if filter != .pixiv && !tags.isEmpty {
            Ribbon {
                Text("常用标签").font(.caption).foregroundStyle(.secondary)
                ForEach(tags, id: \.0) { name, count in
                    Chip(title: "#\(name) · \(count)") { library.search(.wall, name) }
                }
            }
        }
        let works = library.data.favorites.filter { filter == nil || $0.source == filter }
        grid(works, local: true)
    }

    @ViewBuilder private var wallCloud: some View {
        VStack(spacing: 5) {
            if !cloud.progress.isEmpty { ProgressView(cloud.progress) }
            if !cloud.message.isEmpty { Text(cloud.message) }
            if cloud.count >= 300 { Text("当前显示前 300 张收藏") }
            if cloud.skipped > 0 { Text("\(cloud.skipped) 张加载失败，可稍后刷新") }
        }.font(.footnote).foregroundStyle(.secondary)
            .task(id: api.accounts[.wall]?.id) { await cloud.load(api, reset: true) }
        grid(cloud.items, local: false)
        if cloud.more && !cloud.busy {
            Button("加载更多") { Task { await cloud.load(api, reset: false) } }.padding()
        }
    }

    @ViewBuilder private func grid(_ works: [Work], local: Bool) -> some View {
        let visible = works.filter { !hide || !$0.restricted }
        if works.count != visible.count {
            Text("已隐藏 \(works.count - visible.count) 张限制级作品 · 点眼睛显示").font(.footnote).foregroundStyle(.secondary)
        }
        if !visible.isEmpty { WorkGrid(items: visible, badges: local, confirm: true) }
        else if works.isEmpty && (local || !cloud.busy) { ContentUnavailableView("这里还没有收藏", systemImage: "heart") }
    }
}

struct HistoryView: View {
    @EnvironmentObject private var library: Library
    @State private var removal: Removal?
    var body: some View {
        ScrollView {
            if library.data.history.isEmpty { ContentUnavailableView("暂无浏览历史", systemImage: "clock") }
            else { WorkGrid(items: library.data.history, badges: true) }
        }
        .navigationTitle("浏览历史").navigationBarTitleDisplayMode(.inline)
        .toolbar { Button("清空") { removal = .history }.disabled(library.data.history.isEmpty) }
        .sheet(item: $removal) { RemovalView(action: $0) }
    }
}

struct PhotoView: View {
    let record: SavedPhoto
    let full: Bool
    @State private var bitmap: UIImage?
    @State private var failed = false
    @State private var request: PHImageRequestID?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack {
            if let bitmap {
                if full { ZoomImage(bitmap: bitmap) { dismiss() } }
                else { Image(uiImage: bitmap).resizable().scaledToFill() }
            } else if failed {
                if full { Text("无法读取图片，请检查照片访问权限").foregroundStyle(.white) }
                else { Image(systemName: "photo.badge.exclamationmark") }
            } else { ProgressView() }
        }
        .onAppear {
            guard let asset = PHAsset.fetchAssets(withLocalIdentifiers: [record.asset], options: nil).firstObject else {
                failed = true
                return
            }
            let options = PHImageRequestOptions()
            options.isNetworkAccessAllowed = true
            options.deliveryMode = .highQualityFormat
            let length: CGFloat = full ? 4096 : 200
            request = PHImageManager.default().requestImage(for: asset, targetSize: CGSize(width: length, height: length),
                contentMode: full ? .aspectFit : .aspectFill, options: options) { image, _ in
                    DispatchQueue.main.async { bitmap = image; failed = image == nil }
                }
        }
        .onDisappear { if let request { PHImageManager.default().cancelImageRequest(request) } }
    }
}

struct DownloadsView: View {
    @EnvironmentObject private var downloads: Downloads
    @State private var selected: SavedPhoto?
    @State private var deleting: SavedPhoto?
    var body: some View {
        List {
            if !downloads.progress.isEmpty {
                Label("正在保存 \(downloads.progress.count) 张原图", systemImage: "arrow.down.circle")
            }
            if downloads.saved.isEmpty {
                ContentUnavailableView("暂无下载", systemImage: "square.and.arrow.down")
            }
            ForEach(downloads.saved) { photo in
                HStack {
                    Button { selected = photo } label: {
                        HStack {
                            PhotoView(record: photo, full: false).frame(width: 64, height: 64).clipShape(RoundedRectangle(cornerRadius: 9))
                            VStack(alignment: .leading, spacing: 5) {
                                Text(photo.filename).font(.subheadline.bold()).lineLimit(2)
                                Text("\(photo.source.id) · \(ByteCountFormatter.string(fromByteCount: Int64(photo.bytes), countStyle: .file))")
                                Text(photo.date.formatted())
                            }.font(.caption)
                        }
                    }.buttonStyle(.plain)
                    Spacer()
                    Button("删除", systemImage: "trash", role: .destructive) { deleting = photo }
                        .labelStyle(.iconOnly).buttonStyle(.borderless)
                }
            }
        }
        .navigationTitle("已下载图片").navigationBarTitleDisplayMode(.inline)
        .toolbar { Button("刷新", systemImage: "arrow.clockwise") { downloads.reconcile() } }
        .onAppear { downloads.reconcile() }
        .fullScreenCover(item: $selected) { record in
            ZStack(alignment: .topTrailing) {
                Color.black.ignoresSafeArea()
                PhotoView(record: record, full: true)
                Button("关闭", systemImage: "xmark.circle.fill") { selected = nil }
                    .font(.title).labelStyle(.iconOnly).foregroundStyle(.white).padding()
            }
        }
        .alert("从系统照片中删除这张图？", isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
               presenting: deleting) { photo in
            Button("删除", role: .destructive) { Task { await downloads.delete(photo) } }
            Button("取消", role: .cancel) {}
        } message: { Text($0.filename) }
    }
}
