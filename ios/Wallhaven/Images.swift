import SwiftUI
import ImageIO
import Photos

enum Images {
    static let cache = NSCache<NSString,UIImage>()
    static let disk = URLCache(memoryCapacity: 12 << 20, diskCapacity: 250 << 20, diskPath: "Artwork")
    static let session: URLSession = {
        let config = URLSessionConfiguration.default
        config.urlCache = disk
        config.httpCookieStorage = nil
        config.httpShouldSetCookies = false
        config.timeoutIntervalForRequest = 45
        cache.totalCostLimit = 96 << 20
        return URLSession(configuration: config)
    }()

    static func request(_ address: String) throws -> URLRequest {
        guard let url = URL(string: address), url.scheme == "https", let host = url.host,
              host.hasSuffix(".wallhaven.cc") || host == "wallhaven.cc" || host.hasSuffix(".pximg.net")
        else { throw AppError("图片地址无效") }
        var request = URLRequest(url: url)
        if host.hasSuffix(".pximg.net") {
            request.setValue("https://www.pixiv.net/", forHTTPHeaderField: "Referer")
        }
        return request
    }

    static func image(_ address: String, limit: Int) async throws -> UIImage {
        let key = "\(limit)@\(address)" as NSString
        if let hit = cache.object(forKey: key) { return hit }
        let (bytes, response) = try await session.data(for: request(address))
        try Task.checkCancellation()
        guard (response as? HTTPURLResponse)?.statusCode == 200 else { throw AppError("无法读取图片") }
        let scaled = try decode(bytes, limit: limit)
        cache.setObject(scaled, forKey: key, cost: Int(scaled.size.width * scaled.size.height * 4))
        return scaled
    }

    static func decode(_ bytes: Data, limit: Int) throws -> UIImage {
        let settings: [CFString:Any] = [kCGImageSourceCreateThumbnailFromImageAlways:true,
                                       kCGImageSourceCreateThumbnailWithTransform:true,
                                       kCGImageSourceShouldCacheImmediately:true,
                                       kCGImageSourceThumbnailMaxPixelSize:limit]
        guard let source = CGImageSourceCreateWithData(bytes as CFData, nil),
              let image = CGImageSourceCreateThumbnailAtIndex(source, 0, settings as CFDictionary)
        else { throw AppError("图片格式无法识别") }
        return UIImage(cgImage: image)
    }
}

struct RemoteImage: View {
    let address: String
    var limit = 750
    var fill = true
    @State private var bitmap: UIImage?
    @State private var failed = false
    @State private var retry = 0
    var body: some View {
        GeometryReader { proxy in
            ZStack {
                if let bitmap {
                    Image(uiImage: bitmap).resizable().aspectRatio(contentMode: fill ? .fill : .fit)
                        .frame(width: proxy.size.width, height: proxy.size.height)
                } else if failed {
                    Button("重试", systemImage: "arrow.clockwise") { retry += 1 }.font(.caption)
                } else { ProgressView() }
            }.frame(width: proxy.size.width, height: proxy.size.height).clipped()
        }
        .task(id: "\(address)@\(retry)") {
            failed = false
            bitmap = nil
            do {
                let result = try await Images.image(address, limit: limit)
                if !Task.isCancelled { bitmap = result }
            } catch {
                if !Task.isCancelled {
                    failed = true
                    Diagnostics.shared.write("图片 · 加载失败", error: true)
                }
            }
        }
    }
}

struct ZoomImage: UIViewRepresentable {
    let bitmap: UIImage
    let tap: () -> Void

    final class Canvas: UIScrollView, UIScrollViewDelegate {
        let photo = UIImageView()
        var tap: (() -> Void)?
        private var previousSize = CGSize.zero

        init() {
            super.init(frame: .zero)
            delegate = self
            maximumZoomScale = 6
            showsHorizontalScrollIndicator = false
            showsVerticalScrollIndicator = false
            contentInsetAdjustmentBehavior = .never
            photo.contentMode = .scaleAspectFit
            addSubview(photo)
            let single = UITapGestureRecognizer(target: self, action: #selector(toggleUI))
            let double = UITapGestureRecognizer(target: self, action: #selector(zoomAt(_:)))
            double.numberOfTapsRequired = 2
            single.require(toFail: double)
            addGestureRecognizer(single)
            addGestureRecognizer(double)
        }
        required init?(coder: NSCoder) { fatalError() }
        override func layoutSubviews() {
            super.layoutSubviews()
            if previousSize != bounds.size {
                previousSize = bounds.size
                zoomScale = 1
                photo.frame = CGRect(origin: .zero, size: bounds.size)
                contentSize = bounds.size
            }
        }
        func viewForZooming(in scrollView: UIScrollView) -> UIView? { photo }
        @objc func toggleUI() { tap?() }
        @objc func zoomAt(_ gesture: UITapGestureRecognizer) {
            if zoomScale > 1 {
                setZoomScale(1, animated: true)
            } else {
                let spot = gesture.location(in: photo)
                let size = CGSize(width: bounds.width / 2.5, height: bounds.height / 2.5)
                zoom(to: CGRect(x: spot.x - size.width/2, y: spot.y - size.height/2, width: size.width, height: size.height), animated: true)
            }
        }
    }
    func makeUIView(context: Context) -> Canvas { Canvas() }
    func updateUIView(_ canvas: Canvas, context: Context) {
        canvas.photo.image = bitmap
        canvas.tap = tap
    }
}

struct SavedPhoto: Identifiable, Codable, Hashable {
    let id: String
    let asset: String
    let filename: String
    let bytes: Int
    let date: Date
    let source: Source
    static func key(_ work: Work, _ page: Int) -> String { "\(work.id)#\(page)" }
}

private final class ProgressReporter: NSObject, URLSessionDownloadDelegate, @unchecked Sendable {
    let callback: @Sendable (Double) -> Void
    init(callback: @escaping @Sendable (Double) -> Void) { self.callback = callback }
    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didFinishDownloadingTo location: URL) {}
    func urlSession(_ session: URLSession, downloadTask: URLSessionDownloadTask, didWriteData bytesWritten: Int64,
                    totalBytesWritten: Int64, totalBytesExpectedToWrite: Int64) {
        if totalBytesExpectedToWrite > 0 { callback(Double(totalBytesWritten) / Double(totalBytesExpectedToWrite)) }
    }
}

@MainActor
final class Downloads: ObservableObject {
    @Published var saved = [SavedPhoto]()
    @Published var progress = [String:Double]()
    @Published var message = ""
    private var queued = Set<String>()
    private var queue: [(Work,Int,Picture)] = []
    private var processing = false
    private let file = Library.directory.appendingPathComponent("photos.json")

