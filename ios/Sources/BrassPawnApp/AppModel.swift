import ChessCore
import ChessEngine
import ChessTraining
import Foundation
import Observation

/// Shared state: the engine, the content library and your progress.
///
/// One engine for the whole app, and only one at a time. Stockfish holds a
/// 104 MB network and a thread pool; a second instance would double both for no
/// benefit, since only one search can usefully run on a phone at a time. That
/// applies across engines too — switching builds the new one and lets the old
/// one go, rather than keeping both resident so the change is instant.
@MainActor
@Observable
public final class AppModel {
    public private(set) var library = ContentLibrary()
    /// False until the data files have been read. Screens need it to tell "no
    /// puzzles in this build" from "the puzzles have not arrived yet", which
    /// look identical from an empty array.
    public private(set) var isLibraryLoaded = false
    public private(set) var progress = TrainingProgress()
    public private(set) var engineState: EngineState = .starting

    public enum EngineState: Equatable {
        case starting
        case ready
        case failed(String)
    }

    /// Whichever engine the player chose. Replaced by `useEngine`, so screens
    /// must read it at the moment they search rather than capturing it once.
    ///
    /// Stands as a Stockfish until `start` reads the saved preference and builds
    /// the real one. A placeholder rather than an optional because every screen
    /// would otherwise have to unwrap it, and it is no less usable than the
    /// engine used to be at this point: networks are not loaded yet either way,
    /// so a search throws until `engineState` becomes `.ready`, which is what
    /// the screens already wait for.
    public private(set) var engine: any Engine = StockfishEngine()
    /// What `engine` currently is, so the settings can show the choice without
    /// asking the actor.
    public private(set) var engineChoice: EngineChoice = .stockfish
    /// The running engine's own account of itself, version and all.
    public var engineDescription: String { engine.capabilities.name }
    /// What has been bought. Held here so every screen asks the same object
    /// rather than each keeping its own idea of whether the training is paid
    /// for.
    public let store = SubscriptionStore()
    /// Game Center identity and matchmaking for online play.
    public let matchmaker = GameCenterMatchmaker()
    /// Rank lists, player directory and friends from the online service.
    let boards = OnlineBoards()
    /// Brass Pawn cross-platform online service (`/brasspawn/v1/`).
    let service = OnlineService()
    private let storage: ProgressStorage
    private var recordedServerGames: Set<String> = []

    public init(storage: ProgressStorage = .documents()) {
        self.storage = storage
        progress = storage.load() ?? TrainingProgress()
        matchmaker.service = service
        matchmaker.ratingLookup = { [weak self] control in
            let pool = RatedPool.online(minutes: control.minutes)
            return (self?.progress.rating(pool) ?? Glicko.starting, self?.progress.gamesPlayed(pool) ?? 0,
                    self?.progress.deviation(pool) ?? Glicko.newDeviation)
        }
        matchmaker.onAuthenticated = { [weak self] in
            Task { await self?.announceOnline() }
        }
        matchmaker.onServerResult = { [weak self] result, session in
            self?.recordServerOnlineResult(result, session: session)
        }
        service.onEvent = { [weak self] event in
            self?.handleServiceEvent(event)
        }
    }

    private func handleServiceEvent(_ event: OnlineEvent) {
        matchmaker.handleServiceEvent(event)
        switch event {
        case .friendsChanged:
            Task { [weak self] in
                guard let self else { return }
                self.heard(await self.boards.refreshFriends(using: self.service))
            }
        case .invited(let invite):
            guard matchmaker.session == nil, !answered.contains(invite.id) else { return }
            if !friendInvites.contains(where: { $0.id == invite.id }) {
                friendInvites.append(invite)
            }
        default:
            break
        }
    }

    func invite(_ player: BoardPlayer, on control: TimeControl) {
        #if canImport(GameKit)
        matchmaker.invite(player, on: control, from: boards)
        #else
        if boards.friendState(of: player) == .friend, let key = player.key {
            matchmaker.offerServiceFriend(key: key, alias: player.alias, timeControl: control)
        }
        #endif
    }

