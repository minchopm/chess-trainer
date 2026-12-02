import AppKit
import ChessCore
import SwiftUI
import Testing
@testable import BoardUI

@Suite("2D unified indicators")
@MainActor
struct Unified2DSnapshotTests {
    @Test("render 2D legal moves, capture ring, and premove",
          .enabled(if: ProcessInfo.processInfo.environment["RENDER_2D"] != nil,
                   "set RENDER_2D=1 to render 2D unified indicator screenshot"))
    func render2D() throws {
        let directory = ProcessInfo.processInfo.environment["RENDER_DIR"] ?? NSTemporaryDirectory()

        // 1. e4 d5, White selects e4 -> brass selection on e4, dark-rimmed dot on e5,
        // dark-rimmed capture ring on d5, and blue premove squares on g1 -> f3.
        var pos = Position()
        for uci in ["e2e4", "d7d5"] {
            let parsed = Move(uci: uci)!
            let move = pos.legalMoves().first { $0.matchesNotation(of: parsed) }!
            pos.make(move)
        }
        var legal: [Square: [Square]] = [:]
        for move in pos.legalMoves() {
            legal[move.from, default: []].append(move.to)
        }
        let e4 = Square("e4")!
        let board = BoardView(
            position: pos,
            orientation: .white,
            legalDestinations: legal,
            lastMove: (Square("d7")!, Square("d5")!),
            premove: [Square("g1")!, Square("f3")!],
            initialSelection: e4
        )
        .frame(width: 720, height: 720)

        let renderer = ImageRenderer(content: board)
        renderer.scale = 1.5
        let nsImage = try #require(renderer.nsImage)
        let tiff = try #require(nsImage.tiffRepresentation)
        let rep = try #require(NSBitmapImageRep(data: tiff))
        let png = try #require(rep.representation(using: .png, properties: [:]))
        try png.write(to: URL(fileURLWithPath: directory).appendingPathComponent("ios_mac_2d_unified.png"))
    }
}
