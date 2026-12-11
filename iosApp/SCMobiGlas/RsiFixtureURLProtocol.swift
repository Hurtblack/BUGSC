#if DEBUG
import CoreFoundation
import Foundation

/// Serves synthetic RSI account responses inside the offline UI acceptance session.
final class RsiFixtureURLProtocol: URLProtocol {
    enum Scenario: String {
        case accountFlow = "account-flow"
        case slowLogin = "slow-login"
    }

    typealias Trace = (String, Int64) -> Void

    private struct Settings {
        let scenario: Scenario
        let record: Trace
    }

    private struct State {
        var settings: Settings?
        var signIns: Int64 = 0
        var captchaRequests: Int64 = 0
        var codes: Int64 = 0
        var inventoryRound: Int64 = 0
        var buybackReads = 0
        var timerReads = 0
        var wbImages: Int64 = 0
        var assetPosts: Int64 = 0
    }

    private struct PendingSignIn {
        let attempt: Int64
        let work: DispatchWorkItem
        let record: Trace
    }

    private static let stateLock = NSLock()
    private static var state = State()
    private static let deliveryQueueKey = DispatchSpecificKey<Void>()
    private static let deliveryQueue: DispatchQueue = {
        let queue = DispatchQueue(label: "SCMobiGlas.RsiFixtureDelivery", qos: .userInitiated)
        queue.setSpecific(key: deliveryQueueKey, value: ())
        return queue
    }()

    // Client callbacks and these fields are confined to the delivery queue.
    private var stopped = false
    private var pendingSignIn: PendingSignIn?

    // Synthetic 64x48 patterns with different bars for the first image and refresh.
    private static let captchaImages = [
        Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAYUlEQVR42u3asQ0AIAwDwUyS/YdiF2goaSMK30tZ4FqndngF4La6ow4AAAAAAAAAAADAL4BXAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAADDCAAAAAAAAAAAAIBJAN/ioR09aCt89jD+swAAAABJRU5ErkJggg==")!,
        Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAEAAAAAwCAYAAAChS3wfAAAAZklEQVR42u3aIQ4AIAgFUA7mYb2pJpuBoOm/v7ERSC+xQa3wFIDTzBFVAAAAAAAAAAAAAH4DXNfPh/MAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAIcRAAAAAAAAAAAAAF0A3+Kh2dgO3DZXm2hHAAAAAElFTkSuQmCC")!,
    ]

    static func configure(scenario: Scenario, record: @escaping Trace) {
        withState { $0 = State(settings: Settings(scenario: scenario, record: record)) }
    }

    override class func canInit(with request: URLRequest) -> Bool {
        guard let scheme = request.url?.scheme?.lowercased() else { return false }
        return scheme == "http" || scheme == "https"
    }

    override class func canonicalRequest(for request: URLRequest) -> URLRequest { request }