    /// Signed in to Game Center (or debug test player): log into `/brasspawn/v1/login`,
    /// start the `/events` long-poll, perform one-off rating carry-over from Game Center
    /// leaderboards where the service holds 0 games, and refresh lists & friends.
    func announceOnline() async {
        guard let login = try? await service.signIn() else { return }
        if onScreen || matchmaker.session != nil {
            service.startEvents()
        }
        let merged = await OnlineAPI.importRatingsIfNeeded(
            serverRecords: login.records,
            api: service.api
        ) { [boards] control in
            await boards.gameCenterRecord(on: control)
        }
        service.updateRecords(merged)
        for control in TimeControl.allCases {
            let record = merged[control.minutes] ?? .new
            update { $0.adopt(online: record, at: control) }
            if record.games > 0 {
                await boards.submit(record, for: control)
            }
        }
        sayPresence()
        watchOffers()
        await boards.refresh(using: service)
        heard(await boards.refreshFriends(using: service))
    }

    /// Record a game result decided and scored by `/brasspawn/v1/`, and mirror
    /// rated scores to Game Center leaderboards best-effort.
    func recordServerOnlineResult(_ result: OnlineGameResult, session: MatchSession?) {
        let gameKey = "\(result.match)#\(result.game)"
        guard recordedServerGames.insert(gameKey).inserted else { return }
        let control = TimeControl(rawValue: result.minutes) ?? session?.timeControl ?? .five
        let myColor = session?.myColor ?? .white
        let outcome: MatchResult.Outcome = switch result.winner {
        case "white": myColor == .white ? .win : .loss
        case "black": myColor == .black ? .win : .loss
        default: .draw
        }
        let opponentID = matchmaker.serviceMatch?.info.opponent.id ?? session?.opponent?.playerID
        update {
            $0.adopt(online: result.record, at: control)
            if result.unrated != "aborted" && result.unrated != "void" {
                $0.tally(online: outcome)
            }
            if result.rated, let opponentID {
                $0.noteRated(against: opponentID)
            }
        }
        ReviewManager.eventCreated()
        if result.rated {
            let displayAlias = service.alias.isEmpty ? matchmaker.localName : service.alias
            boards.show(game: control, mine: result.record, account: service.account, alias: displayAlias)
            Task { await boards.submit(result.record, for: control) }
            Task { [weak self] in
                guard let self else { return }
                await self.boards.refresh(using: self.service)
            }
        }
    }

    /// Fallback local scoring for friendly Game Center / debug loopback matches.
    func recordOnline(_ record: OnlineRecord, result: MatchResult, at control: TimeControl, against opponent: String?,
                      opponentAfter: OnlineRecord? = nil) {
        update {
            $0.adopt(online: record, at: control)
            $0.tally(online: result.outcome)
            if let opponent { $0.noteRated(against: opponent) }
        }
        ReviewManager.eventCreated()
        let displayAlias = service.alias.isEmpty ? matchmaker.localName : service.alias
        boards.show(game: control, mine: record, account: service.account, alias: displayAlias)
        Task { await boards.submit(record, for: control) }
    }

    func deleteOnlineAccount() async {
        matchmaker.leaveMatch()
        let deleted = await service.deleteAccount()
        guard deleted else { return }
        matchmaker.resetAfterAccountDeletion()
        boards.reset()
        friendInvites = []
        update { progress in
            for control in TimeControl.allCases {
                progress.adopt(online: .new, at: control)
            }
        }
    }

    // MARK: - Online now

    /// What this player is doing, as the players list is told it.
    var presenceStatus: PresenceStatus {
        if let session = matchmaker.session, case .playing = session.phase { return .playing(session.timeControl) }
        if case .searching(let control) = matchmaker.state { return .looking(control) }
        return .online
    }

