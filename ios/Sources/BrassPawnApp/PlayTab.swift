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
    @State private var resignation: (session: MatchSession, game: Int)?

    /// The clock, when there is one to show.
    private var mode: Mode { navigator.playMode }

    private var clocks: ClockStrip? {
        guard mode == .online || mode == .privateGame, let session = app.matchmaker.session,
              session.phase != .waiting else { return nil }
        return ClockStrip(session: session, now: app.matchmaker.now)
    }

    var body: some View {
        let clocks = self.clocks
        let showsResignation = resignation.map {
            app.matchmaker.session === $0.session && $0.session.gameNumber == $0.game && $0.session.phase == .playing
        } ?? false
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
            case .online, .privateGame:
                OnlineScreen { session in
                    resignation = (session, session.gameNumber)
                }
            case .board: BoardScreen()
            }
        }
        .allowsHitTesting(!showsResignation)
        .accessibilityHidden(showsResignation)
        .overlay {
            if showsResignation, let pending = resignation {
                BrassConfirmationOverlay(
                    title: L.t("online.resignPrompt", "Resign this game?"),
                    message: "",
                    confirmTitle: L.t("online.resign", "Resign"),
                    cancelTitle: L.t("online.playOn", "Play on"),
                    onConfirm: {
                        resignation = nil
                        guard app.matchmaker.session === pending.session,
                              pending.session.gameNumber == pending.game else { return }
                        pending.session.resign()
                    },
                    onCancel: { resignation = nil }
                )
                .accessibilityAction(.escape) { resignation = nil }
                .onDisappear { resignation = nil }
            }
        }
    }
}
