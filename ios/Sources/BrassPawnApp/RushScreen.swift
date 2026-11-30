import ChessCore
import ChessTraining
import Observation
import SwiftUI


@MainActor
@Observable
final class RushModel {
    enum Phase: Equatable { case setup, running, finished }

    private(set) var phase = Phase.setup
    private(set) var run: RushRun?
    private(set) var puzzle: Puzzle?
    private(set) var position = Position()
    private(set) var legalDestinations: [Square: [Square]] = [:]
    private(set) var lastMove: (from: Square, to: Square)?
    private(set) var remaining: TimeInterval = 0
    private(set) var flash: Flash?
    private(set) var summary: RushRun?

    var settings = RushSettings()

    /// Brief feedback between puzzles — a run has no room for a paragraph.
    struct Flash: Equatable {
        let solved: Bool
        let text: String
    }

    private var step = 0
    private var used: Set<String> = []
    var onFinish: ((RushRun) -> Void)?
    private var ticker: Task<Void, Never>?
    private var library: [Puzzle] = []
    private var practiceRating = 1200

    var isRunning: Bool { phase == .running }
    var orientation: PieceColor { puzzle?.sideToMove ?? .white }

    var clockText: String {
        let seconds = Int(remaining.rounded(.up))
        return String(format: "%d:%02d", seconds / 60, seconds % 60)
    }

    /// Red for the last thirty seconds, so the clock is felt as well as read.
    var clockIsUrgent: Bool { remaining <= 30 }

    func start(library: [Puzzle], practiceRating: Int) {
        self.library = library
        self.practiceRating = practiceRating
        used = []
        summary = nil
        flash = nil
        run = RushRun(settings: settings)
        remaining = settings.duration
        phase = .running
        advance()

        ticker?.cancel()
        ticker = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(200))
                guard !Task.isCancelled, let self, let run = self.run, self.phase == .running else { return }
                self.remaining = run.remaining()
                if !run.hasTimeLeft() { self.finish() }
            }
        }
    }

    func stop() {
        ticker?.cancel()
        ticker = nil
        if phase == .running { finish() }
    }

    func reset() {
        ticker?.cancel()
        ticker = nil
        phase = .setup
        run = nil
        puzzle = nil
        summary = nil
        flash = nil
    }

    /// @returns true when the attempt finished the puzzle, with the outcome.
    func play(from: Square, to: Square, promotion: PieceKind?) async -> Bool? {
        guard phase == .running, let puzzle, step < puzzle.solution.count else { return nil }

        let expected = puzzle.solution[step]
        let attempted = "\(from)\(to)\(promotion?.letter.description ?? "")"
        guard attempted == expected || "\(from)\(to)" == String(expected.prefix(4)) else {
            return conclude(solved: false)
        }

        apply(uci: expected)
        step += 1
        if step >= puzzle.solution.count { return conclude(solved: true) }

        legalDestinations = [:]
        try? await Task.sleep(for: .milliseconds(260))
        guard phase == .running, let current = self.puzzle, step < current.solution.count else { return nil }
        apply(uci: current.solution[step])
        step += 1

        if step >= current.solution.count { return conclude(solved: true) }
        refreshDestinations()
        return nil
    }

    private func conclude(solved: Bool) -> Bool {
        guard var current = run else { return solved }
        current.record(solved: solved, rating: puzzle?.rating ?? 1200)
        run = current

        flash = Flash(
            solved: solved,
            text: solved
                ? (current.streak >= 3
                    ? L.t("rush.inARow", "%lld in a row", current.streak)
                    : L.t("tactics.solved", "Solved"))
                : L.t("rush.missedLeft", "Missed — %lld left", RushRun.allowedMisses - current.missed)
        )

        if current.isOver || !current.hasTimeLeft() {
            finish()
        } else {
            advance()
        }
        return solved
    }

    private func advance() {
        guard let current = run else { return }
        let next = ItemSelector.nextRushPuzzle(
            from: library,
            targetRating: current.targetRating(practiceRating: practiceRating),
            excluding: used
        )
        guard let next, let start = Position(fen: next.fen) else {
            finish()
            return
        }
        used.insert(next.id)
        puzzle = next
        position = start
        step = 0
        lastMove = nil
        refreshDestinations()
    }

    private func finish() {
        ticker?.cancel()
        ticker = nil
        guard phase == .running else { return }
        summary = run
        phase = .finished
        if let run { onFinish?(run) }
        legalDestinations = [:]
    }

    private func apply(uci: String) {
        guard let move = Move(uci: uci), let made = position.make(move) else { return }
        lastMove = (from: made.from, to: made.to)
    }

    private func refreshDestinations() {
        var map: [Square: [Square]] = [:]
        for move in position.legalMoves() { map[move.from, default: []].append(move.to) }
        legalDestinations = map
    }
}