    private var onScreen = false
    private var beacon: Task<Void, Never>?
    /// Whether `OnlineService` was last told this player is here.
    private var saidHere = false
    /// Refresh presence every minute while on screen; each "here" lasts five minutes.
    static let presenceInterval: Duration = .seconds(60)

    /// The app came on screen, or left it.
    func setOnScreen(_ active: Bool) {
        guard onScreen != active else { return }
        onScreen = active
        if active {
            if service.isSignedIn { service.startEvents() }
        } else if matchmaker.session == nil {
            matchmaker.cancelSearch()
            service.stopEvents()
        }
        sayPresence()
        watchOffers()
    }

    /// Say where this player is — at once, and then periodically while the app is
    /// on screen, signed in and showing them online — or that they have gone.
    func sayPresence() {
        beacon?.cancel()
        beacon = nil
        guard onScreen, progress.appearance.showsOnline, service.isSignedIn else {
            if saidHere {
                saidHere = false
                Task { await service.gone() }
            }
            return
        }
        saidHere = true
        beacon = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { return }
                self.heard(await self.service.here(self.presenceStatus))
                await self.boards.refreshPresence(using: self.service)
                try? await Task.sleep(for: Self.presenceInterval)
            }
        }
    }

    // MARK: - Games offered by friends

    private(set) var friendInvites: [FriendInvite] = []
    private var answered: Set<String> = []
    private var offerWatch: Task<Void, Never>?
    static let offerInterval: Duration = .seconds(30)

    func watchOffers() {
        offerWatch?.cancel()
        offerWatch = nil
        guard onScreen, service.isSignedIn else {
            friendInvites = []
            return
        }
        offerWatch = Task { [weak self] in
            var round = 0
            while !Task.isCancelled {
                guard let self else { return }
                if round % 10 == 0 {
                    self.heard(await self.boards.refreshFriends(using: self.service))
                } else if !self.boards.friends.isEmpty, self.matchmaker.session == nil {
                    self.heard(await self.service.invites())
                }
                round += 1
                try? await Task.sleep(for: Self.offerInterval)
            }
        }
    }

    func heard(_ offers: [FriendInvite]?) {
        guard let offers else { return }
        answered.formIntersection(offers.map(\.id))
        friendInvites = matchmaker.session == nil ? offers.filter { !answered.contains($0.id) } : []
    }

    func accept(_ offer: FriendInvite) {
        friendInvites.removeAll { $0.id == offer.id }
        answered.insert(offer.id)
        service.startEvents()
        Task {
            let ok = await service.answer(offer.id, accept: true)
            if !ok {
                matchmaker.notice = "unknown"
            }
        }
    }

    func decline(_ offer: FriendInvite) {
        friendInvites.removeAll { $0.id == offer.id }
        answered.insert(offer.id)
        Task { await service.answer(offer.id, accept: false) }
    }

    /// Claim one allowance unit. Most modes call this on the first answer or
    /// explicit run start; Tactics calls it on completion because its free unit
    /// is a completed puzzle rather than an attempt. Loading and browsing never
    /// count. Paid accounts are always admitted and accumulate no free usage.
    @discardableResult
    public func beginAttempt(_ activity: TrainingActivity, at now: Date = Date()) -> Bool {
        guard hasAllowance(for: activity, at: now) else { return false }
        consume(activity, at: now)
        ReviewManager.eventCreated()
        return true
    }

    /// Whether this activity may be attempted right now: paid accounts always,
    /// free accounts until the day's allowance is gone.
    public func hasAllowance(for activity: TrainingActivity, at now: Date = Date()) -> Bool {
        store.isPro || progress.freeRemaining(activity, at: now) > 0
    }

    /// Practice skips have their own daily allowance. They neither spend the
    /// completed-puzzle allowance nor the separate Rush attempt.
    @discardableResult
    public func useTacticsSkip(at now: Date = Date()) -> Bool {
        guard store.isPro || progress.freeTacticsSkipsRemaining(at: now) > 0 else { return false }
        guard !store.isPro else { return true }
        update { $0.recordFreeTacticsSkip(at: now) }
        return true
    }

    /// Count one use against the free allowance. A paid account spends nothing,
    /// so nothing is counted for it and the numbers stay meaningful if a
    /// subscription later lapses.
    private func consume(_ activity: TrainingActivity, at now: Date) {
        guard !store.isPro else { return }
        update { $0.recordFreeUse(of: activity, at: now) }
    }

    public func start() async {
        // Off the main actor: the library is a few megabytes of JSON, and
        // decoding it where the UI runs is the difference between the first
        // screen appearing at once and appearing after a blank pause.
        let resources = Bundle.main.resourceURL ?? URL(fileURLWithPath: ".")
        library = await Task.detached(priority: .userInitiated) {
            (try? ContentLibrary.load(from: resources)) ?? ContentLibrary()
        }.value
        isLibraryLoaded = true

        // Game Center, quietly: a player who is signed in on the device is
        // signed in here without being asked, so an invitation can reach them
        // — including the one whose notification opened the app. Nobody is
        // asked to sign in until they open online play.
        if case .signedOut = matchmaker.state { matchmaker.authenticate() }

        // The big network is the one over 50 MB; the small one is a few MB.
        // Sizes rather than names, because the names are pinned to the engine
        // version and change with every Stockfish release.
        guard let big = networkURL(matching: { $0 > 50_000_000 }),
              let small = networkURL(matching: { $0 < 50_000_000 })
        else {
            engineState = .failed(L.t("engine.networksMissing", "The engine networks are missing from the app bundle."))
            return
        }

        await store.prepare()

        networks = (big: big, small: small)
        await useEngine(progress.appearance.engine)
    }

    /// Where the Stockfish networks were found, kept so the engine can be built
    /// again if the player switches back to it.
    private var networks: (big: URL, small: URL)?

    /// Build the chosen engine and make it the one the app searches with.
    ///
    /// The old engine is stopped before it is released. Releasing it alone would
    /// eventually do the same — both actors destroy their C handle in `deinit`,
    /// and both bridges stop and join the search first — but "eventually" here
    /// means whenever the last in-flight search lets go of the actor, and there
    /// is no reason to leave a search running for a position nobody will be
    /// shown.
    public func useEngine(_ choice: EngineChoice) async {
        let previous = engine
        engineState = .starting

        do {
            engine = try await build(choice, hashMB: 128)
        } catch let failure as EngineBuildFailure {
            engineState = .failed(failure.message)
            return
        } catch {
            engineState = .failed(error.localizedDescription)
            return
        }

        // Unconditionally: `engine` has just been replaced by a new object, so
        // `previous` is always the one being let go, whatever it was. Stopping
        // an engine that is not searching does nothing.
        await previous.stop()
        engineChoice = choice
        engineState = .ready
    }

    private struct EngineBuildFailure: Error { let message: String }

    /// Build one engine, ready to search.
    ///
    /// Threads are capped below the core count: two are left for the app
    /// itself, because a search that starves the UI thread makes the board feel
    /// broken, which costs more than the extra depth buys — and the cap keeps a
    /// long analysis from cooking the phone.
    private func build(_ choice: EngineChoice, hashMB: Int) async throws -> any Engine {
        let built: any Engine
        switch choice {
        case .stockfish:
            guard let networks else {
                throw EngineBuildFailure(message: L.t("engine.networksMissing", "The engine networks are missing from the app bundle."))
            }
            let stockfish = StockfishEngine()
            try await stockfish.loadNetworks(big: networks.big, small: networks.small)
            built = stockfish
        case .reckless:
            guard let network = Bundle.main.url(forResource: "reckless", withExtension: "nnue") else {
                throw EngineBuildFailure(message: L.t("engine.networksMissing", "The engine networks are missing from the app bundle."))
            }
            built = try RecklessEngine(network: network)
        }

        let cores = ProcessInfo.processInfo.activeProcessorCount
        await built.setOption("Threads", String(max(1, min(4, cores - 2))))
        await built.setOption("Hash", String(hashMB))
        return built
    }

    /// The engine that is not the chosen one, built on demand and kept.
    ///
    /// Only the free board asks for this, where each side can be handed to a
    /// different engine and both are alive at once. It gets a quarter of the
    /// chosen engine's hash: two full-sized tables is a quarter of a gigabyte
    /// on a phone, and this one is playing a game rather than analysing a
    /// tournament.
    private var spare: (choice: EngineChoice, engine: any Engine)?

    /// An engine of a particular kind, whichever object that turns out to be.
    ///
    /// Returns nil when it cannot be built — Stockfish without its networks —
    /// so the caller can leave the side where it is rather than pretend.
    public func engine(for choice: EngineChoice) async -> (any Engine)? {
        if choice == engineChoice, engineState == .ready { return engine }
        if let spare, spare.choice == choice { return spare.engine }

        guard let built = try? await build(choice, hashMB: 32) else { return nil }
        // One spare is enough: with two kinds of engine there is only ever one
        // that is not the chosen one.
        if let previous = spare?.engine { await previous.stop() }
        spare = (choice, built)
        return built
    }

    /// Let the spare go.
    ///
    /// Called when the free board closes. A Stockfish kept alive is its
    /// networks kept in memory — a hundred megabytes for a screen nobody is
    /// looking at.
    public func releaseSpare() async {
        guard let spare else { return }
        await spare.engine.stop()
        self.spare = nil
    }

    /// Record the choice and act on it. The settings call this rather than
    /// writing to `appearance` directly, so the two cannot disagree.
    public func chooseEngine(_ choice: EngineChoice) async {
        guard choice != engineChoice else { return }
        await useEngine(choice)
        // Saved only once it is true. Building an engine can fail — Stockfish
        // needs its networks off the bundle — and in that case the app is still
        // playing the previous one. Persisting the choice anyway would leave the
        // setting describing an engine that is not running, and would make the
        // next launch fail the same way with nothing said about it.
        guard engineChoice == choice else { return }
        update { $0.appearance.engine = choice }
    }

    /// Stockfish's two networks, found by size rather than name: the file names
    /// are pinned to the Stockfish version and change whenever it is updated.
    ///
    /// The `nn-` prefix is Stockfish's own and is what keeps this from picking up
    /// Reckless's network, which is also a .nnue in the same directory and also
    /// well over the threshold that distinguishes the big net from the small one.
    private func networkURL(matching predicate: (Int) -> Bool) -> URL? {
        guard let urls = Bundle.main.urls(forResourcesWithExtension: "nnue", subdirectory: nil) else {
            return nil
        }
        return urls.filter { $0.lastPathComponent.hasPrefix("nn-") }.first { url in
            let size = (try? FileManager.default.attributesOfItem(atPath: url.path)[.size]) as? Int
            return predicate(size ?? 0)
        }
    }

    public func update(_ mutate: (inout TrainingProgress) -> Void) {
        mutate(&progress)
        storage.save(progress)
    }

    public func resetProgress() {
        progress = TrainingProgress()
        storage.save(progress)
    }
}

/// Progress on disk. A single JSON file rather than UserDefaults: the history
/// grows past what defaults are meant for, and a file is trivial to inspect,
/// back up or delete.
public struct ProgressStorage: Sendable {
    let url: URL

    public static func documents() -> ProgressStorage {
        let directory = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask).first
            ?? FileManager.default.temporaryDirectory
        try? FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        return ProgressStorage(url: directory.appendingPathComponent("progress.json"))
    }

    public func load() -> TrainingProgress? {
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(TrainingProgress.self, from: data)
    }

    public func save(_ progress: TrainingProgress) {
        guard let data = try? JSONEncoder().encode(progress) else { return }
        try? data.write(to: url, options: .atomic)
    }
}
