import ChessTraining
import Foundation
import Observation
#if canImport(GameKit)
@preconcurrency import GameKit
#endif
#if canImport(UIKit)
import UIKit
#endif
import SwiftUI

/// Matchmaking and games run on the Brass Pawn service. Game Center supplies login identity.
@MainActor
@Observable
public final class GameCenterMatchmaker: NSObject {
    public enum State: Equatable {
        case signedOut
        case authenticating
        case ready
        case searching(TimeControl)
        case connected
        case failed(String)
    }

    public private(set) var state: State = .signedOut
    public private(set) var localName = L.t("common.you", "You")
    public private(set) var localPlayerID = "local"
    public private(set) var status = L.t("online.signInPrompt", "Sign in to Game Center to play online.")
    /// The session for the match in progress, once one is connected.
    public private(set) var session: MatchSession?
    /// Active service match driver when playing through `/brasspawn/v1/`.
    public private(set) var serviceMatch: OnlineMatchDriver?
    /// Active 6-character invitation code waiting in the lobby.
    public private(set) var activeInviteCode: OnlineInviteCode?
    /// One-shot error code (`"unknown"`, `"own-code"`, `"busy"`, `"offline"`) for the lobby alert.
    public var notice: String?
    /// Set when Game Center wants to show its sign-in screen.
    public var pendingAuthController: AuthControllerItem?

    public struct AuthControllerItem: Identifiable {
        public let id = UUID()
        #if canImport(UIKit)
        public let controller: UIViewController
        #endif
    }

    /// Reference to the online service, wired by `AppModel`.
    public weak var service: OnlineService?

    public var onMatchFinished: ((MatchResult) -> Void)?
    public var onServerResult: ((OnlineGameResult, MatchSession?) -> Void)?
    public var onAuthenticated: (() -> Void)?
    public var onRoomJoined: (() -> Void)?
    public var onInviteAccepted: (() -> Void)?

    public private(set) var invitee: String?
    private(set) var offeredFriendKey: String?
    private var offerWaitTask: Task<Void, Never>?
    private var timeControl: TimeControl = .five

    public var isAuthenticated: Bool {
        if case .signedOut = state { return false }
        if case .authenticating = state { return false }
        if case .failed = state { return false }
        return true
    }

    public var canInvite: Bool {
        if service?.isSignedIn == true { return true }
        return isAuthenticated && localPlayerID != "local"
    }

    public var isServiceMatch: Bool {
        serviceMatch != nil && session === serviceMatch?.session
    }

    public var serviceResult: OnlineGameResult? {
        serviceMatch?.latestResult
    }

    public var isOpponentConnected: Bool {
        serviceMatch?.opponentConnected ?? true
    }

    public var isMatchClosed: Bool {
        serviceMatch?.isClosed ?? false
    }


    private static let offerTimeoutSeconds: Double = 125

    public override init() { super.init() }

#if DEBUG
    private var _loopback: LoopbackMatch?
#endif

    // MARK: - Authentication

    public func authenticate() {
        #if DEBUG
        if let testPlayer = OnlineDebugOptions.current.testPlayer {
            localPlayerID = "T:test-\(testPlayer)"
            localName = testPlayer
            pendingAuthController = nil
            if session == nil {
                state = .ready
                status = L.t("online.signedInAs", "Signed in as %@.", testPlayer)
            }
            onAuthenticated?()
            return
        }
        #endif

        #if canImport(GameKit)
        state = .authenticating
        GKLocalPlayer.local.authenticateHandler = { [weak self] controller, error in
            Task { @MainActor in
                guard let self else { return }
                #if canImport(UIKit)
                if let controller {
                    self.pendingAuthController = AuthControllerItem(controller: controller)
                    self.status = L.t("online.signInPrompt", "Sign in to Game Center to play online.")
                    return
                }
                #endif
                if let error {
                    self.state = .failed(error.localizedDescription)
                    self.status = error.localizedDescription
                    return
                }
                guard GKLocalPlayer.local.isAuthenticated else {
                    self.state = .signedOut
                    self.status = L.t("online.signInCancelled", "Game Center sign-in was cancelled.")
                    return
                }
                self.localPlayerID = GKLocalPlayer.local.gamePlayerID
                self.localName = GKLocalPlayer.local.alias
                self.pendingAuthController = nil
                if case .authenticating = self.state {
                    self.state = .ready
                    self.status = L.t("online.signedInAs", "Signed in as %@.", self.localName)
                }
                self.onAuthenticated?()
            }
        }
        #else
        state = .failed(L.t("online.offline", "The server cannot be reached. Check the connection and try again."))
        status = L.t("online.offline", "The server cannot be reached. Check the connection and try again.")
        #endif
    }

