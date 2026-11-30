import ChessTraining
import Foundation
import Observation
#if canImport(GameKit)
@preconcurrency import GameKit
#endif

typealias PresenceStatus = OnlinePresence
typealias FriendInvite = OnlineFriendInvite

/// High-level online service wrapper around `OnlineAPI` (`/brasspawn/v1/`):
/// manages Game Center identity login, session refresh, and the `/events`
/// long-poll loop.
@MainActor
@Observable
public final class OnlineService {
    public let api: OnlineAPI

    public private(set) var account: String?
    public private(set) var alias: String = ""
    public private(set) var records: [Int: OnlineRecord] = [:]
    public private(set) var isConnecting = false
    public private(set) var offlineReason: String?

    /// Invoked on the main actor for every event delivered by `/events`.
    public var onEvent: ((OnlineEvent) -> Void)?

    private var eventTask: Task<Void, Never>?
    private var gameCenterRoster: [String: OnlinePlayer] = [:]
    private var serviceFriendIDs: Set<String> = []
    private var rosterOwner: String?
    private var rosterChecked = Date.distantPast
    private var rosterRevision = 0
    private(set) var friendAccessMessage: String?

    private var cursor: Int64 = 0
    private var hasSyncedCursor = false

    public init(api: OnlineAPI = OnlineAPI()) {
        self.api = api
        self.api.reauthenticator = { [weak self] in
            guard let self else { throw OnlineError(status: 401, code: "session") }
            return try await self.performLogin()
        }
    }

    public var isSignedIn: Bool {
        account != nil && api.session != nil
    }

    /// Deterministic 32-hex account key for a Game Center `teamPlayerID`.
    nonisolated public static func key(teamPlayerID: String) -> String {
        OnlineConfiguration.gameCenterAccountID(teamPlayerID: teamPlayerID)
    }

    /// This player's 32-hex account ID on the service.
    public var myKey: String? {
        if let account, !account.isEmpty { return account }
        #if canImport(GameKit)
        if GKLocalPlayer.local.isAuthenticated {
            return Self.key(teamPlayerID: GKLocalPlayer.local.teamPlayerID)
        }
        #endif
        return nil
    }

    public func record(for control: TimeControl) -> OnlineRecord {
        records[control.minutes] ?? .new
    }

    public func updateRecords(_ updated: [Int: OnlineRecord]) {
        records = updated
    }

    public func updateRecord(_ record: OnlineRecord, minutes: Int) {
        records[minutes] = record
    }

    // MARK: - Sign-in & Events

    @discardableResult
    public func signIn() async throws -> OnlineLogin {
        isConnecting = true
        offlineReason = nil
        defer { isConnecting = false }
        do {
            let login = try await api.reauthenticate()
            if !hasSyncedCursor {
                if let prime = try? await api.events(after: Int64.max / 2, waitSeconds: 0) {
                    cursor = prime.next
                }
                hasSyncedCursor = true
            }
            applyLogin(login)
            return login
        } catch let error as OnlineError {
            offlineReason = error.code
            throw error
        } catch {
            offlineReason = "network"
            throw error
        }
    }

    private func performLogin() async throws -> OnlineLogin {
        let (loginAlias, proof) = try await buildIdentityProof()
        let login = try await api.login(alias: loginAlias, gameCenter: proof)
        if hasSyncedCursor {
            applyLogin(login)
        }
        return login
    }

    private func applyLogin(_ login: OnlineLogin) {
        if account != login.account {
            clearGameCenterRoster()
            serviceFriendIDs = []
        }
        account = login.account
        if !login.alias.isEmpty {
            alias = login.alias
        }
        records = login.records
        offlineReason = nil
    }

