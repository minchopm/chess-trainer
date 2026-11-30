import BoardUI
import ChessCore
import ChessTraining
import StoreKit
import SwiftUI

/// The clip, entire: a caption, a board, a line of verdict, and one button that
/// never leaves the screen.
///
/// Deliberately one screen with no navigation. Whoever opened this tapped a
/// link in a message, and the whole of what they want to know — is this any
/// good — has to be answerable without them going anywhere.
struct ClipScreen: View {
    @Bindable var model: ClipModel
    @State private var showsStoreOverlay = false
    /// How wide the board — and the column of words and buttons round it —
    /// may be: see `column(for:)`.
    @State private var column: CGFloat = 520

    var body: some View {
        ZStack {
            Theatre.ink.ignoresSafeArea()
            GeometryReader { geometry in
                content
                    .frame(width: geometry.size.width, height: geometry.size.height)
                    .onAppear { column = Self.column(for: geometry.size) }
                    .onChange(of: geometry.size) { _, size in column = Self.column(for: size) }
            }
        }
        .preferredColorScheme(.dark)
        .appStoreOverlay(isPresented: $showsStoreOverlay) {
            SKOverlay.AppClipConfiguration(position: .bottom)
        }
        .onChange(of: model.shouldOfferApp) { _, offer in
            guard offer else { return }
            showsStoreOverlay = true
            model.offerWasShown()
        }
    }

    /// The board as big as the screen lets it be: its width, less the margins,
    /// and no taller than the height leaves once the words above it and the
    /// button below have theirs. On an iPhone that is the width, as it always
    /// was; on an iPad a board that fills the screen rather than a phone's
    /// board in the middle of it.
    static func column(for size: CGSize) -> CGFloat {
        max(260, min(size.width - 36, size.height - 330))
    }

    @ViewBuilder
    private var content: some View {
        VStack(spacing: 0) {
            if let story = model.story {
                storyHeader(story)
                Spacer(minLength: 8)
                storyBoard(story)
            } else if model.storyID != nil && !model.storyFailed {
                storyHeaderLoading
                Spacer(minLength: 8)
                ProgressView().tint(Theatre.brass)
            } else {
                header
                Spacer(minLength: 8)
                if model.isFinished {
                    finished
                } else {
                    board
                }
            }
            Spacer(minLength: 8)
            footer
        }
        .padding(.horizontal, 18)
        .padding(.bottom, 10)
    }

    // MARK: - A game from the daily feed

    private var storyHeaderLoading: some View {
        Text(L.t("about.brassPawn", "Brass Pawn"))
            .font(.custom("CormorantGaramond-SemiBold", size: 30))
            .foregroundStyle(Theatre.ivory)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(.top, 12)
    }