    override func startLoading() {
        guard let settings = Self.withState({ $0.settings }) else {
            fail(.notConnectedToInternet)
            return
        }
        if settings.scenario == .accountFlow, request.httpMethod == "GET",
           let url = request.url, url.absoluteString == "https://exec.xyxyll.com/app.js" {
            let attempt = Self.withState { state in state.timerReads += 1; return state.timerReads }
            if attempt == 1 {
                let script = "INITIAL_OPEN_TIME = new Date('2026-06-09T00:00:00Z'); DESIGN_ONLINE_MIN = 65; DESIGN_OFFLINE_MIN = 120; CYCLE_DRIFT_MS = 226;"
                respond(Data(script.utf8), url: url, contentType: "application/javascript")
            } else { fail(.notConnectedToInternet) }
            return
        }
        guard let url = request.url,
              let target = URLComponents(url: url, resolvingAgainstBaseURL: false),
              target.scheme == "https", target.host == "robertsspaceindustries.com",
              target.port == nil, target.user == nil, target.password == nil, target.fragment == nil else {
            reject(settings)
            return
        }
        switch (request.httpMethod, target.percentEncodedPath, target.percentEncodedQuery) {
        case ("GET", "/", nil) where settings.scenario == .accountFlow:
            respond(Data("<html><head><meta name='csrf-token' content='fixture-csrf'></head></html>".utf8), url: url, contentType: "text/html")
        case ("POST", "/graphql", nil) where settings.scenario == .accountFlow:
            guard let body = jsonBody(), Self.nonBlank(body["query"]) else { invalidShape(settings); return }
            sendJSON(["data": ["account": ["isAnonymous": false, "displayname": "测试夹具·公民", "nickname": "fixture-pilot", "avatar": "/media/parity.png", "referral_code": "STAR-FIXTURE"]]], url: url)
        case ("GET", "/citizens/fixture-pilot", nil) where settings.scenario == .accountFlow:
            let html = "<html><body><p><span class='label'>Enlisted</span><strong class='value'>November 27, 2026</strong></p><p><span class='label'>Location</span><strong class='value'>Fixture Earth</strong></p><p><span class='label'>Fluency</span><strong class='value'>中文 English</strong></p></body></html>"
            respond(Data(html.utf8), url: url, contentType: "text/html")
        case ("GET", "/media/parity.png", nil) where settings.scenario == .accountFlow:
            respond(Self.captchaImages[1], url: url, contentType: "image/png")
        case ("GET", let path, _) where settings.scenario == .accountFlow && path.hasPrefix("/i/") && path.hasSuffix("/source.webp"):
            let attempt = Self.withState { state in state.wbImages += 1; return state.wbImages }
            settings.record("parity-wb-image", attempt)
            respond(attempt == 1 ? Data("invalid-image-fixture".utf8) : Self.captchaImages[1], url: url, contentType: "image/png")
        case ("POST", let path, nil) where settings.scenario == .accountFlow && ["/api/account/reclaimPledge", "/api/account/giftPledge", "/api/account/cancelGift"].contains(path):
            guard let body = jsonBody(), Self.nonBlank(body["pledge_id"]), request.value(forHTTPHeaderField: "x-csrf-token") == "fixture-csrf" else { invalidShape(settings); return }
            let attempt = Self.withState { state in state.assetPosts += 1; return state.assetPosts }
            settings.record("parity-asset-post", attempt)
            sendJSON(["success": 1, "code": "FIXTURE_SUCCESS"], url: url)
        case ("POST", "/api/launcher/v3/signin", nil):
            startSignIn(url, settings)
        case ("POST", "/api/launcher/v3/signin/captcha", nil) where settings.scenario == .accountFlow:
            sendCaptcha(url, settings)
        case ("POST", "/api/launcher/v3/signin/multiStep", nil) where settings.scenario == .accountFlow:
            submitCode(url, settings)
        case ("GET", "/en/account/buy-back-pledges", let query) where settings.scenario == .accountFlow:
            guard request.value(forHTTPHeaderField: "x-rsi-token")?.isEmpty == false else { invalidShape(settings); return }
            let html: String
            switch query {
            case "page=1&pagesize=20":
                let attempt = Self.withState { state in state.buybackReads += 1; return state.buybackReads }
                html = attempt == 1 ? "<h1>Sign in</h1>" : """
                    <article class="pledge"><h1>测试夹具·回购包</h1><dl><dt>Contained</dt><dd>Ship and Paint</dd>
                    <dt>Reclaim Date</dt><dd>2026-12-01</dd></dl></article><a href="?page=2">2</a>
                    """
            case "page=2&pagesize=20": html = "<h1>Buy Back Pledges</h1><p>You have no pledges available.</p>"
            default: reject(settings); return
            }
            respond(Data(html.utf8), url: url, contentType: "text/html")
        case ("GET", "/en/account/pledges", "page=1") where settings.scenario == .accountFlow:
            sendInventory(page: 1, url: url, settings: settings)
        case ("GET", "/en/account/pledges", "page=2") where settings.scenario == .accountFlow:
            sendInventory(page: 2, url: url, settings: settings)
        default:
            reject(settings)
        }
    }