    private func buildIdentityProof() async throws -> (alias: String, proof: GameCenterProof) {
        #if DEBUG
        if let testPlayer = OnlineDebugOptions.current.testPlayer {
            let bundleID = Bundle.main.bundleIdentifier ?? "com.arte-soft.brasspawn"
            let validBundle = (bundleID == "com.arte-soft.brasspawn" || bundleID == "com.arte-soft.brasspawn.Clip")
                ? bundleID
                : "com.arte-soft.brasspawn"
            return (testPlayer, OnlineDebugOptions.testProof(for: testPlayer, bundleID: validBundle))
        }
        #endif
        #if canImport(GameKit)
        let local = GKLocalPlayer.local
        guard local.isAuthenticated else {
            throw OnlineError(status: 401, code: "gamecenter-unauthenticated")
        }
        let (url, signature, salt, timestamp) = try await local.fetchItemsForIdentityVerificationSignature()
        let rawBundle = Bundle.main.bundleIdentifier ?? "com.arte-soft.brasspawn"
        let bundleID = (rawBundle == "com.arte-soft.brasspawn" || rawBundle == "com.arte-soft.brasspawn.Clip")
            ? rawBundle
            : "com.arte-soft.brasspawn"
        let proof = GameCenterProof(
            playerID: local.teamPlayerID,
            bundleID: bundleID,
            publicKeyURL: url.absoluteString,
            signature: signature.base64EncodedString(),
            salt: salt.base64EncodedString(),
            timestamp: timestamp
        )
        return (local.alias, proof)
        #else
        throw OnlineError(status: 403, code: "gamecenter-unavailable")
        #endif
    }

    /// Start the `/events` long-poll if not already running.
    public func startEvents() {
        guard eventTask == nil, isSignedIn else { return }
        eventTask = Task { @MainActor [weak self] in
            var failures = 0
            while !Task.isCancelled {
                guard let self else { return }
                do {
                    let batch = try await self.api.events(after: self.cursor, waitSeconds: 25)
                    try Task.checkCancellation()
                    self.cursor = batch.next
                    failures = 0
                    self.offlineReason = nil
                    for event in batch.events {
                        if case .result(let res) = event {
                            self.records[res.minutes] = res.record
                        }
                        self.onEvent?(event)
                    }
                } catch is CancellationError {
                    return
                } catch let error as OnlineError {
                    if error.status == 401 {
                        do {
                            let login = try await self.api.reauthenticate()
                            self.applyLogin(login)
                            continue
                        } catch {
                            try? await Task.sleep(for: .seconds(4))
                        }
                    } else {
                        try? await Task.sleep(for: .seconds(2))
                    }
                } catch {
                    failures += 1
                    let backoff = min(failures, 8)
                    try? await Task.sleep(for: .seconds(backoff))
                }
            }
        }
    }

    public func stopEvents() {
        eventTask?.cancel()
        eventTask = nil
    }

    // MARK: - Presence, Lists & Friends

    @discardableResult
    func here(_ status: PresenceStatus) async -> [FriendInvite]? {
        guard isSignedIn else { return nil }
        await loadGameCenterFriends(requestAccess: false)
        guard !Task.isCancelled else { return nil }
        return try? await api.here(status, gameCenterFriends: gameCenterFriendIDs.sorted())
    }

    func gone() async {
        guard isSignedIn else { return }
        try? await api.gone()
    }

    func online() async -> [String: PresenceStatus]? {
        guard isSignedIn else { return nil }
        return try? await api.online()
    }

    private func clearGameCenterRoster() {
        rosterRevision += 1
        gameCenterRoster = [:]
        rosterOwner = nil
        rosterChecked = .distantPast
        friendAccessMessage = nil
    }

    var gameCenterFriendIDs: Set<String> {
        guard let account, rosterOwner == account else { return [] }
        return Set(gameCenterRoster.keys)
    }

    func isGameCenterFriendOnly(_ id: String) -> Bool {
        gameCenterFriendIDs.contains(id) && !serviceFriendIDs.contains(id)
    }

