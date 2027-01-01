
    func testChessAndReversiLegalTargets() {
        let chess = launch("chess2d")
        let pawn = chess.buttons["e2"]
        XCTAssertTrue(pawn.waitForExistence(timeout: 8))
        XCTAssertTrue((pawn.value as? String)?.lowercased().contains("pawn") == true)
        pawn.tap()
        let destination = chess.buttons["e4"]
        XCTAssertEqual(destination.value as? String, "Available move")
        destination.tap()
        XCTAssertTrue((destination.value as? String)?.lowercased().contains("pawn") == true)
        chess.terminate()

        let reversi = launch("reversi")
        let target = reversi.buttons.matching(NSPredicate(format: "value == %@", "Legal move")).firstMatch
        XCTAssertTrue(target.waitForExistence(timeout: 8))
        let square = target.label
        target.tap()
        XCTAssertEqual((reversi.buttons[square].value as? String)?.lowercased(), "black")
    }

    func testNonogramCellCyclesThroughAllThreeMarks() {
        let app = launch("nonogram")
        let square = app.buttons["Row 1, column 1"]
        XCTAssertTrue(square.waitForExistence(timeout: 8))
        let initial = square.value as? String
        var marks = Set<String>()
        for _ in 0..<3 {
            square.tap()
            marks.insert(square.value as? String ?? "")
        }
        XCTAssertEqual(marks, ["Empty", "Filled", "Crossed"])
        XCTAssertEqual(square.value as? String, initial)
    }

    func testSettlerScrambleSetupChangesFromIntersectionToRoad() {
        let app = launch("catan")
        let intersection = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Build at intersection'")).firstMatch
        XCTAssertTrue(intersection.waitForExistence(timeout: 8))
        intersection.tap()
        XCTAssertTrue(app.staticTexts["Place a road"].waitForExistence(timeout: 4))
        let road = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Build on road'")).firstMatch
        XCTAssertTrue(road.isHittable)
        road.tap()
        XCTAssertTrue(road.waitForNonExistence(timeout: 3))
    }

