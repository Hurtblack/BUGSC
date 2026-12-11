import SwiftUI
#if DEBUG
import SCMobiGlasUI
#endif

@main
struct SCMobiGlasApp: App {
    init() {
        #if DEBUG
        NetworkAcceptance.installIfRequested()
        #endif
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
        }
    }
}

#if DEBUG
/// App-level Foundation fixtures for UI acceptance, never a device network setting.
private enum NetworkAcceptance {
    private static let lock = NSLock()
    private static var runID = ""

    static func installIfRequested() {
        let environment = ProcessInfo.processInfo.environment
        guard let mode = environment["SCMOBIGLAS_TEST_NETWORK_MODE"],
              mode == "offline" || mode == "news-fixture" || mode == "live",
              let id = environment["SCMOBIGLAS_TEST_RUN_ID"], UUID(uuidString: id) != nil else { return }
        runID = id
        if mode == "offline", environment["SCMOBIGLAS_TEST_ISOLATE_TIMER"] == "1" {
            IosSessionHooks.shared.timerNamespaceForAcceptance = id
        }
        let verificationPort = Int(environment["SCMOBIGLAS_TEST_NEWS_VERIFY_PORT"] ?? "") ?? 0
        let allowedVerificationPort = mode == "news-fixture" && (1...65535).contains(verificationPort) ? verificationPort : 0
        IosSessionHooks.shared.newsVerificationPortForAcceptance = KotlinInt(int: Int32(allowedVerificationPort))
        NewsFixtureURLProtocol.recoverDefaultAfterVerificationForAcceptance =
            mode == "news-fixture" && environment["SCMOBIGLAS_TEST_NEWS_VERIFY_DEFAULT_RECOVERY"] == "1"
        NewsFixtureURLProtocol.challengeAppendForAcceptance =
            mode == "news-fixture" && environment["SCMOBIGLAS_TEST_NEWS_VERIFY_APPEND"] == "1"
        let credentialNamespace: String
        if let supplied = environment["SCMOBIGLAS_TEST_CREDENTIAL_ID"] {
            credentialNamespace = UUID(uuidString: supplied)?.uuidString ?? "invalid-acceptance-namespace"
        } else {
            credentialNamespace = id
        }
        IosSessionHooks.shared.credentialNamespaceForAcceptance = credentialNamespace
        IosSessionHooks.shared.businessAcceptanceEvent = { event, count in
            guard event.range(of: "^(workflow|market|warehouse|transaction|chat|catalog)-[a-z]+$", options: .regularExpression) != nil else { return }
            record("business-fixture-\(event)", code: count.int64Value)
        }
        record("credential-namespace", source: credentialNamespace)
        IosSessionHooks.shared.failCredentialReadsForAcceptance =
            environment["SCMOBIGLAS_TEST_CREDENTIAL_READ_FAILURE"] == "1"
        let suppliedNamespace = environment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"]
        let validNamespace = suppliedNamespace.flatMap { UUID(uuidString: $0) == nil ? nil : $0 }
        IosSessionHooks.shared.newsCacheNamespaceForAcceptance = validNamespace ?? (mode == "news-fixture" ? id : nil)
        record("news-cache-namespace", source: IosSessionHooks.shared.newsCacheNamespaceForAcceptance ?? "ordinary")
        let protocolClass: AnyClass
        if mode == "offline",
           UUID(uuidString: credentialNamespace) != nil,
           let name = environment["SCMOBIGLAS_TEST_RSI_FIXTURE"],
           let scenario = RsiFixtureURLProtocol.Scenario(rawValue: name) {
            RsiFixtureURLProtocol.configure(scenario: scenario) { event, index in
                record(event, code: index)
            }
            protocolClass = RsiFixtureURLProtocol.self
        } else {
            protocolClass = mode == "news-fixture" ? NewsFixtureURLProtocol.self : OfflineURLProtocol.self
        }
        if mode == "live" {
            IosSessionHooks.shared.configure = nil
        } else {
            IosSessionHooks.shared.configure = { configuration in
                configuration.protocolClasses = [protocolClass]
            }
        }
        IosSessionHooks.shared.completionFailure = { source, domain, code in
            record("completion-failure", source: source, domain: domain, code: code.int64Value)
        }
        IosSessionHooks.shared.originalOpenResult = { opened in
            record("news-original-system-result", source: "system", code: opened.boolValue ? 1 : 0)
        }
        IosSessionHooks.shared.readerVisibleLine = { block, start, end in
            guard block.range(of: "^(detail:[0-9]+:[0-9]+|description:[0-9]+|summary:[0-9]+)$", options: .regularExpression) != nil,
                  start.intValue >= 0, end.intValue >= start.intValue, end.intValue <= 8 * 1024 * 1024 else { return }
            record("news-reader-visible-line", source: "\(block);end=\(end.intValue)", code: start.int64Value)
        }
        IosSessionHooks.shared.newsVerificationNavigationForAcceptance = { stage, nonnull, reference, object in
            guard ["start", "finish", "fail", "provisionalFail"].contains(stage) else { return }
            record("news-verification-navigation", source: "\(stage);nonnull=\(nonnull.boolValue);ref=\(reference.boolValue);objc=\(object.boolValue)")
        }
        NotificationCenter.default.addObserver(forName: UIDevice.orientationDidChangeNotification, object: nil, queue: .main) { _ in
            DispatchQueue.main.async { recordGeometry() }
        }
        record("startup")
    }

