import XCTest

/// Starts the app in the simulator and walks through it: welcome steps, home, library, a demo workout (landscape), stop, result, groups. It writes a screenshot
/// and the accessibility tree of every step to the folder in SHOT_DIR (passed as TEST_RUNNER_SHOT_DIR), so that a run without a phone still shows what the app
/// looks like. It only taps elements of type button. It fails only when the app crashes; which screens it reaches is reported in the files, not asserted.
final class ProofTests: XCTestCase {
    /// The app in Dutch, whatever the language of the simulator: the walks below look for the Dutch texts. [testLanguageSwitch] leaves the language alone.
    private static let dutch = ["-AppleLanguages", "(nl)", "-AppleLocale", "nl_NL"]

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

    /// The question about counting (one page, just before the last one): two buttons, and "Nee, liever niet" goes on as easily as "Ja, prima".
    private func checkQuestion(_ app: XCUIApplication) {
        guard app.staticTexts["Mogen we meetellen?"].exists else { return }
        record(app, "meetellen")
        XCTAssertTrue(app.buttons["Ja, prima"].exists, "no yes button on the question page")
        XCTAssertTrue(app.buttons["Nee, liever niet"].exists, "no no button on the question page")
    }

    /// Fills the text fields of the profile step with made-up values; the heart rate step uses its estimate button.
    private func fill(_ app: XCUIApplication) {
        if app.staticTexts["Je hartslag"].exists {
            let estimate = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Gebruik'")).firstMatch
            if estimate.exists && estimate.isHittable { estimate.tap(); Thread.sleep(forTimeInterval: 1) }
            return
        }
        // the name is optional since 0.7.1: the label says so after the words that this looks for
        guard app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Naam of bijnaam'")).firstMatch.exists else { return }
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
        app.launchArguments += Self.dutch
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "the app does not come to the foreground")
        Thread.sleep(forTimeInterval: 6) // the first frame of Compose, the database and the first screen
        record(app, "start")

        // the welcome steps; the last one has "Naar het hoofdscherm"
        for _ in 0..<10 {
            fill(app)
            checkQuestion(app)
            let last = app.buttons["Naar het hoofdscherm"].exists
            guard tapButton(app, ["Klaar", "Naar het hoofdscherm", "Aan de slag", "Volgende", "Nee, liever niet", "Sla over — ik weet mijn FTP nog niet"], wait: 3) else { break }
            Thread.sleep(forTimeInterval: 1.5)
            if last { break }
            record(app, "welcome")
        }
        Thread.sleep(forTimeInterval: 2)
        record(app, "home")
        XCTAssertTrue(app.buttons["Workouts"].waitForExistence(timeout: 10), "the welcome steps did not end at the home screen (no Workouts tab)")

        // the same screen turned: the safe areas of the notch side and the home indicator in landscape
        XCUIDevice.shared.orientation = .landscapeLeft
        Thread.sleep(forTimeInterval: 2); record(app, "home-landscape")
        XCUIDevice.shared.orientation = .portrait
        Thread.sleep(forTimeInterval: 2)

        for (index, tab) in ["Workouts", "Schema", "Historie", "Instellingen"].enumerated() where tapButton(app, [tab], wait: 2) {
            Thread.sleep(forTimeInterval: 1.5); record(app, "tab-\(index)-\(tab.lowercased())")
        }
        // groups, as far as it goes without a server: "Code invullen" at the top of the Workouts tab opens the page to join with a code
        if tapButton(app, ["Workouts"], wait: 2) {
            Thread.sleep(forTimeInterval: 1.5)
            if tapButton(app, ["Code invullen"], wait: 3) {
                Thread.sleep(forTimeInterval: 2); record(app, "group-entry")
                tapButton(app, ["Workouts", "Terug", "Sluiten"], wait: 2) // the back button of the group screen is labelled with the screen it returns to
                Thread.sleep(forTimeInterval: 1)
            }
        }
        tapButton(app, ["Dashboard"], wait: 2)
        Thread.sleep(forTimeInterval: 1.5)
        record(app, "dashboard-again")

