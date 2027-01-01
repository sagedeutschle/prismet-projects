import AppKit
import SceneKit
import Metal
import SwiftUI
import XCTest
import PrismetShared
@testable import Prismet

@MainActor
final class WindowlessGallery: XCTestCase {
    func testGallery() throws {
        let env = ProcessInfo.processInfo.environment
        let root = try XCTUnwrap(env["PRISMET_QA_ROOT"])
        XCTAssertTrue(Bundle.main.bundleIdentifier?.contains("PrismetMacPlatformQA") == true)
        let out = URL(fileURLWithPath: root).appendingPathComponent("renders")
        try FileManager.default.createDirectory(at: out, withIntermediateDirectories: true)
        let front = NSWorkspace.shared.frontmostApplication?.processIdentifier
        func shoot<V: View>(_ id: String, _ view: V, width: CGFloat = 1040, height: CGFloat = 840) throws {
            let host = NSHostingView(rootView: view.frame(width: width,height: height)
                .background { if id.hasPrefix("table-") { CasinoTheme.feltBackground } }
                .environment(\.colorScheme, .dark))
            host.frame = NSRect(x: 0,y: 0,width: width,height: height)
            host.layoutSubtreeIfNeeded()
            let bitmap = try XCTUnwrap(host.bitmapImageRepForCachingDisplay(in: host.bounds), id)
            host.cacheDisplay(in: host.bounds,to: bitmap)
            try XCTUnwrap(bitmap.representation(using: .png, properties: [:]), id)
                .write(to: out.appendingPathComponent(id + ".png"))
            if id == "brickbench" || id == "rubiks" {
                func findScene(_ view: NSView) -> SCNView? {
                    if let rendered = view as? SCNView { return rendered }
                    return view.subviews.lazy.compactMap { findScene($0) }.first
                }
                if let view = findScene(host), let scene = view.scene, let device = MTLCreateSystemDefaultDevice() {
                    let renderer = SCNRenderer(device: device, options: nil)
                    renderer.scene = scene
                    renderer.pointOfView = view.pointOfView
                    renderer.autoenablesDefaultLighting = view.autoenablesDefaultLighting
                    let size = view.bounds.size
                    XCTAssertGreaterThan(size.width, 20)
                    XCTAssertGreaterThan(size.height, 20)
                    let pixels = CGSize(width: size.width * 2, height: size.height * 2)
                    let image = renderer.snapshot(atTime: view.sceneTime, with: pixels, antialiasingMode: .multisampling4X)
                    let data = try XCTUnwrap(image.tiffRepresentation)
                    let rep = try XCTUnwrap(NSBitmapImageRep(data: data))
                    let target = out.appendingPathComponent(id + "-scene.png")
                    try XCTUnwrap(rep.representation(using: .png, properties: [:])).write(to: target)
                    print("QA_OFFSCREEN_SCENE", id, scene.rootNode.childNodes.count, size, view.convert(view.bounds, to: host))
                } else {
                    print("QA_OFFSCREEN_SCENE_MISSING", id, host.subviews.map { String(describing: type(of: $0)) })
                }
            }
            XCTAssertNil(host.window, id)
        }
        try shoot("library", HomeLensView(facets: FacetRegistry.all, onSelect: { _ in }))
        try shoot("2048", Game2048View())
        try shoot("chess-board", Board2DView(game: GameState(), theme: .green))
        try shoot("reversi", ReversiView())
        try shoot("checkers", CheckersView())
        try shoot("connectfour", ConnectFourView())
        try shoot("gomoku", GomokuView())
        try shoot("seabattle", SeaBattleView())
        try shoot("solitaire", SolitaireView())
        try shoot("spider", SpiderView())
        try shoot("crazyeight", CrazyEightView())
        try shoot("snake", SnakeView())
        try shoot("minesweeper", MinesweeperView())
        try shoot("sudoku", SudokuView())
        try shoot("nonogram", NonogramView())
        try shoot("sliding", SlidingPuzzleView())
        try shoot("lightsout", LightsOutView())
        try shoot("wordle", WordPuzzleView(session: WordPuzzleSession()))
        try shoot("brickbench", LegoBuilderView(session: LegoBuilderSession()))
        try shoot("rubiks", RubiksCubeView())
        try shoot("casino", CasinoHubView(onLeave: {}))
        for game in PrismetPracticeCasinoCatalog.all {
            let session = PracticeCasinoSession(previewSeed: 1711)
            session.select(game.id)
            let name = "table-" + game.id.rawValue
            if game.kind == .studyLab { session.performStudyLabPrimary() }
            if game.kind == .poker { session.dealPoker() }
            if game.kind == .fairChance {
                if game.id == .higherLower { session.showHigherLowerCard() }
                if case let .exactly(count) = game.selectionRule {
                    for choice in game.choices.prefix(count) { session.toggleChoice(choice.id) }
                }
                session.playRound()
            }
            switch game.kind {
            case .blackjack: try shoot(name, PracticeBlackjackView(session: PracticeBlackjackSession(previewSeed: 1711)))
            case .fairChance: try shoot(name, PracticeChanceGameView(session: session, descriptor: game, onLeave: {}))
            case .poker: try shoot(name, PracticePokerView(session: session, descriptor: game, onLeave: {}))
            case .studyLab: try shoot(name, PracticeStudyLabView(session: session, descriptor: game, onLeave: {}))
            }
        }
        XCTAssertEqual(NSWorkspace.shared.frontmostApplication?.processIdentifier, front)
    }
}
