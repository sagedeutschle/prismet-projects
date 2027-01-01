import XCTest

@MainActor
final class ArcadeLandscapeReview: XCTestCase {
    func testAllGamesInLandscape() throws {
        let device = XCUIDevice.shared
        defer { device.orientation = .portrait }
        let app = XCUIApplication()
        for screen in ["home", "2048", "snake", "minesweeper", "sudoku", "rubiks", "lightsout", "sliding", "nonogram",
                       "chess2d", "connectfour", "catan", "reversi", "checkers", "gomoku", "seabattle", "solitaire",
                       "spider", "crazyeight", "casino", "brickbench", "wordle"] {
            app.launchEnvironment["PRISMET_SHOT"] = screen
            app.launch()
            device.orientation = .landscapeLeft
            XCTAssertGreaterThan(app.frame.width, app.frame.height, screen)
            let screenshot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            screenshot.name = "wide-" + screen
            screenshot.lifetime = .keepAlways
            add(screenshot)
            app.terminate()
        }
    }
}