    private static func recordGeometry() {
        guard let scene = UIApplication.shared.connectedScenes.compactMap({ $0 as? UIWindowScene }).first,
              let window = scene.windows.first(where: { $0.isKeyWindow }),
              let root = window.rootViewController else { return }
        var top = root
        while let presented = top.presentedViewController { top = presented }
        let orientation = scene.interfaceOrientation.rawValue
        let appMask = UIApplication.shared.supportedInterfaceOrientations(for: window).rawValue
        let rootMask = root.supportedInterfaceOrientations.rawValue
        let topMask = top.supportedInterfaceOrientations.rawValue
        var locked = false
        if #available(iOS 26.0, *) { locked = scene.effectiveGeometry.isInterfaceOrientationLocked }
        record("geometry", source: "orientation=\(orientation);locked=\(locked);window=\(Int(window.bounds.width))x\(Int(window.bounds.height));appMask=\(appMask);rootMask=\(rootMask);topMask=\(topMask)")
    }

    static func record(_ event: String, source: String? = nil, domain: String? = nil, code: Int64? = nil) {
        lock.lock()
        defer { lock.unlock() }
        do {
            let directory = try FileManager.default.url(for: .cachesDirectory, in: .userDomainMask,
                                                        appropriateFor: nil, create: true)
                .appendingPathComponent("SCMobiGlas", isDirectory: true)
            try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
            let path = directory.appendingPathComponent("network-acceptance.jsonl")
            var entry: [String: Any] = ["runId": runID, "event": event, "timestamp": Date().timeIntervalSince1970]
            if let source { entry["source"] = source }
            if let domain { entry["domain"] = domain }
            if let code { entry["code"] = code }
            var data = try JSONSerialization.data(withJSONObject: entry, options: [.sortedKeys])
            data.append(0x0A)
            if !FileManager.default.fileExists(atPath: path.path) {
                guard FileManager.default.createFile(atPath: path.path, contents: nil) else {
                    throw CocoaError(.fileWriteUnknown)
                }
            }
            let file = try FileHandle(forWritingTo: path)
            defer { try? file.close() }
            try file.seekToEnd()
            try file.write(contentsOf: data)
        } catch {
            // Fixed marker only: no paths, request data, or environment values.
            NSLog("SCMobiGlas network acceptance trace write failed")
        }
    }
}

