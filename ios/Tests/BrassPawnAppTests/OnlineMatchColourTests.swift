import ChessCore
import ChessTraining
import Foundation
import Testing
@testable import BrassPawnApp

@MainActor
struct OnlineMatchColourTests {
    @Test("Replayed pairing preserves the opening deal and moves", arguments: [true, false], ["ce", "df"])
    func replayedPairing(open: Bool, matchID: String) throws {
        let service = OnlineService()
        service.api.reauthenticator = nil
        let matchmaker = GameCenterMatchmaker()
        matchmaker.service = service
        defer { matchmaker.serviceMatch?.shutdown() }

        let info = OnlineMatchInfo(id: matchID, host: true, minutes: 5, open: open,
                                   opponent: .init(id: "guest", alias: "Guest"), me: .new)
        matchmaker.handleServiceEvent(.matched(info))
        let session = try #require(matchmaker.session)
        #expect(session.phase == .waiting)
        #expect(!session.isMyTurn)
        let hello = MatchPacket.hello(.init(playerID: "guest", name: "Guest", rating: 1200, games: 0))
        matchmaker.handleServiceEvent(.packet(match: matchID, packet: try JSONEncoder().encode(hello)))

        let hostIsWhite = matchID == "ce"
        #expect(session.myColor == (hostIsWhite ? .white : .black))
        let e2 = try #require(Square("e2"))
        let e4 = try #require(Square("e4"))
        if hostIsWhite {
            #expect(session.play(from: e2, to: e4, promotion: nil))
        } else {
            #expect(!session.play(from: e2, to: e4, promotion: nil))
            let move = MatchPacket.move(.init(uci: "e2e4", ply: 1, remaining: 299, yours: 300))
            matchmaker.handleServiceEvent(.packet(match: matchID, packet: try JSONEncoder().encode(move)))
        }

        matchmaker.handleServiceEvent(.matched(info))
        #expect(matchmaker.session === session)
        #expect(matchmaker.session?.uciMoves == ["e2e4"])
        #expect(matchmaker.session?.isMyTurn == !hostIsWhite)
    }
}
