import XCTest

@MainActor
final class ArcadeCatalogReview: XCTestCase {
    override func setUpWithError() throws { continueAfterFailure = false }
    private func launch(largeText: Bool = false) -> XCUIApplication {
        let app = XCUIApplication()
        // Existing DEBUG-only Home harness renders the real Home without cloud/Game Center bootstrap.
        app.launchEnvironment["PRISMET_SHOT"] = "home"
        app.launchArguments = ["-AppleLanguages", "(en)", "-AppleLocale", "en_US"]
        if largeText {
            app.launchArguments += ["-UIPreferredContentSizeCategoryName", "UICTContentSizeCategoryAccessibilityXXXL"]
        }
        app.launch()
        XCTAssertTrue(app.textFields["arcade.search"].waitForExistence(timeout: 15))
        return app
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let attachment = XCTAttachment(screenshot: app.screenshot())
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
    }

    private func search(_ query: String, in app: XCUIApplication) {
        let clear = app.buttons["Clear search"]
        if clear.exists { clear.tap() }
        let field = app.textFields["arcade.search"]
        field.tap()
        field.typeText(query)
        if app.keyboards.buttons["Search"].exists { app.keyboards.buttons["Search"].tap() }
        else if app.keyboards.buttons["Return"].exists { app.keyboards.buttons["Return"].tap() }
    }

    private func contentBounds(_ app: XCUIApplication) -> (top: CGFloat, bottom: CGFloat) {
        let top = app.navigationBars.firstMatch.exists ? app.navigationBars.firstMatch.frame.maxY : app.frame.minY
        let transfer = app.buttons["Arcade transfers"]
        let keyboard = app.keyboards.firstMatch
        let bottom = min(transfer.exists ? transfer.frame.minY : app.frame.maxY,
                         keyboard.exists ? keyboard.frame.minY : app.frame.maxY)
        return (top + 10, bottom - 10)
    }

    private func scrollContent(_ app: XCUIApplication, upward: Bool = true, distance: CGFloat? = nil) {
        let bounds = contentBounds(app)
        let height = bounds.bottom - bounds.top
        guard height.isFinite, height > 40 else { XCTFail("No usable content viewport"); return }
        let span = min(height * 0.60, max(20, distance ?? height * 0.60))
        let delta = upward ? -span : span
        let center = (bounds.top + bounds.bottom) / 2
        let origin = app.coordinate(withNormalizedOffset: .zero)
        // The center can be an editing text field: a held drag there selects
        // text. This gutter is inside the real full-width ScrollView and outside
        // the observed Home/form controls, which begin at x18/x20.
        let scrollX: CGFloat = 12
        origin.withOffset(CGVector(dx: scrollX, dy: center - delta / 2))
            .press(forDuration: 0.10,
                   thenDragTo: origin.withOffset(CGVector(dx: scrollX, dy: center + delta / 2)),
                   withVelocity: .slow, thenHoldForDuration: 0.15)
    }

    private func reveal(_ element: XCUIElement, in app: XCUIApplication, maxSwipes: Int = 12) {
        for step in 0..<maxSwipes {
            // A partially exposed card can be 'hittable' while its center lies
            // beneath the bottom transfer bar, especially at accessibility sizes.
            if element.exists && element.isHittable {
                let frame = element.frame
                let bounds = contentBounds(app)
                if frame.minY >= bounds.top && frame.maxY <= bounds.bottom &&
                    frame.minX >= app.frame.minX && frame.maxX <= app.frame.maxX { return }
            }
            let bounds = contentBounds(app)
            let center = (bounds.top + bounds.bottom) / 2
            let upward = !element.exists || element.frame.midY >= center
            let distance = element.exists ? abs(element.frame.midY - center) : nil
            if step % 5 == 0 { print("QA_REVEAL", element.exists ? element.identifier : "unrealized", element.exists ? String(describing: element.frame) : "absent", bounds, upward) }
            scrollContent(app, upward: upward, distance: distance)
        }
        capture(app, "required-control-not-fully-visible")
        XCTFail("Required control did not become fully visible inside the content viewport")
    }

    private func open(_ id: String, query: String, in app: XCUIApplication) {
        search(query, in: app)
        let card = app.buttons["arcade.open." + id]
        // Lazy cards below the visible narrow/large-text viewport are not yet
        // in the accessibility tree. Scroll normally before requiring one.
        reveal(card, in: app)
        XCTAssertTrue(card.exists)
        XCTAssertTrue(card.isHittable)
        card.tap()
    }