private final class OfflineURLProtocol: URLProtocol {
    override class func canInit(with request: URLRequest) -> Bool {
        guard let scheme = request.url?.scheme?.lowercased() else { return false }
        return scheme == "http" || scheme == "https"
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        if respondToBusinessModelFixture() { return }
        let error = URLError(.notConnectedToInternet)
        NetworkAcceptance.record("protocol-failure", domain: NSURLErrorDomain,
                                 code: Int64(error.errorCode))
        client?.urlProtocol(self, didFailWithError: error)
    }

    override func stopLoading() {}

    private func respondToBusinessModelFixture() -> Bool {
        let environment = ProcessInfo.processInfo.environment
        guard environment["SCMOBIGLAS_TEST_BUSINESS_FIXTURE"] == "1",
              environment["SCMOBIGLAS_TEST_NETWORK_MODE"] == "offline",
              let run = environment["SCMOBIGLAS_TEST_RUN_ID"], UUID(uuidString: run) != nil,
              UUID(uuidString: environment["SCMOBIGLAS_TEST_CREDENTIAL_ID"] ?? run) != nil,
              let url = request.url, url.host == "model.fixture.invalid",
              url.path == "/chat/completions", request.httpMethod == "POST",
              let body = boundedRequestBody(),
              let root = (try? JSONSerialization.jsonObject(with: body)) as? [String: Any],
              let messages = root["messages"] as? [[String: Any]] else { return false }
        let names = (root["tools"] as? [[String: Any]] ?? []).compactMap { ($0["function"] as? [String: Any])?["name"] as? String }
        let message: [String: Any]
        if messages.last?["role"] as? String == "tool" {
            message = ["role": "assistant", "content": "测试夹具·请以应用工具结果为准；没有自动提交。"]
        } else if names.contains("manage_warehouse") {
            let arguments: [String: String] = ["action": "stock_out", "spaceId": "1", "inventoryId": "1", "quantity": "1", "reason": "physical"]
            let raw = (try? JSONSerialization.data(withJSONObject: arguments, options: [.sortedKeys])).flatMap { String(data: $0, encoding: .utf8) } ?? "{}"
            message = ["role": "assistant", "content": "", "tool_calls": [["id": "fixture-tool-call", "type": "function", "function": ["name": "manage_warehouse", "arguments": raw]]]]
        } else {
            message = ["role": "assistant", "content": "测试夹具·当前轮未授权账户工具，未读取或提交账户数据。"]
        }
        let envelope: [String: Any] = ["choices": [["message": message]]]
        guard let payload = try? JSONSerialization.data(withJSONObject: envelope),
              let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"]) else { return false }
        NetworkAcceptance.record("business-fixture-model-response")
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: payload)
        client?.urlProtocolDidFinishLoading(self)
        return true
    }

    private func boundedRequestBody() -> Data? {
        let limit = 1024 * 1024
        if let body = request.httpBody { return body.count <= limit ? body : nil }
        guard let stream = request.httpBodyStream else { return nil }
        stream.open()
        defer { stream.close() }
        var body = Data()
        var chunk = [UInt8](repeating: 0, count: 8192)
        while true {
            let count = stream.read(&chunk, maxLength: chunk.count)
            if count < 0 { return nil }
            if count == 0 { return body }
            guard body.count + count <= limit else { return nil }
            body.append(contentsOf: chunk.prefix(count))
        }
    }
}