struct RushScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(ActivityGuard.self) private var activity
    @State private var model = RushModel()
    @State private var exhausted = false

    private var material: MaterialBalance { MaterialBalance(model.position) }

    var body: some View {
        Group {
            switch model.phase {
            case .setup: setup
            case .running, .finished: playing
            }
        }
        .overlay {
            if let summary = model.summary, model.phase == .finished {
                RushSummary(onTryAgain: startRun, run: summary, app: app)
                    .transition(.opacity.combined(with: .scale(scale: 0.97)))
            }
        }
        .allowanceGate(
            activity: .rush,
            hasStartedAttempt: model.phase != .setup,
            wasDenied: exhausted
        )
        .animation(.easeOut(duration: 0.2), value: model.phase)
        .onDisappear {
            model.stop()
            activity.release()
        }
        .onChange(of: model.isRunning) { _, running in
            if running {
                activity.hold(
                    title: L.t("rush.endYourRun", "End your run?"),
                    reason: L.t("rush.theClockIsStillGoing", "The clock is still going. Leaving now ends the run and keeps the score so far.")
                )
            } else {
                activity.release()
            }
        }
    }

    private var setup: some View {
        ScrollView {
            VStack(spacing: 14) {
                Card {
                    Text(L.t("rush.rush", "Rush")).appFont(size: 22, weight: .semibold)
                    Text(L.t("rush.solveAsManyAsYou", "Solve as many as you can before the clock runs out. Puzzles start easy and get harder as you go. Three misses ends the run."))
                        .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)

                    BrassSegmentedPicker(
                        L.t("rush.time", "Time"),
                        selection: Binding(
                            get: { model.settings.duration },
                            set: { model.settings.duration = $0 }
                        ),
                        options: RushSettings.choices
                    ) { choice in
                        Text(RushSettings.label(for: choice))
                    }
                    .padding(.top, 4)

                    Button(L.t("rush.startRun", "Start run")) { startRun() }
                    .buttonStyle(PillButtonStyle(emphasis: .solid))
                    .frame(maxWidth: .infinity)
                    .padding(.top, 6)
                }

                if !records.isEmpty {
                    Card {
                        Text(L.t("rush.yourBest", "Your best")).appFont(.caption).textCase(.uppercase).foregroundStyle(Theatre.ivoryDim)
                        ForEach(records, id: \.key) { entry in
                            HStack {
                                Text(RushSettings.label(for: TimeInterval(entry.key)))
                                Spacer()
                                Text(L.t("rush.recordLine", "%lld solved · best streak %lld", entry.value.solved, entry.value.bestStreak))
                                    .foregroundStyle(Theatre.ivoryDim)
                                    .monospacedDigit()
                            }
                            .appFont(.footnote)
                        }
                    }
                }
            }
            .padding(12)
        }
    }

    /// Five runs a day on the free tier, the same as every other kind of
    /// training — `dailyFreeLimit` is one number. The clock is the whole point of Rush, so
    /// the check happens before it starts rather than in the middle of one.
    private func startRun() {
        guard app.beginAttempt(.rush) else {
            // A finished free run has already spent today's Rush allowance.
            // Remove its result overlay so the shared allowance modal can take
            // over; Pro accounts pass beginAttempt and start immediately.
            model.reset()
            exhausted = true
            return
        }
        exhausted = false
        model.onFinish = { [app] run in
            app.update {
                $0.record(
                    rush: RushRecord(
                        solved: run.solved, bestStreak: run.bestStreak,
                        duration: run.settings.duration, achievedAt: Date()
                    ),
                    attempts: run.attempts
                )
            }
        }
        model.start(
            library: app.library.puzzles,
            // Its own rating, so a run is pitched at how you solve *against a
            // clock* rather than at how you solve with all afternoon.
            practiceRating: app.progress.rating(
                .rush(minutes: Int(model.settings.duration) / 60)
            )
        )
    }

    private var records: [(key: Int, value: RushRecord)] {
        app.progress.rushRecordsByDuration.sorted { $0.key < $1.key }
    }

    private var playing: some View {
        TrainingLayout { width in
            BoardStage(
                width: width,
                top: PlayerBar(
                    name: L.t("rush.puzzle", "Puzzle"),
                    rating: model.puzzle?.rating,
                    color: model.orientation.opponent,
                    material: material
                ),
                bottom: PlayerBar(
                    name: L.t("rush.you", "You"),
                    rating: app.progress.rating(.tactics),
                    color: model.orientation,
                    material: material
                )
            ) {
                GameBoard(
                    position: model.position,
                    orientation: model.orientation,
                    legalDestinations: model.legalDestinations,
                    lastMove: model.lastMove,
                    onMove: { from, to, promotion in
                        Task { _ = await model.play(from: from, to: to, promotion: promotion) }
                    }
                )
            }
        } panel: {
            scoreboard
        } controls: {
            ActionBar(items: [
                ActionItem(title: L.t("rush.endRun", "End run"), iconName: "stop.circle", emphasis: .destructive) {
                    model.stop()
                },
            ])
        }
    }

    private var scoreboard: some View {
        Card {
            HStack(alignment: .firstTextBaseline) {
                Text(model.clockText)
                    .appFont(size: 34, weight: .semibold)
                    .monospacedDigit()
                    .foregroundStyle(model.clockIsUrgent ? Theatre.bad : Theatre.ivory)
                    .contentTransition(.numericText(countsDown: true))

                Spacer()

                VStack(alignment: .trailing, spacing: 2) {
                    Text("\(model.run?.solved ?? 0) / \(model.settings.target)")
                        .appFont(size: 22, weight: .semibold).monospacedDigit()
                    Text(missesText).appFont(.caption).foregroundStyle(Theatre.ivoryDim)
                }
            }

            if let flash = model.flash {
                Label {
                    Text(flash.text)
                } icon: {
                    BrassIcon(flash.solved ? "checkmark.circle.fill" : "xmark.circle.fill", size: 18)
                }
                    .appFont(.footnote, weight: .medium)
                    .foregroundStyle(flash.solved ? Theatre.good : Theatre.bad)
                    .transition(.opacity)
                    .id(flash.text)
            }

            if let puzzle = model.puzzle {
                Text(L.t("common.sideToPlay", "%@ to play", L.color(puzzle.sideToMove)))
                    .appFont(.subheadline, weight: .medium)
            }
        }
        .animation(.easeOut(duration: 0.2), value: model.flash)
    }

    private var missesText: String {
        let missed = model.run?.missed ?? 0
        let left = RushRun.allowedMisses - missed
        return L.t("rush.remainingMisses", "Mistakes remaining: %lld", left)
    }

}

