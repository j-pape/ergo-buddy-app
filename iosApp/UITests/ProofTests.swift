import XCTest

/// Starts the app in the simulator and walks through it: welcome steps, home, library, a demo workout (landscape), stop, result, groups. It writes a screenshot
/// and the accessibility tree of every step to the folder in SHOT_DIR (passed as TEST_RUNNER_SHOT_DIR), so that a run without a phone still shows what the app
/// looks like. It only taps elements of type button. It fails only when the app crashes; which screens it reaches is reported in the files, not asserted.
final class ProofTests: XCTestCase {
    private var dir: String { ProcessInfo.processInfo.environment["SHOT_DIR"] ?? NSTemporaryDirectory() }
    private var shots = 0

    private func record(_ app: XCUIApplication, _ name: String) {
        shots += 1
        let file = String(format: "%02d-%@", shots, name)
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = file
        attachment.lifetime = .keepAlways
        add(attachment)
        try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
        try? shot.pngRepresentation.write(to: URL(fileURLWithPath: "\(dir)/\(file).png"))
        try? app.debugDescription.write(toFile: "\(dir)/\(file).txt", atomically: true, encoding: .utf8)
    }

    /// Taps the first button whose label is, or starts with, one of the given texts; false when none is on screen within the time.
    @discardableResult
    private func tapButton(_ app: XCUIApplication, _ labels: [String], wait: TimeInterval = 4) -> Bool {
        let deadline = Date().addingTimeInterval(wait)
        repeat {
            for label in labels {
                let match = app.buttons.matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", label, label)).firstMatch
                if match.exists && match.isHittable { match.tap(); return true }
            }
            Thread.sleep(forTimeInterval: 0.5)
        } while Date() < deadline
        return false
    }

    /// Fills the text fields of the profile step with made-up values; the heart rate step uses its estimate button.
    private func fill(_ app: XCUIApplication) {
        if app.staticTexts["Je hartslag"].exists {
            let estimate = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Gebruik'")).firstMatch
            if estimate.exists && estimate.isHittable { estimate.tap(); Thread.sleep(forTimeInterval: 1) }
            return
        }
        guard app.staticTexts["Naam of bijnaam"].exists else { return }
        let values = ["Test", "1985", "75"]
        let fields = app.textViews.allElementsBoundByIndex
        for (i, field) in fields.enumerated() where i < values.count && field.exists && field.isHittable {
            field.tap()
            field.typeText(values[i])
            if i == 0 { Thread.sleep(forTimeInterval: 1); record(app, "keyboard-profile") }
        }
        if !fields.isEmpty {
            // tapping on the empty strip under the status bar takes the focus away
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.09)).tap()
            Thread.sleep(forTimeInterval: 1)
        }
    }

    func testWalkThrough() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "the app does not come to the foreground")
        Thread.sleep(forTimeInterval: 6) // the first frame of Compose, the database and the first screen
        record(app, "start")

        // the welcome steps; the last one has "Naar het hoofdscherm"
        for _ in 0..<10 {
            fill(app)
            let last = app.buttons["Naar het hoofdscherm"].exists
            guard tapButton(app, ["Naar het hoofdscherm", "Aan de slag", "Volgende", "Sla over — ik weet mijn FTP nog niet"], wait: 3) else { break }
            Thread.sleep(forTimeInterval: 1.5)
            if last { break }
            record(app, "welcome")
        }
        Thread.sleep(forTimeInterval: 2)
        record(app, "home")

        // the same screen turned: the safe areas of the notch side and the home indicator in landscape
        XCUIDevice.shared.orientation = .landscapeLeft
        Thread.sleep(forTimeInterval: 2); record(app, "home-landscape")
        XCUIDevice.shared.orientation = .portrait
        Thread.sleep(forTimeInterval: 2)

        for (index, tab) in ["Workouts", "Schema", "Historie", "Instellingen"].enumerated() where tapButton(app, [tab], wait: 2) {
            Thread.sleep(forTimeInterval: 1.5); record(app, "tab-\(index)-\(tab.lowercased())")
        }
        tapButton(app, ["Dashboard"], wait: 2)
        Thread.sleep(forTimeInterval: 1)

        // a demo workout: from the home screen, else from the library
        var started = tapButton(app, ["Start demo-workout", "Demo-workout starten", "Start je eerste workout"], wait: 3)
        if !started && tapButton(app, ["Workouts"], wait: 2) {
            Thread.sleep(forTimeInterval: 1.5)
            let first = app.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'min' OR label CONTAINS[c] 'blok'")).firstMatch
            if first.exists && first.isHittable { first.tap(); Thread.sleep(forTimeInterval: 1.5); record(app, "workout-detail") }
            started = tapButton(app, ["Start", "Starten", "Start workout", "Demo gebruiken"], wait: 3)
        }
        if started {
            Thread.sleep(forTimeInterval: 3); record(app, "workout-before-start")
            tapButton(app, ["Demo gebruiken", "Demo-roeimachine", "Doorgaan met demo"], wait: 2)
            Thread.sleep(forTimeInterval: 2)
            tapButton(app, ["Start", "Starten", "Begin"], wait: 3)
            // the workout screen asks for landscape itself; when the simulator does not follow, turn it
            Thread.sleep(forTimeInterval: 4); record(app, "workout-running-1")
            if app.frame.width < app.frame.height { XCUIDevice.shared.orientation = .landscapeLeft; Thread.sleep(forTimeInterval: 2) }
            Thread.sleep(forTimeInterval: 10); record(app, "workout-running-2")
            if tapButton(app, ["Stop", "Stoppen", "Stop workout"], wait: 3) {
                Thread.sleep(forTimeInterval: 1.5); record(app, "workout-stop-ask")
                tapButton(app, ["Stop", "Stoppen", "Ja, stop", "Beëindigen", "Bevestig"], wait: 3)
                Thread.sleep(forTimeInterval: 3); record(app, "workout-result")
                tapButton(app, ["Klaar", "Sluiten", "Terug", "Naar het hoofdscherm", "Dashboard"], wait: 3)
                Thread.sleep(forTimeInterval: 2); record(app, "after-result")
            }
        }
        XCUIDevice.shared.orientation = .portrait
        Thread.sleep(forTimeInterval: 2)

        // groups, as far as it goes without a server: the entry, and what the offline screen says
        tapButton(app, ["Dashboard"], wait: 2)
        if tapButton(app, ["Samen roeien", "Groep", "Groepsworkout", "Maak een groep", "Doe mee met een groep"], wait: 3) {
            Thread.sleep(forTimeInterval: 2); record(app, "group-entry")
            if tapButton(app, ["Maak een groep", "Groep maken", "Nieuwe groep", "Kies een workout"], wait: 3) {
                Thread.sleep(forTimeInterval: 3); record(app, "group-create")
            }
        }
        record(app, "end")
        XCTAssertEqual(app.state, .runningForeground, "the app is not running at the end")
    }
}
