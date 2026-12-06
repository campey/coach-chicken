import XCTest

/// A tour of the iPhone app on the simulator, run in CI (issue #7): it taps through every screen a person would, with the
/// buttons only (the simulator has no camera), and keeps a screenshot of each. A full plank to 60 s is part of it, so the
/// win beat, the rotation to portrait, the card and the calendar are covered. The screenshots are the run's artifacts.
final class AppTourUITests: XCTestCase {
    private let app = XCUIApplication()
    private let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")

    override func setUpWithError() throws {
        continueAfterFailure = false
        app.launchArguments = ["-uitest"]
        app.launch()
    }

    func testTourOfTheApp() throws {
        answerSystemAlert(beginningWith: "Allow")          // first launch: reminders ask for notifications
        tap("Start session", timeout: 30, screenshotFirst: "01-home")

        answerSystemAlert(beginningWith: "Don")            // the camera: "Don't Allow", so the session runs on buttons
        tap("Start plank", screenshotFirst: "02-session-ready")
        sleep(3)
        shot("03-planking")
        tap("Stop")                                         // before the minute: logged as incomplete, back to ready
        tap("Close", screenshotFirst: "04-after-an-early-stop")

        tap("Menu", timeout: 15, screenshotFirst: "05-home-again")
        tap("A chicken?", screenshotFirst: "06-menu")
        tap("Close", screenshotFirst: "07-lore")

        tap("Start session", timeout: 15)
        tap("Start plank")
        sleep(63)                                           // past the minute: it counts
        tap("Done", screenshotFirst: "08-past-the-minute")
        sleep(2)
        shot("09-win-beat")
        XCTAssertTrue(element("Share").waitForExistence(timeout: 20), "the card's Share button never appeared")
        shot("10-card")
        tap("Done")
        sleep(1)
        shot("11-home-with-todays-egg")
    }

    // MARK: - helpers

    private func element(_ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] %@", label)).firstMatch
    }

    private func tap(_ label: String, timeout: TimeInterval = 10, screenshotFirst name: String? = nil) {
        let e = element(label)
        XCTAssertTrue(e.waitForExistence(timeout: timeout), "\"\(label)\" not found on screen")
        if let name { shot(name) }
        e.tap()
    }

    private func answerSystemAlert(beginningWith prefix: String) {
        let button = springboard.alerts.buttons.matching(NSPredicate(format: "label BEGINSWITH[c] %@", prefix)).firstMatch
        if button.waitForExistence(timeout: 8) { button.tap() }
    }

    private func shot(_ name: String) {
        let a = XCTAttachment(screenshot: app.screenshot())
        a.name = name
        a.lifetime = .keepAlways
        add(a)
    }
}
