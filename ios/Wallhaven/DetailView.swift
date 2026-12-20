import SwiftUI

struct ArtworkPage: View {
    let url: String
    let original: Bool
    let toggle: () -> Void
    @State private var image: UIImage?
    @State private var retry = 0
    @State private var failed = false
    var body: some View {
        ZStack {
            if let image {
                Color.clear.overlay {
                    Image(uiImage: image).resizable().scaledToFill().blur(radius: 32).opacity(0.32)
                }.clipped().allowsHitTesting(false)
                ZoomImage(bitmap: image, tap: toggle)
            } else if failed {
                Button("图片加载失败，重试") { retry += 1 }.buttonStyle(.borderedProminent)
            } else { ProgressView().tint(.white) }
        }
        .task(id: "\(url)-\(retry)") {
            failed = false
            image = nil
            do {
                let result = try await Images.image(url, limit: original ? 5600 : 2048)
                if !Task.isCancelled { image = result }
            } catch {
                if !Task.isCancelled {
                    failed = true
                    Diagnostics.shared.write("详情 · 图片加载失败", error: true)
                }
            }
        }
    }
}

struct DetailView: View {
    let seed: Work
    @Environment(\.dismiss) private var dismiss
    @EnvironmentObject private var api: API
    @EnvironmentObject private var library: Library
    @EnvironmentObject private var downloads: Downloads
    @State private var item: Work?
    @State private var pages = [Picture]()
    @State private var current: Int? = 0
    @State private var hidden = false
    @State private var original = false
    @State private var expanded = false
    @State private var bookmark = false
    @State private var failure = ""
    @State private var retry = 0
    @State private var reset = 0

    private var work: Work { item ?? seed }
    private var index: Int { min(max(0, current ?? 0), max(0, pages.count-1)) }
    private var active: [Picture] { pages.isEmpty ? [work.picture] : pages }

    var body: some View {
        ZStack {
            Color.black.ignoresSafeArea()
            GeometryReader { size in
                ScrollView(.vertical) {
                    LazyVStack(spacing: 0) {
                        ForEach(active.indices, id: \.self) { page in
                            let image = active[page]
                            let showOriginal = original && !image.original.isEmpty
                            ArtworkPage(url: showOriginal ? image.original : image.preview, original: showOriginal) {
                                withAnimation(.easeInOut(duration: 0.2)) { hidden.toggle() }
                            }
                            .id(reset)
                            .frame(width: size.size.width, height: size.size.height)
                            .id(page)
                        }
                    }.scrollTargetLayout()
                }
                .scrollIndicators(.hidden)
                .scrollTargetBehavior(.paging)
                .scrollPosition(id: $current)
                .scrollBounceBehavior(.basedOnSize)
            }.ignoresSafeArea()
            if !hidden {
                VStack(spacing: 8) {
                    topBar
                    if !failure.isEmpty {
                        Button { retry += 1 } label: {
                            Text(failure + " · 重试").font(.footnote).padding(10).background(.regularMaterial, in: Capsule())
                        }
                    }
                    Spacer()
                    if pages.count > 1 { pageSwitcher }
                    panel
                }.padding(.horizontal, 12).padding(.vertical, 6)
                    .transition(.opacity)
            }
        }
        .navigationBarBackButtonHidden()
        .toolbar(.hidden, for: .navigationBar, .tabBar)
        .statusBarHidden(hidden)
        .sheet(isPresented: $bookmark) {
            BookmarkSheet(work: work) { item?.bookmarked = true }
        }
        .task(id: retry) {
            failure = ""
            do {
                let full = try await api.detail(seed.source, seed.number)
                try Task.checkCancellation()
                item = full
                library.data.remember(full)
                pages = try await api.pictures(full)
            } catch {
                if !Task.isCancelled {
                    failure = error.localizedDescription
                    if item == nil && seed.source == .wall && !seed.picture.original.isEmpty {
                        pages = [seed.picture]
                        library.data.remember(seed)
                    }
                }
            }
        }
    }

    private var topBar: some View {
        HStack(spacing: 10) {
            Button { dismiss() } label: { icon("chevron.left", "返回") }
            Spacer()
            Button { original.toggle() } label: {
                Text(original ? "预览" : "原图").font(.subheadline.bold()).padding(.horizontal, 15)
                    .frame(height: 42).background(.ultraThinMaterial, in: Capsule())
            }.disabled(pages.isEmpty || active[index].original.isEmpty)
            Button { library.like(work) } label: {
                icon(library.liked(work) ? "heart.fill" : "heart", "本地收藏")
                    .foregroundStyle(library.liked(work) ? Color.pink : Color.primary)
            }
            Menu {
                if work.source == .wall {
                    Button("更多类似", systemImage: "rectangle.stack") { library.open(.similar(work)) }
                } else {
                    Button(work.bookmarked ? "已收藏到 Pixiv" : "收藏到 Pixiv（公开）", systemImage: "bookmark") {
                        if api.hasPixiv { bookmark = true } else { library.login = .pixiv }
                    }.disabled(work.bookmarked)
                    if pages.count > 1 {
                        Button("下载全部 \(pages.count) 页", systemImage: "arrow.down.to.line") {
                            downloads.enqueue(work, pages)
                        }
                    }
                }
                Button("复位缩放", systemImage: "arrow.counterclockwise") { reset += 1 }
                ShareLink(item: work.web) { Label("分享链接", systemImage: "square.and.arrow.up") }
                Link(destination: work.web) { Label("用浏览器打开原站", systemImage: "safari") }
            } label: { icon("ellipsis", "更多") }
        }.buttonStyle(.plain).foregroundStyle(.primary)
    }