    override func stopLoading() {
        let stop = { [self] in
            stopped = true
            guard let pending = pendingSignIn else { return }
            pendingSignIn = nil
            pending.work.cancel()
            pending.record("rsi-fixture-signin-cancelled", pending.attempt)
        }
        // Foundation can stop the protocol while handling a client callback.
        if Self.onDeliveryQueue {
            stop()
        } else {
            Self.deliveryQueue.sync(execute: stop)
        }
    }

    private static func withState<T>(_ update: (inout State) -> T) -> T {
        stateLock.lock()
        defer { stateLock.unlock() }
        return update(&state)
    }

    private static var onDeliveryQueue: Bool {
        DispatchQueue.getSpecific(key: deliveryQueueKey) != nil
    }

    private static func deliver(_ action: @escaping () -> Void) {
        if onDeliveryQueue {
            action()
        } else {
            deliveryQueue.async(execute: DispatchWorkItem(block: action))
        }
    }

    private func startSignIn(_ url: URL, _ settings: Settings) {
        guard let body = jsonBody(), Self.nonBlank(body["username"]), Self.nonBlank(body["password"]),
              let remember = body["remember"] as? NSNumber, CFGetTypeID(remember) == CFBooleanGetTypeID(),
              body["captcha"] is NSNull || Self.nonBlank(body["captcha"]) else {
            invalidShape(settings)
            return
        }
        let attempt = Self.withState { state in
            state.signIns += 1
            return state.signIns
        }
        settings.record("rsi-fixture-signin", attempt)
        if settings.scenario == .slowLogin {
            if attempt == 1 {
                delaySignIn(url, attempt: attempt, record: settings.record)
            } else {
                completeSignIn(url)
            }
            return
        }

        let needsCaptcha = body["captcha"] is NSNull
        sendJSON([
            "success": 0,
            "code": needsCaptcha ? "ErrCaptchaRequiredLauncher" : "ErrMultiStepRequired",
            "data": ["session_id": needsCaptcha ? "fixture-captcha-session" : "fixture-code-session",
                     "device_id": "fixture-rsi-device"],
        ], url: url)
    }

    private func delaySignIn(_ url: URL, attempt: Int64, record: @escaping Trace) {
        Self.deliver { [self] in
            guard !stopped else {
                record("rsi-fixture-signin-cancelled", attempt)
                return
            }
            let work = DispatchWorkItem { [weak self] in
                guard let self, !self.stopped else { return }
                self.pendingSignIn = nil
                self.completeSignIn(url)
            }
            pendingSignIn = PendingSignIn(attempt: attempt, work: work, record: record)
            Self.deliveryQueue.asyncAfter(deadline: .now() + 8, execute: work)
        }
    }

    private func sendCaptcha(_ url: URL, _ settings: Settings) {
        guard let body = jsonBody(), body.isEmpty else {
            invalidShape(settings)
            return
        }
        let attempt = Self.withState { state in
            state.captchaRequests += 1
            return state.captchaRequests
        }
        settings.record("rsi-fixture-captcha", attempt)
        let image = Self.captchaImages[Int((attempt - 1) % Int64(Self.captchaImages.count))]
        respond(image, url: url, contentType: "image/png")
    }

    private func submitCode(_ url: URL, _ settings: Settings) {
        guard let body = jsonBody(), ["code", "device_name", "device_type", "duration"].allSatisfy({ Self.nonBlank(body[$0]) }) else {
            invalidShape(settings)
            return
        }
        let attempt = Self.withState { state in
            state.codes += 1
            return state.codes
        }
        settings.record("rsi-fixture-code", attempt)
        completeSignIn(url)
    }

    private func completeSignIn(_ url: URL) {
        sendJSON([
            "success": 1,
            "msg": "测试夹具·RSI 登录成功",
            "data": ["session_id": "fixture-rsi-session", "device_id": "fixture-rsi-device"],
        ], url: url, cookie: "Rsi-Account-Auth=fixture-auth; Path=/; Secure")
    }

