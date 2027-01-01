    func testCheckersMovesFromAnAnnouncedOriginToAnAnnouncedTarget() {
        let app = launch("checkers")
        let origin = app.buttons.matching(NSPredicate(format: "value ENDSWITH ', can move'")).firstMatch
        XCTAssertTrue(origin.waitForExistence(timeout: 10))
        origin.tap()
        let target = app.buttons.matching(NSPredicate(format: "value IN %@", ["Move here", "Capture here"])).firstMatch
        XCTAssertTrue(target.waitForExistence(timeout: 5))
        let location = target.label
        target.tap()
        let landed = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ AND value BEGINSWITH 'Dark'", location)).firstMatch
        XCTAssertTrue(landed.waitForExistence(timeout: 5))
    }

    func testConnectFourAnnouncesDroppedDisc() {
        let app = launch("connectfour")
        let column = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Column ' AND value == 'Empty'")).firstMatch
        XCTAssertTrue(column.waitForExistence(timeout: 10))
        let location = column.label
        column.tap()
        let played = app.descendants(matching: .any).matching(NSPredicate(format: "label == %@ AND value BEGINSWITH 'Bottom to top: Red'", location)).firstMatch
        XCTAssertTrue(played.waitForExistence(timeout: 5))
    }

    func testSudokuEditableSquareCanReceiveAndEraseADigit() {
        let app = launch("sudoku")
        let empty = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Row ' AND value == 'Empty'")).firstMatch
        XCTAssertTrue(empty.waitForExistence(timeout: 10))
        let location = empty.label
        empty.tap()
        let digit = app.buttons["1"].firstMatch
        if !digit.isHittable { app.swipeUp() }
        XCTAssertTrue(digit.isHittable)
        digit.tap()
        let written = app.buttons[location]
        XCTAssertTrue((written.value as? String)?.hasPrefix("1") == true)
        let erase = app.buttons["Erase selected cell"]
        if !erase.isHittable { app.swipeUp() }
        erase.tap()
        XCTAssertEqual(written.value as? String, "Empty")
    }

