import SwiftUI
import ChessTraining

struct PlayTab: View {
    enum Mode: String, CaseIterable, Identifiable {
        case play, online, privateGame, board
        var id: String { String(describing: self) }
        var symbol: String {
            switch self {
            case .play: "cpu"
            case .online: "globe"
            case .privateGame: "lock"
            case .board: "square.grid.3x3"
            }
        }

        var label: String {
            switch self {
            case .play: L.t("play.vsAI", "VS AI")
            case .online: L.t("play.multiplayer", "Multiplayer")
            case .privateGame: L.t("play.privateGame", "Private game")
            case .board: L.t("play.board", "Board")
            }
        }
    }

    @Environment(ActivityGuard.self) private var activity
    @Environment(AppModel.self) private var app
    @Environment(Navigator.self) private var navigator

    /// The clock, when there is one to show.
    private var mode: Mode { navigator.playMode }

    private var clocks: ClockStrip? {
        guard mode == .online || mode == .privateGame, let session = app.matchmaker.session,
              session.phase != .waiting else { return nil }
        return ClockStrip(session: session, now: app.matchmaker.now)
    }

    var body: some View {
        let clocks = self.clocks
        VStack(spacing: 0) {
            if (mode != .online && mode != .privateGame) || clocks != nil || activity.isActive {
                TopBar(clocks: clocks) {
                    Text(mode.label)
                        .appFont(.headline, weight: .semibold)
                        .foregroundStyle(Theatre.ivory)
                }
            }

            switch mode {
            case .play: PlayScreen()
            case .online, .privateGame: OnlineScreen()
            case .board: BoardScreen()
            }
        }
    }
}
