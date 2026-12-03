import StoreKitTest
import XCTest

/// The App Store's pictures (docs/play/streetgymnastics/app-store-assets.json), kept apart from the tour: run it alone with
/// `xcodebuild test -only-testing:StreetGymTour/StreetGymStoreShots`, then export the attachments.
/// First, on Free with the StoreKit file's prices, the in-app purchase review pictures (Settings' plans, Remove ads); then
/// Developer settings › Simulate tier › Pro, so no ad shows, and the six store screens: Scapular Pull-Up in class 11's
/// focus view, Today on class 13, Levels, the Library, Parks around Athens and Skills.
/// The Simulator's location should be set first: `xcrun simctl location <udid> set 37.9838,23.7275`.
final class StreetGymStoreShots: XCTestCase {
    private let app = XCUIApplication()

    override func setUp() {
        continueAfterFailure = true
    }

    func testStoreShots() throws {
        // The project's StoreKit file from the tour's bundle (xcodebuild's tests don't take the scheme's, FB22237318),
        // set up once the app has run, then the app starts again so the store reads it (as Toolbox's tour does). Made
        // before the first launch, the session failed to save (SKServiceErrorDomain 2, Mac run of 3 Dec 2026).
        app.launchArguments += ["-tour"]
        app.launch()
        let session = try? SKTestSession(configurationFileNamed: "Products")
        XCTAssertNotNil(session, "No StoreKit test session (Products.storekit in the tour's bundle)")
        session?.disableDialogs = true
        session?.clearTransactions()
        app.terminate()
        app.launch()
        if element("Skip and start at Level 1").waitForExistence(timeout: 60) {
            if !tap("Skip and start at Level 1") {
                app.swipeUp()
                _ = tap("Skip and start at Level 1")
            }
        }
        XCTAssertTrue(contains("we choose the workout").waitForExistence(timeout: 60), "Today did not show")

        // Review: Settings' plans with the store's prices, on Free.
        guard tap("Settings") else { return XCTFail("No Settings tab") }
        let plans = contains("on Free")
        for _ in 0..<6 where !(plans.exists && plans.isHittable && plans.frame.minY < app.frame.height * 0.45) {
            app.swipeUp(velocity: .slow)
            settle(plans)
        }
        _ = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "€")).firstMatch.waitForExistence(timeout: 20)
        snap("review-plans")
        app.swipeUp(velocity: .slow)
        snap("review-plans-2")
        dump("review-plans-2")
        // Review: Remove ads beside the title opens its offer.
        scrollToTop()
        if tap("Remove ads", starts: true) {
            _ = contains("Plus ends the ads").waitForExistence(timeout: 10)
            _ = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", "€")).firstMatch.waitForExistence(timeout: 20)
            snap("review-remove-ads")
            dump("review-remove-ads")
            _ = tap("Cancel")
        }

        // Developer settings: ten taps on the version line, then Simulate tier › Pro.
        let version = app.descendants(matching: .any).matching(NSPredicate(format: "label BEGINSWITH %@", "Version ")).firstMatch
        for _ in 0..<14 where !(version.exists && version.isHittable) {
            app.swipeUp()
            settle(version)
        }
        for _ in 0..<10 where !element("Developer settings").exists {
            version.tap()
            Thread.sleep(forTimeInterval: 0.3)
        }
        XCTAssertTrue(element("Developer settings").waitForExistence(timeout: 5), "No developer settings")
        let title = element("Simulate tier")
        let pro = app.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] %@", "Pro")).allElementsBoundByIndex
            .filter { $0.isHittable && title.exists && $0.frame.minY > title.frame.maxY }
            .min { $0.frame.minY < $1.frame.minY }
        XCTAssertNotNil(pro, "No Pro under Simulate tier")
        pro?.tap()
        Thread.sleep(forTimeInterval: 1)
        snap("dev-simulate-pro")
        _ = tap("Done")
        XCTAssertTrue(contains("You have Pro").waitForExistence(timeout: 10), "Simulate tier didn't give Pro")

        // Ten classes marked done, so Today offers class 11, whose warm-up has Scapular Pull-Up for 6 reps.
        guard tap("Today") else { return XCTFail("No Today tab") }
        completeDays(10)

        // Class 11 in the focus view, through its warm-up to Scapular Pull-Up.
        scrollToTop()
        let start = contains("start workout")
        for _ in 0..<4 where !(start.exists && start.isHittable) {
            app.swipeUp()
            settle(start)
        }
        start.tap()
        XCTAssertTrue(app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH[c] %@", "set 1 of")).firstMatch
            .waitForExistence(timeout: 15), "The focus view didn't open")
        // The set's buttons carry descriptions naming it ("Complete set 1 of 1, Scapular Pull-Up"), which are their labels.
        let done = app.descendants(matching: .any).matching(
            NSPredicate(format: "label BEGINSWITH[c] %@ OR label CONTAINS[c] %@", "Complete set", "Done · Next")).firstMatch
        let timed = app.descendants(matching: .any).matching(
            NSPredicate(format: "label BEGINSWITH[c] %@ OR (label BEGINSWITH[c] %@ AND label ENDSWITH[c] %@)", "Start the ", "Start ", " s")).firstMatch
        let skipSet = app.descendants(matching: .any).matching(
            NSPredicate(format: "label BEGINSWITH[c] %@ OR label ==[c] %@", "Skip set", "Skip")).firstMatch
        for step in 0..<16 {
            Thread.sleep(forTimeInterval: 1)
            if element("Skip rest").exists, tap("Skip rest") { continue }
            if done.exists, done.label.localizedCaseInsensitiveContains("Scapular") { break }
            if done.exists, done.isHittable {
                done.tap()
                continue
            }
            // A timed set: its timer runs to the end, as the athlete's would.
            if timed.exists, timed.isHittable {
                let name = timed.label
                timed.tap()
                let deadline = Date().addingTimeInterval(100)
                Thread.sleep(forTimeInterval: 2)
                while Date() < deadline, !element("Skip rest").exists, !done.exists, !(timed.exists && timed.label != name) {
                    Thread.sleep(forTimeInterval: 2)
                }
                continue
            }
            dump("focus-step-\(step)")
            if skipSet.exists, skipSet.isHittable { skipSet.tap() }
        }
        snap("focus_set")
        dump("focus_set")

        // Back to Today through the list view (it keeps the tab bar), then classes 11 and 12 marked done.
        if tap("Switch to list view") { Thread.sleep(forTimeInterval: 1) }
        guard tap("Today") else { return XCTFail("No Today tab after the workout") }
        completeDays(2)

        // Today on class 13: the park scene plays from its walk-in, a picture every 2.5 s.
        scrollToTop()
        _ = tap("Training")
        _ = tap("Today")
        scrollToTop()
        for n in 0..<14 {
            snap(String(format: "today_hero-%02d", n), pause: 2.5)
        }
        dump("today_hero")

        // Training › Levels: Level 1 at 12 of 100.
        guard tap("Training") else { return XCTFail("No Training tab") }
        _ = tap("Levels")
        _ = contains("of 100 complete").waitForExistence(timeout: 10)
        scrollToTop()
        snap("levels")

        // Training › Library: the ready workouts, open on Pro.
        if tap("Library") {
            Thread.sleep(forTimeInterval: 2)
            snap("library")
            dump("library")
        }

        // Training › Parks: the map on the athlete, in central Athens.
        if tap("Parks") {
            Thread.sleep(forTimeInterval: 3)
            if !element("Show my location").exists { _ = tap("Map") }
            _ = tap("Show my location")
            allowLocation()
            Thread.sleep(forTimeInterval: 2)
            _ = tap("Show my location")
            Thread.sleep(forTimeInterval: 10)
            snap("parks_map")
            dump("parks_map")
        }

        // Progress › Skills on Pro.
        guard tap("Progress") else { return XCTFail("No Progress tab") }
        _ = tap("Skills")
        _ = contains("points. Double-tap").waitForExistence(timeout: 10)
        scrollToTop()
        snap("skills")
        app.swipeUp(velocity: .slow)
        snap("skills-2")

        // Review on Pro too: Settings' plans as a subscriber sees them.
        if tap("Settings") {
            let pro = contains("You have Pro")
            for _ in 0..<6 where !(pro.exists && pro.isHittable && pro.frame.minY < app.frame.height * 0.45) {
                app.swipeUp(velocity: .slow)
                settle(pro)
            }
            snap("review-plans-pro")
        }
    }

    /// Marks [count] classes done from Today's Complete day, each confirmed in its dialog.
    private func completeDays(_ count: Int) {
        for n in 0..<count {
            let button = element("Complete day")
            for _ in 0..<6 where !(button.exists && button.isHittable) {
                app.swipeUp()
                settle(button)
            }
            guard button.exists, button.isHittable else {
                XCTFail("No Complete day for the \(n + 1)th class")
                return
            }
            button.tap()
            guard tap("Complete") else {
                XCTFail("No Complete in the dialog")
                return
            }
            Thread.sleep(forTimeInterval: 1)
        }
    }

    /// iOS's location question, answered with While Using the App.
    private func allowLocation() {
        let springboard = XCUIApplication(bundleIdentifier: "com.apple.springboard")
        for button in ["Allow While Using App", "Allow Once", "Allow"] {
            let b = springboard.buttons[button]
            if b.waitForExistence(timeout: 4) {
                b.tap()
                return
            }
        }
    }

    private func scrollToTop() {
        for _ in 0..<6 { app.swipeDown(velocity: .fast) }
        Thread.sleep(forTimeInterval: 1)
    }

    private func element(_ label: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label ==[c] %@", label)).firstMatch
    }

    private func contains(_ text: String) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS[c] %@", text)).firstMatch
    }

    /// Taps the first element labelled [label] that can be tapped (the tab bar's words are capitals, so any case).
    private func tap(_ label: String, starts: Bool = false) -> Bool {
        let matches = app.descendants(matching: .any).matching(NSPredicate(format: starts ? "label BEGINSWITH[c] %@" : "label ==[c] %@", label))
        guard matches.firstMatch.waitForExistence(timeout: 4) else { return false }
        for index in 0..<matches.count {
            let element = matches.element(boundBy: index)
            settle(element)
            if element.isHittable {
                element.tap()
                return true
            }
        }
        return false
    }

    /// Waits until [element] stops moving (Compose's scroll coasts on after a swipe on iOS 27).
    private func settle(_ element: XCUIElement) {
        var last = element.frame
        for _ in 0..<15 {
            Thread.sleep(forTimeInterval: 0.2)
            let now = element.frame
            if now == last { return }
            last = now
        }
    }

    private func dump(_ name: String) {
        print("STORE-SCREEN-BEGIN " + name)
        print(app.debugDescription)
        print("STORE-SCREEN-END " + name)
    }

    private func snap(_ name: String, pause: TimeInterval = 1.5) {
        Thread.sleep(forTimeInterval: pause)
        let picture = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
        picture.name = name
        picture.lifetime = .keepAlways
        add(picture)
    }
}