    private func ensureServiceReady() async throws -> OnlineService {
        guard let service else {
            throw OnlineError(status: 503, code: "unavailable")
        }
        if !service.isSignedIn {
            let login = try await service.signIn()
            if !login.alias.isEmpty {
                localName = login.alias
            }
        }
        service.startEvents()
        return service
    }

    // MARK: - Open Matchmaking & App Clip Invitations

    public func findOpponent(timeControl: TimeControl) {
        guard isAuthenticated else {
            authenticate()
            return
        }
        self.timeControl = timeControl
        // Open matchmaking goes through the Brass Pawn backend service (`POST /seek`).
        guard session == nil else {
            notice = "busy"
            return
        }
        cancelServiceInvite()
        withdrawFriendOffer()
        invitee = nil
        state = .searching(timeControl)
        status = L.t("online.searchingTapToCancel", "Searching — tap to cancel")

        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let svc = try await self.ensureServiceReady()
                guard case .searching(let current) = self.state, current == timeControl else { return }
                try await svc.api.seek(minutes: timeControl.minutes)
            } catch {
                if case .searching = self.state {
                    self.state = .ready
                }
                self.recordFailure(error)
            }
        }
    }

    // MARK: - Service Invite Codes (`/invite/*`)

    public func createServiceInvite(timeControl: TimeControl) {
        guard session == nil else {
            notice = "busy"
            return
        }
        if case .searching = state { cancelSearch() }
        self.timeControl = timeControl
        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let svc = try await self.ensureServiceReady()
                let created = try await svc.api.createInvite(minutes: timeControl.minutes)
                self.activeInviteCode = created
                #if DEBUG
                try? Data(created.code.utf8).write(
                    to: URL.documentsDirectory.appending(path: "debug-invite-code.txt"),
                    options: .atomic
                )
                #endif
            } catch {
                self.recordFailure(error)
            }
        }
    }

    func enterRoom(_ room: OnlineInviteCode) {
        guard session == nil else { return }
        activeInviteCode = room
        onRoomJoined?()
    }

    func updateRoom(_ room: OnlineInviteCode, action: String, ready: Bool = false) async {
        guard activeInviteCode == room, let service else { return }
        do {
            let updated = try await service.api.roomAction(action, room: room, ready: ready)
            guard activeInviteCode == room else { return }
            if let updated {
                if updated.guest?.isEmpty == false, offeredFriendKey != nil { cancelRoomFriendOffer() }
                activeInviteCode = updated
            } else if action == "leave" {
                cancelRoomFriendOffer()
                activeInviteCode = nil
            }
        } catch let error as OnlineError where error.status == 404 {
            guard activeInviteCode?.code == room.code else { return }
            cancelRoomFriendOffer()
            activeInviteCode = nil
        } catch {
            if action != "status", activeInviteCode?.code == room.code { recordFailure(error) }
        }
    }

    public func cancelServiceInvite() {
        guard let room = activeInviteCode else { return }
        activeInviteCode = nil
        Task {
            if room.host != nil { _ = try? await service?.api.roomAction("leave", room: room) }
            else { try? await service?.api.cancelInvite() }
        }
    }

    public func joinServiceInvite(code: String) {
        guard let normalized = Invitation.normalizedInviteCode(code) else {
            notice = "unknown"
            return
        }
        guard session == nil else {
            notice = "busy"
            return
        }
        if case .searching = state { cancelSearch() }
        cancelServiceInvite()
        Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let svc = try await self.ensureServiceReady()
                if let room = try await svc.api.joinInvite(code: normalized) { self.enterRoom(room) }
            } catch {
                self.recordFailure(error)
            }
        }
    }

    // MARK: - Service Friend Offers & Game Center Native Invites

    public func offerServiceFriend(key: String, alias: String, timeControl: TimeControl, inRoom room: OnlineInviteCode) {
        guard session == nil else {
            notice = "busy"
            return
        }
        guard activeInviteCode == room, room.host != nil, room.host == service?.account,
              room.guest?.isEmpty != false, room.minutes == timeControl.minutes, offeredFriendKey == nil else { return }

        self.timeControl = timeControl
        invitee = alias
        offeredFriendKey = key
        state = .searching(timeControl)
        status = L.t("online.inviting", "Inviting %@…", alias)

        offerWaitTask = Task { @MainActor [weak self] in
            guard let self else { return }
            do {
                let svc = try await self.ensureServiceReady()
                try Task.checkCancellation()
                try await svc.api.offerGame(to: key, minutes: timeControl.minutes, room: room.code)
                try? await Task.sleep(for: .seconds(Self.offerTimeoutSeconds))
                guard !Task.isCancelled else { return }
                if self.session == nil, self.offeredFriendKey == key {
                    self.gaveUp(on: alias)
                }
            } catch {
                guard !Task.isCancelled else { return }
                if case .searching = self.state, self.offeredFriendKey == key {
                    self.offeredFriendKey = nil
                    self.invitee = nil
                    self.state = .ready
                }
                self.recordFailure(error)
            }
        }
    }

    private func withdrawFriendOffer() {
        offerWaitTask?.cancel()
        offerWaitTask = nil
        if let key = offeredFriendKey {
            offeredFriendKey = nil
            Task { await service?.cancelOffer(to: key) }
        }
    }

    private func recordFailure(_ error: Error) {
        if let onlineError = error as? OnlineError {
            switch onlineError.code {
            case "no-invite", "unknown", "invite-unknown":
                notice = "unknown"
            case "own-code":
                notice = "own-code"
            case "in-match", "opponent-busy", "busy":
                notice = "busy"
            default:
                notice = "offline"
            }
            status = L.t("online.offline", "The server cannot be reached. Check the connection and try again.")
        } else {
            notice = "offline"
            status = L.t("online.offline", "The server cannot be reached. Check the connection and try again.")
        }
    }

    // MARK: - Service Event Stream Handling

    public func restoreServiceMatch(_ matchState: OnlineMatchState) {
        guard let svc = service,
              session == nil,
              matchState.phase == "playing" else { return }
        let myAccount = svc.account ?? localPlayerID
        let myAlias = svc.alias.isEmpty ? localName : svc.alias
        if !myAlias.isEmpty {
            localName = myAlias
        }
        let driver = OnlineMatchDriver(info: matchState.info, account: myAccount, alias: myAlias, api: svc.api)
        serviceMatch = driver
        session = driver.session
        timeControl = driver.session.timeControl
        state = .connected
        status = L.t("online.connected", "Connected.")
        driver.restore(from: matchState, account: myAccount)
    }

    public func handleServiceEvent(_ event: OnlineEvent) {
        switch event {
        case .matched(let info):
            guard let svc = service, serviceMatch?.info.id != info.id else { return }
            offerWaitTask?.cancel()
            offerWaitTask = nil
            offeredFriendKey = nil
            invitee = nil
            activeInviteCode = nil
            serviceMatch?.shutdown()

            let myAccount = svc.account ?? localPlayerID
            let myAlias = svc.alias.isEmpty ? localName : svc.alias
            if !myAlias.isEmpty {
                localName = myAlias
            }
            let driver = OnlineMatchDriver(info: info, account: myAccount, alias: myAlias, api: svc.api)
            serviceMatch = driver
            session = driver.session
            timeControl = driver.session.timeControl
            state = .connected
            status = L.t("online.connected", "Connected.")
            if !info.open {
                onInviteAccepted?()
            }
            driver.begin()

        case .packet, .peer, .matchEnded:
            serviceMatch?.handle(event)

        case .result(let res):
            serviceMatch?.handle(event)
            onServerResult?(res, serviceMatch?.session)

        case .seekEnded:
            if case .searching = state, offeredFriendKey == nil {
                state = .ready
                status = L.t("online.noOpponentFound", "No opponent was found.")
            }

        case .inviteDeclined(let from):
            if offeredFriendKey == from {
                let alias = invitee ?? L.t("online.opponent", "Opponent")
                offerWaitTask?.cancel()
                offerWaitTask = nil
                offeredFriendKey = nil
                invitee = nil
                state = .ready
                status = L.t("online.inviteDeclined", "%@ cannot play right now.", alias)
            }

        case .friendsChanged, .invited:
            break
        }
    }

    public private(set) var now = Date()

    public func tick(now: Date) {
        self.now = now
        session?.tick(now: now)
#if DEBUG
        loopback?.theirs.tick(now: now)
#endif
    }

    public var currentTimeControl: TimeControl {
        session?.timeControl ?? timeControl
    }

    public func gaveUp(on name: String) {
        guard case .searching = state else { return }
        if activeInviteCode != nil { cancelRoomFriendOffer() } else { cancelSearch() }
        status = L.t("online.inviteDeclined", "%@ cannot play right now.", name)
    }

    public func cancelRoomFriendOffer() {
        guard activeInviteCode != nil, offeredFriendKey != nil else { return }
        withdrawFriendOffer()
        invitee = nil
        state = .ready
    }

    public func cancelSearch() {
        let wasOfferedFriend = offeredFriendKey != nil
        withdrawFriendOffer()
        cancelServiceInvite()
        if !wasOfferedFriend {
            Task { try? await service?.api.cancelSeek() }
        }
        invitee = nil
        guard isAuthenticated else { return }
        if session == nil {
            state = .ready
            status = L.t("online.searchCancelled", "Search cancelled.")
        }
    }

    public func leaveMatch() {
        if let current = serviceMatch {
            let matchID = current.info.id
            let api = service?.api
            current.shutdown()
            serviceMatch = nil
            session = nil
            Task {
                if let goodbye = try? JSONEncoder().encode(MatchPacket.goodbye) {
                    try? await api?.send(match: matchID, packet: goodbye)
                }
                try? await api?.leave(match: matchID)
            }
        } else {
            session?.leave()
            session = nil
        }
#if DEBUG
        loopback = nil
#endif
        if isAuthenticated {
            state = .ready
            status = L.t("online.signedInAs", "Signed in as %@.", localName)
        }
    }

    public func resetAfterAccountDeletion() {
        serviceMatch?.shutdown()
        serviceMatch = nil
        activeInviteCode = nil
        withdrawFriendOffer()
        session = nil
        if isAuthenticated {
            state = .ready
        }
    }

