import ChessCore
import Testing
@testable import BoardScene

@MainActor
@Test func scoreFollowsSelectedPieceEvenWhenTwoMovesReachTheSameSquare() {
    let board = LiveBoard()
    let knight = Square("g1")!, pawn = Square("f2")!, target = Square("f3")!
    let legal = [knight: [target], pawn: [target]]
    board.apply(position: Position(), legalDestinations: legal, lastMove: nil)
    board.show(values: [
        knight: [target: ValuePlate(text: "+0.5", loss: 0)],
        pawn: [target: ValuePlate(text: "-0.6", loss: 110)],
    ])
    board.tap(knight)
    #expect(board.valueTags == [ValueTag(square: target, text: "+0.5", loss: 0)])
    board.tap(pawn)
    #expect(board.valueTags == [ValueTag(square: target, text: "-0.6", loss: 110)])
    board.apply(position: Position(), legalDestinations: [:], premoveDestinations: legal, lastMove: nil)
    board.tap(knight)
    #expect(board.valueTags.isEmpty)
}

@MainActor
@Test func promotionOptionsShareOneBadgeWithTheQueensScore() {
    let from = Square("e7")!, to = Square("e8")!
    let promotion = MoveValues(byMove: ["e7e8q": 32, "e7e8n": 9998], best: 9998)
    #expect(promotion.score(from: from, to: to) == 32)
    let board = LiveBoard()
    let position = Position(fen: "k7/4P3/8/8/8/8/8/7K w - - 0 1")!
    board.apply(position: position, legalDestinations: [from: position.legalMoves().filter { $0.from == from }.map(\.to)], lastMove: nil)
    board.show(values: [from: [to: ValuePlate(text: "+0.3", loss: 9966)]])
    board.tap(from)
    #expect(board.valueTags == [ValueTag(square: to, text: "+0.3", loss: 9966)])
}
