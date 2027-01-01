
    func testRevealCoinOutcomeOnEitherTableLayout() {
        let app = launch("casino")
        let enter = app.buttons.containing(NSPredicate(format: "label CONTAINS '18 or older'")).firstMatch
        XCTAssertTrue(enter.waitForExistence(timeout: 8))
        enter.tap()
        let change = app.buttons["casino.change-table"]
        if change.waitForExistence(timeout: 2) {
            change.tap()
            let search = app.searchFields.firstMatch
            search.tap()
            search.typeText("Coin")
        }
        let table = app.buttons["casino.table.coin-call"]
        XCTAssertTrue(table.waitForExistence(timeout: 8))
        table.tap()
        let heads = app.buttons["Heads"]
        XCTAssertTrue(heads.waitForExistence(timeout: 6))
        heads.tap()
        app.buttons["Reveal Result"].tap()
        XCTAssertTrue(app.buttons["New Round"].waitForExistence(timeout: 5))
        let result = XCTAttachment(screenshot: app.screenshot())
        result.name = "coin-call-revealed"
        result.lifetime = .keepAlways
        add(result)
    }