#if DEBUG
    public var isLoopback: Bool { loopback != nil && session === loopback?.mine }

    public func startLoopbackMatch(timeControl: TimeControl, rating: Int, games: Int) {
        let harness = LoopbackMatch(timeControl: timeControl, rating: rating, games: games)
        loopback = harness
        session = harness.mine
        state = .connected
        status = L.t("online.localTestGame", "Local test game")
        harness.begin()
    }

    private var loopback: LoopbackMatch? {
        get { _loopback }
        set { _loopback = newValue }
    }

    public func offerDrawFromLoopback() {
        loopback?.theirs.offerDraw()
    }

    public func resignAndAskForRematchFromLoopback() {
        loopback?.theirs.resign()
        loopback?.theirs.offerRematch()
    }
#endif

}

#if canImport(UIKit)
struct HostedController: UIViewControllerRepresentable {
    let controller: UIViewController

    func makeUIViewController(context: Context) -> UIViewController { controller }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
#endif

#if DEBUG
@MainActor
final class LoopbackMatch {
    let mine: MatchSession
    let theirs: MatchSession

    private final class LoopbackLink: MatchTransport {
        weak var peer: MatchSession?
        func send(_ data: Data) {
            let peer = self.peer
            Task { @MainActor in peer?.receive(data) }
        }
    }

    private let myLink = LoopbackLink()
    private let theirLink = LoopbackLink()
    private var play: Task<Void, Never>?

    init(timeControl: TimeControl, rating: Int, games: Int) {
        mine = MatchSession(
            transport: myLink,
            me: .init(playerID: "local", name: L.t("common.you", "You"), rating: rating, games: games),
            isHost: true, timeControl: timeControl
        )
        theirs = MatchSession(
            transport: theirLink,
            me: .init(playerID: "sparring", name: L.t("common.sparringBot", "Sparring bot"), rating: 1200, games: 40),
            isHost: false, timeControl: timeControl
        )
        myLink.peer = theirs
        theirLink.peer = mine
    }

    func begin() {
        theirs.begin()
        mine.begin(whiteIsHost: true)
        play = Task { @MainActor [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(for: .milliseconds(900))
                guard let self, case .playing = self.theirs.phase, self.theirs.isMyTurn else { continue }
                guard let move = self.theirs.position.legalMoves().randomElement() else { continue }
                self.theirs.play(from: move.from, to: move.to, promotion: move.promotion)
            }
        }
    }

    deinit { play?.cancel() }
}
#endif