    func testRoutes1() {
        visit("2048", title: "2048")
        visit("rubiks", title: "Rubik's Cube")
        visit("chess", title: "Chess")
        visit("gomoku", title: "Gomoku")
        visit("spider", title: "Spider")
    }
    func testRoutes2() {
        visit("snake", title: "Snake")
        visit("lightsout", title: "Lights Out")
        visit("reversi", title: "Reversi")
        visit("seabattle", title: "Sea Battle")
        visit("crazyeight", title: "Crazy 8")
    }
    func testRoutes3() {
        visit("minesweeper", title: "Minesweeper")
        visit("sliding", title: "Sliding Puzzle")
        visit("checkers", title: "Checkers")
        visit("catan", title: "Settler Scramble")
        visit("brickbench", title: "Brick Bench")
    }
    func testRoutes4() {
        visit("sudoku", title: "Sudoku")
        visit("nonogram", title: "Nonogram")
        visit("connectfour", title: "Connect Four")
        visit("solitaire", title: "Solitaire")
        visit("wordle", title: "Wordgame")
    }
    private func visit(_ id: String, title: String) {
        let app = launch()
        open(id, query: id == "rubiks" ? "Cube" : title, in: app)
        let mode = app.buttons["arcade.mode.soloBot"]
        if ["chess", "checkers", "reversi", "connectfour", "gomoku", "seabattle", "crazyeight"].contains(id) {
            XCTAssertTrue(mode.waitForExistence(timeout: 6), id)
            mode.tap()
            XCTAssertTrue(mode.waitForNonExistence(timeout: 5))
        }
        if id == "wordle" {
            XCTAssertTrue(app.staticTexts["Wordgame"].waitForExistence(timeout: 8))
        } else {
            XCTAssertTrue(app.navigationBars[title].waitForExistence(timeout: 8), title)
        }
        XCTAssertTrue(app.navigationBars.buttons.firstMatch.exists)
        capture(app, "route-" + id)
        app.terminate()
    }

    func testPracticeBlackjackFinishesAHand() {
        let app = launch()
        open("casino", query: "Casino", in: app)
        let enter = app.buttons.containing(NSPredicate(format: "label CONTAINS '18 or older'")).firstMatch
        XCTAssertTrue(enter.waitForExistence(timeout: 8))
        enter.tap()
        XCTAssertTrue(app.buttons["casino.change-table"].waitForExistence(timeout: 5))
        let stand = app.buttons["Stand"]
        let next = app.buttons["New Hand"]
        for _ in 0..<6 where !stand.exists {
            reveal(next, in: app)
            next.tap()
        }
        reveal(stand, in: app)
        XCTAssertTrue(stand.isEnabled)
        stand.tap()
        XCTAssertTrue(next.waitForExistence(timeout: 8))
        app.swipeDown()
        capture(app, "active-blackjack")
    }

    func testAllPracticeTables() {
        let app = launch()
        open("casino", query: "Casino", in: app)
        let enter = app.buttons.containing(NSPredicate(format: "label CONTAINS '18 or older'")).firstMatch
        XCTAssertTrue(enter.waitForExistence(timeout: 8))
        capture(app, "route-casino")
        enter.tap()
        let change = app.buttons["casino.change-table"]
        XCTAssertTrue(change.waitForExistence(timeout: 8))
        XCTAssertTrue(change.label.contains("Practice Blackjack"))
        capture(app, "table-blackjack")
        for (id, title) in [
            ("five-card-draw", "Five-Card Draw"),
            ("red-black", "Red or Black"),
            ("higher-lower", "Higher or Lower"),
            ("high-card", "High Card"),
            ("coin-call", "Coin Call"),
            ("dice-duel", "Dice Duel"),
            ("over-under-seven", "Over or Under Seven"),
            ("odd-even", "Odd or Even"),
            ("fair-wheel", "Fair Wheel"),
            ("number-draw", "Number Draw"),
            ("three-card-poker-lab", "Three-Card Poker Hand Lab"),
            ("texas-holdem-lab", "Texas Hold'em Hand Lab"),
            ("caribbean-stud-qualification-lab", "Caribbean Stud Qualification Lab"),
            ("pai-gow-split-lab", "Pai Gow Split Lab"),
            ("omaha-hand-lab", "Omaha Hand Lab"),
            ("mini-baccarat-practice", "Mini-Baccarat Outcome Lab"),
            ("casino-war-practice", "Casino War Practice"),
            ("craps-point-lab", "Craps Point Lab"),
            ("sic-bo-outcome-lab", "Sic Bo Outcome Lab"),
            ("european-roulette-lab", "European Roulette Lab"),
        ] {
            change.tap()
            let search = app.searchFields.firstMatch
            XCTAssertTrue(search.waitForExistence(timeout: 5))
            search.tap()
            search.typeText(title.components(separatedBy: " ").prefix(2).joined(separator: " "))
            let button = app.buttons["casino.table." + id]
            XCTAssertTrue(button.waitForExistence(timeout: 5), id)
            button.tap()
            XCTAssertTrue(change.waitForExistence(timeout: 5))
            XCTAssertTrue(change.label.contains(title), change.label)
            capture(app, "table-" + id)
            let study = app.buttons["casino.study.primary"]
            let poker = app.buttons["casino.poker.primary"]
            let chance = app.buttons["casino.chance.primary"]
            if study.exists {
                study.tap()
            } else if poker.exists {
                poker.tap()
            } else if chance.exists {
                if id == "higher-lower" { chance.tap() }
                let picks = [
                    "red-black": ["red"], "higher-lower": ["higher"], "coin-call": ["heads"],
                    "over-under-seven": ["below"], "odd-even": ["odd"], "fair-wheel": ["ivory"],
                    "number-draw": ["1", "2", "3"]
                ]
                for key in picks[id] ?? [] {
                    let option = app.buttons["casino.choice." + key]
                    XCTAssertTrue(option.waitForExistence(timeout: 3), id + ": " + key)
                    option.tap()
                }
                chance.tap()
            } else {
                XCTFail("No player action for " + id)
            }
            capture(app, "active-" + id)
        }
    }
}
