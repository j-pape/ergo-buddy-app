import XCTest

/// Starts the app in the simulator and walks through its first screens. It writes a screenshot and the accessibility tree of every step to the folder in
/// SHOT_DIR (passed as TEST_RUNNER_SHOT_DIR), so that a run without a phone still shows what the app looks like. It fails only when the app crashes or never
/// shows anything; which screens it reaches is reported in the files, not asserted.
final class ProofTests: XCTestCase {
    private var dir: String { ProcessInfo.processInfo.environment["SHOT_DIR"] ?? NSTemporaryDirectory() }

    private func record(_ app: XCUIApplication, _ name: String) {
        let shot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: shot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        try? FileManager.default.createDirectory(atPath: dir, withIntermediateDirectories: true)
        try? shot.pngRepresentation.write(to: URL(fileURLWithPath: "\(dir)/\(name).png"))
        try? app.debugDescription.write(toFile: "\(dir)/\(name).txt", atomically: true, encoding: .utf8)
    }

    /// Taps the first element whose label is one of the given texts; false when none is on screen within the time.
    private func tap(_ app: XCUIApplication, _ labels: [String], wait: TimeInterval = 4) -> Bool {
        let deadline = Date().addingTimeInterval(wait)
        repeat {
            for label in labels {
                let match = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@", label)).firstMatch
                if match.exists && match.isHittable { match.tap(); return true }
            }
            Thread.sleep(forTimeInterval: 0.5)
        } while Date() < deadline
        return false
    }

    /// Fills the empty text fields of a welcome step with made-up values (name, birth year, weight, FTP) and closes the keyboard.
    private func fill(_ app: XCUIApplication) {
        // the heart rate step offers the estimate as a button: use it instead of typing; the FTP step is skipped by its own button
        if app.staticTexts["Je hartslag"].exists {
            let estimate = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Gebruik'")).firstMatch
            if estimate.exists && estimate.isHittable { estimate.tap(); Thread.sleep(forTimeInterval: 1) }
            return
        }
        if app.staticTexts["Naam of bijnaam"].exists == false { return }
        let values = ["Test", "1985", "75"]
        let fields = app.textViews.allElementsBoundByIndex
        for (i, field) in fields.enumerated() where i < values.count && field.exists && field.isHittable {
            field.tap()
            field.typeText(values[i])
        }
        if !fields.isEmpty {
            // Compose has no return key action on numbers: tapping on the empty strip under the status bar takes the focus away
            app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.09)).tap()
            Thread.sleep(forTimeInterval: 1)
        }
    }

    func testStartLibraryAndDemoWorkout() {
        let app = XCUIApplication()
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "the app does not come to the foreground")
        Thread.sleep(forTimeInterval: 6) // the first frame of Compose, the database and the first screen
        record(app, "01-start")

        // first start: the welcome steps. Each step is tried with the texts of the Dutch screens; whatever is not there is skipped.
        for step in 0..<8 {
            fill(app)
            guard tap(app, ["Aan de slag", "Volgende", "Doorgaan", "Sla over — ik weet mijn FTP nog niet", "Klaar", "Doorgaan met demo", "Naar het dashboard"], wait: 3) else { break }
            Thread.sleep(forTimeInterval: 1.5)
            record(app, "02-welcome-\(step)")
        }
        record(app, "03-home")

        if tap(app, ["Workouts"]) { Thread.sleep(forTimeInterval: 2); record(app, "04-library") }
        if tap(app, ["Dashboard"]) { Thread.sleep(forTimeInterval: 1) }
        if tap(app, ["Start demo-workout", "Demo-workout starten", "Demo gebruiken"]) {
            Thread.sleep(forTimeInterval: 3); record(app, "05-workout-prepare")
            _ = tap(app, ["Start", "Starten", "Begin"], wait: 3)
            Thread.sleep(forTimeInterval: 12); record(app, "06-workout-running")
        }
        XCTAssertEqual(app.state, .runningForeground, "the app is not running at the end")
    }
}