    private func sendInventory(page: Int, url: URL, settings: Settings) {
        let round = Self.withState { state in
            if page == 1 { state.inventoryRound += 1 }
            return state.inventoryRound
        }
        guard round > 0 else {
            reject(settings)
            return
        }
        settings.record("rsi-fixture-inventory", round * 100 + Int64(page))
        let contentType = "text/html; charset=utf-8"
        if round == 2 && page == 2 {
            let denied = "<html><head><title>Access denied</title></head><body></body></html>"
            respond(Data(denied.utf8), url: url, contentType: contentType)
            return
        }
        let prefix: String
        switch round {
        case 1: prefix = "A"
        case 2: prefix = "B"
        default: prefix = "C"
        }
        let item = "\(prefix)\(page)"
        let links = page == 1 ? "<a href='?page=1'>1</a><a href='./pledges?page=2'>2</a>" : "<a href='?page=2'>2</a>"
        let html = """
        <html><head><title>测试夹具·RSI 机库</title></head><body>
          <div class="row">
            <input class="js-pledge-id" value="fixture-item-\(item)">
            <input class="js-pledge-name" value="测试夹具·机库 \(item)">
            <input class="js-pledge-value" value="$60.29">
            <div class="image" style="background-image:url('/media/parity.png')"></div>
            <div class="date-col">Created: November 27, 2026</div>
            <div class="js-reclaim"></div><div class="js-gift"></div>
            <div class="with-images"><div class="item"><div class="title">测试夹具·子物品</div></div></div>
            <div class="title">120 Month Insurance</div>
          </div>
          \(links)
        </body></html>
        """
        respond(Data(html.utf8), url: url, contentType: contentType)
    }

    private static func nonBlank(_ value: Any?) -> Bool {
        guard let text = value as? String else { return false }
        return !text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private func jsonBody() -> [String: Any]? {
        guard let payload = bodyData() else { return nil }
        return (try? JSONSerialization.jsonObject(with: payload)) as? [String: Any]
    }

    private func bodyData() -> Data? {
        let limit = 65536
        if let body = request.httpBody { return body.count <= limit ? body : nil }
        guard let stream = request.httpBodyStream else { return nil }
        stream.open()
        defer { stream.close() }
        var body = Data()
        var buffer = [UInt8](repeating: 0, count: 1024)
        while stream.hasBytesAvailable {
            let count = stream.read(&buffer, maxLength: buffer.count)
            guard count >= 0, body.count + count <= limit else { return nil }
            if count == 0 { break }
            body.append(contentsOf: buffer.prefix(count))
        }
        return body
    }

    private func sendJSON(_ object: [String: Any], url: URL, cookie: String? = nil) {
        guard let data = try? JSONSerialization.data(withJSONObject: object) else {
            fail(.badServerResponse)
            return
        }
        respond(data, url: url, contentType: "application/json", cookie: cookie)
    }

    private func respond(_ data: Data, url: URL, contentType: String, cookie: String? = nil) {
        var headers = ["Content-Type": contentType, "Content-Length": String(data.count)]
        if let cookie { headers["Set-Cookie"] = cookie }
        guard let response = HTTPURLResponse(url: url, statusCode: 200, httpVersion: "HTTP/1.1", headerFields: headers) else {
            fail(.badServerResponse)
            return
        }
        Self.deliver { [self] in
            guard !stopped else { return }
            client?.urlProtocol(self, didReceive: response, cacheStoragePolicy: .notAllowed)
            guard !stopped else { return }
            client?.urlProtocol(self, didLoad: data)
            guard !stopped else { return }
            client?.urlProtocolDidFinishLoading(self)
        }
    }

    private func reject(_ settings: Settings) {
        settings.record("rsi-fixture-rejected", 0)
        fail(.notConnectedToInternet)
    }

    private func invalidShape(_ settings: Settings) {
        settings.record("rsi-fixture-shape-invalid", 0)
        fail(.cannotParseResponse)
    }

    private func fail(_ code: URLError.Code) {
        Self.deliver { [self] in
            guard !stopped else { return }
            client?.urlProtocol(self, didFailWithError: URLError(code))
        }
    }
}
#endif