struct RushSummary: View {
    let onTryAgain: () -> Void
    let run: RushRun
    let app: AppModel


    var body: some View {
        BrassModalBackdrop {
            BrassModalPanel(tint: run.completedTarget ? Theatre.warn : Theatre.brass) {
                HStack(spacing: 12) {
                    BrassIcon(run.completedTarget ? "trophy.fill" : "flag.checkered", size: 34)
                        .foregroundStyle(run.completedTarget ? Theatre.warn : Theatre.brass)
                    Text(headline).appFont(.title2, weight: .semibold)
                    Spacer(minLength: 0)
                }

                HStack(spacing: 28) {
                    stat("\(run.solved)", L.t("progress.solved", "Solved"))
                    stat("\(run.bestStreak)", L.t("rush.bestStreak", "Best streak"))
                    stat("\(run.missed)", L.t("rush.missed", "Missed"))
                }
                .frame(maxWidth: .infinity)

                if let best = app.progress.rushRecordsByDuration[Int(run.settings.duration)],
                   run.solved >= best.solved {
                    Label {
                        Text(L.t("rush.newPersonalBest", "New personal best"))
                    } icon: {
                        BrassIcon("sparkles", size: 20)
                    }
                        .appFont(.footnote, weight: .medium)
                        .foregroundStyle(Theatre.warn)
                }

                Button(L.t("common.tryAgain", "Try again"), action: onTryAgain)
                    .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                    .frame(maxWidth: .infinity)
            }
        }

    }

    private var headline: String {
        if run.completedTarget { return L.t("rush.allDone", "All %lld done", run.settings.target) }
        if run.endedByMisses { return L.t("rush.threeMisses", "Three misses") }
        return L.t("rush.time", "Time")
    }

    private func stat(_ value: String, _ label: String) -> some View {
        VStack(spacing: 2) {
            Text(value).appFont(.title, weight: .semibold).monospacedDigit()
            Text(label).appFont(.caption).foregroundStyle(Theatre.ivoryDim)
        }
    }
}
