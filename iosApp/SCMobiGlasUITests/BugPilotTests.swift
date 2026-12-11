import XCTest
import UIKit

final class BugPilotTests: XCTestCase {
    override func setUp() {
        super.setUp()
        continueAfterFailure = false
        XCUIDevice.shared.orientation = .portrait
    }

    override func tearDown() {
        if let run = testRun, run.failureCount > 0 {
            let app = XCUIApplication()
            attach(app, "Failure state")
            print("Failure accessibility hierarchy: \(app.debugDescription)")
            let tree = XCTAttachment(string: app.debugDescription)
            tree.name = "Accessibility hierarchy"
            tree.lifetime = .keepAlways
            add(tree)
        }
        XCUIDevice.shared.orientation = .portrait
        super.tearDown()
    }

    func testSearchDetailsAndFavoriteSurviveRestart() {
        let app = XCUIApplication()
        app.launchArguments.append("--test-retained-bug-tool")
        configureParityOffline(app)
        launchAndCheck(app)
        openBugs(app)
        let search = app.textViews.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        search.typeText("NVIDIA")
        let title = app.staticTexts["进入副本后黑屏但有声音"].firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        title.tap()
        let keyboardHidden = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.keyboards.firstMatch)
        XCTAssertEqual(XCTWaiter.wait(for: [keyboardHidden], timeout: 5), .completed)
        XCTAssertTrue(app.staticTexts["解决步骤"].firstMatch.isHittable)
        attach(app, "BUG detail solution steps")
        let favorite = app.buttons["收藏"].firstMatch
        let unfavorite = app.buttons["取消收藏"].firstMatch
        scrollTo(app.buttons.matching(NSPredicate(format: "label IN %@", ["收藏", "取消收藏"])).firstMatch, in: app)
        if unfavorite.isHittable { unfavorite.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap() }
        XCTAssertTrue(favorite.waitForExistence(timeout: 5))
        favorite.tap()
        XCTAssertTrue(app.buttons["取消收藏"].firstMatch.waitForExistence(timeout: 5))
        app.terminate()
        launchAndCheck(app)
        openBugs(app)
        app.buttons["仅收藏"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "NVIDIA", in: app)
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        title.tap()
        scrollTo(app.buttons["取消收藏"].firstMatch, in: app)
        attach(app, "Favorite after process restart")
    }

    func testEmptySearchAndHardwareFilter() {
        let app = XCUIApplication()
        app.launchArguments.append("--test-retained-bug-tool")
        configureParityOffline(app)
        launchAndCheck(app)
        openBugs(app)
        let search = app.textViews.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 10))
        search.tap()
        search.typeText("zzzzzz")
        XCTAssertTrue(app.staticTexts["没有符合条件的问题"].firstMatch.waitForExistence(timeout: 5))
        // Compose exposes the current text through label. Verify deletion before
        // typing the next query; bundled delete/type events can lose a key on iOS.
        for _ in 0..<3 where !search.label.isEmpty {
            search.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: search.label.count + 1))
        }
        XCTAssertEqual(search.label, "")
        search.typeText("NVIDIA")
        app.buttons["收起键盘"].firstMatch.tap()
        let title = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "进入副本后黑屏但有声音")).firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        app.buttons["GPU: 不限"].firstMatch.tap()
        app.buttons["AMD"].firstMatch.tap()
        let removed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: title)
        XCTAssertEqual(XCTWaiter.wait(for: [removed], timeout: 5), .completed)
        app.buttons["GPU: AMD"].firstMatch.tap()
        app.buttons["NVIDIA"].firstMatch.tap()
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        let originalY = title.frame.minY
        attach(app, "BUG filtered list")
        title.tap()
        let steps = app.staticTexts["解决步骤"].firstMatch
        XCTAssertTrue(steps.waitForExistence(timeout: 5))
        XCTAssertTrue(steps.isHittable)
        XCTAssertFalse(search.exists)
        attach(app, "BUG compact detail")
        app.buttons["返回"].firstMatch.tap()
        XCTAssertTrue(search.waitForExistence(timeout: 5))
        XCTAssertEqual(search.label, "NVIDIA")
        XCTAssertTrue(app.buttons["GPU: NVIDIA"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(title.exists)
        XCTAssertEqual(title.frame.minY, originalY, accuracy: 2)
        attach(app, "BUG restored list")
        app.buttons["返回工具"].firstMatch.tap()
        openBugs(app)
        XCTAssertEqual(search.label, "NVIDIA")
        XCTAssertTrue(app.buttons["GPU: NVIDIA"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(title.exists)
        selectSection("查询", in: app)
        selectSection("工具", in: app)
        openBugs(app)
        XCTAssertEqual(search.label, "NVIDIA")
        XCTAssertTrue(app.buttons["GPU: NVIDIA"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(title.exists)
        attach(app, "Search and hardware filter restored after navigation")
    }

    func testIssueCouncilTemplateAndExternalNavigation() {
        let app = XCUIApplication()
        app.launchArguments.append("--test-retained-bug-tool")
        launchAndCheck(app)
        openBugs(app)
        fill(app.textViews.firstMatch, with: "NVIDIA", in: app)
        let title = app.staticTexts["进入副本后黑屏但有声音"].firstMatch
        XCTAssertTrue(title.waitForExistence(timeout: 5))
        title.tap()
        let copy = app.buttons["复制 IC 模板"].firstMatch
        scrollTo(copy, in: app)
        copy.tap()
        XCTAssertTrue(app.staticTexts["已复制 IC 模板，请在官网核对后提交"].firstMatch.waitForExistence(timeout: 5))
        let open = app.buttons["打开 Issue Council 官网"].firstMatch
        scrollTo(open, in: app)
        attach(app, "Issue Council template copied")
        open.tap()
        let browser = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        let browserOpened = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "state == %d", XCUIApplication.State.runningForeground.rawValue), object: browser)
        XCTAssertEqual(XCTWaiter.wait(for: [browserOpened], timeout: 10), .completed)
        app.activate()
        XCTAssertTrue(app.staticTexts["已打开 Issue Council，尚未提交报告"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Returned from Issue Council without submitting")
    }

    func testLocalSubmissionShareImportAndRestart() throws {
        let app = XCUIApplication()
        app.launchArguments.append("--test-retained-bug-tool")
        configureParityOffline(app)
        launchAndCheck(app)
        openBugs(app)
        let token = String(Int(Date().timeIntervalSince1970))
        let title = "Local BUG " + token
        app.buttons["本地投稿"].firstMatch.tap()
        app.buttons["保存到本机"].firstMatch.tap()
        // Validation keeps the draft open and does not create a record.
        XCTAssertTrue(app.buttons["保存到本机"].firstMatch.exists)
        fillField("标题（必填）", with: title, in: app)
        fillField("摘要（必填）", with: "中文摘要 \"quoted\"", in: app)
        fillField("解决步骤（每行一条，必填）", with: "第一步\nSecond step", in: app)
        app.buttons["保存到本机"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["已保存到本机"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Local submission saved")
        let favorite = app.buttons["收藏"].firstMatch
        scrollTo(favorite, in: app)
        favorite.tap()
        XCTAssertTrue(app.buttons["取消收藏"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Local submission favorited before import")
        let export = app.buttons["导出分享码"].firstMatch
        scrollTo(export, in: app)
        export.tap()
        let exported = app.textViews.matching(NSPredicate(format: "label BEGINSWITH %@", "BUG|")).firstMatch
        XCTAssertTrue(exported.waitForExistence(timeout: 5))
        let code = exported.label
        XCTAssertTrue(code.hasPrefix("BUG|"))
        let data = try XCTUnwrap(Data(base64Encoded: String(code.dropFirst(4))))
        let envelope = try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
        let bug = try XCTUnwrap(envelope["bug"] as? [String: Any])
        XCTAssertEqual(envelope["version"] as? Int, 1)
        XCTAssertEqual(envelope["type"] as? String, "bug-share")
        XCTAssertEqual(bug["title"] as? String, title)
        XCTAssertEqual(bug["summary"] as? String, "中文摘要 \"quoted\"")
        XCTAssertEqual(bug["steps"] as? [String], ["第一步", "Second step"])
        app.buttons["复制分享码"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["分享码已复制"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Share code exported and copied")
        app.buttons["关闭"].firstMatch.tap()
        var updatedBug = bug
        updatedBug["summary"] = "Updated summary " + token
        let replacement: [String: Any] = ["version": 1, "type": "bug-share", "exportedAt": 1, "bug": updatedBug]
        let overwriteCode = "BUG|" + (try JSONSerialization.data(withJSONObject: replacement)).base64EncodedString()
        scrollTo(app.buttons["导入分享码"].firstMatch, in: app)
        app.buttons["导入分享码"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: overwriteCode, in: app)
        app.buttons["预览导入"].firstMatch.tap()
        XCTAssertTrue(app.buttons["确认覆盖"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["取消"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["已覆盖本地投稿"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["中文摘要 \"quoted\""].firstMatch.waitForExistence(timeout: 5))
        scrollTo(app.buttons["导入分享码"].firstMatch, in: app)
        app.buttons["导入分享码"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: overwriteCode, in: app)
        app.buttons["预览导入"].firstMatch.tap()
        app.buttons["确认覆盖"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["已覆盖本地投稿"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["Updated summary " + token].firstMatch.waitForExistence(timeout: 5))

        // Independent JSON/Base64 encoder reproduces Android's legacy envelope.
        var importedBug = bug
        importedBug["id"] = "android_fixture_" + token
        importedBug["title"] = "Imported BUG " + token
        let legacy: [String: Any] = ["version": 1, "type": "bug-share", "exportedAt": 1, "bug": importedBug]
        let incoming = "BUG|" + (try JSONSerialization.data(withJSONObject: legacy)).base64EncodedString()
        scrollTo(app.buttons["导入分享码"].firstMatch, in: app)
        app.buttons["导入分享码"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "BUG|invalid", in: app)
        app.buttons["预览导入"].firstMatch.tap()
        XCTAssertFalse(app.buttons["确认导入"].firstMatch.exists)
        let input = app.textViews.firstMatch
        input.tap()
        for _ in 0..<3 where !input.label.isEmpty {
            input.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: input.label.count + 1))
        }
        XCTAssertEqual(input.label, "")
        input.typeText(incoming)
        app.buttons["收起键盘"].firstMatch.tap()
        app.buttons["预览导入"].firstMatch.tap()
        XCTAssertTrue(app.buttons["确认导入"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["确认导入"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["已导入到本机"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Independent legacy share code imported")
        app.terminate()
        launchAndCheck(app)
        openBugs(app)
        fill(app.textViews.firstMatch, with: token, in: app)
        app.buttons["收起键盘"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts[title].firstMatch.waitForExistence(timeout: 5))
        app.staticTexts[title].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["Updated summary " + token].firstMatch.waitForExistence(timeout: 5))
        scrollTo(app.buttons["取消收藏"].firstMatch, in: app)
        // Back is in the scrolling detail header.
        for _ in 0..<6 where !app.buttons["返回"].firstMatch.isHittable { app.swipeDown() }
        app.buttons["返回"].firstMatch.tap()
        let importedTitle = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Imported BUG " + token)).firstMatch
        XCTAssertTrue(importedTitle.waitForExistence(timeout: 5))
        importedTitle.tap()
        scrollTo(app.staticTexts["Second step"].firstMatch, in: app)
        attach(app, "Submission and import survived restart")
    }

    func testWbLocalSearchRestartAndNavigation() throws {
        let app = XCUIApplication()
        launchAndCheck(app)
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        let card = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "船只升级，")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        let shipName = String(card.label.dropFirst("船只升级，".count))
        XCTAssertFalse(shipName.isEmpty)
        let search = app.textViews.firstMatch
        fill(search, with: "no-matching-wb-ship", in: app)
        XCTAssertTrue(app.staticTexts["没有匹配的折扣船"].firstMatch.waitForExistence(timeout: 5))
        clear(search)
        fill(search, with: shipName, in: app)
        let ship = app.staticTexts[shipName].firstMatch
        XCTAssertTrue(ship.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "原价 USD ")).firstMatch.exists)
        app.buttons["返回工具"].firstMatch.tap()
        openWb(app)
        XCTAssertEqual(search.label, shipName)
        selectSection("查询", in: app)
        selectSection("工具", in: app)
        openWb(app)
        XCTAssertEqual(search.label, shipName)
        attach(app, "WB search restored after navigation and tabs")
        app.terminate()
        launchAndCheck(app)
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        fill(app.textViews.firstMatch, with: shipName, in: app)
        XCTAssertTrue(ship.waitForExistence(timeout: 5))
        let upgrades = app.buttons["船只升级，\(shipName)"].firstMatch
        scrollTo(upgrades, in: app)
        upgrades.tap()
        let browser = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        let foreground = XCTNSPredicateExpectation(predicate: NSPredicate(format: "state == %d", XCUIApplication.State.runningForeground.rawValue), object: browser)
        XCTAssertEqual(XCTWaiter.wait(for: [foreground], timeout: 10), .completed)
        app.activate()
        attach(app, "WB returned from ship upgrades")
    }

    func testWbRealtimeRefreshReportsResultAndPreservesSnapshot() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        let timestamp = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "更新于 ")).firstMatch
        let previousTimestamp = timestamp.label
        app.buttons["实时刷新"].firstMatch.tap()
        let terminal = app.staticTexts.matching(NSPredicate(format: "label IN %@", [
            "刷新完成", "远端数据较旧，保留当前版本", "刷新失败，已保留当前数据", "刷新超时，已保留当前数据"
        ])).firstMatch
        XCTAssertTrue(terminal.waitForExistence(timeout: 75))
        let succeeded = terminal.label == "刷新完成"
        if succeeded {
            XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "来源：RSI 实时")).firstMatch.exists)
        } else {
            XCTAssertEqual(timestamp.label, previousTimestamp)
            XCTAssertTrue(app.buttons["重试"].firstMatch.exists || terminal.label == "远端数据较旧，保留当前版本")
        }
        let refreshedTimestamp = timestamp.label
        attach(app, "WB actual realtime refresh result")
        app.terminate()
        launchAndCheck(app)
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        XCTAssertEqual(timestamp.label, refreshedTimestamp)
        if succeeded {
            XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "来源：本地缓存")).firstMatch.exists)
        }
        attach(app, "WB snapshot after restart")
    }

    func testCompactHangarCountdownAndReminderPlacement() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        openTimer(app)
        let clock = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "[0-9]{2}:[0-9]{2}:[0-9]{2}")).firstMatch
        XCTAssertTrue(clock.waitForExistence(timeout: 10))
        XCTAssertTrue(clock.isHittable)
        for index in 1...5 {
            let lamp = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "当前第\(index)盏灯")).firstMatch
            XCTAssertTrue(lamp.exists)
            XCTAssertGreaterThanOrEqual(lamp.frame.minY, clock.frame.maxY)
        }
        let schedule = app.buttons["设置本地通知提醒"].firstMatch
        XCTAssertTrue(schedule.exists)
        XCTAssertLessThan(schedule.frame.maxY, contentBottom(in: app))
        attach(app, "Hangar countdown and reminder")
    }

    func testTimerCalibrationCodesAndForegroundRecovery() throws {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        openTimer(app)
        let save = app.buttons["保存校准"].firstMatch
        XCTAssertTrue(save.waitForExistence(timeout: 15))
        let enabled = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: save)
        XCTAssertEqual(XCTWaiter.wait(for: [enabled], timeout: 40), .completed)
        // A fresh manual draft starts with five red lights. The currently synced
        // lights are separate and may differ until this explicit save.
        scrollTo(save, in: app)
        save.tap()
        XCTAssertTrue(app.staticTexts["校准已保存"].firstMatch.waitForExistence(timeout: 5))
        let closed = app.staticTexts["行政机库关闭"].firstMatch
        for _ in 0..<8 where !closed.isHittable { app.swipeDown() }
        XCTAssertTrue(closed.isHittable)
        attach(app, "Hangar closed phase")
        scrollTo(app.buttons["复制校准码"].firstMatch, in: app)
        app.buttons["复制校准码"].firstMatch.tap()
        let field = app.textViews.element(boundBy: app.textViews.count - 1)
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        let manualCode = field.label
        let manual = try timerEnvelope(manualCode)
        XCTAssertEqual(manual["version"] as? Int, 2)
        XCTAssertEqual(manual["lights"] as? [String], Array(repeating: "red", count: 5))
        let rule = try XCTUnwrap(manual["rule"] as? [String: Int])
        XCTAssertEqual(rule, ["redToGreen": 24, "greenToGray": 12, "grayHold": 5])
        attach(app, "Timer manual calibration and Android compatible export")

        app.buttons["清空校准码"].firstMatch.tap()
        XCTAssertEqual(field.label, "")
        field.tap()
        field.typeText("CAL|invalid")
        app.buttons["收起键盘"].firstMatch.tap()
        scrollTo(app.buttons["应用校准码"].firstMatch, in: app)
        app.buttons["应用校准码"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "保存失败，继续使用原校准")).firstMatch.waitForExistence(timeout: 5))
        app.buttons["复制校准码"].firstMatch.tap()
        let retained = try timerEnvelope(field.label)
        XCTAssertEqual(retained["confirmedAt"] as? Int, manual["confirmedAt"] as? Int)
        XCTAssertEqual(retained["lights"] as? [String], Array(repeating: "red", count: 5))

        // Independently encode the released Android v1 format.
        let confirmedAt = Int(Date().timeIntervalSince1970) - 5
        let legacy: [String: Any] = ["version": 1, "confirmedAt": confirmedAt,
            "rule": rule, "lights": Array(repeating: "green", count: 5)]
        let legacyCode = "CAL|" + (try JSONSerialization.data(withJSONObject: legacy)).base64EncodedString()
        app.buttons["清空校准码"].firstMatch.tap()
        XCTAssertEqual(field.label, "")
        field.tap()
        field.typeText(legacyCode)
        app.buttons["收起键盘"].firstMatch.tap()
        scrollTo(app.buttons["应用校准码"].firstMatch, in: app)
        app.buttons["应用校准码"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["校准已保存"].firstMatch.waitForExistence(timeout: 5))
        for _ in 0..<8 where !app.staticTexts["行政机库开启"].firstMatch.isHittable { app.swipeDown() }
        XCTAssertTrue(app.staticTexts["行政机库开启"].firstMatch.waitForExistence(timeout: 5))
        let before = try visibleTimerSeconds(in: app)
        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 3)
        app.activate()
        let foreground = XCTNSPredicateExpectation(
            predicate: NSPredicate(format: "state == %d", XCUIApplication.State.runningForeground.rawValue), object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [foreground], timeout: 5), .completed)
        XCTAssertTrue(app.staticTexts["行政机库开启"].firstMatch.waitForExistence(timeout: 5))
        let after = try visibleTimerSeconds(in: app)
        XCTAssertGreaterThanOrEqual(before - after, 2)
        XCTAssertLessThan(before - after, 30)
        Thread.sleep(forTimeInterval: 1)
        attach(app, "Timer recalculated after foreground return")
        app.terminate()
        launchAndCheck(app)
        openTimer(app)
        // Entry sync is retained product behavior. It may publish a newer anchor;
        // restart must still expose a usable confirmed state and export.
        let copy = app.buttons["复制校准码"].firstMatch
        scrollTo(copy, in: app)
        let canCopy = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: copy)
        XCTAssertEqual(XCTWaiter.wait(for: [canCopy], timeout: 40), .completed)
        copy.tap()
        let restored = try timerEnvelope(app.textViews.matching(NSPredicate(format: "label BEGINSWITH %@", "CAL|")).firstMatch.label)
        XCTAssertEqual(restored["version"] as? Int, 2)
        XCTAssertEqual((restored["lights"] as? [String])?.count, 5)
        attach(app, "Timer restored after process restart")
    }

    func testBlueprintQualityCalculationsAndNavigationRestore() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openBlueprints(app)
        let name = "Arclight \"Desert Shadow\" Pistol"
        fill(app.textViews.firstMatch, with: name, in: app)
        let item = app.staticTexts[name].firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 15))
        item.tap()
        let normal = blueprintStat("武器 DPS：基础210.00，强化210.00，无变化", in: app)
        scrollCatalogTo(normal, in: app)
        scrollCatalogBackTo(app.buttons["全部品质 1000"].firstMatch, in: app)
        app.buttons["全部品质 1000"].firstMatch.tap()
        let enhanced = blueprintStat("武器 DPS：基础210.00，强化252.84，变化+20.40%", in: app)
        scrollCatalogTo(enhanced, in: app)
        attach(app, "Blueprint weapon quality 1000 and derived DPS")
        scrollCatalogBackTo(app.buttons["全部品质 0"].firstMatch, in: app)
        app.buttons["全部品质 0"].firstMatch.tap()
        let low = blueprintStat("武器 DPS：基础210.00，强化170.94，变化-18.60%", in: app)
        scrollCatalogTo(low, in: app)
        XCTAssertTrue(app.buttons["返回列表"].firstMatch.isHittable)
        app.buttons["返回列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, name)
        XCTAssertTrue(item.waitForExistence(timeout: 5))
        item.tap()
        scrollCatalogTo(low, in: app)
        attach(app, "Blueprint quality draft retained after returning to list")
    }

    func testBlueprintMaterialFilterAndGuidMissionNavigation() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openBlueprints(app)
        fill(app.textViews.firstMatch, with: "Beryl", in: app)
        app.buttons["载具"].firstMatch.tap()
        let bolide = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "\nBolide\n")).firstMatch
        scrollBlueprintCard(bolide, in: app)
        attach(app, "Material filter card before selection")
        bolide.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(app.buttons["返回列表"].firstMatch.waitForExistence(timeout: 5))
        let quality = app.buttons["全部品质 1000"].firstMatch
        scrollCatalogTo(quality, in: app)
        quality.tap()
        attach(app, "Bolide recipe and material quality presets")
        scrollCatalogTo(app.staticTexts["影响：电力点数 (Power Pips)"].firstMatch, in: app)
        attach(app, "Quality input names its affected attribute")
        let power = blueprintStat("电力点数 (Power Pips)：基础20.0，强化23.0，变化+3", in: app)
        scrollCatalogTo(power, in: app)
        attach(app, "Bolide power comparison after quality adjustment")
        let mission = app.staticTexts["约里特卷宗：海伯利安项目[蓝图]"].firstMatch
        scrollCatalogTo(mission, in: app)
        mission.tap()
        XCTAssertTrue(app.buttons["返回蓝图"].firstMatch.waitForExistence(timeout: 5))
        scrollCatalogTo(app.staticTexts["赏金报酬：771,000 aUEC"].firstMatch, in: app)
        attach(app, "Blueprint opened linked mission by real GUID")
        let reward = app.buttons.matching(NSPredicate(format: "label ENDSWITH %@", " · Bolide")).firstMatch
        scrollCatalogTo(reward, in: app)
        reward.tap()
        XCTAssertTrue(app.buttons["返回任务"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["返回任务"].firstMatch.isHittable)
        app.buttons["返回任务"].firstMatch.tap()
        XCTAssertTrue(reward.waitForExistence(timeout: 10))
        XCTAssertTrue(reward.isHittable)
        attach(app, "Mission reward visible after returning from linked blueprint")
        let backToBlueprint = app.buttons["返回蓝图"].firstMatch
        XCTAssertTrue(backToBlueprint.isHittable, "Back must be reachable from the last reward")
        backToBlueprint.tap()
        XCTAssertTrue(mission.waitForExistence(timeout: 5))
        XCTAssertTrue(mission.isHittable, "Returning from a repeated blueprint must restore the original detail position")
        attach(app, "Blueprint mission link visible after returning")
        scrollCatalogBackTo(power, in: app)
        app.buttons["返回列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "Beryl")
        XCTAssertTrue(app.buttons["✓ 载具"].firstMatch.exists)
        app.buttons["返回查询"].firstMatch.tap()
        app.staticTexts["蓝图图鉴"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "Beryl")
        XCTAssertTrue(app.buttons["✓ 载具"].firstMatch.exists)
        selectSection("工具", in: app)
        selectSection("查询", in: app)
        app.staticTexts["蓝图图鉴"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "Beryl")
        XCTAssertTrue(app.buttons["✓ 载具"].firstMatch.exists)
        attach(app, "Blueprint search and material category filter restored")
    }

    func testShipSearchKeepsSelected600iVariant() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openShips(app)
        fill(app.textViews.firstMatch, with: "600i", in: app)
        let exploration = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "600i 探索版")).firstMatch
        let touring = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "600i 旅行版")).firstMatch
        XCTAssertTrue(exploration.waitForExistence(timeout: 10))
        XCTAssertTrue(touring.exists)
        attach(app, "Ship search 600i variants")
        exploration.tap()
        XCTAssertTrue(app.staticTexts["600i 探索版"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["本地打包数据"].firstMatch.exists)
        attach(app, "Ship search 600i Exploration detail")
        app.buttons["返回飞船列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "600i")
        XCTAssertTrue(exploration.isHittable)
        XCTAssertTrue(touring.isHittable)
    }

    func testShipLocalDetailsAndNavigationRestore() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openShips(app)
        fill(app.textViews.firstMatch, with: "no-matching-ship-42", in: app)
        XCTAssertTrue(app.staticTexts["没有匹配的本地飞船"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["清空搜索"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "北极星", in: app)
        let polaris = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "北极星", "Polaris")).firstMatch
        XCTAssertTrue(polaris.waitForExistence(timeout: 5))
        polaris.tap()
        XCTAssertTrue(app.staticTexts["本地打包数据"].firstMatch.waitForExistence(timeout: 10))
        scrollCatalogTo(app.staticTexts["制造商：Roberts Space Industries"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["尺寸等级：6"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["船员：6,12"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["货舱：576 SCU"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["长：166 m"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["宽：82 m"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["高：35 m"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["商店参考价：$975.00"].firstMatch, in: app)
        attach(app, "Polaris source-backed local dimensions crew and price")
        let end = app.staticTexts["槽位列表结束"].firstMatch
        scrollCatalogTo(end, in: app)
        XCTAssertTrue(app.buttons["返回飞船列表"].firstMatch.isHittable)
        app.buttons["返回飞船列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        polaris.tap()
        XCTAssertTrue(end.waitForExistence(timeout: 10))
        XCTAssertTrue(end.isHittable, "Returning to the selected ship must restore its detail position")
        attach(app, "Ship detail position restored from summary list")
        app.buttons["返回飞船列表"].firstMatch.tap()
        app.buttons["返回查询"].firstMatch.tap()
        openShips(app)
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        selectSection("工具", in: app)
        openShips(app)
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        XCTAssertTrue(polaris.waitForExistence(timeout: 5))
        polaris.tap()
        let official = app.buttons["打开飞船官网"].firstMatch
        scrollCatalogBackTo(official, in: app)
        official.tap()
        let browser = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        let foreground = XCTNSPredicateExpectation(predicate: NSPredicate(format: "state == %d", XCUIApplication.State.runningForeground.rawValue), object: browser)
        XCTAssertEqual(XCTWaiter.wait(for: [foreground], timeout: 10), .completed)
        app.activate()
        XCTAssertTrue(app.buttons["返回飞船列表"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Local ship returned from its official website")
    }

    func testShipVariantsAllSlotsAndMissingData() {
        let app = XCUIApplication()
        let runID = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = runID
        print("SCMShipNetworkAcceptance runID=\(runID)")
        launchAndCheck(app)
        openShips(app)
        fill(app.textViews.firstMatch, with: "F8C Lightning", in: app)
        let f8 = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND NOT (label CONTAINS %@)", "F8C Lightning", "Executive")).firstMatch
        XCTAssertTrue(f8.waitForExistence(timeout: 5))
        f8.tap()
        scrollCatalogTo(app.staticTexts["制造商：Anvil Aerospace"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["尺寸等级：2"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["枪位来源：SC Wiki 展开枪位"].firstMatch, in: app)
        let lastGun = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "wiki_weapon_7")).firstMatch
        scrollCatalogTo(lastGun, in: app)
        scrollCatalogTo(app.staticTexts["槽位列表结束"].firstMatch, in: app)
        attach(app, "F8C final ordered Wiki gun slot remains reachable")
        app.buttons["返回飞船列表"].firstMatch.tap()
        app.buttons["清空搜索"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "锐轮", in: app)
        let railen = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Railen")).firstMatch
        XCTAssertTrue(railen.waitForExistence(timeout: 5))
        railen.tap()
        scrollCatalogTo(app.staticTexts["货舱：640 SCU"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["商店参考价：$400.00"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["暂无本地槽位资料"].firstMatch, in: app)
        attach(app, "Railen alias resolves a UEX-only ship without invented equipment")
        app.buttons["返回飞船列表"].firstMatch.tap()
        app.buttons["清空搜索"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "S-65", in: app)
        let stingray = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "S-65 Stingray")).firstMatch
        XCTAssertTrue(stingray.waitForExistence(timeout: 5))
        stingray.tap()
        scrollCatalogTo(app.staticTexts["商店参考价：$175.00"].firstMatch, in: app)
        XCTAssertFalse(app.staticTexts["长：0 m"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["船员：0"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["货舱：0 SCU"].firstMatch.exists)
        scrollCatalogTo(app.staticTexts["暂无本地槽位资料"].firstMatch, in: app)
        attach(app, "Stingray missing local fields remain unavailable")
    }

    func testShipLoadoutCompatibilityPowerAndDraftRestore() {
        defer { XCUIDevice.shared.orientation = .portrait }
        let app = XCUIApplication()
        launchAndCheck(app)
        openShips(app)
        fill(app.textViews.firstMatch, with: "F8C Lightning", in: app)
        let ship = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND NOT (label CONTAINS %@)", "F8C Lightning", "Executive")).firstMatch
        XCTAssertTrue(ship.waitForExistence(timeout: 5))
        ship.tap()
        enterShipLoadout(app)
        chooseLoadoutCategory("武器", in: app)
        let choose = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "选择组件：武器 · S2")).firstMatch
        if !choose.exists { print("F8C weapon category accessibility: " + app.debugDescription) }
        scrollLoadoutTo(choose, in: app)
        let chosenSlotLabel = choose.label
        choose.tap()
        XCTAssertTrue(app.buttons["返回配装槽位"].firstMatch.waitForExistence(timeout: 5))
        fill(app.textViews.firstMatch, with: "Omnisky", in: app)
        let compatible = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", "安装组件 ", "Omnisky VI Cannon")).firstMatch
        XCTAssertFalse(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", "安装组件 ", "Omnisky IX Cannon")).firstMatch.exists)
        scrollLoadoutTo(compatible, in: app)
        XCUIDevice.shared.orientation = .landscapeLeft
        XCTAssertTrue(app.buttons["返回配装槽位"].firstMatch.waitForExistence(timeout: 10), "Rotating across the shell breakpoint must preserve the picker")
        let pickerTop = loadoutViewportTop(in: app)
        let pickerBottom = contentBottom(in: app)
        let swipeStart = (pickerTop + (pickerBottom - pickerTop) * 0.60) / app.frame.height
        let swipeEnd = (pickerTop + 4) / app.frame.height
        for _ in 0..<12 {
            if compatible.exists && compatible.isHittable { break }
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: swipeStart))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.75, dy: swipeEnd)), withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(compatible.waitForExistence(timeout: 5))
        XCTAssertTrue(compatible.isHittable, "A compatible component must remain installable in landscape")
        attach(app, "Landscape component picker preserves the active ship and search")
        compatible.tap()
        XCUIDevice.shared.orientation = .portrait
        XCTAssertTrue(app.buttons["返回飞船详情"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(choose.waitForExistence(timeout: 10))
        XCTAssertTrue(choose.isHittable, "Installing a component returns to the slot being edited")
        let installed = readLoadoutPower(in: app)
        let end = app.staticTexts["配装汇总结束"].firstMatch
        scrollLoadoutTo(end, in: app)
        attach(app, "Complete F8C loadout summary after a compatible S2 installation")
        app.buttons["返回飞船详情"].firstMatch.tap()
        scrollCatalogTo(app.buttons["配装"].firstMatch, in: app)
        app.buttons["配装"].firstMatch.tap()
        XCTAssertTrue(end.waitForExistence(timeout: 10))
        XCTAssertTrue(end.isHittable, "Returning from ship details must retain the loadout position")
        selectSection("工具", in: app)
        selectSection("查询", in: app)
        let entry = app.staticTexts["飞船查找"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.buttons["返回飞船详情"].firstMatch.waitForExistence(timeout: 20))
        XCTAssertTrue(end.waitForExistence(timeout: 10))
        XCTAssertTrue(end.isHittable, "Switching tabs must retain the per-ship draft and position")
        chooseLoadoutCategory("武器", in: app)
        let removeLabel = chosenSlotLabel.replacingOccurrences(of: "选择组件：", with: "拆除组件：")
        let remove = app.buttons.matching(NSPredicate(format: "label == %@", removeLabel)).firstMatch
        scrollLoadoutTo(remove, in: app)
        XCTAssertTrue(remove.isEnabled)
        remove.tap()
        XCTAssertFalse(remove.isEnabled)
        let removed = readLoadoutPower(in: app)
        XCTAssertEqual(installed.output, removed.output, accuracy: 0.000001)
        XCTAssertEqual(installed.used - removed.used, 1.2, accuracy: 0.000001)
        attach(app, "Removing one Omnisky VI updates the actual loadout power")
    }

    func testShipMiningModulesAndUnavailableLoadout() {
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        launchAndCheck(app)
        openShips(app)
        fill(app.textViews.firstMatch, with: "MOLE", in: app)
        let mole = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND NOT (label CONTAINS %@) AND NOT (label CONTAINS %@)", "MOLE", "Carbon", "Talus")).firstMatch
        XCTAssertTrue(mole.waitForExistence(timeout: 5))
        mole.tap()
        enterShipLoadout(app)
        chooseLoadoutCategory("采矿头", in: app)
        installFirstMiningHead("Helix II", in: app)
        let countWithThree = readLoadoutCategoryCount("采矿头", in: app)
        let third = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "选择组件：　模组 3 · 采矿模组")).firstMatch
        scrollLoadoutTo(third, in: app)
        third.tap()
        let module = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "安装组件 ")).firstMatch
        scrollLoadoutTo(module, in: app)
        module.tap()
        let removeThird = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "拆除组件：　模组 3 · 采矿模组")).firstMatch
        scrollLoadoutTo(removeThird, in: app)
        XCTAssertTrue(removeThird.isEnabled)
        attach(app, "MOLE supports an installed third module under Helix II")
        installFirstMiningHead("Arbor MH2", in: app)
        let countWithTwo = readLoadoutCategoryCount("采矿头", in: app)
        XCTAssertEqual(countWithThree - countWithTwo, 1)
        scrollLoadoutTo(app.staticTexts["配装汇总结束"].firstMatch, in: app)
        attach(app, "Changing the mining head removes its unavailable module slot")
        app.buttons["返回飞船详情"].firstMatch.tap()
        app.buttons["返回飞船列表"].firstMatch.tap()
        clear(app.textViews.firstMatch)
        fill(app.textViews.firstMatch, with: "锐轮", in: app)
        let railen = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "Railen")).firstMatch
        XCTAssertTrue(railen.waitForExistence(timeout: 5))
        railen.tap()
        enterShipLoadout(app)
        XCTAssertFalse(app.buttons["重置本地兼容模板"].firstMatch.isEnabled)
        scrollLoadoutTo(app.staticTexts["暂无本地槽位资料，无法生成兼容模板或选择组件。"].firstMatch, in: app)
        scrollLoadoutTo(app.staticTexts["当前配置：暂无组件"].firstMatch, in: app)
        attach(app, "Railen does not invent an original or local loadout")
    }

    private func enterShipLoadout(_ app: XCUIApplication) {
        let entry = app.buttons["配装"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.buttons["返回飞船详情"].firstMatch.waitForExistence(timeout: 20))
        expandLoadoutStorage(app)
        XCTAssertTrue(app.buttons["重置本地兼容模板"].firstMatch.waitForExistence(timeout: 20))
    }

    private func loadoutViewportTop(in app: XCUIApplication) -> CGFloat {
        let fixed = ["返回飞船详情", "返回配装槽位"].compactMap { name -> CGFloat? in
            let element = app.buttons[name].firstMatch
            return element.exists ? element.frame.maxY : nil
        }
        return (fixed.max() ?? app.frame.height * 0.25) + 8
    }

    private func scrollLoadoutTo(_ element: XCUIElement, towardTop: Bool = false, in app: XCUIApplication) {
        let top = loadoutViewportTop(in: app)
        let bottom = contentBottom(in: app) - 4
        for _ in 0..<80 {
            if element.exists && element.isHittable && element.frame.minY >= top && element.frame.maxY <= bottom { break }
            let above = element.exists ? element.frame.minY < top : towardTop
            let upper = (top + (bottom - top) * 0.18) / app.frame.height
            let lower = (top + (bottom - top) * 0.85) / app.frame.height
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: above ? upper : lower))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: above ? lower : upper))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertTrue(element.isHittable)
        XCTAssertGreaterThanOrEqual(element.frame.minY, top)
        XCTAssertLessThanOrEqual(element.frame.maxY, bottom)
    }

    private func chooseLoadoutCategory(_ name: String, in app: XCUIApplication) {
        expandLoadoutStorage(app)
        let region = accessibilityElement("配装分类", in: app)
        scrollLoadoutTo(region, in: app)
        let target = accessibilityElement(name, in: app)
        for direction in [false, true] {
            for _ in 0..<10 {
                if target.exists && target.isHittable && target.frame.minX >= region.frame.minX && target.frame.maxX <= region.frame.maxX { break }
                let startX: CGFloat = direction ? 0.15 : 0.85
                let endX: CGFloat = direction ? 0.85 : 0.15
                region.coordinate(withNormalizedOffset: CGVector(dx: startX, dy: 0.5))
                    .press(forDuration: 0.1, thenDragTo: region.coordinate(withNormalizedOffset: CGVector(dx: endX, dy: 0.5)), withVelocity: .slow, thenHoldForDuration: 0.4)
            }
            if target.exists && target.isHittable && target.frame.minX >= region.frame.minX && target.frame.maxX <= region.frame.maxX { break }
        }
        // Let horizontal edge overscroll settle before the single category tap.
        Thread.sleep(forTimeInterval: 0.4)
        XCTAssertTrue(target.exists)
        XCTAssertTrue(target.isHittable)
        target.tap()
        let heading = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@ AND label ENDSWITH %@", name + " · ", " 个槽位")).firstMatch
        XCTAssertTrue(heading.waitForExistence(timeout: 5), "The requested loadout category must actually become active")
        attach(app, "Active loadout category " + name)
    }

    private func readLoadoutPower(in app: XCUIApplication) -> (output: Double, used: Double) {
        expandLoadoutStorage(app)
        let line = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "输出 ")).firstMatch
        scrollLoadoutTo(line, in: app)
        let pieces = line.label.replacingOccurrences(of: "输出 ", with: "").components(separatedBy: " · 已用 ")
        XCTAssertEqual(pieces.count, 2)
        return (Double(pieces.first ?? "") ?? .nan, Double(pieces.last ?? "") ?? .nan)
    }

    private func readLoadoutCategoryCount(_ name: String, in app: XCUIApplication) -> Int {
        expandLoadoutStorage(app)
        let line = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@ AND label ENDSWITH %@", name + " · ", " 个槽位")).firstMatch
        scrollLoadoutTo(line, in: app)
        let number = line.label.replacingOccurrences(of: name + " · ", with: "").replacingOccurrences(of: " 个槽位", with: "")
        return Int(number) ?? -1
    }

    private func installFirstMiningHead(_ name: String, in app: XCUIApplication) {
        _ = readLoadoutCategoryCount("采矿头", in: app)
        let head = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "选择组件：采矿头")).firstMatch
        scrollLoadoutTo(head, in: app)
        head.tap()
        fill(app.textViews.firstMatch, with: name, in: app)
        let component = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", "安装组件 ", name)).firstMatch
        scrollLoadoutTo(component, in: app)
        component.tap()
    }

    func testShipPresetPersistenceAndCopy() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openF8Loadout(app)
        chooseLoadoutCategory("武器", in: app)
        let slot = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "选择组件：武器 · S2")).firstMatch
        scrollLoadoutTo(slot, in: app)
        slot.tap()
        fill(app.textViews.firstMatch, with: "Omnisky", in: app)
        let component = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", "安装组件 ", "Omnisky VI Cannon")).firstMatch
        scrollLoadoutTo(component, in: app)
        component.tap()
        let edited = readLoadoutPower(in: app)
        tapLoadoutAction("保存当前配装", in: app)
        returnToLoadoutThroughPrimaryTabs(app)
        XCTAssertTrue(app.staticTexts["配装已保存"].firstMatch.waitForExistence(timeout: 10))
        tapLoadoutAction("复制配船码", in: app)
        XCTAssertTrue(app.staticTexts["配船码已复制"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Explicitly saved and copied a compatible local ship preset")
        app.terminate()
        launchAndCheck(app)
        openF8Loadout(app)
        XCTAssertTrue(app.staticTexts["已恢复已保存配装"].firstMatch.waitForExistence(timeout: 10))
        let restored = readLoadoutPower(in: app)
        XCTAssertEqual(edited.output, restored.output, accuracy: 0.000001)
        XCTAssertEqual(edited.used, restored.used, accuracy: 0.000001)
        chooseLoadoutCategory("武器", in: app)
        let installed = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Omnisky VI Cannon")).firstMatch
        scrollLoadoutTo(installed, in: app)
        attach(app, "Saved ship equipment and power survive a full process restart")
    }

    func testShipPresetImportPreviewAndEmptyRecovery() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openF8Loadout(app)
        let before = readLoadoutPower(in: app)
        previewShipFitCode(makeShipFitCode(ship: "railen", slots: ["unknown": "missing"]), in: app)
        XCTAssertTrue(app.staticTexts["目标飞船：railen"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["应用并保存"].firstMatch.isEnabled)
        app.buttons["取消"].firstMatch.tap()
        let afterCancel = readLoadoutPower(in: app)
        XCTAssertEqual(before.output, afterCancel.output, accuracy: 0.000001)
        XCTAssertEqual(before.used, afterCancel.used, accuracy: 0.000001)

        let history = makeShipFitCode(ship: "anvl_lightning_f8c",
                                      slots: ["wiki_weapon_0": "2", "old=slot\nline": "old-unavailable-component"])
        previewShipFitCode(history, in: app)
        XCTAssertTrue(app.staticTexts["目标飞船：anvl_lightning_f8c"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "old-unavailable-component")).firstMatch.exists)
        attach(app, "Import preview discloses its target and preserves unknown history")
        app.buttons["应用并保存"].firstMatch.tap()
        returnToLoadoutThroughPrimaryTabs(app)
        XCTAssertTrue(app.staticTexts["导入配装已保存"].firstMatch.waitForExistence(timeout: 10))
        scrollLoadoutTo(app.staticTexts["已装组件汇总（2）"].firstMatch, in: app)
        scrollLoadoutTo(app.staticTexts["配装汇总结束"].firstMatch, in: app)
        attach(app, "Imported equipment and an unknown historical key remain accessible")
        app.terminate()
        launchAndCheck(app)
        openF8Loadout(app)
        XCTAssertTrue(app.staticTexts["已恢复已保存配装"].firstMatch.waitForExistence(timeout: 10))
        scrollLoadoutTo(app.staticTexts["已装组件汇总（2）"].firstMatch, in: app)
        let historicalKey = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "old=slot")).firstMatch
        scrollLoadoutTo(historicalKey, in: app)

        previewShipFitCode(makeShipFitCode(ship: "anvl_lightning_f8c", slots: [:]), in: app)
        app.buttons["应用并保存"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["导入配装已保存"].firstMatch.waitForExistence(timeout: 10))
        scrollLoadoutTo(app.staticTexts["当前配置：暂无组件"].firstMatch, in: app)
        app.terminate()
        launchAndCheck(app)
        openF8Loadout(app)
        XCTAssertTrue(app.staticTexts["已恢复已保存配装"].firstMatch.waitForExistence(timeout: 10))
        scrollLoadoutTo(app.staticTexts["当前配置：暂无组件"].firstMatch, in: app)
        attach(app, "An explicitly saved empty preset survives restart without a new template")

        tapLoadoutAction("清除已保存配装", in: app)
        XCTAssertTrue(app.staticTexts["清除已保存配装？"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["取消"].firstMatch.tap()
        tapLoadoutAction("清除已保存配装", in: app)
        app.buttons["确认清除"].firstMatch.tap()
        returnToLoadoutThroughPrimaryTabs(app)
        XCTAssertTrue(app.staticTexts["已清除已保存配装"].firstMatch.waitForExistence(timeout: 10))
        scrollLoadoutTo(app.staticTexts["当前配置：暂无组件"].firstMatch, in: app)
        app.terminate()
        launchAndCheck(app)
        openF8Loadout(app)
        XCTAssertTrue(app.staticTexts["当前配装尚未保存"].firstMatch.waitForExistence(timeout: 10))
        let summary = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "已装组件汇总（")).firstMatch
        scrollLoadoutTo(summary, in: app)
        XCTAssertNotEqual(summary.label, "已装组件汇总（0）")
        attach(app, "Explicit deletion leaves no saved record and restores a fresh local template")
    }

    private func openF8Loadout(_ app: XCUIApplication) {
        openShips(app)
        fill(app.textViews.firstMatch, with: "F8C Lightning", in: app)
        let ship = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND NOT (label CONTAINS %@)", "F8C Lightning", "Executive")).firstMatch
        XCTAssertTrue(ship.waitForExistence(timeout: 5))
        ship.tap()
        enterShipLoadout(app)
    }

    private func returnToLoadoutThroughPrimaryTabs(_ app: XCUIApplication) {
        selectSection("工具", in: app)
        selectSection("查询", in: app)
        let entry = app.staticTexts["飞船查找"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.buttons["返回飞船详情"].firstMatch.waitForExistence(timeout: 20))
        expandLoadoutStorage(app)
        XCTAssertFalse(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "存档已变化")).firstMatch.exists,
                       "An operation from this session must not become an external-storage conflict after switching tabs")
    }

    private func expandLoadoutStorage(_ app: XCUIApplication) {
        let toggle = app.buttons.matching(NSPredicate(format: "label IN %@", ["存储与配船码", "收起存储与配船码"])).firstMatch
        scrollLoadoutTo(toggle, towardTop: true, in: app)
        if toggle.label == "存储与配船码" { toggle.tap() }
        XCTAssertTrue(app.buttons["收起存储与配船码"].firstMatch.waitForExistence(timeout: 5))
    }

    private func openRsiHangar(_ app: XCUIApplication) {
        let entry = app.buttons["RSI 机库"].firstMatch
        scrollAccountTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.staticTexts["机库"].firstMatch.waitForExistence(timeout: 10))
    }

    private func tapLoadoutAction(_ title: String, in app: XCUIApplication) {
        expandLoadoutStorage(app)
        let action = app.buttons[title].firstMatch
        scrollLoadoutTo(action, in: app)
        action.tap()
    }

    private func makeShipFitCode(ship: String, slots: [String: String]) -> String {
        let data = try! JSONSerialization.data(withJSONObject: ["ship": ship, "s": slots], options: [.sortedKeys])
        let payload = data.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").replacingOccurrences(of: "=", with: "")
        return "BUGFIT:v1:" + payload
    }

    private func previewShipFitCode(_ code: String, in app: XCUIApplication) {
        tapLoadoutAction("导入配船码", in: app)
        let input = app.textViews.firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 5))
        fill(input, with: code, in: app)
        app.buttons["预览配船码"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["配船码预览"].firstMatch.waitForExistence(timeout: 10))
    }

    func testWikeloMergedAcquisitionSources() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        openWikelo(app)
        app.buttons["材料反查"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "量子矿", in: app)
        let material = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "量子矿")).firstMatch
        XCTAssertTrue(material.waitForExistence(timeout: 5))
        material.tap()
        XCTAssertTrue(app.staticTexts["材料：量子矿"].firstMatch.waitForExistence(timeout: 5))
        let mining = app.staticTexts.matching(NSPredicate(format: "label == %@", "采矿(稀有飞船级矿石)"))
        let salvage = app.staticTexts.matching(NSPredicate(format: "label == %@", "赏金打捞"))
        XCTAssertTrue(mining.firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(salvage.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(mining.count, 1, "Shared acquisition sources must be merged across material categories")
        XCTAssertEqual(salvage.count, 1)
        attach(app, "Material sources merge without losing their original record details")
    }

    func testWikeloMaterialLinksAndFilterRestore() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        openWikelo(app)
        XCTAssertTrue(app.staticTexts["本地打包快照 · 86 / 86 项兑换"].firstMatch.waitForExistence(timeout: 5))
        let hide = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "隐藏不可用")).firstMatch
        XCTAssertTrue(hide.waitForExistence(timeout: 5))
        hide.tap()
        XCTAssertTrue(app.staticTexts["本地打包快照 · 74 / 86 项兑换"].firstMatch.waitForExistence(timeout: 5))
        fill(app.textViews.firstMatch, with: "Clipper", in: app)
        app.buttons["全部分支"].firstMatch.tap()
        app.buttons["载具"].firstMatch.tap()
        app.buttons["全部分类"].firstMatch.tap()
        app.buttons["0-4"].firstMatch.tap()
        let trade = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "快帆立即起飞")).firstMatch
        XCTAssertTrue(trade.waitForExistence(timeout: 5))
        trade.tap()
        let material = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "材料：Metamaterial Test #152")).firstMatch
        scrollWikeloTo(material, in: app)
        material.tap()
        let materialTitle = app.staticTexts["材料：Metamaterial Test #152"].firstMatch
        XCTAssertTrue(materialTitle.waitForExistence(timeout: 5))
        let synthesis = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "0.5scu的700Q稀钛铁 + 0.3scu的800Q欧拉特")).firstMatch
        scrollWikeloTo(synthesis, in: app)
        attach(app, "Clipper material resolves the separate Metamaterial 152 recipe")
        let use = app.buttons["快帆立即起飞"].firstMatch
        scrollWikeloTo(use, in: app)
        use.tap()
        XCTAssertTrue(app.staticTexts["快帆立即起飞"].firstMatch.waitForExistence(timeout: 5))
        backFromWikeloDetail(app)
        XCTAssertTrue(use.waitForExistence(timeout: 5))
        XCTAssertTrue(use.isHittable, "Returning retains the material usage position")
        selectSection("工具", in: app)
        selectSection("查询", in: app)
        let entry = app.staticTexts["维克洛兑换"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.buttons["返回上一页"].firstMatch.waitForExistence(timeout: 20))
        XCTAssertTrue(use.waitForExistence(timeout: 5))
        XCTAssertTrue(use.isHittable, "Switching tabs retains the material usage position")
        backFromWikeloDetail(app)
        XCTAssertTrue(material.waitForExistence(timeout: 5))
        XCTAssertTrue(material.isHittable)
        backFromWikeloDetail(app)
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.textViews.firstMatch.label, "Clipper")
        XCTAssertTrue(app.buttons["载具"].firstMatch.exists)
        XCTAssertTrue(app.buttons["0-4"].firstMatch.exists)
        XCTAssertTrue(trade.exists)
        app.buttons["材料反查"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "Metamaterial Test #146", in: app)
        let otherMaterial = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "Metamaterial Test #146")).firstMatch
        XCTAssertTrue(otherMaterial.waitForExistence(timeout: 5))
        otherMaterial.tap()
        let otherSynthesis = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "2scu的900Q钛 + 2scu的900Q愈金 + 4个约曼迪眼")).firstMatch
        scrollWikeloTo(otherSynthesis, in: app)
        backFromWikeloDetail(app)
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.textViews.firstMatch.label, "Metamaterial Test #146")
        app.buttons["兑换清单"].firstMatch.tap()
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 5))
        XCTAssertEqual(app.textViews.firstMatch.label, "Clipper")
        XCTAssertTrue(trade.exists)
        attach(app, "Wikelo material links and primary tabs retain the original filters")
    }

    func testWikeloCompleteMaterialsReputationAndSnapshotMetadata() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        openWikelo(app)
        fill(app.textViews.firstMatch, with: "Polaris", in: app)
        let polaris = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "北极星 维克洛特别版")).firstMatch
        XCTAssertTrue(polaris.waitForExistence(timeout: 5))
        polaris.tap()
        scrollWikeloTo(app.staticTexts["声望奖励：1000"].firstMatch, in: app)
        let last = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "材料：RCMBNT全套(共9个)")).firstMatch
        scrollWikeloTo(last, in: app)
        XCTAssertTrue(last.label.contains("×1"), "The complete last material keeps the source quantity")
        attach(app, "The twelfth Polaris requirement remains reachable")
        last.tap()
        backFromWikeloDetail(app)
        XCTAssertTrue(last.waitForExistence(timeout: 5))
        XCTAssertTrue(last.isHittable, "Returning from a material keeps the complete trade position")
        backFromWikeloDetail(app)
        replaceWikeloSearch(with: "Idris", in: app)
        let idris = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "伊德里斯P 维克洛战争特别版")).firstMatch
        XCTAssertTrue(idris.waitForExistence(timeout: 5))
        idris.tap()
        scrollWikeloTo(app.staticTexts["声望奖励：未知"].firstMatch, in: app)
        scrollWikeloTo(app.staticTexts["接取等级：3"].firstMatch, in: app)
        backFromWikeloDetail(app)
        replaceWikeloSearch(with: "ATLS Orange", in: app)
        let atls = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "ATLS 警示线涂装")).firstMatch
        XCTAssertTrue(atls.waitForExistence(timeout: 5))
        atls.tap()
        let ore = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "材料：量子矿")).firstMatch
        scrollWikeloTo(ore, in: app)
        XCTAssertTrue(ore.label.contains("×36"))
        XCTAssertTrue(ore.label.contains("scu"))
        let corundum = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "材料：刚玉")).firstMatch
        scrollWikeloTo(corundum, in: app)
        XCTAssertTrue(corundum.label.contains("×8"))
        XCTAssertTrue(corundum.label.contains("scu"))
        attach(app, "Wikelo requirements preserve source quantities and scu units")
        backFromWikeloDetail(app)
        app.buttons["数据说明"].firstMatch.tap()
        scrollWikeloTo(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "4.10.0 LIVE V1")).firstMatch, in: app)
        scrollWikeloTo(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "PTU 12456044")).firstMatch, in: app)
        let caveat = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "请对照游戏内确认")).firstMatch
        scrollWikeloTo(caveat, in: app)
        attach(app, "Snapshot provenance and the full verification caveats remain visible")
    }

    private func openWikelo(_ app: XCUIApplication) {
        selectSection("查询", in: app)
        let entry = app.staticTexts["维克洛兑换"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 20))
    }

    private func replaceWikeloSearch(with text: String, in app: XCUIApplication) {
        let field = app.textViews.firstMatch
        scrollTo(field, in: app)
        field.tap()
        for _ in 0..<3 where !field.label.isEmpty {
            // Tap the blank trailing area so deletion starts after the existing short query.
            field.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.6)).tap()
            field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: field.label.count + 1))
        }
        XCTAssertEqual(field.label, "", "Replace the previous query before entering the next ship name")
        field.typeText(text)
        XCTAssertEqual(field.label, text)
        app.buttons["收起键盘"].firstMatch.tap()
    }

    private func backFromWikeloDetail(_ app: XCUIApplication) {
        let back = app.buttons.matching(NSPredicate(format: "label IN %@", ["返回上一页", "返回兑换清单", "返回材料列表"])).firstMatch
        XCTAssertTrue(back.waitForExistence(timeout: 5))
        back.tap()
    }

    private func scrollWikeloTo(_ element: XCUIElement, in app: XCUIApplication) {
        let back = app.buttons.matching(NSPredicate(format: "label IN %@", ["返回上一页", "返回兑换清单", "返回材料列表"])).firstMatch
        let top = back.exists ? back.frame.maxY + 8 : app.frame.height * 0.17
        let bottom = contentBottom(in: app) - 4
        for _ in 0..<70 {
            if element.exists && element.isHittable && element.frame.minY >= top && element.frame.maxY <= bottom { break }
            let above = element.exists && element.frame.minY < top
            let startY = top + (bottom - top) * (above ? 0.20 : 0.82)
            let endY = top + (bottom - top) * (above ? 0.82 : 0.20)
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: startY / app.frame.height))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: endY / app.frame.height)), withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertTrue(element.isHittable)
        XCTAssertGreaterThanOrEqual(element.frame.minY, top)
        XCTAssertLessThanOrEqual(element.frame.maxY, bottom)
    }

    private func openShips(_ app: XCUIApplication) {
        selectSection("查询", in: app)
        let entry = app.staticTexts["飞船查找"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 20))
    }

    func testNewsExternalOpenFailureVisibleAtListEnd() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        let more = app.buttons["加载更多"].firstMatch
        scrollNewsTo(more, in: app)
        more.tap()
        let last = app.staticTexts["测试夹具·分页末项"].firstMatch
        scrollNewsTo(last, in: app)
        attach(app, "Settled last-page card before opening the reader")
        let pane = app.otherElements["资讯列表"].firstMatch
        let firstTitle = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "测试夹具·"))
            .allElementsBoundByIndex.filter {
                $0.isHittable && $0.frame.minY >= pane.frame.minY && $0.frame.maxY <= pane.frame.maxY
            }.sorted { $0.frame.minY < $1.frame.minY }.first!
        let firstLabel = firstTitle.label
        let before = firstTitle.frame.minY - pane.frame.minY
        last.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(app.otherElements["资讯正文"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["打开原文"].firstMatch.tap()
        let failure = app.staticTexts["无法打开资讯链接，请重试"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        XCTAssertTrue(failure.isHittable)
        XCTAssertGreaterThanOrEqual(failure.frame.height, 16)
        XCTAssertLessThanOrEqual(failure.frame.maxY, app.buttons["资讯"].firstMatch.frame.minY)
        attach(app, "News reader original-link failure is visible")
        app.buttons["返回资讯列表"].firstMatch.tap()
        XCTAssertTrue(last.waitForExistence(timeout: 5))
        let restoredTitle = app.staticTexts[firstLabel].firstMatch
        XCTAssertTrue(restoredTitle.waitForExistence(timeout: 5))
        XCTAssertTrue(restoredTitle.isHittable)
        let after = restoredTitle.frame.minY - pane.frame.minY
        print("SCMNewsListReturn first=\(firstLabel) relativeBefore=\(before) relativeAfter=\(after) pane=\(pane.frame)")
        // Remounting text may round a few physical pixels; retain the same reading row
        // within a small fraction of one line, without corrective scrolling.
        XCTAssertEqual(after, before, accuracy: min(4, restoredTitle.frame.height / 4))
        XCTAssertTrue(last.isHittable)
    }

    func testNewsLongQueryRetainsReadableResultsAndRetry() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let weekly = app.staticTexts["测试夹具·【每周简报】"].firstMatch
        XCTAssertTrue(weekly.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-long-" + String(repeating: "x", count: 600), in: app)
        let retry = app.buttons["重试"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        let viewport = app.otherElements["资讯列表"].firstMatch
        XCTAssertGreaterThanOrEqual(viewport.frame.height, 80, "Long query status must leave a readable, scrollable feed")
        scrollNewsTo(weekly, in: app)
        scrollNewsTo(retry, in: app, towardTop: true)
        XCTAssertGreaterThanOrEqual(app.staticTexts["重试"].firstMatch.frame.height, 16)
        retry.tap()
        let result = app.staticTexts["测试夹具·长查询结果"].firstMatch
        scrollNewsTo(result, in: app)
        XCTAssertGreaterThanOrEqual(viewport.frame.height, 80)
        attach(app, "Long synthetic search remains readable and retryable")
    }

    func testNewsFixtureWithoutCacheIDConfiguration() {
        let app = XCUIApplication()
        for supplied in [nil, "../ordinary"] as [String?] {
            app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "news-fixture"
            app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
            app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"] = supplied
            print("SCMNewsMissingNamespace runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!)")
            launchAndCheck(app)
            XCTAssertTrue(app.buttons["工具"].firstMatch.waitForExistence(timeout: 10))
            // No news request is made before the host's cache isolation is inspected.
            app.terminate()
        }
    }

    func testNewsPaginationSearchTransactionsAndTabRestore() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let weekly = app.staticTexts["测试夹具·【每周简报】"].firstMatch
        XCTAssertTrue(weekly.waitForExistence(timeout: 15))
        let more = app.buttons["加载更多"].firstMatch
        scrollNewsTo(more, in: app)
        more.tap()
        let last = app.staticTexts["测试夹具·分页末项"].firstMatch
        scrollNewsTo(last, in: app)
        XCTAssertTrue(app.staticTexts["测试夹具·无编号乙"].firstMatch.exists)
        attach(app, "Synthetic news second page retains distinct articles without IDs")
        app.buttons["工具"].firstMatch.tap()
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(last.waitForExistence(timeout: 5))
        XCTAssertTrue(last.isHittable, "News list position survives switching tabs")
        let pane = app.otherElements["资讯列表"].firstMatch
        let anchor = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "测试夹具·"))
            .allElementsBoundByIndex.filter {
                $0.isHittable && $0.frame.maxY > pane.frame.minY + 1 && $0.frame.minY < pane.frame.maxY - 1
            }.sorted { $0.frame.minY < $1.frame.minY }.first
        XCTAssertNotNil(anchor)
        let anchorLabel = anchor!.label
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        let restoredAnchor = app.buttons[anchorLabel].firstMatch
        XCTAssertTrue(restoredAnchor.waitForExistence(timeout: 5))
        XCTAssertTrue(restoredAnchor.isHittable, "The previous first visible article remains visible before any corrective scrolling")
        XCTAssertGreaterThan(restoredAnchor.frame.maxY, pane.frame.minY)
        XCTAssertLessThan(restoredAnchor.frame.minY, pane.frame.maxY)
        scrollNewsTo(last, in: app)
        XCUIDevice.shared.orientation = .portrait
        let portrait = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            app.frame.height > app.frame.width
        }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [portrait], timeout: 10), .completed)

        submitNewsSearch("fixture-alpha", in: app)
        let alpha = app.staticTexts["测试夹具·搜索甲"].firstMatch
        XCTAssertTrue(alpha.waitForExistence(timeout: 10))
        app.buttons["搜索"].firstMatch.tap()
        XCTAssertTrue(alpha.waitForExistence(timeout: 10))

        submitNewsSearch("fixture-retry", in: app)
        let retry = app.buttons["重试"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        XCTAssertTrue(alpha.exists, "Failed search preserves the committed query's results")
        retry.tap()
        let retried = app.staticTexts["测试夹具·重试结果"].firstMatch
        XCTAssertTrue(retried.waitForExistence(timeout: 10))

        submitNewsSearch("fixture-count", in: app)
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        XCTAssertTrue(retried.exists, "A page-info failure must preserve the previous snapshot")
        let committed = app.staticTexts["测试夹具·完整提交结果"].firstMatch
        XCTAssertFalse(committed.exists)
        retry.tap()
        XCTAssertTrue(committed.waitForExistence(timeout: 10))
        attach(app, "Search retry commits list and page information together")

        submitNewsSearch("fixture-empty", in: app)
        XCTAssertTrue(app.staticTexts["暂无资讯"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["工具"].firstMatch.tap()
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "fixture-empty")
        XCTAssertTrue(app.staticTexts["暂无资讯"].firstMatch.exists)
    }

    func testCompactNewsHeadlinesWrapAndUseAvailableWidth() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        submitNewsSearch("fixture-headlines", in: app)

        let prefix = "测试夹具·PTU 第五波 · 测试宇宙服务器更新与已修复问题 · 构建 "
        let plain = app.staticTexts[prefix + "13329268"].firstMatch
        let illustrated = app.staticTexts[prefix + "13320575"].firstMatch
        XCTAssertTrue(plain.waitForExistence(timeout: 12))
        XCTAssertTrue(illustrated.waitForExistence(timeout: 5))
        let refresh = app.buttons["刷新"].firstMatch
        // The 40pt icon has a 48pt accessibility target extending 4pt past its visible edge.
        XCTAssertEqual(app.frame.maxX - refresh.frame.midX, plain.frame.minX + 20, accuracy: 2)
        XCTAssertGreaterThan(illustrated.frame.minX, plain.frame.minX + 96)
        XCTAssertGreaterThan(plain.frame.width, illustrated.frame.width + 60)
        XCTAssertGreaterThan(plain.frame.height, 32)
        attach(app, "Compact news list with wrapped build numbers")
    }

    func testNewsGallerySinglePreviewFullscreenAndRotationRestore() {
        let app = XCUIApplication()
        openNewsGalleryFixture(app)
        let title = "测试夹具·单图卡片"
        let single = newsGalleryElement("\(title)，预览图片 1", in: app)
        scrollNewsTo(single, in: app)
        XCTAssertTrue(single.waitForExistence(timeout: 8))
        single.tap()
        let large = newsGalleryElement("\(title)，大图 1", in: app)
        XCTAssertTrue(large.waitForExistence(timeout: 8))
        XCTAssertFalse(app.staticTexts["1/1"].exists)
        assertPrimaryNavigationHidden(in: app)
        XCTAssertTrue(large.waitForExistence(timeout: 8))
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        XCTAssertTrue(large.waitForExistence(timeout: 8))
        assertPrimaryNavigationHidden(in: app)
        attach(app, "Fullscreen news preview in landscape")
        newsGalleryElement("关闭图片预览", in: app).tap()
        XCTAssertTrue(single.waitForExistence(timeout: 8))
        assertSelectedSection("资讯", in: app)
        XCTAssertTrue(single.isHittable, "Closing preview must restore the original card before any corrective scroll")
    }

    func testNewsGallerySecondImagePreviewAndBackgroundPause() {
        let app = XCUIApplication()
        openNewsGalleryFixture(app)
        let title = "测试夹具·多图卡片"
        let next = newsGalleryElement("\(title)，下一张", in: app)
        scrollNewsTo(next, in: app)
        let second = newsGalleryElement("\(title)，预览图片 2", in: app)
        for _ in 0..<3 {
            if second.waitForExistence(timeout: 1) { break }
            next.tap()
        }
        XCTAssertTrue(second.waitForExistence(timeout: 8))
        second.tap()
        let largeSecond = newsGalleryElement("\(title)，大图 2", in: app)
        XCTAssertTrue(largeSecond.waitForExistence(timeout: 8))
        XCTAssertTrue(app.staticTexts["2/3"].exists)
        attach(app, "Clicking second news image opens the green two-bar image")
        newsGalleryElement("\(title)，预览下一张", in: app).tap()
        XCTAssertTrue(newsGalleryElement("\(title)，大图 3", in: app).waitForExistence(timeout: 8))
        newsGalleryElement("\(title)，预览上一张", in: app).tap()
        XCTAssertTrue(largeSecond.waitForExistence(timeout: 8))
        // The independent preview must retain its selected page while backgrounded.
        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 9)
        app.activate()
        XCTAssertTrue(largeSecond.waitForExistence(timeout: 8))
        newsGalleryElement("关闭图片预览", in: app).tap()
        XCTAssertTrue(second.waitForExistence(timeout: 8))
        XCTAssertTrue(second.isHittable, "The card index and anchor must be independent of preview navigation")
        // Also exceed both carousel deadlines with the actual card shown in the background.
        XCUIDevice.shared.press(.home)
        Thread.sleep(forTimeInterval: 9)
        app.activate()
        XCTAssertTrue(second.waitForExistence(timeout: 8))
        attach(app, "Card restores its own second image after preview and background")
    }

    func testNewsGalleryImageFailureRetryAndOffscreenCancellation() {
        let app = XCUIApplication()
        openNewsGalleryFixture(app)
        let title = "测试夹具·重试图片"
        let retry = newsGalleryElement("\(title)，重试图片 1", in: app)
        scrollNewsTo(retry, in: app)
        XCTAssertTrue(retry.waitForExistence(timeout: 8))
        retry.tap()
        XCTAssertTrue(newsGalleryElement("\(title)，预览图片 1", in: app).waitForExistence(timeout: 8))
        let slowTitle = app.staticTexts["测试夹具·延迟图片"].firstMatch
        scrollNewsTo(slowTitle, in: app)
        XCTAssertTrue(newsGalleryElement("测试夹具·延迟图片，图片 1 加载中", in: app).waitForExistence(timeout: 3))
        app.buttons["工具"].firstMatch.tap()
        attach(app, "Leaving news cancels the delayed image fixture")
        app.buttons["资讯"].firstMatch.tap()
        let invalidRetry = newsGalleryElement("测试夹具·坏图卡片，重试图片 1", in: app)
        scrollNewsTo(invalidRetry, in: app)
        XCTAssertTrue(invalidRetry.waitForExistence(timeout: 8))
        invalidRetry.tap()
        XCTAssertTrue(invalidRetry.waitForExistence(timeout: 8))
        XCTAssertEqual(app.textViews.firstMatch.label, "fixture-images")
        attach(app, "Image failures retain local retry and the committed news search")
    }

    func testNewsSlowFirstImageBecomesPreviewableBeforeAutoplay() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-slow-gallery", in: app)
        let loading = newsGalleryElement("测试夹具·慢速轮播，图片 1 加载中", in: app)
        XCTAssertTrue(loading.waitForExistence(timeout: 6))
        let first = newsGalleryElement("测试夹具·慢速轮播，预览图片 1", in: app)
        // The first response takes eight seconds, twice the four-second carousel delay.
        XCTAssertTrue(first.waitForExistence(timeout: 14))
        XCTAssertTrue(first.isHittable)
        first.tap()
        let full = newsGalleryElement("测试夹具·慢速轮播，大图 1", in: app)
        XCTAssertTrue(full.waitForExistence(timeout: 14))
        XCTAssertTrue(app.staticTexts["1/2"].exists)
        attach(app, "Slow eight-second first image is visible and opens its own preview")
    }

    func testNewsGalleryAutoplayAndManualDeferral() {
        let app = XCUIApplication()
        openNewsGalleryFixture(app)
        let title = "测试夹具·多图卡片"
        let next = newsGalleryElement("\(title)，下一张", in: app)
        scrollNewsTo(next, in: app)
        let initial = (1...3).first { newsGalleryElement("\(title)，预览图片 \($0)", in: app).exists }
        XCTAssertNotNil(initial)
        guard let initial else { return }
        let automatic = initial % 3 + 1
        XCTAssertTrue(newsGalleryElement("\(title)，预览图片 \(automatic)", in: app).waitForExistence(timeout: 12))
        let manual = automatic % 3 + 1
        let interactionStarted = Date()
        next.tap()
        let held = newsGalleryElement("\(title)，预览图片 \(manual)", in: app)
        XCTAssertTrue(held.waitForExistence(timeout: 5))
        Thread.sleep(forTimeInterval: max(0, 5 - Date().timeIntervalSince(interactionStarted)))
        XCTAssertTrue(held.exists, "Manual interaction must defer the otherwise four-second cycle")
        attach(app, "Visible card advances automatically and manual navigation defers the next cycle")
    }

    func testNewsGalleryScrollingOutCancelsAndReentryReloads() {
        let app = XCUIApplication()
        openNewsGalleryFixture(app)
        let slowTitle = app.staticTexts["测试夹具·延迟图片"].firstMatch
        scrollNewsTo(slowTitle, in: app)
        let loading = newsGalleryElement("测试夹具·延迟图片，图片 1 加载中", in: app)
        XCTAssertTrue(loading.waitForExistence(timeout: 3))
        let top = app.staticTexts["测试夹具·无图卡片"].firstMatch
        scrollNewsTo(top, in: app, towardTop: true)
        XCTAssertTrue(top.isHittable)
        XCTAssertTrue(app.buttons["资讯"].firstMatch.isSelected)
        // Remain in News past the fixture deadline: an abandoned first attempt must not complete.
        Thread.sleep(forTimeInterval: 9)
        XCTAssertTrue(top.isHittable)
        scrollNewsTo(slowTitle, in: app)
        let loaded = newsGalleryElement("测试夹具·延迟图片，预览图片 1", in: app)
        XCTAssertTrue(loaded.waitForExistence(timeout: 12))
        XCTAssertTrue(app.buttons["资讯"].firstMatch.isSelected)
        attach(app, "Scrolling offscreen cancels and reentry reloads with News still selected")
    }

    private func openNewsGalleryFixture(_ app: XCUIApplication) {
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-images", in: app)
        XCTAssertTrue(app.staticTexts["测试夹具·无图卡片"].firstMatch.waitForExistence(timeout: 10))
    }

    private func newsGalleryElement(_ label: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    func testNewsDefaultCacheSurvivesOfflineRestart() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        let namespace = app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"]!
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let weekly = app.staticTexts["测试夹具·【每周简报】"].firstMatch
        XCTAssertTrue(weekly.waitForExistence(timeout: 15))
        app.terminate()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        print("SCMNewsOfflineCache runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!) namespace=\(namespace)")
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(weekly.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "本地缓存")).firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["重试"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["刷新"].firstMatch.tap()
        XCTAssertTrue(weekly.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["重试"].firstMatch.waitForExistence(timeout: 10))
        attach(app, "Isolated first-page cache survives restart and an offline refresh failure")
    }

    private func configureNewsFixture(_ app: XCUIApplication) {
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "news-fixture"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"] = UUID().uuidString
        print("SCMNewsFixture runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!) namespace=\(app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"]!)")
    }

    private func submitNewsSearch(_ value: String, in app: XCUIApplication) {
        let field = app.textViews.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.65)).tap()
        for _ in 0..<3 where !field.label.isEmpty {
            field.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.65)).tap()
            field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: field.label.count + 1))
        }
        XCTAssertEqual(field.label, "")
        field.typeText(value)
        XCTAssertEqual(field.label, value)
        // The app button and the system IME action share the localized label 搜索.
        field.typeText("\n")
    }

    private func scrollNewsTo(_ element: XCUIElement, in app: XCUIApplication, towardTop: Bool = false, containerLabel: String = "资讯列表") {
        let viewport = app.otherElements[containerLabel].firstMatch
        XCTAssertTrue(viewport.waitForExistence(timeout: 10))
        for _ in 0..<(containerLabel == "资讯正文" ? 40 : 18) {
            let bounds = viewport.frame
            if element.exists && element.isHittable && element.frame.height >= 16 &&
                element.frame.minY >= bounds.minY && element.frame.maxY <= bounds.maxY { break }
            let down = element.exists ? element.frame.minY < bounds.minY : towardTop
            let startY = bounds.minY + bounds.height * (down ? 0.2 : 0.8)
            let endY = bounds.minY + bounds.height * (down ? 0.8 : 0.2)
            app.coordinate(withNormalizedOffset: CGVector(dx: bounds.midX / app.frame.width, dy: startY / app.frame.height))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: bounds.midX / app.frame.width, dy: endY / app.frame.height)), withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.exists)
        XCTAssertTrue(element.isHittable)
        XCTAssertGreaterThanOrEqual(element.frame.minY, viewport.frame.minY)
        XCTAssertLessThanOrEqual(element.frame.maxY, viewport.frame.maxY)
    }

    private func openNewsReaderFixture(_ app: XCUIApplication, query: String = "fixture-reader", title: String = "测试夹具·长文正文") {
        configureNewsFixture(app)
        app.launchEnvironment["SCMOBIGLAS_TEST_ARTICLE_URL"] = "HTTP://127.0.0.1:64266/Case/%2FA?sig=a%2Bb%3D&x=1&x=2#fixture-target"
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        submitNewsSearch(query, in: app)
        let card = app.staticTexts[title].firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 10))
        card.tap()
        XCTAssertTrue(app.otherElements["资讯正文"].firstMatch.waitForExistence(timeout: 10))
    }

    private func readerPhase(_ name: String) {
        print("SCMNewsReaderPhase name=\(name) timestamp=\(Date().timeIntervalSince1970)")
    }

    func testNewsChallengeMarkerRemainsDistinctFromOrdinary503() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let previous = app.staticTexts["测试夹具·【每周简报】"].firstMatch
        XCTAssertTrue(previous.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-challenge-header", in: app)
        let challenge = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "资讯源触发了网页安全验证")).firstMatch
        XCTAssertTrue(challenge.waitForExistence(timeout: 10))
        XCTAssertTrue(challenge.isHittable)
        XCTAssertTrue(previous.exists)
        attach(app, "Explicit news challenge response retains the prior snapshot")
        app.buttons["重试"].firstMatch.tap()
        XCTAssertTrue(challenge.waitForExistence(timeout: 10))
        submitNewsSearch("fixture-ordinary-503", in: app)
        let ordinary = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "HTTP 503")).firstMatch
        XCTAssertTrue(ordinary.waitForExistence(timeout: 10))
        XCTAssertTrue(ordinary.isHittable)
        XCTAssertFalse(challenge.exists)
        XCTAssertTrue(previous.exists)
        attach(app, "Identical HTML without the marker remains an ordinary HTTP failure")
    }

    private func configureNewsVerificationFixture(_ app: XCUIApplication) {
        configureNewsFixture(app)
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_VERIFY_PORT"] = "58878"
    }

    private func verificationPhase(_ name: String) {
        print("SCMNewsVerificationPhase name=\(name) timestamp=\(Date().timeIntervalSince1970)")
    }

    private func enterNewsVerification(_ app: XCUIApplication) {
        let open = app.buttons["打开资讯验证页"].firstMatch
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        open.tap()
        XCTAssertTrue(newsGalleryElement("资讯验证页", in: app).waitForExistence(timeout: 10))
    }

    private func waitForSyntheticVerificationPage(_ app: XCUIApplication) -> XCUIElement {
        let web = app.webViews.firstMatch
        XCTAssertTrue(web.waitForExistence(timeout: 15))
        XCTAssertTrue(web.staticTexts["测试夹具·资讯验证页"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["网页已加载"].firstMatch.waitForExistence(timeout: 10))
        return web
    }

    func testNewsVerificationPageIsPassiveAndCancelledAttemptsStayClosed() {
        let app = XCUIApplication()
        configureNewsVerificationFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let previous = app.staticTexts["测试夹具·【每周简报】"].firstMatch
        XCTAssertTrue(previous.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-challenge-header", in: app)
        verificationPhase("before-first-open")
        enterNewsVerification(app)
        _ = waitForSyntheticVerificationPage(app)
        verificationPhase("first-page-loaded")
        attach(app, "Loaded synthetic verification page has not retried the news API")
        app.buttons["取消验证"].firstMatch.tap()
        XCTAssertTrue(app.buttons["打开资讯验证页"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.webViews.firstMatch.exists)
        XCTAssertTrue(previous.exists)
        verificationPhase("first-cancelled")
        enterNewsVerification(app)
        let second = waitForSyntheticVerificationPage(app)
        second.links["同源下一页"].firstMatch.tap()
        XCTAssertTrue(second.staticTexts["测试夹具·第二页"].firstMatch.waitForExistence(timeout: 10))
        verificationPhase("same-attempt-next-page")
        assertPrimaryNavigationHidden(in: app)
        app.buttons["取消验证"].firstMatch.tap()
        assertSelectedSection("资讯", in: app)
        app.buttons["工具"].firstMatch.tap()
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.buttons["打开资讯验证页"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.webViews.firstMatch.exists)
        XCTAssertTrue(previous.exists)
        verificationPhase("tab-after-cancel")
        attach(app, "Cancelled verification stays closed across tabs")
    }

    func testNewsVerificationManualRetryCommitsDefaultFeedAndCache() {
        let app = XCUIApplication()
        configureNewsVerificationFixture(app)
        let namespace = app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"]!
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let previous = app.staticTexts["测试夹具·【每周简报】"].firstMatch
        XCTAssertTrue(previous.waitForExistence(timeout: 15))
        app.terminate()
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_VERIFY_DEFAULT_RECOVERY"] = "1"
        print("SCMNewsVerifyRecovery runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!) namespace=\(namespace)")
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "本地缓存")).firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(previous.exists)
        enterNewsVerification(app)
        _ = waitForSyntheticVerificationPage(app)
        verificationPhase("recovery-page-loaded")
        app.buttons["重试资讯请求"].firstMatch.tap()
        let live = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "实时资讯")).firstMatch
        XCTAssertTrue(live.waitForExistence(timeout: 15))
        XCTAssertTrue(previous.exists)
        XCTAssertFalse(app.webViews.firstMatch.exists)
        XCTAssertFalse(app.buttons["打开资讯验证页"].firstMatch.exists)
        verificationPhase("default-retry-committed")
        attach(app, "Manual retry publishes the default feed after list, count and cache commit")
    }

    func testNewsVerificationMissingFixtureConfigurationFailsClosed() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-challenge-header", in: app)
        enterNewsVerification(app)
        XCTAssertTrue(app.staticTexts["无法打开验证页"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.webViews.firstMatch.exists)
        app.buttons["取消验证"].firstMatch.tap()
        XCTAssertTrue(app.buttons["打开资讯验证页"].firstMatch.waitForExistence(timeout: 5))
    }

    func testNewsVerificationInputSurvivesActualRotationWithoutReload() {
        let app = XCUIApplication()
        configureNewsVerificationFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-challenge-header", in: app)
        enterNewsVerification(app)
        let web = waitForSyntheticVerificationPage(app)
        let input = web.textFields["测试夹具输入"].firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 5))
        input.tap()
        input.typeText("fixture-progress")
        web.buttons["保留输入并收起键盘"].firstMatch.tap()
        let hidden = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.keyboards.firstMatch)
        XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 5), .completed)
        verificationPhase("before-wk-rotation")
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        XCTAssertEqual(input.value as? String, "fixture-progress")
        XCTAssertTrue(app.buttons["取消验证"].firstMatch.isHittable)
        XCTAssertTrue(app.buttons["重试资讯请求"].firstMatch.isHittable)
        verificationPhase("after-wk-wide")
        attachScreen("Native verification input remains in the same browser on a wide viewport")
        XCUIDevice.shared.orientation = .portrait
        let portrait = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in app.frame.height > app.frame.width }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [portrait], timeout: 10), .completed)
        XCTAssertEqual(input.value as? String, "fixture-progress")
        verificationPhase("after-wk-portrait")
        app.buttons["取消验证"].firstMatch.tap()
        XCTAssertFalse(app.webViews.firstMatch.exists)
    }

    private func scrollVerificationWebTo(_ element: XCUIElement, in web: XCUIElement) {
        for _ in 0..<10 {
            if element.exists && element.isHittable && element.frame.minY >= web.frame.minY && element.frame.maxY <= web.frame.maxY { break }
            if element.exists && element.frame.height > 0 && element.frame.minY < web.frame.minY {
                web.swipeDown(velocity: .slow)
            } else {
                web.swipeUp(velocity: .slow)
            }
        }
        XCTAssertTrue(element.exists)
        XCTAssertTrue(element.isHittable)
        XCTAssertGreaterThanOrEqual(element.frame.minY, web.frame.minY)
        XCTAssertLessThanOrEqual(element.frame.maxY, web.frame.maxY)
    }

    func testNewsVerificationSameDocumentNavigationDoesNotStayLoading() {
        let app = XCUIApplication()
        configureNewsVerificationFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        submitNewsSearch("fixture-challenge-header", in: app)
        enterNewsVerification(app)
        let web = waitForSyntheticVerificationPage(app)
        let fragment = web.links["页内跳转"].firstMatch
        scrollVerificationWebTo(fragment, in: web)
        verificationPhase("before-same-document")
        fragment.tap()
        let target = web.staticTexts["测试夹具·页内目标"].firstMatch
        let arrived = XCTNSPredicateExpectation(predicate: NSPredicate(format: "hittable == true"), object: target)
        XCTAssertEqual(XCTWaiter.wait(for: [arrived], timeout: 5), .completed)
        XCTAssertTrue(app.staticTexts["网页已加载"].firstMatch.waitForExistence(timeout: 3))
        XCTAssertFalse(app.staticTexts["正在打开验证页"].firstMatch.exists)
        verificationPhase("after-same-document")
        attach(app, "A same-document fragment remains a loaded page")
        app.buttons["取消验证"].firstMatch.tap()
    }

    func testNewsVerificationNavigationPolicyAndAppendRetryAreExplicit() {
        let app = XCUIApplication()
        configureNewsVerificationFixture(app)
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_VERIFY_APPEND"] = "1"
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·【每周简报】"].firstMatch.waitForExistence(timeout: 15))
        let more = app.buttons["加载更多"].firstMatch
        scrollNewsTo(more, in: app)
        more.tap()
        let open = app.buttons["打开资讯验证页"].firstMatch
        scrollNewsTo(open, in: app)
        verificationPhase("append-challenged")
        enterNewsVerification(app)
        var web = waitForSyntheticVerificationPage(app)
        let blocked = app.staticTexts["已阻止此次网页导航"].firstMatch
        let cases = ["跨来源链接", "新窗口链接", "下载属性链接", "附件响应链接", "跨来源重定向"]
        for (index, label) in cases.enumerated() {
            XCTAssertTrue(app.staticTexts["网页已加载"].firstMatch.exists)
            XCTAssertFalse(blocked.exists, "Every policy case starts before any blocked result")
            let link = web.links[label].firstMatch
            scrollVerificationWebTo(link, in: web)
            verificationPhase("before-" + label)
            link.tap()
            XCTAssertTrue(blocked.waitForExistence(timeout: 10), label)
            XCTAssertFalse(web.staticTexts["测试夹具·不应成为顶层的页面"].firstMatch.exists)
            verificationPhase("blocked-" + label)
            if index < cases.count - 1 {
                app.buttons["取消验证"].firstMatch.tap()
                enterNewsVerification(app)
                web = waitForSyntheticVerificationPage(app)
            }
        }
        attach(app, "Native verification rejects external top navigation, new windows and downloads")
        verificationPhase("before-explicit-append-retry")
        app.buttons["重试资讯请求"].firstMatch.tap()
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        XCTAssertFalse(app.webViews.firstMatch.exists)
        verificationPhase("append-still-challenged")
        enterNewsVerification(app)
        _ = waitForSyntheticVerificationPage(app)
        app.buttons["取消验证"].firstMatch.tap()
        XCTAssertTrue(open.waitForExistence(timeout: 5))
        verificationPhase("second-append-page-cancelled")
    }

    func testNewsReaderAllImagesPreviewAndFullTail() {
        let app = XCUIApplication()
        openNewsReaderFixture(app)
        XCTAssertTrue(app.buttons["打开原文"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.staticTexts["来源正文"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["已省略来源中的嵌入内容"].firstMatch.waitForExistence(timeout: 5))
        let ninth = newsGalleryElement("测试夹具·长文正文，正文图片 9", in: app)
        scrollNewsTo(ninth, in: app, containerLabel: "资讯正文")
        let pane = app.otherElements["资讯正文"].firstMatch
        let visibleRows = app.descendants(matching: .any).allElementsBoundByIndex.filter {
            ($0.label.hasPrefix("第00") || $0.label.hasPrefix("测试夹具·长文正文，正文图片 ")) &&
                $0.isHittable && $0.frame.maxY > pane.frame.minY + 1 && $0.frame.minY < pane.frame.maxY - 1
        }.sorted { $0.frame.minY < $1.frame.minY }
        XCTAssertFalse(visibleRows.isEmpty)
        let openingRowLabel = visibleRows[0].label
        print("SCMNewsReaderOpeningRow label=\(openingRowLabel)")
        assertPrimaryNavigationHidden(in: app)
        readerPhase("before-preview")
        attach(app, "Ninth source image in the reader")
        ninth.tap()
        XCTAssertTrue(newsGalleryElement("测试夹具·长文正文，大图 9", in: app).waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["9/10"].firstMatch.exists)
        newsGalleryElement("测试夹具·长文正文，预览下一张", in: app).tap()
        XCTAssertTrue(newsGalleryElement("测试夹具·长文正文，大图 10", in: app).waitForExistence(timeout: 8))
        XCTAssertTrue(app.staticTexts["10/10"].firstMatch.exists)
        assertPrimaryNavigationHidden(in: app)
        XCTAssertTrue(newsGalleryElement("测试夹具·长文正文，大图 10", in: app).waitForExistence(timeout: 5))
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        readerPhase("before-preview-close")
        newsGalleryElement("关闭图片预览", in: app).tap()
        XCTAssertTrue(app.otherElements["资讯正文"].firstMatch.waitForExistence(timeout: 5))
        let restoredRow = newsGalleryElement(openingRowLabel, in: app)
        XCTAssertTrue(restoredRow.waitForExistence(timeout: 5))
        XCTAssertTrue(restoredRow.isHittable)
        XCTAssertGreaterThan(restoredRow.frame.maxY, pane.frame.minY)
        XCTAssertLessThan(restoredRow.frame.minY, pane.frame.maxY)
        assertPrimaryNavigationHidden(in: app)
        readerPhase("after-preview-close")
        attachScreen("Reader restored after wide repeated-image preview")
        let tail = app.staticTexts["测试夹具·全部正文末尾标记。第九张和重复图片均已经保留。"].firstMatch
        scrollNewsTo(tail, in: app, containerLabel: "资讯正文")
        XCTAssertFalse(app.staticTexts["不得显示或执行"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["不得显示嵌入内容"].firstMatch.exists)
        attach(app, "Full source body tail remains reachable")
        newsGalleryElement("返回资讯列表", in: app).tap()
        assertSelectedSection("资讯", in: app)
    }

    func testNewsReaderSummaryEmptyAndOriginalFailure() {
        let app = XCUIApplication()
        openNewsReaderFixture(app, query: "fixture-reader-summary", title: "测试夹具·仅有摘要")
        XCTAssertTrue(app.staticTexts["来源摘要"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["测试夹具·来源摘要内容。未提供详情片段。"].firstMatch.exists)
        app.buttons["返回资讯列表"].firstMatch.tap()
        submitNewsSearch("fixture-reader-empty", in: app)
        app.staticTexts["测试夹具·没有正文"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["暂无可展示正文"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["已省略来源中的嵌入内容"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["返回资讯列表"].firstMatch.tap()
        submitNewsSearch("fixture-reader-bad-link", in: app)
        app.staticTexts["测试夹具·原文失败"].firstMatch.tap()
        let body = app.staticTexts["测试夹具·原文失败仍保留正文。"].firstMatch
        XCTAssertTrue(body.waitForExistence(timeout: 5))
        let before = body.frame
        app.buttons["打开原文"].firstMatch.tap()
        let failure = app.staticTexts["无法打开资讯链接，请重试"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 5))
        XCTAssertTrue(failure.isHittable)
        XCTAssertEqual(body.frame.minY, before.minY, accuracy: 1)
        app.buttons["重试"].firstMatch.tap()
        XCTAssertTrue(failure.waitForExistence(timeout: 5))
        XCTAssertTrue(body.isHittable)
        attach(app, "Summary, empty source and invalid original-link retry")
    }

    func testNewsReaderSystemOriginalPreservesSourceURLAndReturn() {
        let app = XCUIApplication()
        openNewsReaderFixture(app)
        let paragraph = app.staticTexts["第004段 · 正文位置标记。原文顺序、文字和图片均应保留；离开预览后继续阅读这一处。"].firstMatch
        scrollNewsTo(paragraph, in: app, containerLabel: "资讯正文")
        readerPhase("before-original")
        attach(app, "Reader before opening exact signed synthetic original")
        app.buttons["打开原文"].firstMatch.tap()
        let browser = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        let foreground = XCTNSPredicateExpectation(predicate: NSPredicate(format: "state == %d", XCUIApplication.State.runningForeground.rawValue), object: browser)
        XCTAssertEqual(XCTWaiter.wait(for: [foreground], timeout: 10), .completed)
        let fragment = browser.staticTexts["测试夹具原文：片段已到达"].firstMatch
        XCTAssertTrue(fragment.waitForExistence(timeout: 15))
        XCTAssertTrue(fragment.isHittable, "The URL fragment must bring its target into the Safari viewport")
        XCTAssertGreaterThan(fragment.frame.maxY, 0)
        XCTAssertLessThan(fragment.frame.minY, browser.frame.height)
        attach(browser, "System Safari reached the original fragment")
        app.activate()
        XCTAssertTrue(app.otherElements["资讯正文"].firstMatch.waitForExistence(timeout: 5))
        readerPhase("after-original-return")
        XCTAssertTrue(paragraph.exists)
        XCTAssertTrue(paragraph.isHittable)
        attach(app, "Returned from system browser to the reader")
    }

    func testNewsReaderTextAnchorRotationAndTopReset() {
        let app = XCUIApplication()
        openNewsReaderFixture(app)
        let longHeading = newsGalleryElement("测试夹具·有界长段", in: app)
        scrollNewsTo(longHeading, in: app, containerLabel: "资讯正文")
        let viewport = app.otherElements["资讯正文"].firstMatch
        let bounds = viewport.frame
        // Move well inside the long piece, rather than only reaching its first source line.
        for _ in 0..<3 {
            app.coordinate(withNormalizedOffset: CGVector(dx: bounds.midX / app.frame.width, dy: (bounds.minY + bounds.height * 0.85) / app.frame.height))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: bounds.midX / app.frame.width, dy: (bounds.minY + bounds.height * 0.2) / app.frame.height)), withVelocity: .slow, thenHoldForDuration: 0.5)
        }
        readerPhase("before-text-rotation")
        attach(app, "Measured first visible line inside a bounded long text piece")
        assertPrimaryNavigationHidden(in: app)
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        readerPhase("after-text-rotation")
        attachScreen("Long paragraph reflow keeps the measured source line")
        let header = newsGalleryElement("测试夹具·长文正文", in: app)
        scrollNewsTo(header, in: app, towardTop: true, containerLabel: "资讯正文")
        readerPhase("at-top")
        assertPrimaryNavigationHidden(in: app)
        XCTAssertTrue(header.waitForExistence(timeout: 5))
        XCTAssertTrue(header.isHittable)
        XCTAssertGreaterThanOrEqual(header.frame.minY, viewport.frame.minY)
        readerPhase("restored-top")
        attach(app, "Explicitly returning to the header clears an older body anchor")
    }

    private func configureRsiFixture(_ app: XCUIApplication, scenario: String = "account-flow", namespace: String? = nil) {
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_CREDENTIAL_ID"] = namespace ?? UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_RSI_FIXTURE"] = scenario
        print("SCMRsiFixture runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!) namespace=\(app.launchEnvironment["SCMOBIGLAS_TEST_CREDENTIAL_ID"]!)")
    }

    private func enterRsiFixtureCredentials(_ app: XCUIApplication) {
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertTrue(app.buttons["登录 RSI 账号"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["安全存储读取失败，请重试"].firstMatch.exists)
        pressBusinessAction("登录 RSI 账号", in: app)
        app.staticTexts["RSI 邮箱"].firstMatch.tap()
        app.typeText("rsi-fixture@example.invalid")
        // The taller redesigned form can push the password field out of the viewport;
        // an off-screen field is not addressable until it is scrolled back into view.
        let password = app.staticTexts["密码"].firstMatch
        scrollAccountTo(password, in: app)
        password.tap()
        app.typeText("fixture-password")
        let login = app.buttons["登录"].firstMatch
        scrollAccountTo(login, in: app)
        XCTAssertTrue(login.isEnabled)
        login.tap()
    }

    private func contentBottom(in app: XCUIApplication) -> CGFloat {
        let tab = app.buttons["查询"].firstMatch
        return tab.exists ? tab.frame.minY : app.frame.maxY
    }

    private func assertPrimaryNavigationHidden(in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let tabs = app.buttons.matching(NSPredicate(format: "label IN %@", ["工具", "资讯", "机库", "查询", "个人信息"]))
        let hidden = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in tabs.count == 0 }, object: nil)
        XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 5), .completed, file: file, line: line)
    }

    private func assertSelectedSection(_ title: String, in app: XCUIApplication, file: StaticString = #filePath, line: UInt = #line) {
        let tab = app.buttons[title].firstMatch
        let selected = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == true AND selected == true"), object: tab)
        XCTAssertEqual(XCTWaiter.wait(for: [selected], timeout: 5), .completed, file: file, line: line)
    }

    private func selectSection(_ title: String, in app: XCUIApplication) {
        let tab = app.buttons[title].firstMatch
        if !tab.exists {
            let back = app.buttons.matching(NSPredicate(format: "label IN %@", ["返回工具", "返回查询", "返回个人信息", "返回机库", "返回账户"])).firstMatch
            XCTAssertTrue(back.waitForExistence(timeout: 5))
            back.tap()
        }
        XCTAssertTrue(tab.waitForExistence(timeout: 5))
        tab.tap()
    }

    private func scrollAccountTo(_ element: XCUIElement, in app: XCUIApplication, towardTopWhenMissing: Bool = false) {
        let subtitle = app.staticTexts.matching(NSPredicate(
            format: "label MATCHES %@ OR label IN %@", "^(工具|查询|资讯|个人信息) / .+$",
            ["账号、库存与应用设置", "资料、市场和库存查询", "常用工具与辅助能力", "社区和游戏资讯"]
        )).firstMatch
        let backRows = ["返回工具", "返回查询", "返回个人信息", "返回账户", "返回机库列表"].compactMap { label -> CGFloat? in
            let back = app.buttons[label].firstMatch
            return back.exists ? back.frame.maxY : nil
        }
        let top = max(subtitle.exists ? subtitle.frame.maxY : app.frame.minY + 8, (backRows.max() ?? 0) + 8)
        for step in 0..<16 {
            let keyboardTop = app.keyboards.firstMatch.exists ? app.keyboards.firstMatch.frame.minY : app.frame.maxY
            // A native-modal Compose dialog hides the underlying tab bar from AX.
            let tab = app.buttons["查询"].firstMatch
            let tabTop = tab.exists ? tab.frame.minY : app.frame.maxY - 12
            // On the compact bottom bar, the tilted controls begin below the bar's
            // upper edge. Keep drag gestures within the scrollable form itself.
            let bottom = min(tabTop - (tab.exists && app.frame.width < 720 ? 40 : 0), keyboardTop) - 8
            if element.exists && element.isHittable && element.frame.minY >= top && element.frame.maxY <= bottom { return }
            // An element that is not in the tree yet gives no direction hint, so alternate:
            // first search downward, then upward, instead of committing to one direction.
            let above = element.exists ? element.frame.minY < top : (step % 2 == 0 ? towardTopWhenMissing : !towardTopWhenMissing)
            let high = top + (bottom - top) * 0.22
            let low = bottom - (bottom - top) * 0.15
            let origin = app.coordinate(withNormalizedOffset: .zero)
            origin.withOffset(CGVector(dx: app.frame.width * 0.60, dy: above ? high : low))
                .press(forDuration: 0.1, thenDragTo: origin.withOffset(CGVector(dx: app.frame.width * 0.60, dy: above ? low : high)),
                       withVelocity: .slow, thenHoldForDuration: 0.25)
        }
        XCTAssertTrue(element.exists)
        XCTAssertTrue(element.isHittable)
    }

    private func submitRsiFixtureCaptcha(_ app: XCUIApplication) {
        let field = app.staticTexts["图片验证码"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        scrollAccountTo(field, in: app)
        field.tap()
        app.typeText("fixture-captcha")
        let submit = app.buttons["提交图片验证码"].firstMatch
        scrollAccountTo(submit, in: app)
        XCTAssertTrue(submit.isEnabled)
        submit.tap()
        XCTAssertTrue(app.staticTexts["请输入邮箱二步验证码"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["已登录"].firstMatch.exists)
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.exists)
    }

    private func accountImagePixels(_ element: XCUIElement) -> Data {
        guard let image = element.screenshot().image.cgImage, let data = image.dataProvider?.data else {
            XCTFail("The synthetic image must provide readable pixels")
            return Data()
        }
        return data as Data
    }

    func testIosHangarBuybackAndReturn() {
        let app = XCUIApplication()
        configureRsiFixture(app)
        launchAndCheck(app)
        let tabs = ["工具", "资讯", "机库", "查询", "个人信息"].map { app.buttons[$0].firstMatch }
        XCTAssertTrue(tabs.allSatisfy { $0.exists && $0.isHittable })
        XCTAssertEqual(tabs.map { $0.frame.midX }, tabs.map { $0.frame.midX }.sorted())
        completeParityLogin(app)
        openRsiHangar(app)
        XCTAssertFalse(app.buttons["返回个人信息"].firstMatch.exists)
        let count = app.staticTexts["2 项"].firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 5))
        XCTAssertEqual(count.frame.midY, app.buttons["回购清单"].firstMatch.frame.midY, accuracy: 3)
        XCTAssertEqual(count.frame.midY, app.buttons["同步机库"].firstMatch.frame.midY, accuracy: 3)
        attach(app, "机库标题计数与物品行")
        let item = app.staticTexts["测试夹具·机库 A1"].firstMatch
        scrollAccountTo(item, in: app)
        item.tap()
        assertPrimaryNavigationHidden(in: app)
        app.buttons["返回机库列表"].firstMatch.tap()
        assertSelectedSection("机库", in: app)
        let buyback = app.buttons["回购清单"].firstMatch
        scrollAccountTo(buyback, in: app, towardTopWhenMissing: true)
        buyback.tap()
        assertPrimaryNavigationHidden(in: app)
        let retry = app.buttons["重试"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        retry.tap()
        let pledge = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "测试夹具·回购包")).firstMatch
        XCTAssertTrue(pledge.waitForExistence(timeout: 10))
        pledge.tap()
        XCTAssertTrue(app.buttons["前往官网"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["取消"].firstMatch.tap()
        app.buttons["下一页"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["暂无可回购的物品"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["上一页"].firstMatch.tap()
        XCTAssertTrue(pledge.waitForExistence(timeout: 10))
        attach(app, "当前 RSI 夹具会话的回购清单")
        pledge.tap()
        app.buttons["前往官网"].firstMatch.tap()
        let done = app.buttons.matching(NSPredicate(format: "label IN %@", ["Done", "完成", "Close", "关闭"])).firstMatch
        XCTAssertTrue(done.waitForExistence(timeout: 10))
        done.tap()
        app.buttons["返回机库"].firstMatch.tap()
        assertSelectedSection("机库", in: app)
        XCTAssertTrue(app.buttons["回购清单"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["返回个人信息"].firstMatch.exists)
    }

    func testIosToolsRefreshAndWbPrices() {
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_ISOLATE_TIMER"] = "1"
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"] = UUID().uuidString
        configureRsiFixture(app)
        launchAndCheck(app)
        let refresh = app.buttons["刷新"].firstMatch
        XCTAssertTrue(refresh.waitForExistence(timeout: 10))
        refresh.tap()
        XCTAssertTrue(app.staticTexts["行政机库时间已同步"].firstMatch.waitForExistence(timeout: 10))
        let serviceFailure = app.staticTexts.matching(NSPredicate(format: "label IN %@", ["服务状态暂不可用", "刷新失败，保留上次服务状态"])).firstMatch
        XCTAssertTrue(serviceFailure.waitForExistence(timeout: 5))
        refresh.tap()
        XCTAssertTrue(app.staticTexts["行政机库校时失败，保留已保存的校准"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "当前灯序")).firstMatch.exists)
        XCTAssertFalse(app.staticTexts["BUG 分享/解决"].firstMatch.exists)
        openWb(app)
        for prefix in ["WB 价 ", "原价 ", "节省 "] {
            XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", prefix)).firstMatch.waitForExistence(timeout: 10))
        }
        let price = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "WB 价 ")).firstMatch
        let savings = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "节省 ")).firstMatch
        XCTAssertEqual(price.frame.midY, savings.frame.midY, accuracy: 2)
        XCTAssertLessThan(price.frame.maxX, savings.frame.minX)
        attach(app, "同一 WB 报价的三项金额")
        selectSection("查询", in: app)
        let field = app.textViews.firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 10))
        field.tap()
        app.typeText("机库库存")
        app.buttons["收起键盘"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["没有匹配的功能或本地资料"].firstMatch.waitForExistence(timeout: 10))
    }

    func testIosMissionHudChoice() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        openMissions(app)
        let expand = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "展开筛选")).firstMatch
        XCTAssertTrue(expand.waitForExistence(timeout: 10))
        expand.tap()
        chooseMissionFilter("星系", value: "Stanton", in: app)
        app.buttons["星系：Stanton"].firstMatch.tap()
        let menu = accessibilityElement("星系筛选选项", in: app)
        XCTAssertTrue(menu.waitForExistence(timeout: 5))
        let selected = app.buttons.matching(NSPredicate(format: "label == %@ AND selected == true", "星系：Stanton")).firstMatch
        XCTAssertTrue(selected.waitForExistence(timeout: 5))
        attach(app, "HUD 筛选菜单的选中项")
    }

    func testIosNewsRefreshReplacesSubmittedFirstPage() {
        let app = XCUIApplication()
        configureNewsFixture(app)
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        submitNewsSearch("fixture-refresh", in: app)
        let old = app.staticTexts["测试夹具·刷新前"].firstMatch
        XCTAssertTrue(old.waitForExistence(timeout: 10))
        app.buttons["刷新"].firstMatch.tap()
        let retry = app.buttons["重试"].firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 10))
        XCTAssertTrue(old.exists)
        retry.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·刷新后"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["第一页已更新 · 1 条"].firstMatch.exists)
        XCTAssertFalse(old.exists)
    }

    func testRsiFixtureRequiresCaptchaBeforeAuthentication() {
        let app = XCUIApplication()
        configureRsiFixture(app)
        launchAndCheck(app)
        enterRsiFixtureCredentials(app)
        XCTAssertTrue(app.staticTexts["请输入图片中的验证码"].firstMatch.waitForExistence(timeout: 10))
        let image = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "RSI 图片验证码")).firstMatch
        scrollAccountTo(image, in: app)
        let beforeSize = image.frame.size
        let beforePixels = accountImagePixels(image)
        XCTAssertFalse(beforePixels.isEmpty)
        let before = XCTAttachment(screenshot: image.screenshot())
        before.name = "First synthetic CAPTCHA pattern"
        before.lifetime = .keepAlways
        add(before)
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["已登录"].firstMatch.exists)
        let refresh = app.buttons["换一张"].firstMatch
        scrollAccountTo(refresh, in: app)
        refresh.tap()
        scrollAccountTo(image, in: app)
        let changed = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            image.exists && image.isHittable && self.accountImagePixels(image) != beforePixels
        }, object: image)
        XCTAssertEqual(XCTWaiter.wait(for: [changed], timeout: 10), .completed)
        XCTAssertEqual(image.frame.size, beforeSize)
        let after = XCTAttachment(screenshot: image.screenshot())
        after.name = "Refreshed synthetic CAPTCHA pattern"
        after.lifetime = .keepAlways
        add(after)
        attach(app, "Synthetic RSI challenge remains unauthenticated before either verification step")
    }

    func testRsiFixtureLoginInventoryRetryRestoreAndLogout() {
        let app = XCUIApplication()
        let namespace = UUID().uuidString
        configureRsiFixture(app, namespace: namespace)
        launchAndCheck(app)
        completeParityLogin(app)
        XCTAssertFalse(app.staticTexts["会话保存失败，重启后可能需要重新登录"].firstMatch.exists)
        openRsiHangar(app)
        let a2 = app.staticTexts["测试夹具·机库 A2"].firstMatch
        scrollAccountTo(a2, in: app)
        XCTAssertTrue(a2.isHittable)
        XCTAssertTrue(app.staticTexts["120 Month Insurance"].firstMatch.exists)
        XCTAssertFalse(app.buttons["提交验证码"].firstMatch.exists)
        attach(app, "Synthetic login completes both challenges before publishing the complete hangar")

        let sync = app.buttons["同步机库"].firstMatch
        scrollAccountTo(sync, in: app)
        sync.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let denial = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "RSI 拒绝访问机库")).firstMatch
        XCTAssertTrue(denial.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["测试夹具·机库 B1"].firstMatch.exists)
        scrollAccountTo(a2, in: app)
        XCTAssertTrue(a2.isHittable)
        XCTAssertTrue(app.buttons["退出登录"].firstMatch.exists)
        attach(app, "Second-page denial preserves the previously complete hangar and login")

        scrollAccountTo(sync, in: app)
        sync.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let recovered = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: denial)
        XCTAssertEqual(XCTWaiter.wait(for: [recovered], timeout: 10), .completed)
        let c2 = app.staticTexts["测试夹具·机库 C2"].firstMatch
        scrollAccountTo(c2, in: app)
        XCTAssertTrue(c2.isHittable)
        XCTAssertFalse(app.staticTexts["测试夹具·机库 A1"].firstMatch.exists)
        XCTAssertFalse(denial.exists)

        app.buttons["查询"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["RSI 机库库存"].firstMatch.exists)
        app.buttons["机库"].firstMatch.tap()
        scrollAccountTo(c2, in: app)
        XCTAssertTrue(c2.isHittable)
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        scrollAccountTo(c2, in: app)
        XCTAssertTrue(c2.isHittable)
        attachScreen("Synthetic authenticated hangar remains usable on a real wide viewport")
        XCUIDevice.shared.orientation = .portrait

        app.terminate()
        configureRsiFixture(app, namespace: namespace)
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        let cached = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "已加载缓存机库")).firstMatch
        XCTAssertTrue(cached.waitForExistence(timeout: 15))
        openRsiHangar(app)
        scrollAccountTo(c2, in: app)
        XCTAssertTrue(c2.isHittable)
        scrollAccountTo(sync, in: app)
        sync.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        XCTAssertTrue(app.staticTexts["已同步 2 项"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["登录"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["rsi-fixture@example.invalid"].firstMatch.exists)
        scrollAccountTo(a2, in: app)
        XCTAssertTrue(a2.isHittable)
        scrollAccountTo(app.buttons["退出登录"].firstMatch, in: app)
        app.buttons["退出登录"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["已退出登录"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.staticTexts["会话清除失败，设备上可能仍保留登录信息"].firstMatch.exists)
        app.buttons["工具"].firstMatch.tap()
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["未登录"].firstMatch.exists)

        app.terminate()
        configureRsiFixture(app, namespace: namespace)
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.waitForExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["未登录"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["RSI 邮箱"].firstMatch.exists)
        XCTAssertTrue(app.buttons["登录"].firstMatch.exists)
        XCTAssertFalse(app.buttons["登录"].firstMatch.isEnabled)
        XCTAssertFalse(app.staticTexts["安全存储读取失败，请重试"].firstMatch.exists)
        XCTAssertFalse(app.buttons["重试安全存储"].firstMatch.exists)
        XCTAssertFalse(app.buttons["登录 SCM"].firstMatch.exists)
        attach(app, "Synthetic logout remains signed out after a fresh process reads the same isolated store")
    }

    func testRsiFixtureCancelsPendingLoginBeforeItCanAuthenticate() {
        let app = XCUIApplication()
        let namespace = UUID().uuidString
        configureRsiFixture(app, scenario: "slow-login", namespace: namespace)
        launchAndCheck(app)
        enterRsiFixtureCredentials(app)
        XCTAssertTrue(app.buttons["处理中"].firstMatch.waitForExistence(timeout: 5))
        let cancel = app.buttons["取消登录"].firstMatch
        scrollAccountTo(cancel, in: app)
        cancel.tap()
        XCTAssertTrue(app.staticTexts["已退出登录"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.waitForExistence(timeout: 9))
        XCTAssertTrue(app.staticTexts["未登录"].firstMatch.exists)
        XCTAssertFalse(app.buttons["登录"].firstMatch.isEnabled)
        app.terminate()
        configureRsiFixture(app, scenario: "slow-login", namespace: namespace)
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.waitForExistence(timeout: 3))
        XCTAssertTrue(app.staticTexts["未登录"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["RSI 邮箱"].firstMatch.exists)
        XCTAssertTrue(app.buttons["登录"].firstMatch.exists)
        XCTAssertFalse(app.buttons["登录"].firstMatch.isEnabled)
        XCTAssertFalse(app.staticTexts["安全存储读取失败，请重试"].firstMatch.exists)
        XCTAssertFalse(app.buttons["重试安全存储"].firstMatch.exists)
        attach(app, "Cancelling the delayed synthetic login cannot sign in or persist credentials")
    }

    func testRsiFixtureCannotRunWithAnInvalidCredentialNamespace() {
        let app = XCUIApplication()
        configureRsiFixture(app, namespace: "invalid-acceptance-namespace")
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["安全存储读取失败，请重试"].firstMatch.waitForExistence(timeout: 10))
        app.staticTexts["RSI 邮箱"].firstMatch.tap()
        app.typeText("rsi-fixture@example.invalid")
        let password = app.staticTexts["密码"].firstMatch
        scrollAccountTo(password, in: app)
        password.tap()
        app.typeText("fixture-password")
        let login = app.buttons["登录"].firstMatch
        scrollAccountTo(login, in: app)
        login.tap()
        XCTAssertTrue(app.staticTexts["登录失败"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["提交图片验证码"].firstMatch.exists)
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["未登录"].firstMatch.exists)
        attach(app, "Invalid credential isolation keeps the synthetic account service offline")
    }

    func testInvalidAcceptanceCredentialNamespaceFailsClosed() {
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_CREDENTIAL_ID"] = "../ordinary"
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        let failure = app.staticTexts["安全存储读取失败，请重试"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        XCTAssertTrue(app.buttons["重试安全存储"].firstMatch.exists)
        XCTAssertTrue(app.staticTexts["未登录"].firstMatch.exists)
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.exists)
        attach(app, "Invalid acceptance configuration cannot read ordinary credentials")
    }

    func testAccountStorageRetryIsReachableInShortViewport() {
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_CREDENTIAL_READ_FAILURE"] = "1"
        app.launch()
        app.buttons["个人信息"].firstMatch.tap()
        let failure = app.staticTexts["安全存储读取失败，请重试"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        app.staticTexts["RSI 邮箱"].firstMatch.tap()
        XCTAssertTrue(app.keyboards.firstMatch.waitForExistence(timeout: 5))
        let resized = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            app.buttons["个人信息"].firstMatch.frame.minY < app.frame.height * 0.65
        }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [resized], timeout: 10), .completed)
        let retry = app.buttons["重试安全存储"].firstMatch
        let retryLabel = app.staticTexts["重试安全存储"].firstMatch
        let visibleBottom = min(app.buttons["个人信息"].firstMatch.frame.minY, app.keyboards.firstMatch.frame.minY)
        for _ in 0..<6 {
            if retry.exists && retry.isHittable && retry.frame.height >= 32 && retry.frame.maxY <= visibleBottom && retryLabel.exists && retryLabel.frame.height >= 16 && retryLabel.isHittable { break }
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.65, dy: 0.50))
                .press(forDuration: 0.1, thenDragTo: app.coordinate(withNormalizedOffset: CGVector(dx: 0.65, dy: 0.22)), withVelocity: .slow, thenHoldForDuration: 0.3)
        }
        XCTAssertTrue(retry.exists)
        XCTAssertTrue(retry.isHittable)
        XCTAssertTrue(app.keyboards.firstMatch.exists)
        XCTAssertGreaterThanOrEqual(retry.frame.height, 32)
        XCTAssertLessThanOrEqual(retry.frame.maxY, visibleBottom)
        XCTAssertTrue(retryLabel.exists)
        XCTAssertGreaterThanOrEqual(retryLabel.frame.height, 16, "The retry label must be drawn within the visible viewport")
        XCTAssertTrue(retryLabel.isHittable)
        retry.tap()
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        attach(app, "Storage failure remains retryable within a short viewport")
    }

    func testPublicAccountFailureSurvivesTabsAndRotation() {
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        print("SCMAccountBoundary runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!)")
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertTrue(app.buttons["登录 RSI 账号"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["登录"].firstMatch.isEnabled)
        XCTAssertTrue(app.staticTexts["SCM：当前公开客户端未接入私有服务"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["SCM 邮箱"].firstMatch.exists)
        XCTAssertFalse(app.buttons["登录 SCM"].firstMatch.exists)

        pressBusinessAction("登录 RSI 账号", in: app)
        // Synthetic input is sent only to the DEBUG offline protocol hook.
        app.staticTexts["RSI 邮箱"].firstMatch.tap()
        app.typeText("boundary-fixture@example.invalid")
        app.staticTexts["密码"].firstMatch.tap()
        app.typeText("offline-fixture")
        XCTAssertTrue(app.buttons["登录"].firstMatch.isEnabled)
        app.buttons["登录"].firstMatch.tap()
        let failure = app.staticTexts["登录失败"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["同步机库"].firstMatch.exists)
        attach(app, "Public RSI request fails safely without enabling protected services")

        app.buttons["查询"].firstMatch.tap()
        XCTAssertFalse(app.staticTexts["RSI 机库库存"].firstMatch.exists)
        app.buttons["机库"].firstMatch.tap()
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        XCTAssertTrue(app.textViews.matching(NSPredicate(format: "label == %@", "boundary-fixture@example.invalid")).firstMatch.exists)
        XCTAssertFalse(app.buttons["登录"].firstMatch.isEnabled, "Password drafts stay within their page")
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["登录 SCM"].firstMatch.exists)
        attach(app, "Query and Profile retain the same account failure after rotation")
        XCUIDevice.shared.orientation = .portrait
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertTrue(failure.waitForExistence(timeout: 10))
        XCTAssertFalse(app.buttons["登录"].firstMatch.isEnabled)
        XCTAssertFalse(app.buttons["退出登录"].firstMatch.exists)
    }

    func testScopedNewsFailureAndIndependentWbFallback() {
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        print("SCMScopedTransport runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!)")
        launchAndCheck(app)
        app.buttons["资讯"].firstMatch.tap()
        let failure = app.staticTexts["资讯第 1 页加载失败 · 网络请求失败"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 15))
        let refresh = app.buttons["刷新"].firstMatch
        XCTAssertTrue(refresh.isEnabled)
        refresh.tap()
        XCTAssertTrue(failure.waitForExistence(timeout: 15))
        XCTAssertTrue(refresh.isEnabled)
        attach(app, "Scoped news transport reports a safe retryable request failure")
        app.buttons["工具"].firstMatch.tap()
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        attach(app, "Dedicated WB fallback remains independent from generic news transport")
    }

    func testCatalogRebuildRetainsSavedUserData() throws {
        let app = XCUIApplication()
        app.launchArguments.append("--test-retained-bug-tool")
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        print("SCMCatalogRebuild runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!)")
        launchAndCheck(app)

        openBugs(app)
        app.buttons["仅收藏"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "NVIDIA", in: app)
        let bug = app.staticTexts["进入副本后黑屏但有声音"].firstMatch
        XCTAssertTrue(bug.waitForExistence(timeout: 5))
        bug.tap()
        scrollTo(app.buttons["取消收藏"].firstMatch, in: app)
        app.buttons["返回工具"].firstMatch.tap()

        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        app.buttons["返回工具"].firstMatch.tap()
        openTimer(app)
        XCTAssertTrue(app.staticTexts["同步失败，继续使用当前锚点"].firstMatch.waitForExistence(timeout: 20))
        scrollTo(app.buttons["复制校准码"].firstMatch, in: app)
        app.buttons["复制校准码"].firstMatch.tap()
        let anchor = try XCTUnwrap(try timerEnvelope(app.textViews.firstMatch.label)["confirmedAt"] as? Int)
        app.buttons["返回工具"].firstMatch.tap()

        openBlueprints(app)
        fill(app.textViews.firstMatch, with: "Arclight \"Desert Shadow\" Pistol", in: app)
        let blueprint = app.staticTexts["Arclight \"Desert Shadow\" Pistol"].firstMatch
        XCTAssertTrue(blueprint.waitForExistence(timeout: 10))
        blueprint.tap()
        app.buttons["全部品质 1000"].firstMatch.tap()
        scrollCatalogTo(blueprintStat("武器 DPS：基础210.00，强化252.84，变化+20.40%", in: app), in: app)
        app.buttons["返回查询"].firstMatch.tap()
        openMissions(app)
        fill(app.textViews.firstMatch, with: "精英赏金猎人执照", in: app)
        let mission = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "精英赏金猎人执照", "91,000 aUEC")).firstMatch
        XCTAssertTrue(mission.waitForExistence(timeout: 10))
        mission.tap()
        scrollCatalogTo(app.staticTexts["赏金报酬：91,000 aUEC"].firstMatch, in: app)
        app.buttons["返回查询"].firstMatch.tap()

        openF8Loadout(app)
        XCTAssertTrue(app.staticTexts["已恢复已保存配装"].firstMatch.waitForExistence(timeout: 10))
        let fitted = readLoadoutPower(in: app)
        XCTAssertEqual(fitted.output, 20.0, accuracy: 0.000001)
        XCTAssertEqual(fitted.used, 39.8, accuracy: 0.000001)
        attach(app, "Rebuilt catalog resolves the existing saved ship preset")
        app.buttons["返回查询"].firstMatch.tap()
        openWikelo(app)
        fill(app.textViews.firstMatch, with: "Clipper", in: app)
        let clipper = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "快帆立即起飞")).firstMatch
        XCTAssertTrue(clipper.waitForExistence(timeout: 10))
        clipper.tap()
        let material = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "材料：Metamaterial Test #152")).firstMatch
        scrollWikeloTo(material, in: app)
        material.tap()
        scrollWikeloTo(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "0.5scu的700Q稀钛铁 + 0.3scu的800Q欧拉特")).firstMatch, in: app)
        app.buttons["返回查询"].firstMatch.tap()
        openMinerals(app)
        fill(app.textViews.firstMatch, with: "Iron", in: app)
        let iron = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "铁矿石", "Iron (Ore)")).firstMatch
        XCTAssertTrue(iron.waitForExistence(timeout: 10))
        iron.tap()
        scrollCatalogTo(app.staticTexts["出现地点（28）"].firstMatch, in: app)
        attach(app, "All local catalogs remain usable after a fresh index rebuild")

        app.terminate()
        launchAndCheck(app)
        openF8Loadout(app)
        XCTAssertTrue(app.staticTexts["已恢复已保存配装"].firstMatch.waitForExistence(timeout: 10))
        let reopened = readLoadoutPower(in: app)
        XCTAssertEqual(reopened.output, fitted.output, accuracy: 0.000001)
        XCTAssertEqual(reopened.used, fitted.used, accuracy: 0.000001)
        selectSection("工具", in: app)
        openTimer(app)
        XCTAssertTrue(app.staticTexts["同步失败，继续使用当前锚点"].firstMatch.waitForExistence(timeout: 20))
        scrollTo(app.buttons["复制校准码"].firstMatch, in: app)
        app.buttons["复制校准码"].firstMatch.tap()
        XCTAssertEqual(try timerEnvelope(app.textViews.firstMatch.label)["confirmedAt"] as? Int, anchor)
        attach(app, "Cold restart preserves the saved preset and timer anchor")
        app.terminate()
    }

    func testLocalModulesWithInjectedNetworkFailure() throws {
        let app = XCUIApplication()
        app.launchArguments.append("--test-retained-bug-tool")
        let runID = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = runID
        print("SCMNetworkAcceptance runID=\(runID)")
        launchAndCheck(app)

        openBugs(app)
        fill(app.textViews.firstMatch, with: "NVIDIA", in: app)
        let bug = app.staticTexts["进入副本后黑屏但有声音"].firstMatch
        XCTAssertTrue(bug.waitForExistence(timeout: 5))
        bug.tap()
        scrollTo(app.buttons.matching(NSPredicate(format: "label IN %@", ["收藏", "取消收藏"])).firstMatch, in: app)
        if app.buttons["收藏"].firstMatch.exists { app.buttons["收藏"].firstMatch.tap() }
        XCTAssertTrue(app.buttons["取消收藏"].firstMatch.waitForExistence(timeout: 5))
        attach(app, "Local BUG detail and favorite with injected network failure")
        app.buttons["返回工具"].firstMatch.tap()

        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        let timestamp = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "更新于 ")).firstMatch
        let savedTimestamp = timestamp.label
        let source = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", " · 来源：")).firstMatch
        XCTAssertTrue(source.exists)
        let savedSource = source.label
        app.buttons["实时刷新"].firstMatch.tap()
        let refreshFailed = app.staticTexts["刷新失败，已保留当前数据"].firstMatch
        XCTAssertTrue(refreshFailed.waitForExistence(timeout: 20))
        XCTAssertEqual(timestamp.label, savedTimestamp)
        app.buttons["重试"].firstMatch.tap()
        XCTAssertTrue(refreshFailed.waitForExistence(timeout: 20))
        XCTAssertEqual(timestamp.label, savedTimestamp)
        attach(app, "WB failed Foundation requests retain the saved snapshot")
        app.buttons["返回工具"].firstMatch.tap()

        openTimer(app)
        XCTAssertTrue(app.staticTexts["同步失败，继续使用当前锚点"].firstMatch.waitForExistence(timeout: 20))
        let save = app.buttons["保存校准"].firstMatch
        scrollTo(save, in: app)
        let canSave = XCTNSPredicateExpectation(predicate: NSPredicate(format: "enabled == true"), object: save)
        XCTAssertEqual(XCTWaiter.wait(for: [canSave], timeout: 10), .completed)
        save.tap()
        XCTAssertTrue(app.staticTexts["校准已保存"].firstMatch.waitForExistence(timeout: 5))
        scrollTo(app.buttons["复制校准码"].firstMatch, in: app)
        app.buttons["复制校准码"].firstMatch.tap()
        let savedCalibration = try timerEnvelope(app.textViews.firstMatch.label)
        XCTAssertEqual(savedCalibration["version"] as? Int, 2)
        let savedAnchor = try XCTUnwrap(savedCalibration["confirmedAt"] as? Int)
        print("SCMNetworkAcceptance savedAnchor=\(savedAnchor)")
        app.buttons["返回工具"].firstMatch.tap()
        openTimer(app)
        XCTAssertTrue(app.staticTexts["同步失败，继续使用当前锚点"].firstMatch.waitForExistence(timeout: 20))
        scrollTo(app.buttons["复制校准码"].firstMatch, in: app)
        app.buttons["复制校准码"].firstMatch.tap()
        XCTAssertEqual(try timerEnvelope(app.textViews.firstMatch.label)["confirmedAt"] as? Int, savedAnchor)
        attach(app, "Timer synchronization failure retains an explicitly saved calibration")
        app.buttons["返回工具"].firstMatch.tap()

        openBlueprints(app)
        fill(app.textViews.firstMatch, with: "Arclight \"Desert Shadow\" Pistol", in: app)
        let blueprint = app.staticTexts["Arclight \"Desert Shadow\" Pistol"].firstMatch
        XCTAssertTrue(blueprint.waitForExistence(timeout: 5))
        blueprint.tap()
        app.buttons["全部品质 1000"].firstMatch.tap()
        scrollCatalogTo(blueprintStat("武器 DPS：基础210.00，强化252.84，变化+20.40%", in: app), in: app)
        attach(app, "Blueprint quality calculation remains available under network failure")
        app.buttons["返回查询"].firstMatch.tap()

        openMissions(app)
        fill(app.textViews.firstMatch, with: "精英赏金猎人执照", in: app)
        let mission = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "精英赏金猎人执照", "91,000 aUEC")).firstMatch
        XCTAssertTrue(mission.waitForExistence(timeout: 5))
        mission.tap()
        scrollCatalogTo(app.staticTexts["赏金报酬：91,000 aUEC"].firstMatch, in: app)
        attach(app, "Full local mission remains available under network failure")
        app.buttons["返回查询"].firstMatch.tap()

        openMinerals(app)
        fill(app.textViews.firstMatch, with: "Iron", in: app)
        let iron = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "铁矿石", "Iron (Ore)")).firstMatch
        XCTAssertTrue(iron.waitForExistence(timeout: 5))
        iron.tap()
        scrollCatalogTo(app.staticTexts["出现地点（28）"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Akiro Cluster")).firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["含量 3-7% · 组合概率 100% · 出现权重 14.8%"].firstMatch, in: app)
        attach(app, "Complete mineral locations remain available under network failure")

        app.terminate()
        launchAndCheck(app)
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        XCTAssertEqual(timestamp.label, savedTimestamp)
        XCTAssertEqual(source.label, savedSource)
        app.buttons["返回工具"].firstMatch.tap()
        openBugs(app)
        app.buttons["仅收藏"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "NVIDIA", in: app)
        XCTAssertTrue(bug.waitForExistence(timeout: 5))
        app.buttons["返回工具"].firstMatch.tap()
        openTimer(app)
        XCTAssertTrue(app.staticTexts["同步失败，继续使用当前锚点"].firstMatch.waitForExistence(timeout: 20))
        scrollTo(app.buttons["复制校准码"].firstMatch, in: app)
        app.buttons["复制校准码"].firstMatch.tap()
        XCTAssertEqual(try timerEnvelope(app.textViews.firstMatch.label)["confirmedAt"] as? Int, savedAnchor)
        attach(app, "Saved WB favorite and timer survive restart under network failure")
    }

    func testMineralRarityLocationsAndNavigationRestore() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openMinerals(app)
        XCTAssertTrue(app.staticTexts["SC 4.7.0 · Build 11518367"].firstMatch.waitForExistence(timeout: 5))
        fill(app.textViews.firstMatch, with: "Iron", in: app)
        accessibilityElement("稀有度：FPS 手持", in: app).tap()
        XCTAssertTrue(app.staticTexts["没有匹配的矿物"].firstMatch.waitForExistence(timeout: 5))
        accessibilityElement("稀有度：普通", in: app).tap()
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "铁矿石", "Iron (Ore)")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        card.tap()
        scrollCatalogTo(app.staticTexts["出现地点（28）"].firstMatch, in: app)
        let firstLocation = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Glaciem Ring")).firstMatch
        scrollCatalogTo(firstLocation, in: app)
        scrollCatalogTo(app.staticTexts["含量 3-7% · 组合概率 100% · 出现权重 13.8%"].firstMatch, in: app)
        attach(app, "Iron source composition probability and normalized weight")
        let lastLocation = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "Akiro Cluster")).firstMatch
        scrollCatalogTo(lastLocation, in: app)
        scrollCatalogTo(app.staticTexts["含量 3-7% · 组合概率 100% · 出现权重 14.8%"].firstMatch, in: app)
        attach(app, "Last of all 28 distinct Iron locations")
        XCTAssertTrue(app.buttons["返回列表"].firstMatch.isHittable)
        app.buttons["返回列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "Iron")
        XCTAssertTrue(accessibilityElement("稀有度：普通", in: app).isSelected)
        card.tap()
        XCTAssertTrue(lastLocation.waitForExistence(timeout: 5))
        XCTAssertTrue(lastLocation.isHittable, "Reopening the mineral must retain its detail position")
        XCTAssertTrue(app.buttons["返回列表"].firstMatch.isHittable)
        app.buttons["返回列表"].firstMatch.tap()
        app.buttons["返回查询"].firstMatch.tap()
        openMinerals(app)
        XCTAssertEqual(app.textViews.firstMatch.label, "Iron")
        XCTAssertTrue(accessibilityElement("稀有度：普通", in: app).isSelected)
        XCTAssertTrue(card.exists)
        selectSection("工具", in: app)
        openMinerals(app)
        XCTAssertEqual(app.textViews.firstMatch.label, "Iron")
        XCTAssertTrue(accessibilityElement("稀有度：普通", in: app).isSelected)
        XCTAssertTrue(card.exists)
        attach(app, "Mineral search and rarity restored across navigation and tabs")
    }

    func testMineralFpsFilterIncludesGroundSignature() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openMinerals(app)
        accessibilityElement("稀有度：FPS 手持", in: app).tap()
        XCTAssertTrue(app.staticTexts["12 个矿物"].firstMatch.waitForExistence(timeout: 5))
        fill(app.textViews.firstMatch, with: "Beradom", in: app)
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "冰蓝珀", "Beradom")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        card.tap()
        scrollCatalogTo(app.staticTexts["地面扫描签名：4000"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["出现地点（18）"].firstMatch, in: app)
        attach(app, "FPS rarity includes Beradom with ground signature and all locations")
    }

    private func openMinerals(_ app: XCUIApplication) {
        selectSection("查询", in: app)
        let entry = app.staticTexts["矿物查询"].firstMatch
        scrollCatalogTo(entry, in: app)
        entry.tap()
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 20))
    }

    func testNonshareableMissionShowsRewardAndConditionsAtEntry() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openMissions(app)
        fill(app.textViews.firstMatch, with: "Battaglia_Data_Intro", in: app)
        let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "30,500 aUEC", "不可共享")).firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 10))
        row.tap()
        for label in ["赏金报酬：30,500 aUEC", "不可共享", "前置与接取条件"] {
            let field = app.staticTexts[label].firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: 10))
            XCTAssertTrue(field.isHittable)
        }
        attach(app, "Nonshareable mission reward and conditions at entry")
    }

    func testMissionFiltersAndNavigationRestore() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openMissions(app)
        let query = "精英赏金猎人执照"
        fill(app.textViews.firstMatch, with: query, in: app)
        let expand = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "展开筛选")).firstMatch
        XCTAssertTrue(expand.exists)
        expand.tap()
        accessibilityElement("合法性：非法", in: app).tap()
        XCTAssertTrue(app.staticTexts["没有匹配的任务"].firstMatch.waitForExistence(timeout: 5))
        chooseMissionFilter("星系", value: "Stanton", in: app)
        chooseMissionFilter("派系", value: "赏金猎人公会", in: app)
        XCTAssertTrue(app.staticTexts["没有匹配的任务"].firstMatch.waitForExistence(timeout: 5))
        accessibilityElement("合法性：合法", in: app).tap()
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", query, "91,000 aUEC")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "收起筛选")).firstMatch.tap()
        assertMissionFiltersRestored(app, query: query)
        card.tap()
        scrollCatalogTo(app.staticTexts["赏金报酬：91,000 aUEC"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["接单成本：10,000 aUEC"].firstMatch, in: app)
        attach(app, "Mission lawful filters and complete entry cost")
        XCTAssertTrue(app.buttons["返回列表"].firstMatch.isHittable)
        app.buttons["返回列表"].firstMatch.tap()
        assertMissionFiltersRestored(app, query: query)
        app.buttons["返回查询"].firstMatch.tap()
        openMissions(app)
        assertMissionFiltersRestored(app, query: query)
        selectSection("工具", in: app)
        openMissions(app)
        assertMissionFiltersRestored(app, query: query)
        attach(app, "Mission filters restored after navigation and tabs")
    }

    func testMissionAllBlueprintRewardsAndReturnPosition() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openMissions(app)
        let query = "超大批量采购订单：飞船开采矿石"
        fill(app.textViews.firstMatch, with: query, in: app)
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", query, "353,500 aUEC")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        card.tap()
        scrollCatalogTo(app.staticTexts["限时：58.3 分钟"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["蓝图奖励池（4）"].firstMatch, in: app)
        scrollCatalogTo(app.staticTexts["可获得蓝图（35）"].firstMatch, in: app)
        let lastReward = app.buttons.matching(NSPredicate(format: "label ENDSWITH %@", " · Hofstede-S2 Mining Laser")).firstMatch
        scrollCatalogTo(lastReward, in: app)
        attach(app, "All 35 blueprint rewards including final mining laser")
        lastReward.tap()
        XCTAssertTrue(app.buttons["全部品质 1000"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["全部品质 1000"].firstMatch.tap()
        XCTAssertTrue(app.buttons["返回任务"].firstMatch.isHittable)
        app.buttons["返回任务"].firstMatch.tap()
        XCTAssertTrue(lastReward.waitForExistence(timeout: 5))
        XCTAssertTrue(lastReward.isHittable, "Returning from the blueprint must restore the mission reward position")
        attach(app, "Mission reward position restored from linked blueprint")
        XCTAssertTrue(app.buttons["返回列表"].firstMatch.isHittable)
        app.buttons["返回列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, query)
    }

    func testMissionAll141LocationsReachable() {
        let app = XCUIApplication()
        launchAndCheck(app)
        openMissions(app)
        fill(app.textViews.firstMatch, with: "Adaigo_PyroRegionA_Lawful_Salvage_VeryEasy", in: app)
        let card = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "打捞许可 #：指定飞船 打捞权")).firstMatch
        XCTAssertTrue(card.waitForExistence(timeout: 5))
        card.tap()
        scrollCatalogTo(app.staticTexts["任务地点（141）"].firstMatch, in: app)
        let lastLocation = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "Cluster NBD-102")).firstMatch
        scrollCatalogTo(lastLocation, in: app)
        XCTAssertTrue(lastLocation.label.contains("Pyro"))
        attach(app, "Final location of the complete 141 location mission")
    }

    private func openMissions(_ app: XCUIApplication) {
        selectSection("查询", in: app)
        let entry = app.staticTexts["任务查询"].firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 20))
    }

    private func accessibilityElement(_ label: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    private func assertMissionFiltersRestored(_ app: XCUIApplication, query: String) {
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 20))
        XCTAssertEqual(app.textViews.firstMatch.label, query)
        XCTAssertTrue(app.buttons["展开筛选"].firstMatch.exists)
        let summary = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "合法性：合法")).firstMatch
        XCTAssertTrue(summary.exists)
        XCTAssertTrue(summary.label.contains("合法性：合法"))
        XCTAssertTrue(summary.label.contains("星系：Stanton"))
        XCTAssertTrue(summary.label.contains("派系：赏金猎人公会"))
        XCTAssertFalse(app.buttons["星系：Stanton"].firstMatch.exists)
    }

    private func chooseMissionFilter(_ group: String, value: String, in app: XCUIApplication) {
        app.buttons[group + "：全部"].firstMatch.tap()
        let menu = accessibilityElement(group + "筛选选项", in: app)
        XCTAssertTrue(menu.waitForExistence(timeout: 5))
        let option = accessibilityElement(group + "：" + value, in: app)
        for _ in 0..<40 {
            if option.exists && option.isHittable && option.frame.minY >= menu.frame.minY && option.frame.maxY <= menu.frame.maxY { break }
            let start = menu.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
            let end = menu.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.25))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(option.exists)
        XCTAssertTrue(option.isHittable)
        option.tap()
        let dismissed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: menu)
        XCTAssertEqual(XCTWaiter.wait(for: [dismissed], timeout: 5), .completed)
        XCTAssertTrue(app.buttons[group + "：" + value].firstMatch.waitForExistence(timeout: 5))
    }

    private func scrollCatalogViewportTop(in app: XCUIApplication) -> CGFloat {
        let shipBack = app.buttons["返回飞船列表"].firstMatch
        // The compact shell now has a single fixed back/title row. Derive the
        // boundary from that row instead of the removed tall header percentage.
        if shipBack.exists { return shipBack.frame.maxY + 8 }
        let back = app.buttons["返回查询"].firstMatch
        if back.exists { return back.frame.maxY + 8 }
        return app.frame.minY + 20
    }

    private func scrollCatalogTo(_ element: XCUIElement, in app: XCUIApplication) {
        let top = scrollCatalogViewportTop(in: app)
        let bottom = contentBottom(in: app) - 4
        for _ in 0..<80 {
            if element.exists && element.isHittable && element.frame.minY >= top && element.frame.maxY <= bottom { break }
            let above = element.exists && element.frame.minY < top
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: above ? 0.40 : 0.75))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: above ? 0.75 : 0.40))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertTrue(element.isHittable)
        XCTAssertGreaterThanOrEqual(element.frame.minY, top)
        XCTAssertLessThanOrEqual(element.frame.maxY, bottom)
    }

    private func scrollCatalogBackTo(_ element: XCUIElement, in app: XCUIApplication) {
        let top = scrollCatalogViewportTop(in: app)
        let bottom = contentBottom(in: app) - 4
        for _ in 0..<80 {
            if element.exists && element.isHittable && element.frame.minY >= top && element.frame.maxY <= bottom { break }
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.40))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertTrue(element.isHittable)
        XCTAssertGreaterThanOrEqual(element.frame.minY, top)
        XCTAssertLessThanOrEqual(element.frame.maxY, bottom)
    }

    private func blueprintStat(_ label: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
    }

    private func scrollBlueprintCard(_ element: XCUIElement, in app: XCUIApplication) {
        // Native accessibility can retain precomposed rows outside the LazyColumn.
        // Require the whole card to lie inside the visible list before tapping.
        let top = app.buttons["✓ 载具"].firstMatch.frame.maxY + 30
        let bottom = contentBottom(in: app) - 12
        for _ in 0..<32 {
            if element.exists && element.isHittable && element.frame.height >= 44 && element.frame.minY >= top && element.frame.maxY <= bottom { break }
            let above = element.exists && element.frame.midY < top
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: above ? 0.48 : 0.75))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: above ? 0.65 : 0.60))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
            Thread.sleep(forTimeInterval: 0.2)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertGreaterThanOrEqual(element.frame.minY, top)
        XCTAssertLessThanOrEqual(element.frame.maxY, bottom)
        XCTAssertGreaterThanOrEqual(element.frame.height, 44)
        XCTAssertTrue(element.isHittable)
    }

    private func openBlueprints(_ app: XCUIApplication) {
        selectSection("查询", in: app)
        let entry = app.staticTexts["蓝图图鉴"].firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        entry.tap()
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 20))
    }

    private func scrollBackTo(_ element: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<40 {
            if element.exists && element.isHittable && element.frame.minY > app.frame.height * 0.15 { break }
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.4))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.65))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertTrue(element.isHittable)
    }

    private func timerEnvelope(_ code: String) throws -> [String: Any] {
        XCTAssertTrue(code.hasPrefix("CAL|"))
        let data = try XCTUnwrap(Data(base64Encoded: String(code.dropFirst(4))))
        return try XCTUnwrap(JSONSerialization.jsonObject(with: data) as? [String: Any])
    }

    private func visibleTimerSeconds(in app: XCUIApplication) throws -> Int {
        let clock = app.staticTexts.matching(NSPredicate(format: "label MATCHES %@", "[0-9]{2}:[0-9]{2}:[0-9]{2}")).firstMatch
        XCTAssertTrue(clock.waitForExistence(timeout: 5))
        return try timerSeconds(clock.label)
    }

    private func timerSeconds(_ text: String) throws -> Int {
        let parts = text.split(separator: ":").compactMap { Int($0) }
        XCTAssertEqual(parts.count, 3)
        guard parts.count == 3 else { throw NSError(domain: "TimerCountdown", code: 1) }
        return parts[0] * 3600 + parts[1] * 60 + parts[2]
    }

    private func openTimer(_ app: XCUIApplication) {
        let entry = app.staticTexts["行政机库倒计时"].firstMatch
        scrollTo(entry, in: app)
        entry.tap()
    }

    private func wbSource(in app: XCUIApplication) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "个限时折扣 · 来源：")).firstMatch
    }

    private func openWb(_ app: XCUIApplication) {
        let entry = app.staticTexts["每日 WB"].firstMatch
        XCTAssertTrue(entry.waitForExistence(timeout: 10))
        if !entry.isHittable {
            // Hold before releasing so an unfinished fling does not consume the next tap.
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.55))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        entry.tap()
    }

    private func clear(_ field: XCUIElement) {
        field.tap()
        for _ in 0..<3 where !field.label.isEmpty {
            field.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: field.label.count + 1))
        }
        XCTAssertEqual(field.label, "")
    }

    private func configureParityOffline(_ app: XCUIApplication) {
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "offline"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"] = UUID().uuidString
    }

    func testParityPublicToolsOfflineStatusAndOfficialRepairHandoff() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        let unavailable = app.staticTexts["服务状态暂不可用"].firstMatch
        XCTAssertTrue(unavailable.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["平台"].firstMatch.exists)
        let statusLabels = ["平台", "宇宙", "竞技场"].map { app.staticTexts[$0].firstMatch }
        statusLabels.forEach { XCTAssertTrue($0.isHittable) }
        do {
            let ys = statusLabels.map { $0.frame.midY }
            XCTAssertLessThanOrEqual((ys.max() ?? 0) - (ys.min() ?? 0), 2)
            let guide = app.staticTexts.matching(NSPredicate(format: "label IN %@", ["MobiGuide", "MobiGuide (AI 助手)"])).firstMatch
            XCTAssertTrue(guide.isHittable)
            XCTAssertLessThan(guide.frame.maxY, contentBottom(in: app))
        }
        attach(app, "Compact status row and third tool on first screen")
        XCTAssertEqual(app.staticTexts.matching(NSPredicate(format: "label == %@", "未知")).count, 3)
        XCTAssertFalse(app.staticTexts["依据 RSI 事件订阅推断，未报告事件不代表实时连通。"].firstMatch.exists)
        app.buttons["来源详情"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["依据 RSI 事件订阅推断，未报告事件不代表实时连通。"].firstMatch.waitForExistence(timeout: 5))
        let retry = app.buttons["刷新"].firstMatch
        retry.tap()
        XCTAssertTrue(unavailable.waitForExistence(timeout: 10))
        let entry = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "角色修复\n")).firstMatch
        scrollAccountTo(entry, in: app)
        Thread.sleep(forTimeInterval: 0.5)
        print("SCMRepairCardBeforePress frame=\(entry.frame)")
        attachScreen("Fully visible role-repair card before a single press")
        entry.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.25)
        let open = app.buttons["打开 RSI 角色修复"].firstMatch
        XCTAssertTrue(open.waitForExistence(timeout: 5))
        open.tap()
        let safari = XCUIApplication(bundleIdentifier: "com.apple.mobilesafari")
        let foreground = XCTNSPredicateExpectation(predicate: NSPredicate(format: "state == %d", XCUIApplication.State.runningForeground.rawValue), object: safari)
        XCTAssertEqual(XCTWaiter.wait(for: [foreground], timeout: 10), .completed)
        app.activate()
        XCTAssertTrue(app.staticTexts["已请求打开 RSI 角色修复页面，请在浏览器继续；尚未执行角色修复"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(open.isEnabled)
        attach(app, "Official repair handoff returns without submitting an operation")
    }

    private func launchWithLivePublicSources(_ app: XCUIApplication) {
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "live"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        app.launchEnvironment["SCMOBIGLAS_TEST_NEWS_CACHE_ID"] = UUID().uuidString
        launchAndCheck(app)
    }

    func testParityCompactWbLiveThumbnailAndControls() {
        let app = XCUIApplication()
        launchWithLivePublicSources(app)
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 15))
        let upgrade = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "船只升级，")).firstMatch
        XCTAssertTrue(upgrade.isHittable)
        XCTAssertTrue(app.buttons["返回工具"].firstMatch.isHittable)
        XCTAssertTrue(app.buttons["实时刷新"].firstMatch.isHittable)
        XCTAssertTrue(app.buttons["商品详情"].firstMatch.isHittable)
        let image = app.images.matching(NSPredicate(format: "label ENDSWITH %@", "WB图片")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 45), "The live WB thumbnail must decode on this network")
        attach(app, "Compact WB with a live source on the first screen")
    }

    func testParityLiveNewsCardAndPreviewImage() {
        let app = XCUIApplication()
        launchWithLivePublicSources(app)
        app.buttons["资讯"].firstMatch.tap()
        let viewport = app.otherElements["资讯列表"].firstMatch
        XCTAssertTrue(viewport.waitForExistence(timeout: 15))
        let previews = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "，预览图片 "))
        var preview: XCUIElement?
        for _ in 0..<5 {
            // Precomposed cards outside this small viewport can appear earlier in AX.
            // Give the visible card its complete source-request window before scrolling.
            let ready = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
                let bounds = viewport.frame
                preview = previews.allElementsBoundByIndex.first { candidate in
                    bounds.contains(CGPoint(x: candidate.frame.midX, y: candidate.frame.midY)) && candidate.isHittable
                }
                return preview != nil
            }, object: app)
            if XCTWaiter.wait(for: [ready], timeout: 25) == .completed { break }
            viewport.swipeUp()
        }
        guard let preview else {
            XCTFail("No visible live news card decoded a preview image")
            return
        }
        preview.tap()
        let image = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "，大图 ")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 30))
        attach(app, "Live news preview")
    }

    func testCompactServiceReadingsAndInlineQueryActions() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        let failure = app.staticTexts["服务状态暂不可用"].firstMatch
        XCTAssertTrue(failure.waitForExistence(timeout: 15))
        let levels = app.staticTexts.matching(NSPredicate(format: "label == %@", "未知")).allElementsBoundByIndex
        XCTAssertEqual(levels.count, 3)
        for (title, level) in zip(["平台", "宇宙", "竞技场"], levels) {
            let name = app.staticTexts[title].firstMatch
            XCTAssertEqual(name.frame.midY, level.frame.midY, accuracy: 2)
            XCTAssertGreaterThan(level.frame.minX, name.frame.maxX)
        }
        attach(app, "Compact service readings")
        app.buttons["来源详情"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["依据 RSI 事件订阅推断，未报告事件不代表实时连通。"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["收起"].firstMatch.tap()
        XCTAssertTrue(failure.isHittable)

        app.buttons["查询"].firstMatch.tap()
        let input = app.textViews.firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap()
        input.typeText("ship")
        let clear = app.buttons["清空搜索"].firstMatch
        let hide = app.buttons["收起键盘"].firstMatch
        XCTAssertTrue(clear.waitForExistence(timeout: 5))
        for button in [clear, hide] {
            XCTAssertEqual(button.frame.midY, input.frame.midY, accuracy: 3)
            XCTAssertTrue(button.isHittable)
        }
        attach(app, "Focused single-line query with actions")
        hide.tap()
        let keyboardHidden = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.keyboards.firstMatch)
        XCTAssertEqual(XCTWaiter.wait(for: [keyboardHidden], timeout: 5), .completed)
        let submit = app.buttons["搜索"].firstMatch
        XCTAssertEqual(submit.frame.midY, input.frame.midY, accuracy: 3)
        submit.tap()
        clear.tap()
        XCTAssertEqual(input.label, "")
        XCTAssertTrue(app.buttons["ship"].firstMatch.waitForExistence(timeout: 5))
    }

    func testCompactCatalogKeyboardActionsShareInputRow() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        for title in ["蓝图图鉴", "任务查询", "飞船查找", "矿物查询", "维克洛兑换", "SCM 市场"] {
            app.buttons["查询"].firstMatch.tap()
            let row = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", title)).firstMatch
            for _ in 0..<4 where !row.exists || !row.isHittable { app.swipeUp() }
            XCTAssertTrue(row.waitForExistence(timeout: 10), title)
            row.tap()
            assertPrimaryNavigationHidden(in: app)
            let field = app.textViews.firstMatch
            XCTAssertTrue(field.waitForExistence(timeout: 15), title)
            let dismiss = app.buttons["收起键盘"].firstMatch
            XCTAssertFalse(dismiss.exists, title)
            field.tap()
            XCTAssertTrue(dismiss.waitForExistence(timeout: 5), title)
            XCTAssertEqual(field.frame.midY, dismiss.frame.midY, accuracy: 3, title)
            if title == "SCM 市场" {
                let submit = app.buttons["查询市场"].firstMatch
                XCTAssertEqual(field.frame.midY, submit.frame.midY, accuracy: 3)
                XCTAssertGreaterThan(dismiss.frame.height, 30)
                attach(app, "市场搜索与创建入口")
                submit.tap()
            } else {
                if title == "矿物查询" {
                    field.typeText("Iron")
                    let match = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "铁矿石")).firstMatch
                    XCTAssertTrue(match.waitForExistence(timeout: 5))
                    XCTAssertTrue(match.isHittable)
                    attach(app, "矿物查询键盘与筛选")
                }
                dismiss.tap()
            }
            XCTAssertTrue(app.buttons["返回查询"].firstMatch.waitForExistence(timeout: 5))
            app.buttons["返回查询"].firstMatch.tap()
            assertSelectedSection("查询", in: app)
        }
    }

    func testParityCompactQueryRowsAndAccountIdentity() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        let blue = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "蓝图图鉴")).firstMatch
        let mission = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "任务查询")).firstMatch
        XCTAssertTrue(blue.waitForExistence(timeout: 15))
        // Loading the local catalog removes a banner above both rows.
        let loading = app.staticTexts["正在准备本地目录，功能入口已可搜索"].firstMatch
        let ready = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: loading)
        XCTAssertEqual(XCTWaiter.wait(for: [ready], timeout: 20), .completed)
        XCTAssertTrue(mission.isHittable)
        XCTAssertEqual(blue.frame.minX, 16, accuracy: 2)
        XCTAssertEqual(app.frame.maxX - blue.frame.maxX, 16, accuracy: 2)
        XCTAssertEqual(blue.frame.minX, mission.frame.minX, accuracy: 1)
        XCTAssertEqual(mission.frame.minY - blue.frame.maxY, 8, accuracy: 2)
        XCTAssertFalse(app.buttons["收起键盘"].firstMatch.exists)
        attach(app, "375pt query uses full-width single-column rows with 8pt spacing")
        blue.tap()
        XCTAssertTrue(app.staticTexts["搜索蓝图或材料"].firstMatch.waitForExistence(timeout: 15))
        app.buttons["返回查询"].firstMatch.tap()
        XCTAssertTrue(blue.waitForExistence(timeout: 10))
        app.buttons["个人信息"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["尚未登录 RSI 账号"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["星际公民"].firstMatch.isHittable)
        XCTAssertFalse(app.staticTexts["招募邀请码：请登录后查看"].firstMatch.exists)
        attach(app, "Signed-out citizen identity hero contains only public placeholders")
        pressBusinessAction("登录 RSI 账号", in: app)
        XCTAssertTrue(app.staticTexts["RSI 邮箱"].firstMatch.waitForExistence(timeout: 5))
        pressBusinessAction("收起 RSI 登录", in: app)
        openRsiHangar(app)
        attach(app, "Signed-out hangar is explicitly reachable from account")
        app.buttons["工具"].firstMatch.tap()
        let guide = app.staticTexts["MobiGuide"].firstMatch
        XCTAssertTrue(guide.isHittable)
        let launchGuide = app.buttons["启动 MobiGuide"].firstMatch
        XCTAssertTrue(launchGuide.isHittable)
        launchGuide.tap()
        XCTAssertTrue(app.buttons["返回工具"].firstMatch.waitForExistence(timeout: 10))
        app.buttons["返回工具"].firstMatch.tap()
        XCTAssertTrue(guide.waitForExistence(timeout: 5))
    }

    func testParityLargeTypeToolRepairAndQueryReachability() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        XCTAssertTrue(app.staticTexts["服务状态暂不可用"].firstMatch.waitForExistence(timeout: 15))
        attach(app, "Large Dynamic Type tools first screen")
        let repair = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "角色修复\n")).firstMatch
        scrollAccountTo(repair, in: app)
        repair.tap()
        let open = app.buttons["打开 RSI 角色修复"].firstMatch
        XCTAssertTrue(open.waitForExistence(timeout: 10))
        XCTAssertTrue(open.isHittable)
        attach(app, "Large Dynamic Type repair handoff control remains reachable")
        selectSection("查询", in: app)
        let ships = app.staticTexts["飞船查找"].firstMatch
        scrollAccountTo(ships, in: app)
        attach(app, "Large Dynamic Type query entries remain reachable")
        ships.tap()
        let search = app.textViews.firstMatch
        XCTAssertTrue(search.waitForExistence(timeout: 15))
        XCTAssertTrue(search.isHittable)
        attach(app, "Large Dynamic Type ship search remains reachable")
        selectSection("个人信息", in: app)
        XCTAssertTrue(app.staticTexts["尚未登录 RSI 账号"].firstMatch.waitForExistence(timeout: 10))
        attach(app, "Large type citizen identity hero")
        pressBusinessAction("登录 RSI 账号", in: app)
        let email = app.staticTexts["RSI 邮箱"].firstMatch
        scrollAccountTo(email, in: app)
        XCTAssertTrue(email.isHittable)
        attach(app, "Large type explicit RSI login remains reachable")
        pressBusinessAction("收起 RSI 登录", in: app)
        openRsiHangar(app)
        attach(app, "Large type dedicated hangar remains reachable")
    }

    func testParityCompactNavigationRoundTrip() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        for label in ["查询", "机库", "资讯", "个人信息", "工具"] {
            let tab = app.buttons[label].firstMatch
            XCTAssertTrue(tab.isHittable)
            tab.tap()
            let selected = XCTNSPredicateExpectation(predicate: NSPredicate(format: "selected == true"), object: tab)
            XCTAssertEqual(XCTWaiter.wait(for: [selected], timeout: 5), .completed)
            let pageHeadings = app.staticTexts.matching(identifier: label).allElementsBoundByIndex.filter {
                $0.isHittable && $0.frame.maxY < tab.frame.minY
            }
            XCTAssertFalse(pageHeadings.isEmpty, "Each section home shows its own page title above the primary bar: " + label)
            attach(app, "Selected tab \(label)")
        }
        openWb(app)
        XCTAssertTrue(wbSource(in: app).waitForExistence(timeout: 10))
    }

    func testParityRealShipImageWithIsolatedAccountStorage() {
        let app = XCUIApplication()
        launchWithLivePublicSources(app)
        openShips(app)
        fill(app.textViews.firstMatch, with: "100i", in: app)
        let ship = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "100i")).firstMatch
        XCTAssertTrue(ship.waitForExistence(timeout: 10))
        ship.tap()
        let image = app.images.matching(NSPredicate(format: "label CONTAINS %@ AND label ENDSWITH %@", "100i", "飞船图片")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 45))
        attach(app, "Actual production 100i image with isolated synthetic account storage")
    }

    private func configureBusinessFixture(_ app: XCUIApplication) {
        configureParityOffline(app)
        app.launchEnvironment["SCMOBIGLAS_TEST_BUSINESS_FIXTURE"] = "1"
        print("SCMBusinessFixture runID=\(app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"]!)")
    }

    private func fillBusinessField(_ label: String, _ value: String, in app: XCUIApplication) {
        let fieldLabel = app.staticTexts[label].firstMatch
        scrollAccountTo(fieldLabel, in: app)
        fieldLabel.tap()
        app.typeText(value)
        let hide = app.buttons["收起键盘"].firstMatch
        scrollAccountTo(hide, in: app)
        hide.tap()
    }

    private func pressBusinessAction(_ title: String, in app: XCUIApplication) {
        let button = app.buttons[title].firstMatch
        scrollAccountTo(button, in: app)
        Thread.sleep(forTimeInterval: 0.5)
        button.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.25)
    }

    private func loginBusinessFixture(_ app: XCUIApplication) {
        XCTAssertEqual(app.launchEnvironment["SCMOBIGLAS_TEST_BUSINESS_FIXTURE"], "1")
        selectSection("个人信息", in: app)
        pressBusinessAction("登录 SCM", in: app)
        XCTAssertTrue(app.staticTexts["SCM 邮箱"].firstMatch.waitForExistence(timeout: 10))
        fillBusinessField("SCM 邮箱", "fixture-business@example.invalid", in: app)
        fillBusinessField("SCM 密码", "temporary-fixture-only", in: app)
        pressBusinessAction("登录 SCM", in: app)
        let captcha = app.images["SCM 点选验证码"].firstMatch
        scrollAccountTo(captcha, in: app)
        captcha.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(app.staticTexts["图片验证通过"].firstMatch.waitForExistence(timeout: 10))
        pressBusinessAction("登录 SCM", in: app)
        XCTAssertTrue(app.staticTexts["测试夹具·SCM公民"].firstMatch.waitForExistence(timeout: 15))
    }

    func testProfileAccountAndAssetLayout() {
        let app = XCUIApplication()
        #if SCM_FULL
        configureParityOffline(app)
        #else
        configureBusinessFixture(app)
        #endif
        launchAndCheck(app)
        let profile = app.descendants(matching: .any).matching(NSPredicate(
            format: "label == %@ OR label ENDSWITH %@", "个人信息", "\n个人信息"
        )).firstMatch
        XCTAssertTrue(profile.waitForExistence(timeout: 10))
        profile.tap()
        XCTAssertTrue(app.staticTexts["星际公民"].firstMatch.waitForExistence(timeout: 10))
        let rsi = app.buttons["登录 RSI 账号"].firstMatch
        let scm = app.buttons["登录 SCM"].firstMatch
        XCTAssertTrue(rsi.isHittable)
        XCTAssertTrue(scm.isHittable)
        XCTAssertGreaterThanOrEqual(scm.frame.height, 44)
        attach(app, "个人信息分组布局")
        let warehouse = app.buttons["SCM 个人仓储"].firstMatch
        if !warehouse.isHittable { app.swipeUp() }
        warehouse.tap()
        XCTAssertTrue(app.staticTexts["请先登录 SCM 后使用仓库"].firstMatch.waitForExistence(timeout: 10))
    }

    func testDistributionScmAccountEntry() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        selectSection("个人信息", in: app)
        #if SCM_FULL
        attach(app, "个人信息首页")
        pressBusinessAction("登录 SCM", in: app)
        XCTAssertTrue(app.staticTexts["SCM 邮箱"].firstMatch.waitForExistence(timeout: 8))
        selectSection("查询", in: app)
        let warehouse = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "SCM 个人仓储")).firstMatch
        scrollAccountTo(warehouse, in: app)
        warehouse.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.25)
        XCTAssertTrue(app.staticTexts["请先登录 SCM 后使用仓库"].firstMatch.waitForExistence(timeout: 8))
        pressBusinessAction("登录 SCM", in: app)
        XCTAssertTrue(app.staticTexts["SCM 邮箱"].firstMatch.waitForExistence(timeout: 8))
        #else
        scrollAccountTo(app.staticTexts["SCM：当前公开客户端未接入私有服务"].firstMatch, in: app)
        XCTAssertFalse(app.buttons["登录 SCM"].firstMatch.exists)
        #endif
    }

    func testWarehouseLoginReturnsToInventoryAndSurvivesRestart() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        let warehouse = app.staticTexts["SCM 个人仓储"].firstMatch
        scrollAccountTo(warehouse, in: app)
        warehouse.tap()
        pressBusinessAction("登录 SCM", in: app)
        fillBusinessField("SCM 邮箱", "fixture-business@example.invalid", in: app)
        fillBusinessField("SCM 密码", "temporary-fixture-only", in: app)
        pressBusinessAction("登录 SCM", in: app)
        let captcha = app.images["SCM 点选验证码"].firstMatch
        scrollAccountTo(captcha, in: app)
        captcha.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(app.staticTexts["图片验证通过"].firstMatch.waitForExistence(timeout: 10))
        pressBusinessAction("登录 SCM", in: app)
        let item = app.staticTexts["测试夹具·库存钛"].firstMatch
        scrollAccountTo(item, in: app)
        app.terminate()
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        pressBusinessAction("SCM 个人仓储", in: app)
        scrollAccountTo(item, in: app)
    }

    func testParityBusinessWorkflowPointLoginSignInLogoutAndRestart() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        loginBusinessFixture(app)
        let avatar = app.images["SCM 用户头像"].firstMatch
        XCTAssertTrue(avatar.waitForExistence(timeout: 10))
        pressBusinessAction("签到", in: app)
        XCTAssertTrue(app.staticTexts["今天已签到"].firstMatch.waitForExistence(timeout: 10))
        pressBusinessAction("退出 SCM 账户", in: app)
        XCTAssertTrue(app.staticTexts["已退出 SCM"].firstMatch.waitForExistence(timeout: 5))
        app.terminate()
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        scrollAccountTo(app.buttons["登录 SCM"].firstMatch, in: app)
        XCTAssertFalse(app.staticTexts["测试夹具·SCM公民"].firstMatch.exists)
        attach(app, "Synthetic SCM point challenge sign-in and cold signed-out state")
    }

    func testParityBusinessTransactionsAndMessagesUseActualFixtureReceipts() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        loginBusinessFixture(app)
        selectSection("个人信息", in: app)
        pressBusinessAction("我的交易", in: app)
        let item = app.staticTexts["测试夹具·交易钛"].firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 10))
        item.tap()
        let exact = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "18014398509481986.58")).firstMatch
        scrollAccountTo(exact, in: app)
        pressBusinessAction("取消交易", in: app)
        XCTAssertTrue(app.buttons["确认提交交易操作"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["再想想"].firstMatch.tap()
        pressBusinessAction("取消交易", in: app)
        pressBusinessAction("确认提交交易操作", in: app)
        XCTAssertTrue(app.staticTexts["已提交，请刷新核对最新交易状态"].firstMatch.waitForExistence(timeout: 10))
        pressBusinessAction("刷新核对交易", in: app)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "发货状态：已取消")).firstMatch.waitForExistence(timeout: 10))
        selectSection("个人信息", in: app)
        pressBusinessAction("我的消息", in: app)
        let contact = app.staticTexts["测试夹具·联系人"].firstMatch
        XCTAssertTrue(contact.waitForExistence(timeout: 10))
        contact.tap()
        XCTAssertTrue(app.staticTexts["测试夹具·收到的消息"].firstMatch.waitForExistence(timeout: 10))
        let input = app.textViews.firstMatch
        input.tap(); input.typeText("测试夹具消息")
        app.buttons["收起消息键盘"].firstMatch.tap()
        pressBusinessAction("发送消息", in: app)
        XCTAssertTrue(app.staticTexts["消息已发送"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["测试夹具消息"].firstMatch.exists)
        selectSection("工具", in: app)
        selectSection("个人信息", in: app)
        pressBusinessAction("我的消息", in: app)
        XCTAssertTrue(contact.waitForExistence(timeout: 10)); contact.tap()
        XCTAssertTrue(app.staticTexts["测试夹具消息"].firstMatch.waitForExistence(timeout: 10))
        attach(app, "Synthetic transaction confirmation and actual returned chat receipt")
    }

    func testParityBusinessWarehouseExactQuantityCancelAndConfirm() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        loginBusinessFixture(app)
        selectSection("查询", in: app)
        let warehouse = app.staticTexts["SCM 个人仓储"].firstMatch
        scrollAccountTo(warehouse, in: app); warehouse.tap()
        let item = app.staticTexts["测试夹具·库存钛"].firstMatch
        scrollAccountTo(item, in: app)
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "数量 9007199254740993")).firstMatch.exists)
        item.tap()
        pressBusinessAction("物品出库", in: app)
        pressBusinessAction("预览物品出库", in: app)
        XCTAssertTrue(app.staticTexts["确认仓库操作"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["取消"].firstMatch.tap()
        item.tap()
        pressBusinessAction("物品出库", in: app)
        pressBusinessAction("预览物品出库", in: app)
        pressBusinessAction("确认提交", in: app)
        let confirmed = app.staticTexts["操作已确认，请刷新仓库核对最新库存后再继续"].firstMatch
        scrollAccountTo(confirmed, in: app)
        pressBusinessAction("刷新仓库", in: app)
        let exact = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "数量 9007199254740992")).firstMatch
        scrollAccountTo(exact, in: app)
        attach(app, "Synthetic warehouse cancel then single confirmed exact Long stock-out")
    }

    #if SCM_FULL
    func testFullMarketLiveAnonymousListAndDetail() throws {
        try XCTSkipUnless(ProcessInfo.processInfo.environment["SCM_TEST_LIVE_PUBLIC_MARKET"] == "1")
        let app = XCUIApplication()
        app.launchEnvironment["SCMOBIGLAS_TEST_NETWORK_MODE"] = "live"
        app.launchEnvironment["SCMOBIGLAS_TEST_RUN_ID"] = UUID().uuidString
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        let market = app.staticTexts["SCM 市场"].firstMatch
        scrollAccountTo(market, in: app)
        market.tap()
        let result = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "当前结果：出售")).firstMatch
        XCTAssertTrue(result.waitForExistence(timeout: 85))
        let order = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "挂单编号：")).firstMatch
        if result.label.hasSuffix("共0项") {
            XCTAssertTrue(app.staticTexts["没有匹配的市场挂单"].firstMatch.exists)
            return
        }
        XCTAssertTrue(order.waitForExistence(timeout: 10))
        let number = order.label
        scrollAccountTo(order, in: app)
        order.tap()
        XCTAssertTrue(app.buttons["返回挂单列表"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts[number].firstMatch.exists)
    }
    #endif

    func testParityBusinessMarketAnonymousReadAndConfirmedOwnOrderChange() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        selectSection("查询", in: app)
        let market = app.staticTexts["SCM 市场"].firstMatch
        scrollAccountTo(market, in: app); market.tap()
        let item = app.staticTexts["测试夹具·市场钛"].firstMatch
        XCTAssertTrue(item.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["公开市场可匿名浏览；请登录SCM账号后管理挂单。"].firstMatch.exists)
        item.tap()
        scrollAccountTo(app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "9007199254740993.29")).firstMatch, in: app)
        XCTAssertFalse(app.buttons["创建购买交易"].firstMatch.isEnabled)
        loginBusinessFixture(app)
        selectSection("查询", in: app)
        scrollAccountTo(market, in: app); market.tap()
        pressBusinessAction("我的挂单", in: app)
        let own = app.staticTexts["测试夹具·我的挂单"].firstMatch
        XCTAssertTrue(own.waitForExistence(timeout: 10)); own.tap()
        pressBusinessAction("下架挂单", in: app)
        XCTAssertTrue(app.buttons["确认下架挂单"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["取消"].firstMatch.tap()
        pressBusinessAction("下架挂单", in: app)
        pressBusinessAction("确认下架挂单", in: app)
        XCTAssertTrue(app.staticTexts["操作成功 · 挂单 fixture-order-created"].firstMatch.waitForExistence(timeout: 10))
        attach(app, "Synthetic anonymous market and twice-reviewed single management operation")
    }

    func testParityBusinessGuideModelProposalNeedsTwoUserActions() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        loginBusinessFixture(app)
        selectSection("工具", in: app)
        let guide = app.staticTexts.matching(NSPredicate(format: "label IN %@", ["MobiGuide", "MobiGuide (AI 助手)"])).firstMatch
        scrollAccountTo(guide, in: app); guide.tap()
        pressBusinessAction("设置", in: app)
        let address = app.textViews.matching(NSPredicate(format: "label == %@", "https://api.deepseek.com")).firstMatch
        XCTAssertTrue(address.waitForExistence(timeout: 10))
        address.coordinate(withNormalizedOffset: CGVector(dx: 0.96, dy: 0.65)).tap()
        address.typeText(String(repeating: XCUIKeyboardKey.delete.rawValue, count: 30))
        let modelAddress = "https://model.fixture.invalid"
        app.typeText(modelAddress)
        XCTAssertTrue(app.textViews.matching(NSPredicate(format: "label == %@", modelAddress)).firstMatch.waitForExistence(timeout: 5))
        app.typeText("\n")
        let key = app.staticTexts["API Key（仅当前进程）"].firstMatch
        scrollAccountTo(key, in: app); key.tap(); app.typeText("synthetic-model-key\n")
        let hide = app.buttons["收起设置键盘"].firstMatch
        if app.keyboards.firstMatch.exists {
            for _ in 0..<6 {
                if hide.exists && hide.isHittable && hide.frame.maxY < app.keyboards.firstMatch.frame.minY { break }
                let origin = app.coordinate(withNormalizedOffset: .zero)
                let startY = min(390, app.keyboards.firstMatch.frame.minY - 50)
                origin.withOffset(CGVector(dx: app.frame.width * 0.75, dy: startY))
                    .press(forDuration: 0.1, thenDragTo: origin.withOffset(CGVector(dx: app.frame.width * 0.75, dy: max(180, startY - 130))), withVelocity: .slow, thenHoldForDuration: 0.3)
            }
            hide.tap()
        }
        let permission = app.staticTexts["允许本轮向当前模型共享必要账户工具结果"].firstMatch
        scrollAccountTo(permission, in: app); permission.tap()
        pressBusinessAction("保存设置", in: app)
        let input = app.textViews.firstMatch
        input.tap(); input.typeText("测试夹具：从仓库出库一件")
        app.buttons["收起键盘"].firstMatch.tap()
        pressBusinessAction("发送模型", in: app)
        XCTAssertTrue(app.staticTexts["待确认业务草稿 · 尚未提交"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertFalse(app.buttons["确认提交此操作"].firstMatch.exists)
        pressBusinessAction("查看完整预览", in: app)
        XCTAssertTrue(app.staticTexts["最后确认 · 将提交真实操作"].firstMatch.waitForExistence(timeout: 10))
        attach(app, "Actual model protocol returns an unsubmitted typed business preview")
        pressBusinessAction("确认提交此操作", in: app)
        let outcome = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "仓库操作已由供应方确认")).firstMatch
        XCTAssertTrue(outcome.waitForExistence(timeout: 15))
        attach(app, "Synthetic Guide final confirmation displays the actual provider receipt")
    }

    func testParityGlobalEntityRouteAndRecentSearchRestart() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        let input = app.textViews.firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap()
        input.typeText("北极星")
        let committed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", "北极星"), object: input)
        XCTAssertEqual(XCTWaiter.wait(for: [committed], timeout: 5), .completed)
        XCTAssertTrue(app.buttons["清空搜索"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["收起键盘"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        let hit = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "北极星", "飞船")).firstMatch
        XCTAssertTrue(hit.waitForExistence(timeout: 20))
        hit.tap()
        XCTAssertTrue(app.staticTexts["Polaris"].firstMatch.waitForExistence(timeout: 15))
        app.buttons["返回查询"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        app.buttons["清空搜索"].firstMatch.tap()
        XCTAssertTrue(app.staticTexts["最近搜索"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertTrue(app.buttons["北极星"].firstMatch.exists)
        attach(app, "Global entity route and recent search")
        app.terminate()
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        XCTAssertTrue(app.buttons["北极星"].firstMatch.waitForExistence(timeout: 15))
        app.buttons["清除最近搜索"].firstMatch.tap()
        XCTAssertFalse(app.buttons["北极星"].firstMatch.exists)
    }

    func testParityGlobalShipRouteRepeatedEntryAndTabRestore() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        selectSection("查询", in: app)
        let input = app.textViews.firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        fill(input, with: "北极星", in: app)
        let committed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", "北极星"), object: input)
        XCTAssertEqual(XCTWaiter.wait(for: [committed], timeout: 5), .completed)

        func enterShipFromExistingQuery() {
            XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 10))
            XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
            let hit = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "北极星", "飞船")).firstMatch
            XCTAssertTrue(hit.waitForExistence(timeout: 20))
            scrollTo(hit, in: app)
            hit.tap()
            XCTAssertTrue(app.staticTexts["Polaris"].firstMatch.waitForExistence(timeout: 15))
        }

        for iteration in 0..<5 {
            enterShipFromExistingQuery()
            app.buttons["返回查询"].firstMatch.tap()
            XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 10))
            XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
            if iteration == 2 {
                selectSection("工具", in: app)
                selectSection("查询", in: app)
                XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 10))
                XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
            }
        }

        enterShipFromExistingQuery()
        selectSection("工具", in: app)
        selectSection("查询", in: app)
        XCTAssertTrue(app.textViews.firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        enterShipFromExistingQuery()
        attach(app, "Repeated global ship entry keeps the first frame and tab-restored query usable")
    }

    func testParityLegalDocumentsAndDiagnosticShare() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        let privacy = app.buttons["隐私政策"].firstMatch
        scrollAccountTo(privacy, in: app)
        privacy.tap()
        XCTAssertTrue(app.staticTexts["SCMobiGlas 隐私政策"].firstMatch.waitForExistence(timeout: 10))
        scrollAccountTo(accessibilityElement("九、联系我们", in: app), in: app)
        attach(app, "Complete offline privacy document")
        app.buttons["返回个人信息"].firstMatch.tap()
        let disclaimer = app.buttons["免责声明"].firstMatch
        scrollAccountTo(disclaimer, in: app)
        disclaimer.tap()
        let tail = app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "This is an unofficial Star Citizen fansite/tool")).firstMatch
        scrollAccountTo(tail, in: app)
        app.buttons["返回个人信息"].firstMatch.tap()
        let export = app.buttons["导出当日诊断日志"].firstMatch
        scrollAccountTo(export, in: app)
        // Let the preceding scroll finish before a single non-retried action.
        Thread.sleep(forTimeInterval: 0.5)
        export.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.25)
        XCTAssertTrue(app.staticTexts["已打开系统分享，请自行选择接收方"].firstMatch.waitForExistence(timeout: 5))
        let copy = app.descendants(matching: .any).matching(NSPredicate(format: "label IN %@", ["Copy", "拷贝", "复制"])).firstMatch
        let appeared = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            copy.exists && copy.isHittable
        }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [appeared], timeout: 10), .completed)
        attachScreen("Actual visible system diagnostic share action")
    }

    func testParityWbLocalImageRetryAndBackgroundRestore() {
        let app = XCUIApplication()
        configureRsiFixture(app)
        launchAndCheck(app)
        app.staticTexts["每日 WB"].firstMatch.tap()
        let retry = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "WB图片，重试图片")).firstMatch
        XCTAssertTrue(retry.waitForExistence(timeout: 15))
        let price = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "原价 ")).firstMatch
        XCTAssertTrue(price.exists)
        let position = price.frame
        retry.tap()
        let image = app.descendants(matching: .any).matching(NSPredicate(format: "label ENDSWITH %@", "WB图片")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 10))
        XCTAssertEqual(price.frame, position)
        XCTAssertEqual(app.state, .runningForeground, "Retry must not activate the parent card's external link")
        attach(app, "WB bounded image local retry")
        XCUIDevice.shared.press(.home)
        app.activate()
        XCTAssertTrue(image.waitForExistence(timeout: 10))
        XCTAssertTrue(price.exists)
    }

    func testParityGuideLocalToolsHistoryAndTabRestore() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.staticTexts.matching(NSPredicate(format: "label IN %@", ["MobiGuide", "MobiGuide (AI 助手)"])).firstMatch.tap()
        let input = app.textViews.firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap()
        input.typeText("北极星")
        app.buttons["本地查询"].firstMatch.tap()
        let evidence = app.staticTexts["工具来源：本地打包数据"].firstMatch
        XCTAssertTrue(evidence.waitForExistence(timeout: 20))
        attach(app, "Guide actual local tool evidence without an API key")
        selectSection("查询", in: app)
        selectSection("工具", in: app)
        app.staticTexts.matching(NSPredicate(format: "label IN %@", ["MobiGuide", "MobiGuide (AI 助手)"])).firstMatch.tap()
        XCTAssertTrue(evidence.waitForExistence(timeout: 10))
        app.buttons["新会话"].firstMatch.tap()
        XCTAssertFalse(evidence.exists)
        app.buttons["历史"].firstMatch.tap()
        let history = app.buttons.matching(NSPredicate(format: "label CONTAINS %@", "北极星")).firstMatch
        XCTAssertTrue(history.waitForExistence(timeout: 10))
        history.tap()
        XCTAssertTrue(evidence.waitForExistence(timeout: 10))
        app.terminate()
        launchAndCheck(app)
        app.staticTexts.matching(NSPredicate(format: "label IN %@", ["MobiGuide", "MobiGuide (AI 助手)"])).firstMatch.tap()
        XCTAssertTrue(evidence.waitForExistence(timeout: 15))
    }

    func testParityMaterialHitOpensMaterialBrowser() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        let input = app.textViews.firstMatch
        input.tap()
        input.typeText("钛")
        let committed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", "钛"), object: input)
        XCTAssertEqual(XCTWaiter.wait(for: [committed], timeout: 5), .completed)
        XCTAssertTrue(app.buttons["清空搜索"].firstMatch.waitForExistence(timeout: 5))
        app.buttons["收起键盘"].firstMatch.tap()
        let material = app.staticTexts["钛"].firstMatch
        XCTAssertTrue(material.waitForExistence(timeout: 20))
        material.tap()
        XCTAssertTrue(app.staticTexts["搜索维克洛材料"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertEqual(app.textViews.firstMatch.label, "钛")
        XCTAssertTrue(app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", "钛")).firstMatch.waitForExistence(timeout: 5))
        attach(app, "Global titanium hit opens the actual material browser")
    }

    func testParityGuideControlsRemainUsableInLandscape() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.staticTexts.matching(NSPredicate(format: "label IN %@", ["MobiGuide", "MobiGuide (AI 助手)"])).firstMatch.tap()
        XCTAssertTrue(app.buttons["本地查询"].firstMatch.waitForExistence(timeout: 10))
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        XCTAssertTrue(app.buttons["本地查询"].firstMatch.isHittable)
        XCTAssertTrue(app.buttons["设置"].firstMatch.isHittable)
        let field = app.textViews.firstMatch
        XCTAssertTrue(field.isHittable)
        field.tap()
        field.typeText("Polaris")
        let query = app.buttons["本地查询"].firstMatch
        XCTAssertTrue(query.isHittable)
        query.tap()
        let evidence = app.staticTexts["工具来源：本地打包数据"].firstMatch
        XCTAssertTrue(evidence.waitForExistence(timeout: 15))
        XCTAssertTrue(evidence.isHittable)
        attach(app, "Guide controls and results in actual landscape")
    }

    func testParityTimerNotificationPermissionReplaceAndCancel() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        let entry = app.staticTexts["行政机库倒计时"].firstMatch
        scrollAccountTo(entry, in: app)
        entry.tap()
        let save = app.buttons["保存校准"].firstMatch
        scrollAccountTo(save, in: app)
        XCTAssertTrue(save.isEnabled)
        save.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        XCTAssertTrue(app.staticTexts["校准已保存"].firstMatch.waitForExistence(timeout: 5))
        let schedule = app.buttons["设置本地通知提醒"].firstMatch
        scrollAccountTo(schedule, in: app)
        schedule.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let system = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        let alert = system.alerts.firstMatch
        if alert.waitForExistence(timeout: 3) {
            let allow = alert.buttons.matching(NSPredicate(format: "label IN %@", ["Allow", "允许", "允许通知"])).firstMatch
            XCTAssertTrue(allow.exists)
            allow.tap()
        }
        let time = app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH %@", "最近确认的提醒时间：")).firstMatch
        scrollAccountTo(time, in: app)
        // Returning from the system permission alert may refresh SCHEDULED to LOADED.
        // Both states come from a successful query of the actual pending request.
        XCTAssertTrue(app.staticTexts["通知权限：已允许"].firstMatch.exists)
        let first = time.label
        let thirty = app.buttons["提前 30 分钟"].firstMatch
        scrollAccountTo(thirty, in: app)
        thirty.tap()
        scrollAccountTo(schedule, in: app)
        schedule.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let replaced = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            time.exists && time.label != first &&
                app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", "提前 30 分钟")).firstMatch.exists
        }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [replaced], timeout: 10), .completed)
        let cancel = app.buttons["取消本地通知提醒"].firstMatch
        scrollAccountTo(cancel, in: app)
        cancel.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        XCTAssertTrue(app.staticTexts["已确认取消待发送的机库提醒"].firstMatch.waitForExistence(timeout: 10))
        attach(app, "Actual notification permission replacement and cancellation")
        app.terminate()
        launchAndCheck(app)
        scrollAccountTo(entry, in: app)
        entry.tap()
        scrollAccountTo(app.staticTexts["系统中没有待发送的机库提醒"].firstMatch, in: app)
    }

    private func completeParityLogin(_ app: XCUIApplication) {
        enterRsiFixtureCredentials(app)
        submitRsiFixtureCaptcha(app)
        let code = app.staticTexts["邮箱二步验证码"].firstMatch
        scrollAccountTo(code, in: app, towardTopWhenMissing: true)
        let field = app.textViews.matching(NSPredicate(format: "enabled == true")).firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 5))
        field.tap()
        field.typeText("123456")
        XCTAssertTrue(app.textViews.matching(NSPredicate(format: "label == %@", "123456")).firstMatch.waitForExistence(timeout: 5))
        let submit = app.buttons["提交验证码"].firstMatch
        scrollAccountTo(submit, in: app)
        submit.tap()
        XCTAssertTrue(app.staticTexts["已同步 2 项"].firstMatch.waitForExistence(timeout: 15))
    }

    func testParityRsiProfileImagesDetailsAndAssetCancel() {
        let app = XCUIApplication()
        configureRsiFixture(app)
        launchAndCheck(app)
        completeParityLogin(app)
        pressBusinessAction("查看公民资料", in: app)
        let citizen = app.staticTexts["测试夹具·公民"].firstMatch
        XCTAssertTrue(citizen.waitForExistence(timeout: 10))
        scrollAccountTo(app.staticTexts["地区：Fixture Earth"].firstMatch, in: app)
        let avatar = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "RSI 公民头像")).firstMatch
        XCTAssertTrue(avatar.waitForExistence(timeout: 10))
        openRsiHangar(app)
        let item = app.staticTexts["测试夹具·机库 A1"].firstMatch
        scrollAccountTo(item, in: app)
        item.tap()
        let image = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", "测试夹具·机库 A1 机库详情图片")).firstMatch
        XCTAssertTrue(image.waitForExistence(timeout: 10))
        scrollAccountTo(app.staticTexts["可融价值：USD 60.29"].firstMatch, in: app)
        let reclaim = app.buttons["融解为 Store Credit"].firstMatch
        scrollAccountTo(reclaim, in: app)
        reclaim.tap()
        XCTAssertTrue(app.staticTexts["RSI 当前密码"].firstMatch.waitForExistence(timeout: 5))
        XCTAssertFalse(app.buttons["确认融解"].firstMatch.exists)
        app.buttons["取消"].firstMatch.tap()
        scrollAccountTo(app.buttons["返回机库列表"].firstMatch, in: app)
        app.buttons["返回机库列表"].firstMatch.tap()
        XCTAssertTrue(item.waitForExistence(timeout: 5))
        attach(app, "RSI actual images precise cents and cancelled asset review")
    }

    func testParitySyntheticAssetRequiresFinalConfirmationAndSendsOnce() {
        let app = XCUIApplication()
        configureRsiFixture(app)
        launchAndCheck(app)
        completeParityLogin(app)
        openRsiHangar(app)
        let item = app.staticTexts["测试夹具·机库 A1"].firstMatch
        scrollAccountTo(item, in: app)
        item.tap()
        let reclaim = app.buttons["融解为 Store Credit"].firstMatch
        scrollAccountTo(reclaim, in: app)
        Thread.sleep(forTimeInterval: 0.5)
        reclaim.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.25)
        XCTAssertTrue(app.staticTexts["RSI 当前密码"].firstMatch.waitForExistence(timeout: 5))
        let password = app.secureTextFields.firstMatch.exists
            ? app.secureTextFields.firstMatch
            : app.textViews.matching(NSPredicate(format: "enabled == true")).firstMatch
        XCTAssertTrue(password.waitForExistence(timeout: 5))
        password.tap()
        password.typeText("temporary-fixture-password")
        let hide = app.buttons["收起操作键盘"].firstMatch
        XCTAssertTrue(hide.waitForExistence(timeout: 5))
        hide.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let hidden = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: app.keyboards.firstMatch)
        XCTAssertEqual(XCTWaiter.wait(for: [hidden], timeout: 5), .completed)
        app.buttons["核对操作"].firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let final = app.buttons["确认融解"].firstMatch
        XCTAssertTrue(final.waitForExistence(timeout: 5))
        XCTAssertTrue(app.staticTexts["点击下方确认按钮才会向 RSI 提交一次操作。"].firstMatch.exists)
        attach(app, "Synthetic asset final confirmation before a single submission")
        final.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).press(forDuration: 0.1)
        let status = app.staticTexts["操作已成功，正在刷新机库"].firstMatch
        XCTAssertTrue(status.waitForExistence(timeout: 10))
        XCTAssertFalse(final.exists)
        XCTAssertFalse(reclaim.isEnabled, "Failed post-action inventory refresh must require a fresh check before another operation")
        attach(app, "Synthetic asset confirmation consumed and no automatic POST retry")
    }

    private func fillField(_ label: String, with text: String, in app: XCUIApplication) {
        // Keyboard focus adds a native TextView; positional TextView indexes are unstable.
        let fieldLabel = app.staticTexts[label].firstMatch
        scrollTo(fieldLabel, in: app)
        fieldLabel.tap()
        app.typeText(text)
        XCTAssertTrue(app.textViews.matching(NSPredicate(format: "label == %@", text)).firstMatch.waitForExistence(timeout: 5))
        app.buttons["收起键盘"].firstMatch.tap()
    }

    private func fill(_ element: XCUIElement, with text: String, in app: XCUIApplication) {
        scrollTo(element, in: app)
        element.tap()
        element.typeText(text)
        app.buttons["收起键盘"].firstMatch.tap()
    }

    private func waitForLandscape(_ app: XCUIApplication) {
        let landscape = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in
            app.frame.width > app.frame.height
        }, object: app)
        let result = XCTWaiter.wait(for: [landscape], timeout: 10)
        print("SCMLandscapeGeometry app=\(app.frame) window=\(app.windows.firstMatch.frame) nativeScreenshot=\(XCUIScreen.main.screenshot().image.size)")
        XCTAssertEqual(result, .completed)
        XCTAssertGreaterThan(app.frame.width, app.frame.height)
    }

    private func launchAndCheck(_ app: XCUIApplication) {
        app.launch()
        XCTAssertFalse(app.staticTexts["安全存储读取失败，请重试登录"].firstMatch.exists, "Keychain initialization must succeed")
    }

    private func openBugs(_ app: XCUIApplication) {
        let bugEntry = app.staticTexts["BUG 分享/解决"].firstMatch
        if !bugEntry.waitForExistence(timeout: 10) || !bugEntry.isHittable { app.swipeUp() }
        XCTAssertTrue(bugEntry.waitForExistence(timeout: 10))
        bugEntry.tap()
    }

    private func scrollTo(_ element: XCUIElement, in app: XCUIApplication) {
        for _ in 0..<40 {
            if element.exists && element.isHittable && element.frame.maxY < app.frame.height * 0.84 &&
                (element.elementType != .button || element.frame.height >= 32) { break }
            // Hold before releasing so an unfinished fling does not consume the next tap.
            let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.75))
            let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.62))
            start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
        }
        XCTAssertTrue(element.waitForExistence(timeout: 5))
        XCTAssertTrue(element.isHittable)
    }

    private func attachScreen(_ name: String) {
        let attachment = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func attach(_ app: XCUIApplication, _ name: String) {
        // Native screen capture preserves rotated pixels; app.screenshot() can
        // retain the portrait canvas on this simulator runtime.
        let screenshot = app.frame.width > app.frame.height ? XCUIScreen.main.screenshot() : app.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    func testParityCatalogThreeResultsLandscapeAndMatchedMineralSupplementRestore() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        openMinerals(app)
        let input = app.textViews.firstMatch
        XCTAssertTrue(input.waitForExistence(timeout: 10))
        input.tap()
        input.typeText("钛")
        let committed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "label == %@", "钛"), object: input)
        XCTAssertEqual(XCTWaiter.wait(for: [committed], timeout: 5), .completed)
        app.buttons["收起键盘"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "钛")

        let query = app.buttons["在线查询"].firstMatch
        XCTAssertTrue(query.waitForExistence(timeout: 10))
        XCTAssertTrue(query.isEnabled)
        query.tap()
        let dialogTitle = app.staticTexts["在线资料补充"].firstMatch
        XCTAssertTrue(dialogTitle.waitForExistence(timeout: 10))
        let count = app.staticTexts["在线补充 · 查询：钛 · 3项（最多3项）"].firstMatch
        XCTAssertTrue(count.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["测试夹具·钛在线资料"].firstMatch.exists)
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        let close = app.buttons["关闭在线资料"].firstMatch
        XCTAssertTrue(close.waitForExistence(timeout: 5))
        XCTAssertTrue(close.isHittable)
        attach(app, "Three controlled online results have a reachable close action in landscape")
        close.tap()
        let closed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: dialogTitle)
        XCTAssertEqual(XCTWaiter.wait(for: [closed], timeout: 5), .completed)
        XCTAssertEqual(app.textViews.firstMatch.label, "钛")

        XCUIDevice.shared.orientation = .portrait
        let portrait = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in app.frame.height > app.frame.width }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [portrait], timeout: 10), .completed)
        let titanium = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "钛矿石", "Titanium (Ore)")).firstMatch
        scrollCatalogTo(titanium, in: app)
        titanium.tap()
        XCTAssertTrue(app.staticTexts["稀有度：罕见"].firstMatch.waitForExistence(timeout: 10))
        let supplement = app.staticTexts["验收同身份字段：仅属于本地钛"].firstMatch
        scrollCatalogTo(supplement, in: app)
        XCTAssertTrue(supplement.isHittable)
        XCTAssertTrue(app.staticTexts["线上补充资料（只读）"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["夹具隔离字段：不得附加到本地钛"].firstMatch.exists)
        attach(app, "Local titanium preserves local properties and displays only its matched source section")

        app.buttons["返回列表"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "钛")
        app.buttons["返回查询"].firstMatch.tap()
        openMinerals(app)
        XCTAssertEqual(app.textViews.firstMatch.label, "钛")
        scrollCatalogTo(titanium, in: app)
        titanium.tap()
        scrollCatalogTo(supplement, in: app)
        XCTAssertTrue(supplement.isHittable)
        XCTAssertFalse(app.staticTexts["夹具隔离字段：不得附加到本地钛"].firstMatch.exists)
        attach(app, "Loaded titanium source supplement survives leaving and reopening the mineral page")
    }

    // Dependencies already present: configureBusinessFixture, launchAndCheck,
    // fillBusinessField, pressBusinessAction, loginBusinessFixture,
    // scrollAccountTo, attach. No production/real account or service is used.
    // The fixture is DEBUG + offline + UUID-isolated, with media only at fixture.invalid.

    private func completeBusinessFixtureMailChallenge(_ app: XCUIApplication) {
        XCTAssertEqual(app.launchEnvironment["SCMOBIGLAS_TEST_BUSINESS_FIXTURE"], "1")
        // Changing email intentionally invalidates the initial auto-loaded challenge.
        pressBusinessAction("换一张验证码", in: app)
        let captcha = app.images["SCM 点选验证码"].firstMatch
        XCTAssertTrue(captcha.waitForExistence(timeout: 10))
        scrollAccountTo(captcha, in: app)
        captcha.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
        XCTAssertTrue(app.staticTexts["图片验证通过"].firstMatch.waitForExistence(timeout: 10))
        pressBusinessAction("发送邮箱验证码", in: app)
        let sent = app.staticTexts["邮箱验证码已发送，无需再次完成图片验证"].firstMatch
        XCTAssertTrue(sent.waitForExistence(timeout: 10))
        let consumed = XCTNSPredicateExpectation(predicate: NSPredicate(format: "exists == false"), object: captcha)
        XCTAssertEqual(XCTWaiter.wait(for: [consumed], timeout: 5), .completed)
        XCTAssertFalse(app.staticTexts["图片验证通过"].firstMatch.exists)
        let cooldown = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label ENDSWITH %@", "重新发送（", "s）")).firstMatch
        XCTAssertTrue(cooldown.waitForExistence(timeout: 5))
        XCTAssertFalse(cooldown.isEnabled, "A consumed proof cannot send another email during cooldown")
    }

    func testParityBusinessRegistrationConsumesMailProofAndAuthenticatesReturnedSession() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        pressBusinessAction("注册 SCM", in: app)
        XCTAssertTrue(app.staticTexts["注册 SCM"].firstMatch.waitForExistence(timeout: 10))
        fillBusinessField("SCM 邮箱", "register@account.fixture.invalid", in: app)
        fillBusinessField("SCM 密码", "temporary-register-fixture-only", in: app)
        completeBusinessFixtureMailChallenge(app)
        fillBusinessField("邮箱验证码", "123456", in: app)
        // No second point challenge: provider receives the email code after proof consumption.
        pressBusinessAction("确认注册", in: app)
        let citizen = app.staticTexts["测试夹具·SCM公民"].firstMatch
        XCTAssertTrue(citizen.waitForExistence(timeout: 15))
        let email = app.staticTexts["register@account.fixture.invalid"].firstMatch
        scrollAccountTo(email, in: app)
        XCTAssertTrue(email.exists)
        XCTAssertFalse(app.buttons["确认注册"].firstMatch.exists)
        attach(app, "Controlled registration returned a matching session and opened full SCM profile")
        // Correlate this runID's native business-fixture-workflow-register event: code=1.
    }

    func testParityBusinessPasswordResetConsumesMailProofAndReturnsToLogin() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        app.buttons["个人信息"].firstMatch.tap()
        pressBusinessAction("找回 SCM 密码", in: app)
        XCTAssertTrue(app.staticTexts["找回 SCM 密码"].firstMatch.waitForExistence(timeout: 10))
        fillBusinessField("SCM 邮箱", "reset@account.fixture.invalid", in: app)
        fillBusinessField("新密码", "temporary-reset-fixture-only", in: app)
        completeBusinessFixtureMailChallenge(app)
        fillBusinessField("邮箱验证码", "123456", in: app)
        pressBusinessAction("确认重置密码", in: app)
        let success = app.staticTexts["密码重置成功，请返回登录"].firstMatch
        XCTAssertTrue(success.waitForExistence(timeout: 10))
        scrollAccountTo(success, in: app)
        attach(app, "Controlled password reset receipt without a second point challenge")
        // A second click with no newly entered secret/code must fail validation, not call provider again.
        pressBusinessAction("确认重置密码", in: app)
        XCTAssertTrue(app.staticTexts["请输入邮箱、邮箱验证码和新密码"].firstMatch.waitForExistence(timeout: 5))
        pressBusinessAction("返回 SCM 登录", in: app)
        XCTAssertTrue(app.staticTexts["SCM 邮箱"].firstMatch.waitForExistence(timeout: 10))
        XCTAssertTrue(app.staticTexts["SCM 密码"].firstMatch.exists)
        XCTAssertFalse(app.staticTexts["测试夹具·SCM公民"].firstMatch.exists)
        attach(app, "Reset cleared temporary input and explicitly returned to signed-out login")
        // Correlate this runID's native business-fixture-workflow-reset event: code=1.
        // This fixture does not model server-side password change; do not claim a new-password login.
    }

    func testParityBusinessPasswordChangeClearsSecretsAndReturnsToProfile() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        loginBusinessFixture(app)
        pressBusinessAction("修改密码", in: app)
        XCTAssertTrue(app.staticTexts["旧密码"].firstMatch.waitForExistence(timeout: 10))
        fillBusinessField("旧密码", "temporary-fixture-only", in: app)
        fillBusinessField("新密码", "temporary-changed-fixture-only", in: app)
        pressBusinessAction("确认修改密码", in: app)
        let success = app.staticTexts["密码修改成功"].firstMatch
        XCTAssertTrue(success.waitForExistence(timeout: 10))
        scrollAccountTo(success, in: app)
        attach(app, "Controlled change-password receipt for the authenticated fixture account")
        pressBusinessAction("确认修改密码", in: app)
        XCTAssertTrue(app.staticTexts["请输入旧密码和新密码"].firstMatch.waitForExistence(timeout: 5))
        // Generic back returns to the account home, not directly to SCM_PROFILE.
        pressBusinessAction("返回账户", in: app)
        pressBusinessAction("SCM 完整资料与签到", in: app)
        XCTAssertTrue(app.staticTexts["测试夹具·SCM公民"].firstMatch.waitForExistence(timeout: 15))
        XCTAssertTrue(app.staticTexts["fixture-business@example.invalid"].firstMatch.exists)
        attach(app, "Change-password cleared secrets while preserving the matching local account")
        // Correlate this runID's native business-fixture-workflow-password event: code=1.
    }


    func testParityBusinessMarketImagePickerCancelDoesNotUpload() {
        let app = XCUIApplication()
        configureBusinessFixture(app)
        launchAndCheck(app)
        loginBusinessFixture(app)
        app.buttons["查询"].firstMatch.tap()
        let market = app.staticTexts["SCM 市场"].firstMatch
        scrollAccountTo(market, in: app); market.tap()
        pressBusinessAction("创建挂单", in: app)
        let field = app.staticTexts["查找要发布的物品"].firstMatch
        scrollAccountTo(field, in: app); field.tap()
        app.typeText("钛\n")
        let add = app.buttons["添加：测试夹具·市场钛"].firstMatch
        scrollAccountTo(add, in: app); add.tap()
        let picker = app.buttons["选择上传图片"].firstMatch
        scrollAccountTo(picker, in: app)
        XCTAssertTrue(picker.isEnabled)
        pressBusinessAction("选择上传图片", in: app)
        let cancel = app.buttons.matching(NSPredicate(format: "label == %@ OR label == %@", "取消", "Cancel")).firstMatch
        XCTAssertTrue(cancel.waitForExistence(timeout: 10))
        attach(app, "Real iOS file chooser opened from an explicit controlled-market image action")
        cancel.tap()
        XCTAssertTrue(picker.waitForExistence(timeout: 10))
        XCTAssertTrue(picker.isEnabled)
        XCTAssertFalse(app.buttons["确认上传图片"].firstMatch.exists)
        XCTAssertFalse(app.images["本次待上传图片"].firstMatch.exists)
        attach(app, "Cancelling the system image chooser produced no attachment or upload preview")
    }


    func testGlobal100iAndVariantReturnToSearchPosition() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        XCTAssertTrue(app.textViews.firstMatch.isHittable)
        attach(app, "query-home")
        fill(app.textViews.firstMatch, with: "100i", in: app)
        for (index, title) in ["100i", "600i 探索版"].enumerated() {
            let row = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@ AND label CONTAINS %@", title, "飞船")).firstMatch
            scrollCatalogTo(row, in: app)
            if index > 0 {
                let initialY = row.frame.minY
                let start = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.72))
                let end = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.45))
                start.press(forDuration: 0.1, thenDragTo: end, withVelocity: .slow, thenHoldForDuration: 0.4)
                XCTAssertLessThan(row.frame.minY, initialY - 10)
            }
            let position = row.frame.minY
            attach(app, "query-results-\(index)")
            row.tap()
            XCTAssertTrue(app.staticTexts[title].firstMatch.waitForExistence(timeout: 15))
            XCTAssertTrue(app.staticTexts["本地打包数据"].firstMatch.exists)
            attach(app, "ship-detail-\(index)")
            app.buttons["返回查询"].firstMatch.tap()
            XCTAssertEqual(app.textViews.firstMatch.label, "100i")
            XCTAssertTrue(row.waitForExistence(timeout: 15))
            XCTAssertTrue(row.isHittable)
            XCTAssertEqual(row.frame.minY, position, accuracy: 2)
            attach(app, "query-return-\(index)")
        }
    }

    func testParityGlobalShipDetailRotationAndFreshExplicitEntry() {
        let app = XCUIApplication()
        configureParityOffline(app)
        launchAndCheck(app)
        app.buttons["查询"].firstMatch.tap()
        fill(app.textViews.firstMatch, with: "北极星", in: app)
        let hit = app.buttons.matching(NSPredicate(format: "label CONTAINS %@ AND label CONTAINS %@", "北极星", "飞船")).firstMatch
        XCTAssertTrue(hit.waitForExistence(timeout: 20)); hit.tap()
        let selected = app.staticTexts["Polaris"].firstMatch
        XCTAssertTrue(selected.waitForExistence(timeout: 15))
        XCUIDevice.shared.orientation = .landscapeLeft
        waitForLandscape(app)
        XCTAssertTrue(selected.waitForExistence(timeout: 10))
        XCTAssertTrue(selected.isHittable)
        attach(app, "Explicit global-query ship detail remains selected in the wide shell")
        XCUIDevice.shared.orientation = .portrait
        let portrait = XCTNSPredicateExpectation(predicate: NSPredicate { _, _ in app.frame.height > app.frame.width }, object: app)
        XCTAssertEqual(XCTWaiter.wait(for: [portrait], timeout: 10), .completed)
        XCTAssertTrue(selected.waitForExistence(timeout: 10))
        app.buttons["返回查询"].firstMatch.tap()
        XCTAssertEqual(app.textViews.firstMatch.label, "北极星")
        XCTAssertTrue(hit.waitForExistence(timeout: 10)); hit.tap()
        XCTAssertTrue(selected.waitForExistence(timeout: 15))
        XCTAssertTrue(selected.isHittable)
        attach(app, "Reopened the same ship directly from restored search results")
    }

}