/// Synthetic, explicitly labelled news; unknown origins fail without accessing the network.
private final class NewsFixtureURLProtocol: URLProtocol {
    static var recoverDefaultAfterVerificationForAcceptance = false
    static var challengeAppendForAcceptance = false
    private static let lock = NSLock()
    private static var attempts: [String: Int] = [:]
    private let loadingLock = NSLock()
    private var pendingImage: DispatchWorkItem?
    private var stopped = false
    private var imageCompleted = false
    private var imageScenario: String?
    private static let imagePaths: [String: String] = [
        "/__codex_news_images/single.png": "single",
        "/__codex_news_images/multi-1.png": "multi-1",
        "/__codex_news_images/multi-2.png": "multi-2",
        "/__codex_news_images/multi-3.png": "multi-3",
        "/__codex_news_images/retry.png": "retry",
        "/__codex_news_images/slow.png": "slow",
        "/__codex_news_images/invalid.png": "invalid",
        "/__codex_news_images/reader-1.png": "reader-1",
        "/__codex_news_images/reader-2.png": "reader-2",
        "/__codex_news_images/reader-3.png": "reader-3",
        "/__codex_news_images/reader-4.png": "reader-4",
        "/__codex_news_images/reader-5.png": "reader-5",
        "/__codex_news_images/reader-6.png": "reader-6",
        "/__codex_news_images/reader-7.png": "reader-7",
        "/__codex_news_images/reader-8.png": "reader-8",
        "/__codex_news_images/reader-9.png": "reader-9",
    ]
    private static let readerImageAliases: [String: String] = [
        "reader-1": "multi-1",
        "reader-2": "multi-2",
        "reader-3": "multi-3",
        "reader-4": "multi-1",
        "reader-5": "multi-2",
        "reader-6": "multi-3",
        "reader-7": "multi-1",
        "reader-8": "multi-2",
        "reader-9": "multi-3",
    ]
    // Synthetic 64x48 colored patterns with one, two or three white bars.
    private static let imageData: [String: Data] = [
        "single": Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAYUlEQVR42u3asQ0AIAwDQe8/D4OxATSUtIjC91IWuNbJKi8ATnOk6gAAAAAAAAAAAAD8ArgFAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADCMAAAAAAAAAAAAAHgJ4Fu8tA0rN43nfgBNegAAAABJRU5ErkJggg==")!,
        "multi-1": Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAYUlEQVR42u3asQ0AIAwDwUyS/YdiF2goaSMK30tZ4FqndngF4La6ow4AAAAAAAAAAADAL4BXAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADDCAAAAAAAAAAAAIBJAN/ioR09aCt89jD+swAAAABJRU5ErkJggg==")!,
        "multi-2": Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAZklEQVR42u3aIQ4AIAgFUA7mYb2pJpuBoOm/v7ERSC+xQa3wFIDTzBFVAAAAAAAAAAAAAH4DXNfPh/MAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAIcRAAAAAAAAAAAAAF0A3+Kh2dgO3DZXm2hHAAAAAElFTkSuQmCC")!,
        "multi-3": Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAZUlEQVR42u3asQ0AIAgAQSZxHPefgjU0MZaWJBbcJ3RU10Ks5gWA25jZagAAAAAAAAAAAABUAbz6uQ8AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAcBgBAAAAAAAAAAAA4FkawGkDEQ6vqbgQOSsAAAAASUVORK5CYII=")!,
        "retry": Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAYUlEQVR42u3asQ0AIAwDwQzB/qNkNWgoaSMK30tZ4FqndngF4Narow4AAAAAAAAAAADAL4BXAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADDCAAAAAAAAAAAAIBJAN/ioR3v6sj4NWF15gAAAABJRU5ErkJggg==")!,
        "slow": Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAZElEQVR42u3asQkAMAgEQPcfJUNkNa3SpQ0p/h4E66setDo8BeAsa0cNAAAAAAAAAAAAgF8A11oKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAHAYAQAAAAAAAAAAAPAQwLd4aAagwz8pPC2+/gAAAABJRU5ErkJggg==")!,
    ]