        // a demo workout from the suggestion on the dashboard
        if tapButton(app, ["Start"], wait: 3) {
            Thread.sleep(forTimeInterval: 3); record(app, "workout-before-start")
            tapButton(app, ["Demo gebruiken", "Demo-roeimachine", "Doorgaan met demo"], wait: 2)
            Thread.sleep(forTimeInterval: 2)
            record(app, "workout-after-device")
            tapButton(app, ["Start", "Starten", "Begin"], wait: 3)
            // the workout screen asks for landscape itself; when the simulator does not follow, turn it
            Thread.sleep(forTimeInterval: 4); record(app, "workout-running-1")
            if app.frame.width < app.frame.height { XCUIDevice.shared.orientation = .landscapeLeft; Thread.sleep(forTimeInterval: 2) }
            Thread.sleep(forTimeInterval: 10); record(app, "workout-running-2")
            if tapButton(app, ["Stop", "Stoppen", "Stop workout"], wait: 3) {
                Thread.sleep(forTimeInterval: 1.5); record(app, "workout-stop-ask")
                tapButton(app, ["Bewaren"], wait: 3) // the dialog: Doorgaan, Bewaren, Weggooien
                Thread.sleep(forTimeInterval: 3); record(app, "workout-result")
                Thread.sleep(forTimeInterval: 3); record(app, "workout-result-later")
                XCUIDevice.shared.orientation = .portrait
                Thread.sleep(forTimeInterval: 2); record(app, "workout-result-portrait")
                tapButton(app, ["Klaar", "Sluiten", "Terug", "Naar het hoofdscherm", "Dashboard", "Afbeeldingen delen"], wait: 3)
                Thread.sleep(forTimeInterval: 2); record(app, "after-result")
            }
        }
        XCUIDevice.shared.orientation = .portrait
        Thread.sleep(forTimeInterval: 2)
        record(app, "end")
        XCTAssertEqual(app.state, .runningForeground, "the app is not running at the end")
    }

    /// Walks through the welcome steps (as in [testWalkThrough]) up to the home screen.
    private func welcome(_ app: XCUIApplication) {
        for _ in 0..<10 {
            fill(app)
            checkQuestion(app)
            let last = app.buttons["Naar het hoofdscherm"].exists
            guard tapButton(app, ["Klaar", "Naar het hoofdscherm", "Aan de slag", "Volgende", "Nee, liever niet", "Sla over — ik weet mijn FTP nog niet"], wait: 3) else { break }
            Thread.sleep(forTimeInterval: 1.5)
            if last { break }
        }
        Thread.sleep(forTimeInterval: 2)
        XCTAssertTrue(app.buttons["Workouts"].waitForExistence(timeout: 10), "the welcome steps did not end at the home screen (no Workouts tab)")
    }

    /// Opens one of the games from the Games side of the Workouts tab, starts it on the demo rower and records the first seconds. The app is started with
    /// `-ergoGames YES`, which switches the games on in a build that has them off.
    private func game(_ name: String, open: String, start: String, choose: String? = nil) {
        let app = XCUIApplication()
        app.launchArguments += ["-ergoGames", "YES"] + Self.dutch
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "the app does not come to the foreground")
        Thread.sleep(forTimeInterval: 6)
        welcome(app)
        XCTAssertTrue(tapButton(app, ["Workouts"], wait: 5), "no Workouts tab")
        Thread.sleep(forTimeInterval: 1.5)
        record(app, "\(name)-workouts")
        // the games are on the second side of the Workouts tab
        if !tapButton(app, ["Games"], wait: 5) { let t = app.staticTexts["Games"]; if t.waitForExistence(timeout: 3) { t.tap() } }
        Thread.sleep(forTimeInterval: 1.5)
        // the entry is in view when its frame lies fully between the switch at the top and the bar at the bottom: `isHittable` is also true for a Compose element
        // that is outside the visible part of the list, so the frame is what counts. Scroll in steps of a third of the screen and tap the middle of the frame.
        let window = app.windows.firstMatch.frame
        // the label of a card starts with its name and goes on with its text, so match the beginning (as tapButton does); a frame only exists with the element
        func entry() -> XCUIElement { app.buttons.matching(NSPredicate(format: "label == %@ OR label BEGINSWITH %@", open, open)).firstMatch }
        func inView() -> Bool { guard entry().exists else { return false }; let f = entry().frame; return f.midY > 180 && f.midY < window.height - 130 && f.minX >= 0 && f.maxX <= window.width }
        func drag(up: Bool) {
            let from = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: up ? 0.7 : 0.35))
            let to = app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: up ? 0.37 : 0.7))
            from.press(forDuration: 0.1, thenDragTo: to)
            Thread.sleep(forTimeInterval: 0.6)
        }
        var opened = false
        for attempt in 0..<2 where !opened {
            var guardSteps = 0
            // down while the entry is below the view (or not there yet), back up when it is above
            while !inView() && guardSteps < 10 {
                guardSteps += 1
                if entry().exists && entry().frame.midY <= 180 { drag(up: false) } else { drag(up: true) }
            }
            guard inView() else { XCTFail("no entry '\(open)' on the Games side (attempt \(attempt + 1))"); return }
            let f = entry().frame
            app.coordinate(withNormalizedOffset: CGVector(dx: 0, dy: 0)).withOffset(CGVector(dx: f.midX, dy: f.midY)).tap()
            // the page of the game has opened when its button to start is there
            opened = app.buttons[start].waitForExistence(timeout: 4) || app.staticTexts[start].waitForExistence(timeout: 1)
        }
        Thread.sleep(forTimeInterval: 2); record(app, "\(name)-page")
        // a game with a choice on its page (the distance of a race): take it by its label, as a button or as text
        if let choose = choose {
            if !tapButton(app, [choose], wait: 3) { let t = app.staticTexts[choose]; if t.waitForExistence(timeout: 3) { t.tap() } }
            Thread.sleep(forTimeInterval: 1)
        }
        XCTAssertTrue(tapButton(app, [start], wait: 5), "no button '\(start)'")
        Thread.sleep(forTimeInterval: 2); record(app, "\(name)-pairing")
        // the simulator has no Bluetooth, so the pairing page offers the demo as a text link ("Doorgaan met demo"), which is not always a button for iOS
        let demoText = app.staticTexts["Doorgaan met demo"]
        let tapped = tapButton(app, ["Demo gebruiken", "Demo-roeimachine", "Doorgaan met demo"], wait: 5)
        if !tapped { XCTAssertTrue(demoText.waitForExistence(timeout: 5), "no demo link on the pairing page"); demoText.tap() }
        Thread.sleep(forTimeInterval: 3); record(app, "\(name)-countdown")
        // the game asks for landscape itself; when the simulator does not follow, turn it
        if app.frame.width < app.frame.height { XCUIDevice.shared.orientation = .landscapeLeft; Thread.sleep(forTimeInterval: 2) }
        XCTAssertGreaterThan(app.frame.width, app.frame.height, "the game did not turn the screen to landscape")
        Thread.sleep(forTimeInterval: 9); record(app, "\(name)-go")
        Thread.sleep(forTimeInterval: 8); record(app, "\(name)-running")
        Thread.sleep(forTimeInterval: 8); record(app, "\(name)-running-later")
        XCTAssertEqual(app.state, .runningForeground, "the app crashed in \(name)")
        XCUIDevice.shared.orientation = .portrait
    }

    /// Taps the first button, or else text, with this label.
    private func tapLabel(_ app: XCUIApplication, _ label: String) -> Bool {
        if tapButton(app, [label], wait: 4) { return true }
        let text = app.staticTexts[label]
        guard text.waitForExistence(timeout: 3) else { return false }
        text.tap()
        return true
    }

    /// The language of the app without a launch argument, on the English simulator of CI: a new install is English, the choice under Settings changes every
    /// screen at once (Compose reads `NSLocale.preferredLanguages`, which the app overrides) and is still there after a restart. Unlike the walks above this
    /// asserts: it is the only proof of the language on iOS.
    func testLanguageSwitch() {
        // "-ergoGames YES" also keeps this walk out of the usage counts
        let app = XCUIApplication()
        app.launchArguments += ["-ergoGames", "YES"]
        app.launch()
        XCTAssertTrue(app.wait(for: .runningForeground, timeout: 30), "the app does not come to the foreground")
        Thread.sleep(forTimeInterval: 6)
        record(app, "language-start")
        // an app kept from an earlier test of this run has a profile already
        if !app.buttons["Workouts"].exists {
            XCTAssertTrue(app.buttons["Get started"].waitForExistence(timeout: 10), "a new install on an English phone is not English")
            for _ in 0..<10 {
                if app.staticTexts["Your heart rate"].exists {
                    let estimate = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Use '")).firstMatch
                    if estimate.exists && estimate.isHittable { estimate.tap(); Thread.sleep(forTimeInterval: 1) }
                } else if app.staticTexts.matching(NSPredicate(format: "label BEGINSWITH 'Name or nickname'")).firstMatch.exists {
                    let values = ["Test", "1985", "75"]
                    for (i, field) in app.textViews.allElementsBoundByIndex.enumerated() where i < values.count && field.exists && field.isHittable {
                        field.tap(); field.typeText(values[i])
                    }
                    app.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.09)).tap()
                    Thread.sleep(forTimeInterval: 1)
                }
                let last = app.buttons["Go to home screen"].exists
                guard tapButton(app, ["Done", "Go to home screen", "Get started", "Next", "No, thank you", "Skip"], wait: 3) else { break }
                Thread.sleep(forTimeInterval: 1.5)
                if last { break }
            }
        }
        XCTAssertTrue(tapButton(app, ["Settings"], wait: 10), "no Settings tab")
        Thread.sleep(forTimeInterval: 1.5); record(app, "language-settings-en")
        XCTAssertTrue(tapLabel(app, "Language"), "no row Language")
        Thread.sleep(forTimeInterval: 1.5); record(app, "language-page-en")
        XCTAssertTrue(tapLabel(app, "Nederlands"), "no choice Nederlands")
        Thread.sleep(forTimeInterval: 2); record(app, "language-page-nl")
        XCTAssertTrue(app.staticTexts["Taal"].waitForExistence(timeout: 5), "the page did not change to Dutch")
        XCTAssertTrue(app.buttons["Instellingen"].exists, "the menu did not change to Dutch")

        app.terminate()
        app.launch()
        Thread.sleep(forTimeInterval: 6); record(app, "language-restart-nl")
        XCTAssertTrue(app.buttons["Instellingen"].waitForExistence(timeout: 10), "Dutch did not survive the restart")
        XCTAssertTrue(tapButton(app, ["Instellingen"], wait: 5))
        XCTAssertTrue(tapLabel(app, "Taal"), "no row Taal")
        Thread.sleep(forTimeInterval: 1.5)
        XCTAssertTrue(tapLabel(app, "Taal van de telefoon"), "no choice for the language of the phone")
        Thread.sleep(forTimeInterval: 2); record(app, "language-back-to-phone")
        XCTAssertTrue(app.staticTexts["Language"].waitForExistence(timeout: 5), "the phone's language, English, did not come back")
    }

    func testSlingshotOnTheDemoRower() { game("slingshot", open: "Slingshot", start: "Start solo") }
    func testRaceOnTheDemoRower() { game("race", open: "Race", start: "Start solo", choose: "500 m") }
    func testBingoOnTheDemoRower() { game("bingo", open: "Bingo", start: "Start solo") }

    // the games of 0.7.0: each is opened once, started on the demo rower and looked at in its first seconds
    func testBergopOnTheDemoRower() { game("bergop", open: "Bergop", start: "Start solo") }
    func testSchatduikenOnTheDemoRower() { game("schatduiken", open: "Schatduiken", start: "Start solo") }
    func testTouwtrekkenOnTheDemoRower() { game("touwtrekken", open: "Touwtrekken", start: "Start solo") }
    func testCommandoOnTheDemoRower() { game("commando", open: "Commando", start: "Start solo") }
    func testAfvalraceOnTheDemoRower() { game("afvalrace", open: "Race", start: "Start solo", choose: "Afvalrace") }
}