    private func loadGameCenterFriends(requestAccess: Bool) async {
        #if canImport(GameKit)
        let local = GKLocalPlayer.local
        #if DEBUG
        let diagnose = ProcessInfo.processInfo.arguments.contains("-check-friend-access")
        if diagnose { print("FriendAccess authenticated=\(local.isAuthenticated) service=\(isSignedIn) requested=\(requestAccess)") }
        #endif
        guard local.isAuthenticated else {
            clearGameCenterRoster()
            return
        }
        let owner = Self.key(teamPlayerID: local.teamPlayerID)
        if !requestAccess, rosterOwner == owner, Date().timeIntervalSince(rosterChecked) < 45 { return }
        let revision = rosterRevision
        do {
            let status = try await local.loadFriendsAuthorizationStatus()
            #if DEBUG
            if diagnose { print("FriendAccess authorization=\(status.rawValue)") }
            #endif
            guard status != .notDetermined || requestAccess else { return }
            var roster: [String: OnlinePlayer] = [:]
            var message: String?
            if status == .authorized || status == .notDetermined {
                let players = try await local.loadFriends()
                #if DEBUG
                if diagnose, let probe = ProcessInfo.processInfo.environment["BRASS_FRIEND_PROBE"] {
                    let fingerprint = Self.key(teamPlayerID: probe + owner).prefix(16)
                    print("FriendProbe profile=\(fingerprint) gamekitCount=\(players.count) serviceMatches=\(account == owner)")
                }
                #endif
                for player in players where !player.teamPlayerID.isEmpty {
                    let id = Self.key(teamPlayerID: player.teamPlayerID)
                    if id != owner { roster[id] = OnlinePlayer(id: id, alias: player.displayName) }
                }
            }
            let permission = try await local.loadFriendsAuthorizationStatus()
            #if DEBUG
            if diagnose { print("FriendAccess result=\(permission.rawValue) count=\(roster.count)") }
            #endif
            if permission != .authorized {
                roster = [:]
                message = L.t("online.gcFriendAccess", "Check friend access in your Game Center privacy settings.")
            }
            guard !Task.isCancelled, revision == rosterRevision, account == owner,
                  local.isAuthenticated, Self.key(teamPlayerID: local.teamPlayerID) == owner else { return }
            gameCenterRoster = roster
            rosterOwner = owner
            rosterChecked = Date()
            friendAccessMessage = message
        } catch {
            #if DEBUG
            if diagnose { print("FriendAccess error=\((error as NSError).domain) code=\((error as NSError).code)") }
            #endif
            guard !Task.isCancelled, revision == rosterRevision, local.isAuthenticated,
                  Self.key(teamPlayerID: local.teamPlayerID) == owner else { return }
            clearGameCenterRoster()
            friendAccessMessage = L.t("online.gcFriendAccess", "Check friend access in your Game Center privacy settings.")
        }
        #endif
    }

    func friends(requestGameCenterAccess: Bool = false) async -> OnlineFriends? {
        if requestGameCenterAccess || isSignedIn {
            await loadGameCenterFriends(requestAccess: requestGameCenterAccess)
        }
        guard isSignedIn, let owner = account else { return nil }
        guard let list = try? await api.friends(), account == owner, !Task.isCancelled else { return nil }
        var merged = rosterOwner == owner ? gameCenterRoster : [:]
        serviceFriendIDs = Set(list.friends.map(\.id))
        for friend in list.friends { merged[friend.id] = friend }
        return OnlineFriends(friends: Array(merged.values),
                             incoming: list.incoming.filter { merged[$0.id] == nil },
                             outgoing: list.outgoing.filter { merged[$0.id] == nil }, invites: list.invites)
    }

    func invites() async -> [FriendInvite]? {
        guard isSignedIn else { return nil }
        return try? await api.friendInvites()
    }

    func request(_ id: String) async -> Bool {
        guard isSignedIn else { return false }
        return (try? await api.requestFriend(to: id)) != nil
    }

    func accept(_ id: String) async -> Bool {
        guard isSignedIn else { return false }
        return (try? await api.acceptFriend(from: id)) != nil
    }

    func remove(_ id: String) async -> Bool {
        guard isSignedIn else { return false }
        return (try? await api.removeFriend(id)) != nil
    }

    @discardableResult
    func answer(_ id: String, accept: Bool) async -> Bool {
        guard isSignedIn else { return false }
        do { _ = try await api.answerOffer(from: id, accept: accept); return true } catch { return false }
    }

    func cancelOffer(to id: String) async {
        guard isSignedIn else { return }
        try? await api.cancelOffer(to: id)
    }

    func leaderboard(minutes: Int, scope: String = "top", limit: Int = 100) async -> OnlineLeaderboard? {
        guard isSignedIn else { return nil }
        return try? await api.leaderboard(minutes: minutes, scope: scope, limit: limit)
    }

    func records(minutes: Int, ids: [String]) async -> [String: OnlinePlayer]? {
        guard isSignedIn else { return nil }
        return try? await api.records(minutes: minutes, ids: ids)
    }

    func searchPlayers(alias: String) async -> [OnlinePlayer]? {
        guard isSignedIn else { return nil }
        return try? await api.searchPlayers(alias: alias)
    }

    func deleteAccount() async -> Bool {
        guard isSignedIn else { return false }
        stopEvents()
        let deleted = (try? await api.deleteAccount()) != nil
        if deleted {
            clearGameCenterRoster()
            account = nil
            alias = ""
            records = [:]
            cursor = 0
            hasSyncedCursor = false
        }
        return deleted
    }
}