    init() {
        if let data = try? Data(contentsOf: file), let records = try? JSONDecoder().decode([SavedPhoto].self, from: data) {
            saved = records
        }
    }

    private func persist() {
        do { try JSONEncoder().encode(saved).write(to: file, options: .atomic) }
        catch { message = "下载记录保存失败，请在照片中查看" }
    }

    func has(_ work: Work, _ page: Int) -> Bool { saved.contains { $0.id == SavedPhoto.key(work, page) } }

    func enqueue(_ work: Work, _ pages: [Picture], index: Int? = nil) {
        for (i, page) in pages.enumerated() where index == nil || index == i {
            let key = SavedPhoto.key(work, i)
            guard !has(work, i), queued.insert(key).inserted else { continue }
            queue.append((work, i, page))
            progress[key] = 0
        }
        guard !processing, !queue.isEmpty else { return }
        processing = true
        Task {
            defer { processing = false }
            let permission = await PHPhotoLibrary.requestAuthorization(for: .readWrite)
            guard permission == .authorized || permission == .limited else {
                message = "请在系统设置中允许访问照片，以便保存和管理原图。"
                queue = []
                queued = []
                progress = [:]
                return
            }
            while !queue.isEmpty {
                let (work, page, picture) = queue.removeFirst()
                let key = SavedPhoto.key(work, page)
                do {
                    try await save(work, page, picture, key, album: permission == .authorized)
                    Diagnostics.shared.write("\(work.source.id) · 已保存原图")
                } catch {
                    message = "第 \(page + 1) 页保存失败 · \(error.localizedDescription)"
                    Diagnostics.shared.write("\(work.source.id) · 保存失败", error: true)
                }
                queued.remove(key)
                progress[key] = nil
            }
        }
    }

    private func save(_ work: Work, _ page: Int, _ picture: Picture, _ key: String, album: Bool) async throws {
        let request = try Images.request(picture.original)
        let listener = ProgressReporter { [weak self] value in
            Task { @MainActor in
                if self?.progress[key] != nil { self?.progress[key] = min(value, 0.99) }
            }
        }
        let (temp, response) = try await Images.session.download(for: request, delegate: listener)
        defer { try? FileManager.default.removeItem(at: temp) }
        guard (response as? HTTPURLResponse)?.statusCode == 200,
              CGImageSourceCreateWithURL(temp as CFURL, nil) != nil else { throw AppError("未获取到有效的原图") }
        let size = try temp.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
        let ext = request.url?.pathExtension ?? "jpg"
        let name = (work.source == .wall ? "wallhaven-\(work.number)" : "pixiv-\(work.number)-p\(page)") + "." + ext
        let options = PHFetchOptions()
        let title = work.source.id
        options.predicate = NSPredicate(format: "title = %@", title)
        let collection = album ? PHAssetCollection.fetchAssetCollections(with: .album, subtype: .albumRegular, options: options).firstObject : nil
        var identifier: String?
        try await PHPhotoLibrary.shared().performChanges {
            let creation = PHAssetCreationRequest.forAsset()
            let resource = PHAssetResourceCreationOptions()
            resource.originalFilename = name
            creation.addResource(with: .photo, fileURL: temp, options: resource)
            if let placeholder = creation.placeholderForCreatedAsset {
                identifier = placeholder.localIdentifier
                if album {
                    let target = collection.flatMap { PHAssetCollectionChangeRequest(for: $0) }
                        ?? PHAssetCollectionChangeRequest.creationRequestForAssetCollection(withTitle: title)
                    target.addAssets([placeholder] as NSArray)
                }
            }
        }
        guard let identifier else { throw AppError("未获取到照片标识") }
        saved.insert(SavedPhoto(id: key, asset: identifier, filename: name, bytes: size, date: Date(), source: work.source), at: 0)
        persist()
    }

    func reconcile() {
        guard !saved.isEmpty, PHPhotoLibrary.authorizationStatus(for: .readWrite) == .authorized else { return }
        let assets = PHAsset.fetchAssets(withLocalIdentifiers: saved.map(\.asset), options: nil)
        var visible = Set<String>()
        for i in 0..<assets.count { visible.insert(assets.object(at: i).localIdentifier) }
        if visible.count != saved.count {
            saved.removeAll { !visible.contains($0.asset) }
            persist()
        }
    }

    func delete(_ record: SavedPhoto) async {
        let matches = PHAsset.fetchAssets(withLocalIdentifiers: [record.asset], options: nil)
        guard matches.count == 1 else { message = "找不到图片，请检查照片访问权限"; return }
        do {
            try await PHPhotoLibrary.shared().performChanges { PHAssetChangeRequest.deleteAssets(matches) }
            saved.removeAll { $0.id == record.id }
            persist()
        } catch { message = "删除未完成 · \(error.localizedDescription)" }
    }
}
