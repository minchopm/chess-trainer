import AppKit
import ChessCore
import SceneKit
import Testing
@testable import BoardScene

@Suite("3D highlights and premoves")
@MainActor
struct HighlightTests {
    @Test("selection survives unchanged apply ticks")
    func selectionSurvivesUnchangedApply() throws {
        let board = LiveBoard(quality: .low, style: .plain, orientation: .white)
        let pos = Position()
        let e2 = Square("e2")!
        let legal: [Square: [Square]] = [e2: [Square("e3")!, Square("e4")!]]

        board.apply(position: pos, legalDestinations: legal, lastMove: nil)
        board.tap(e2)
        #expect(board.selected == e2)

        // Simulates a 100ms clock tick calling updateUIView with unchanged state.
        board.apply(position: pos, legalDestinations: legal, lastMove: nil)
        #expect(board.selected == e2)
    }

    @Test("render 3D legal moves, capture ring, and premoves",
          .enabled(if: ProcessInfo.processInfo.environment["RENDER_HIGHLIGHTS"] != nil,
                   "set RENDER_HIGHLIGHTS=1 to render 3D highlight screenshots"))
    func renderHighlights() throws {
        guard let device = MTLCreateSystemDefaultDevice() else { return }
        let directory = ProcessInfo.processInfo.environment["RENDER_DIR"] ?? NSTemporaryDirectory()

        func snapshot(_ board: LiveBoard, to filename: String) throws {
            board.stage.setCoordinates(true)
            board.camera.fit(aspect: 1)
            board.place()
            board.advance(delta: 1)
            let renderer = SCNRenderer(device: device, options: nil)
            renderer.scene = board.stage.scene
            renderer.pointOfView = board.stage.cameraNode
            let image = renderer.snapshot(
                atTime: 0,
                with: CGSize(width: 1080, height: 1080),
                antialiasingMode: .multisampling4X
            )
            let tiff = try #require(image.tiffRepresentation)
            let rep = try #require(NSBitmapImageRep(data: tiff))
            let png = try #require(rep.representation(using: .png, properties: [:]))
            try png.write(to: URL(fileURLWithPath: directory).appendingPathComponent(filename))
        }

        // 1. 1. e4 d5, White selects e4 -> legal dot on e5 + capture ring on d5.
        var pos1 = Position()
        for uci in ["e2e4", "d7d5"] {
            let parsed = Move(uci: uci)!
            let move = pos1.legalMoves().first { $0.matchesNotation(of: parsed) }!
            pos1.make(move)
        }
        var legalMap: [Square: [Square]] = [:]
        for move in pos1.legalMoves() {
            legalMap[move.from, default: []].append(move.to)
        }
        let board1 = LiveBoard(quality: .high, style: .banded, orientation: .white)
        board1.apply(position: pos1, legalDestinations: legalMap, lastMove: (Square("d7")!, Square("d5")!))
        board1.tap(Square("e4")!)
        try snapshot(board1, to: "ios_mac_3d_legal.png")

        // 2. 1. e4, White queues premove d2 -> d4 -> blue premove squares on d2 and d4.
        var pos2 = Position()
        let e4 = pos2.legalMoves().first { $0.matchesNotation(of: Move(uci: "e2e4")!) }!
        pos2.make(e4)
        let board2 = LiveBoard(quality: .high, style: .banded, orientation: .white)
        board2.apply(
            position: pos2,
            legalDestinations: [:],
            premoveDestinations: [:],
            premoveSquares: [Square("d2")!, Square("d4")!],
            lastMove: (Square("e2")!, Square("e4")!)
        )
        try snapshot(board2, to: "ios_mac_3d_premove.png")
    }
}