    override class func canInit(with request: URLRequest) -> Bool {
        guard let scheme = request.url?.scheme?.lowercased() else { return false }
        return scheme == "http" || scheme == "https"
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    private func body() -> Data? {
        if let data = request.httpBody { return data }
        guard let stream = request.httpBodyStream else { return nil }
        stream.open()
        defer { stream.close() }
        var data = Data()
        var buffer = [UInt8](repeating: 0, count: 1024)
        while stream.hasBytesAvailable {
            let size = stream.read(&buffer, maxLength: buffer.count)
            if size < 0 || data.count + size > 65536 { return nil }
            if size == 0 { break }
            data.append(contentsOf: buffer.prefix(size))
        }
        return data
    }

    private func article(_ title: String, id: String, link: String, linkOverride: String? = nil, images: [String] = [], description: String? = nil, details: [String] = []) -> [String: Any] {
        ["title": "测试夹具·" + title, "tag": "测试夹具", "author": "本地验收",
         "description": (description ?? "这是隔离的资讯验收夹具，用于验证分页、搜索、失败保留与重试。不会作为真实线上资讯。") +
            images.map { "<img src=\"/__codex_news_images/\($0).png\" alt=\"测试夹具图片\">" }.joined(),
         "detailedDescription": details, "postId": id, "link": linkOverride ?? ("https://news.example.test/" + link),
         "pubDate": "2026-11-27T00:00:00Z"]
    }

    private func controlledOriginalURL() -> String {
        let raw = ProcessInfo.processInfo.environment["SCMOBIGLAS_TEST_ARTICLE_URL"] ?? ""
        guard let target = URLComponents(string: raw), target.scheme?.lowercased() == "http",
              target.host == "127.0.0.1", target.user == nil, target.password == nil,
              let port = target.port, (1024...65535).contains(port),
              target.percentEncodedPath == "/Case/%2FA",
              target.percentEncodedQuery == "sig=a%2Bb%3D&x=1&x=2", target.fragment == "fixture-target" else {
            return "fixture-unavailable:missing-original-server"
        }
        return raw
    }

    private func readerDetails() -> [String] {
        var parts = ["<h2>测试夹具·正文开头</h2><p>以下全部为本地合成来源内容。内容和图序用于阅读位置验收。</p>"]
        for number in 1...18 {
            let label = String(format: "第%03d段", number)
            let text = number == 7 || number == 14 ? "重复段落仍然保留。重复段落仍然保留。" :
                "\(label) · 正文位置标记。原文顺序、文字和图片均应保留；离开预览后继续阅读这一处。"
            parts.append("<p>\(text)</p>")
            if number <= 9 {
                parts.append("<img src=\"/__codex_news_images/reader-\(number).png\" alt=\"测试夹具正文第\(number)图\">")
            }
        }
        parts.append("<img src=\"/__codex_news_images/reader-1.png\" alt=\"测试夹具重复首图\">")
        let long = "测试夹具·长段开头。" + String(repeating: "长文内容保留", count: 500) +
            "\r\n\r\n测试夹具·长段末尾标记。"
        parts.append("<h2>测试夹具·有界长段</h2><p>\(long)</p>")
        parts.append("<script>不得显示或执行</script><iframe>不得显示嵌入内容</iframe>")
        parts.append("<h2>测试夹具·正文文末</h2><p>测试夹具·全部正文末尾标记。第九张和重复图片均已经保留。</p>")
        return parts
    }

    override func startLoading() {
        if let url = request.url, url.host == "news.citizenwiki.cn", startImageLoading(url) { return }
        guard request.httpMethod == "POST", let url = request.url, url.host == "news.citizenwiki.cn",
              url.path == "/v2/api/news" || url.path == "/v2/api/page_size",
              let data = body(),
              let input = (try? JSONSerialization.jsonObject(with: data)) as? [String: Any] else {
            client?.urlProtocol(self, didFailWithError: URLError(.notConnectedToInternet))
            return
        }
        let query = input["search_text"] as? String ?? ""
        let page = (input["page_number"] as? NSNumber)?.intValue ?? 1
        let isList = url.path == "/v2/api/news"
        let known = ["": "default", "fixture-refresh": "refresh", "fixture-alpha": "alpha", "fixture-retry": "retry", "fixture-count": "count", "fixture-images": "images", "fixture-headlines": "headlines", "fixture-slow-gallery": "slow-gallery", "fixture-reader": "reader", "fixture-reader-summary": "reader-summary", "fixture-reader-empty": "reader-empty", "fixture-reader-bad-link": "reader-bad-link", "fixture-challenge-header": "challenge-header", "fixture-ordinary-503": "ordinary-503"]
        let scenario = query.hasPrefix("fixture-long-") ? "long" : (known[query] ?? "other")
        let key = (isList ? "list:" : "info:") + scenario
        Self.lock.lock()
        let attempt = (Self.attempts[key] ?? 0) + 1
        Self.attempts[key] = attempt
        Self.lock.unlock()
        NetworkAcceptance.record("news-fixture-request", source: key, code: Int64(page))
        let recoveringDefault = query.isEmpty && Self.recoverDefaultAfterVerificationForAcceptance && attempt == 1
        let challengedAppend = query.isEmpty && page == 2 && Self.challengeAppendForAcceptance
        if isList && (scenario == "challenge-header" || scenario == "ordinary-503" || recoveringDefault || challengedAppend) {
            var fields = ["Content-Type": "text/html; charset=utf-8"]
            if scenario != "ordinary-503" { fields["cF-mItIgAtEd"] = "challenge" }
            let response = HTTPURLResponse(url: url, statusCode: 503, httpVersion: "HTTP/1.1", headerFields: fields)!
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            client?.urlProtocol(self, didLoad: Data("<html><title>Service unavailable</title></html>".utf8))
            client?.urlProtocolDidFinishLoading(self)
            return
        }
        var status = 200
        let result: Any
        if isList && (query == "fixture-retry" || scenario == "long") && attempt == 1 {
            status = 503
            result = ["fixtureError": true]
        } else if !isList && query == "fixture-count" && attempt == 1 {
            status = 500
            result = ["fixtureError": true]
        } else if !isList && scenario == "headlines" {
            result = ["total": 2, "totalPages": 1]
        } else if !isList {
            result = ["total": query.isEmpty || scenario == "images" ? 6 : (scenario == "other" ? 0 : 1),
                      "totalPages": query.isEmpty ? 2 : (scenario == "other" ? 0 : 1)]
        } else if query.isEmpty && page == 1 {
            result = [article("【每周简报】", id: "fixture-weekly", link: "weekly"),
                      article("【商店捆绑包】", id: "fixture-shop", link: "shop"),
                      article("无编号甲", id: "", link: "no-id?item=1#source")]
        } else if query.isEmpty && page == 2 {
            result = [article("【每周简报】", id: "fixture-weekly", link: "weekly"),
                      article("无编号乙", id: "", link: "no-id?item=2#source"),
                      article("分页末项", id: "fixture-last", link: "last", linkOverride: "fixture-unavailable:news")]
        } else if query == "fixture-reader" {
            result = [article("长文正文", id: "fixture-reader", link: "reader", linkOverride: controlledOriginalURL(),
                              description: "<p>测试夹具·这是来源摘要，详情使用提供的完整来源块。</p>", details: readerDetails())]
        } else if query == "fixture-reader-summary" {
            result = [article("仅有摘要", id: "fixture-reader-summary", link: "reader-summary",
                              description: "<p>测试夹具·来源摘要内容。未提供详情片段。</p>")]
        } else if query == "fixture-reader-empty" {
            result = [article("没有正文", id: "fixture-reader-empty", link: "reader-empty", description: "",
                              details: ["<script>不可展示</script>", "<iframe>不可展示</iframe>"])]
        } else if query == "fixture-reader-bad-link" {
            result = [article("原文失败", id: "fixture-reader-bad-link", link: "reader-bad-link", linkOverride: "fixture-unavailable:news",
                              description: "<p>测试夹具·失败摘要。</p>", details: ["<p>测试夹具·原文失败仍保留正文。</p>"])]
        } else if query == "fixture-slow-gallery" {
            result = [article("慢速轮播", id: "fixture-slow-gallery", link: "slow-gallery", images: ["slow", "multi-2"])]
        } else if query == "fixture-headlines" {
            let prefix = "PTU 第五波 · 测试宇宙服务器更新与已修复问题 · 构建 "
            result = [article(prefix + "13329268", id: "headline-a", link: "headline-a"),
                      article(prefix + "13320575", id: "headline-b", link: "headline-b", images: ["single"])]
        } else if query == "fixture-images" {
            result = [article("无图卡片", id: "fixture-zero", link: "zero"),
                      article("单图卡片", id: "fixture-single", link: "single", images: ["single"]),
                      article("多图卡片", id: "fixture-multi", link: "multi", images: ["multi-1", "multi-2", "multi-3"]),
                      article("重试图片", id: "fixture-image-retry", link: "image-retry", images: ["retry"]),
                      article("延迟图片", id: "fixture-image-slow", link: "image-slow", images: ["slow"]),
                      article("坏图卡片", id: "fixture-image-invalid", link: "image-invalid", images: ["invalid"])]
        } else if query == "fixture-refresh" && page == 1 {
            if attempt == 2 { status = 503; result = ["fixtureError": true] }
            else { result = [article(attempt == 1 ? "刷新前" : "刷新后", id: "refresh", link: "refresh")] }
        } else if query == "fixture-alpha" {
            result = [article("搜索甲", id: "fixture-alpha", link: "alpha")]
        } else if query == "fixture-retry" {
            result = [article("重试结果", id: "fixture-retry", link: "retry")]
        } else if query == "fixture-count" {
            result = [article("完整提交结果", id: "fixture-count", link: "count")]
        } else if scenario == "long" {
            result = [article("长查询结果", id: "fixture-long", link: "long")]
        } else {
            result = []
        }
        guard let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1", headerFields: ["Content-Type": "application/json"]),
              let payload = try? JSONSerialization.data(withJSONObject: result) else {
            client?.urlProtocol(self, didFailWithError: URLError(.badServerResponse))
            return
        }
        client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
        client?.urlProtocol(self, didLoad: payload)
        client?.urlProtocolDidFinishLoading(self)
    }

    private func startImageLoading(_ url: URL) -> Bool {
        guard request.httpMethod == "GET", url.scheme?.lowercased() == "https",
              let scenario = Self.imagePaths[url.path] else { return false }
        Self.lock.lock()
        let key = "image:" + scenario
        let attempt = (Self.attempts[key] ?? 0) + 1
        Self.attempts[key] = attempt
        Self.lock.unlock()
        loadingLock.lock()
        imageScenario = scenario
        loadingLock.unlock()
        NetworkAcceptance.record("news-image-fixture-request", source: scenario, code: Int64(attempt))
        let status = scenario == "retry" && attempt == 1 ? 503 : 200
        let imageName = Self.readerImageAliases[scenario] ?? scenario
        let payload = scenario == "invalid" ? Data([1, 2, 3, 4]) : Self.imageData[imageName]!
        let work = DispatchWorkItem { [weak self] in
            guard let self else { return }
            self.loadingLock.lock()
            if self.stopped { self.loadingLock.unlock(); return }
            self.imageCompleted = true
            self.pendingImage = nil
            self.loadingLock.unlock()
            guard let response = HTTPURLResponse(url: url, statusCode: status, httpVersion: "HTTP/1.1",
                                                 headerFields: ["Content-Type": "image/png", "Content-Length": "\(payload.count)"]) else { return }
            self.client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            self.client?.urlProtocol(self, didLoad: payload)
            self.client?.urlProtocolDidFinishLoading(self)
            NetworkAcceptance.record("news-image-fixture-complete", source: scenario, code: Int64(attempt))
        }
        loadingLock.lock()
        pendingImage = work
        let cancelled = stopped
        loadingLock.unlock()
        if cancelled { work.cancel() }
        else { DispatchQueue.global(qos: .userInitiated).asyncAfter(deadline: .now() + (scenario == "slow" ? 8 : 0), execute: work) }
        return true
    }

    override func stopLoading() {
        loadingLock.lock()
        stopped = true
        let pending = pendingImage
        pendingImage = nil
        let cancelledScenario = imageCompleted ? nil : imageScenario
        imageCompleted = true
        loadingLock.unlock()
        pending?.cancel()
        if let cancelledScenario { NetworkAcceptance.record("news-image-fixture-cancel", source: cancelledScenario) }
    }
}
#endif