    private func icon(_ name: String, _ label: String) -> some View {
        Image(systemName: name).font(.headline).frame(width: 42, height: 42)
            .background(.ultraThinMaterial, in: Circle()).accessibilityLabel(label)
    }

    private var pageSwitcher: some View {
        HStack(spacing: 20) {
            Button("上一页", systemImage: "chevron.up") { withAnimation { current = index - 1 } }.disabled(index == 0)
            Text("\(index + 1) / \(pages.count)").font(.footnote.monospacedDigit().bold())
            Button("下一页", systemImage: "chevron.down") { withAnimation { current = index + 1 } }.disabled(index + 1 == pages.count)
        }.labelStyle(.iconOnly).padding(.horizontal, 18).frame(height: 42).background(.regularMaterial, in: Capsule())
    }

    private var panel: some View {
        VStack(spacing: 11) {
            Button {
                withAnimation(.snappy) { expanded.toggle() }
            } label: {
                Label(expanded ? "收起" : "展开", systemImage: expanded ? "chevron.down" : "chevron.up")
                    .font(.caption.bold()).frame(maxWidth: .infinity).padding(.top, 3).contentShape(Rectangle())
            }.buttonStyle(.plain)
            if expanded {
                ScrollView {
                    VStack(alignment: .leading, spacing: 9) {
                        Text(work.label).font(.title3.bold())
                        if !work.author.isEmpty {
                            if work.source == .pixiv && !work.authorID.isEmpty {
                                Button("@\(work.author)") { library.search(.pixiv, work.authorID, mode: "author") }
                            } else { Text("上传者 · \(work.author)") }
                        }
                        Text(metadata).font(.subheadline)
                        Text("\(work.views) 次浏览  ·  \(work.stars) 次收藏  ·  \(work.created.prefix(19))")
                            .font(.caption).foregroundStyle(.secondary)
                        if !work.colors.isEmpty {
                            HStack {
                                ForEach(work.colors, id: \.self) { color in Circle().fill(Color(hex: color)).frame(width: 20, height: 20) }
                            }
                        }
                        LazyVGrid(columns: [GridItem(.adaptive(minimum: 100))]) {
                            ForEach(Array(work.tags.prefix(12)), id: \.self) { tag in
                                Chip(title: "#" + tag) { library.search(work.source, tag) }
                            }
                        }
                        if work.source == .wall {
                            Button("更多类似", systemImage: "rectangle.stack") { library.open(.similar(work)) }
                        }
                    }.frame(maxWidth: .infinity, alignment: .leading)
                }.frame(maxHeight: 265)
            }
            HStack {
                downloadButton
                Link(destination: work.web) {
                    Label("原站", systemImage: "safari").frame(maxWidth: .infinity)
                }.buttonStyle(.bordered)
            }.controlSize(.large).buttonBorderShape(.capsule)
        }.padding(14).background(.regularMaterial, in: RoundedRectangle(cornerRadius: 27, style: .continuous))
    }

    private var metadata: String {
        let size = work.bytes > 0 ? ByteCountFormatter.string(fromByteCount: Int64(work.bytes), countStyle: .file) : ""
        let format = URL(string: active[index].original)?.pathExtension.uppercased() ?? ""
        return [work.source.id, work.category, work.grade.uppercased(), work.source == .pixiv ? work.resolution : "",
                work.count > 1 ? "\(work.count) 页" : "", format, size, work.ai ? "AI" : ""]
            .filter { !$0.isEmpty }.joined(separator: " · ")
    }

    private var downloadButton: some View {
        let complete = downloads.has(work, index)
        let progress = downloads.progress[SavedPhoto.key(work, index)]
        return Button {
            if complete { library.open(.downloads) }
            else { downloads.enqueue(work, pages, index: index) }
        } label: {
            Group {
                if let progress {
                    if progress > 0 { ProgressView(value: progress).tint(.white) }
                    else { ProgressView().tint(.white) }
                } else {
                    Label(complete ? "下载完成" : (pages.count > 1 ? "下载本页" : "下载"),
                          systemImage: complete ? "checkmark" : "arrow.down.to.line")
                }
            }.frame(maxWidth: .infinity)
        }.buttonStyle(.borderedProminent)
            .disabled(!complete && (progress != nil || pages.isEmpty || active[index].original.isEmpty))
    }
}
