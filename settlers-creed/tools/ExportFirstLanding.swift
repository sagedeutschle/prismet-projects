// Export only the visible branches of the native guided practice. Build alongside Sources/Core.
import Foundation

private struct Geometry: Encodable {
    let centers: [HexPoint], vertices: [HexPoint], edges: [HexEdge], hexVertices: [[Int]], docks: [HexDock]
    init(_ board: HexBoard) {
        centers = board.hexCenters; vertices = board.vertices; edges = board.edges
        hexVertices = board.hexVertexIndices; docks = board.docks
    }
}

private struct Choice: Encodable {
    let action: GameAction, label: String, next: Int
}

private struct Moment: Encodable {
    let step: Int, title: String, instruction: String, moreInfo: String
    let buildings: [Int: HexBuilding], roads: [Int: Int], robberHex: Int, currentPlayer: Int
    let hand: [String: Int], score: Int, roll: HexDiceRoll?, choices: [Choice]
}

private struct Lesson: Encodable {
    let board: Geometry, tiles: [HexTile], moments: [Moment]
}

private func label(_ action: GameAction, in tutorial: HexTutorial) -> String {
    switch action {
    case .placeSettlement: return "Build home"
    case .placeRoad: return tutorial.step == .road ? "Build road · 1 brick + 1 lumber" : "Place road"
    case .placeCity: return "Upgrade · 2 grain + 3 ore"
    case .bankTrade: return "Trade 4 wool for 1 ore"
    case .roll: return tutorial.step == .rivalTurn ? "Let Rowan take a turn" : "Roll the dice"
    case .endTurn: return "End my turn"
    case .moveRobber(let hex): return "Move raider to " + tutorial.raiderDestinationLabel(for: hex)
    default: preconditionFailure("Add the new lesson action")
    }
}

@main
private struct ExportFirstLanding {
    static func main() throws {
        let initial = HexTutorial()
        var states = [initial], moments: [Moment] = []
        var index = 0
        while index < states.count {
            let tutorial = states[index], game = tutorial.game
            var choices: [Choice] = []
            for action in tutorial.actions {
                var next = tutorial
                precondition(next.perform(action, at: tutorial.step), "The native engine rejected a lesson action")
                choices.append(Choice(action: action, label: label(action, in: tutorial), next: states.count))
                states.append(next)
            }
            let hand = Dictionary(uniqueKeysWithValues: HexResource.allCases.map { ($0.rawValue, game.players[0].resources[$0] ?? 0) })
            let instruction = tutorial.step.instruction.replacingOccurrences(of: "hand marker", with: "highlighted site")
                .replacingOccurrences(of: "Tap the marker", with: "Choose the highlighted site")
                .replacingOccurrences(of: "Tap a marker", with: "Choose a highlighted site")
            moments.append(Moment(step: tutorial.step.rawValue, title: tutorial.step.title, instruction: instruction,
                       moreInfo: tutorial.step.moreInfo, buildings: game.buildings, roads: game.roads, robberHex: game.robberHex,
                       currentPlayer: game.currentPlayer, hand: hand, score: game.publicScore(for: 0), roll: game.lastRoll, choices: choices))
            index += 1
        }
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys, .withoutEscapingSlashes]
        let data = try encoder.encode(Lesson(board: Geometry(initial.game.board), tiles: initial.game.tiles, moments: moments))
        FileHandle.standardOutput.write(data)
    }
}