    private func storyHeader(_ story: FeedStory) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(L.t("about.brassPawn", "Brass Pawn"))
                .font(.custom("CormorantGaramond-SemiBold", size: 30))
                .foregroundStyle(Theatre.ivory)
            Text(story.occasion.uppercased())
                .appFont(size: 10)
                .tracking(2.4)
                .foregroundStyle(Theatre.brass)
                .lineLimit(1)
                .minimumScaleFactor(0.8)
            Text(story.title)
                .appFont(size: 20, weight: .semibold)
                .foregroundStyle(Theatre.ivory)
            // What the app will do with it, said before anybody has to ask:
            // the one thing a clip cannot do is the thing worth installing for.
            Text(L.t("clip.gameKept", "The game is kept. Install Brass Pawn and it opens on it — to replay it on a board in 3D, and to play on from the key move against the engine."))
                .appFont(size: 13)
                .foregroundStyle(Theatre.brass)
                .fixedSize(horizontal: false, vertical: true)
        }
        .frame(maxWidth: column, alignment: .leading)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.top, 12)
    }

    private func storyBoard(_ story: FeedStory) -> some View {
        let ply = model.storyPly
        let entry = model.storyLine[ply]
        return VStack(spacing: 12) {
            BoardView(
                position: entry.position,
                orientation: story.winner == .black ? .black : .white,
                lastMove: entry.move.map { ($0.from, $0.to) }
            )
            .frame(maxWidth: column)
            .allowsHitTesting(false)

            Text(caption(story, ply: ply))
                .appFont(size: 12)
                .foregroundStyle(ply == story.key?.ply ? Theatre.brass : Theatre.ivoryFaint)
                .frame(height: 16)

            HStack(spacing: 10) {
                stepButton("backward.end.fill", caption(story, ply: 0), to: 0)
                stepButton("backward.fill", L.t("guess.back", "Back"), to: ply - 1)
                // Straight back to the moment the story is about, from
                // wherever the stepping has got to.
                if let key = story.key {
                    Button {
                        model.step(to: key.ply)
                    } label: {
                        Text(verbatim: FeedStory.label(ply: key.ply, san: key.played))
                            .monospacedDigit()
                            .frame(minWidth: 88)
                    }
                    // Body size, which is also what keeps it from being set in
                    // capitals: "RXB3" is not how anybody writes a move.
                    .buttonStyle(PillButtonStyle(emphasis: ply == key.ply ? .solid : .ghost, usesBodySize: true))
                }
                stepButton("forward.fill", L.t("guess.forward", "Forward"), to: ply + 1)
                stepButton("forward.end.fill", caption(story, ply: model.storyLine.count - 1), to: model.storyLine.count - 1)
            }
            .frame(maxWidth: column)
        }
    }

    private func caption(_ story: FeedStory, ply: Int) -> String {
        guard ply > 0 else { return L.t("clip.startingPosition", "The starting position") }
        let label = FeedStory.label(ply: ply, san: story.sans[ply - 1])
        return L.t("today.after", "After %@", label)
    }

    private func stepButton(_ symbol: String, _ label: String, to ply: Int) -> some View {
        Button {
            model.step(to: ply)
        } label: {
            Image(decorative: symbol)
                .resizable()
                .renderingMode(.original)
                .scaledToFit()
                .frame(width: 22, height: 18)
        }
        .buttonStyle(PillButtonStyle(emphasis: .quiet))
        .accessibilityLabel(label)
    }

    // MARK: - Header

    private var header: some View {
        VStack(alignment: .leading, spacing: 10) {
            // The name, because a clip opens from a link in somebody's messages
            // and the first question is what this is. Verbatim: it is a name,
            // and names are not translated.
            Text(L.t("about.brassPawn", "Brass Pawn"))
                .font(.custom("CormorantGaramond-SemiBold", size: 30))
                .foregroundStyle(Theatre.ivory)

            if let invitation = model.invitation {
                Text(L.t("clip.invitedYou", "%@ invited you to a game.", invitation.name))
                    .appFont(size: 14)
                    .foregroundStyle(Theatre.brass)
                    .frame(maxWidth: .infinity, alignment: .leading)
            }

            if !model.isFinished {
                HStack(alignment: .firstTextBaseline) {
                    Slug(text: L.t("tactics.puzzle", "Puzzle"), trailingRule: false)
                    Text(verbatim: "\(model.index + 1)/\(model.puzzles.count)")
                        .appFont(size: 11)
                        .monospacedDigit()
                        .foregroundStyle(Theatre.ivoryFaint)
                    Spacer()
                    Text(objective)
                        .appFont(size: 12)
                        .foregroundStyle(Theatre.ivoryDim)
                        .lineLimit(1)
                        .minimumScaleFactor(0.7)
                }
            }
        }
        .padding(.top, 12)
    }

    /// What the puzzle asks for. The same reading of the themes the app makes,
    /// so the clip and the app describe the same position the same way.
    private var objective: String {
        guard let puzzle = model.puzzle else { return "" }
        let themes = Set(puzzle.themes)
        if puzzle.mate || themes.contains("mate") {
            if let inN = puzzle.themes.first(where: { $0.hasPrefix("mateIn") }) {
                return L.t("tactics.mateIn", "Mate in %@.", String(inN.dropFirst("mateIn".count)))
            }
            return L.t("tactics.findForcedMate", "Find the forced mate.")
        }
        if themes.contains("winsMaterial") || themes.contains("hangingPiece") {
            return L.t("tactics.winMaterial", "Win material.")
        }
        if themes.contains("crushing") { return L.t("tactics.crushingBlow", "Find the crushing blow.") }
        return L.t("tactics.strongestContinuation", "Find the strongest continuation.")
    }

    // MARK: - Board

    @ViewBuilder
    private var board: some View {
        VStack(spacing: 14) {
            BoardView(
                position: model.position,
                orientation: model.puzzle?.sideToMove ?? .white,
                legalDestinations: model.legalDestinations,
                lastMove: model.lastMove,
                onMove: { from, to, kind in model.play(from: from, to: to, promotion: kind) }
            )
            .frame(maxWidth: column)

            verdict
                .frame(height: 22)

            // What the puzzle is made of, once it has been solved. Withheld
            // until then because "knight fork" is half the answer.
            Text(motifs)
                .appFont(size: 11)
                .tracking(1.6)
                .foregroundStyle(Theatre.ivoryFaint)
                .opacity(model.verdict == .solved ? 1 : 0)
                .animation(.easeOut(duration: 0.25), value: model.verdict)
                .frame(height: 14)
        }
    }

    private var motifs: String {
        guard let puzzle = model.puzzle else { return "" }
        return puzzle.themes
            .filter(Themes.isMotif)
            .prefix(3)
            .map { Themes.readable($0).uppercased() }
            .joined(separator: " · ")
    }

    @ViewBuilder
    private var verdict: some View {
        switch model.verdict {
        case .solved:
            Text(L.t("tactics.solved", "Solved"))
                .appFont(size: 14)
                .foregroundStyle(Theatre.good)
                .transition(.opacity)
                .task(id: model.index) {
                    try? await Task.sleep(for: .milliseconds(900))
                    withAnimation { model.advance() }
                }
        case .wrong:
            Text(L.t("common.tryAgain", "Try again"))
                .appFont(size: 14)
                .foregroundStyle(Theatre.warn)
        case .waiting:
            Text(model.isBusy
                ? L.t("tactics.opponentReplies", "Opponent replies…")
                : L.t("common.sideToPlay", "%@ to play", L.color(model.position.sideToMove)))
                .appFont(size: 13)
                .foregroundStyle(Theatre.ivoryFaint)
        }
    }

    // MARK: - The end of the demonstration

    private var finished: some View {
        Panel {
            Text(L.t("clip.thatIsTheSample", "That was six of them"))
                .appFont(size: 20)
                .foregroundStyle(Theatre.ivory)
                .padding(.bottom, 2)
            Text(L.t(
                "clip.fourteenThousandMore",
                "Brass Pawn has fourteen thousand more, chosen from what you have been finding hard rather than at random — and an engine that tells you what the stronger move was worth."
            ))
            .appFont(size: 14)
            .foregroundStyle(Theatre.ivoryDim)
            if model.invitation != nil {
                Text(L.t(
                    "clip.invitationKept",
                    "The invitation is kept. Install the app and it will be waiting."
                ))
                .appFont(size: 13)
                .foregroundStyle(Theatre.brass)
                .padding(.top, 2)
            }
        }
        .frame(maxWidth: column)
    }

    // MARK: - Footer

    /// The one control, and it is on screen from the first second to the last.
    /// Somebody who decides at puzzle two that they want the app should not
    /// have to finish puzzle six to be told where it is.
    private var footer: some View {
        Button {
            showsStoreOverlay = true
        } label: {
            Text(L.t("clip.getTheApp", "Get Brass Pawn"))
                .frame(maxWidth: .infinity)
        }
        .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
        .frame(maxWidth: column)
    }
}
