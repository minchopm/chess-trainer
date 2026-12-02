import ChessCore
import ChessTraining
import Combine
import SwiftUI

/// Playing a real person on the clock over the Brass Pawn online service.
struct OnlineScreen: View {
    let requestResignation: (MatchSession) -> Void
    @Environment(AppModel.self) private var app
    @Environment(ActivityGuard.self) private var activity
    @Environment(Navigator.self) private var navigator
    private var matchmaker: GameCenterMatchmaker { app.matchmaker }

    private static let clockStorageKey = "brasspawn.onlineClockMinutes"
    @State private var timeControl = TimeControl(rawValue: UserDefaults.standard.integer(forKey: Self.clockStorageKey)) ?? .five
    @State private var settled: MatchResult?
    @State private var ratingCall: RatingCall?
    @State private var scoring: Scoring?
    @State private var inviteCodeInput = ""
    @State private var copiedRoomCode = ""
    @State private var choosingFriends = false
    @State private var showsOnlineProfile = false
    @State private var people: PeopleScreen.Kind?
    @State private var premoves = PremoveQueue()

    private enum LobbyDecision {
        case leave, kick, withdraw
        var title: String {
            switch self {
            case .leave: L.t("online.leaveRoom", "Leave room")
            case .kick: L.t("online.kickGuest", "Remove from room")
            case .withdraw: L.t("online.withdrawInvitation", "Withdraw invitation")
            }
        }
    }
    @State private var lobbyDecision: LobbyDecision?
    @State private var decisionTarget = ""
    @State private var updatingRoom = false

    #if DEBUG
    @State private var didRunDebugLaunchAction = false
    @State private var autoMoveCursor = 0
    @State private var lastAutoPlayedTurn = ""
    #endif

    private var isPrivateLobby: Bool { navigator.playMode == .privateGame }

    private let ticker = Timer.publish(every: 0.1, on: .main, in: .common).autoconnect()

    var body: some View {
        ZStack {
            Group {
                if let session = matchmaker.session {
                    if session.phase == .waiting {
                        connecting(session)
                    } else {
                        game(session)
                    }
                } else {
                    VStack(spacing: 0) {
                        if !activity.isActive {
                            BrassNavigationHeader(title: lobbyTitle, backShortcut: .cancelAction, onBack: backFromLobby)
                        }
                        if showsOnlineProfile {
                            ScrollView {
                                OnlineProfileControls().padding(12)
                            }
                        } else {
                            lobby
                        }
                    }
                    .screenWidth(.reading)
                    .playerActionsPresenter()
                    .accessibilityAction(.escape, backFromLobby)
                }
            }

            if let decision = lobbyDecision, let room = matchmaker.activeInviteCode {
                BrassConfirmationOverlay(title: decision.title,
                    message: decision == .kick ? room.guestAlias ?? "" : decision == .withdraw ? matchmaker.invitee ?? "" : room.code,
                    confirmTitle: decision.title, cancelTitle: L.t("common.back", "Back"),
                    onConfirm: {
                        lobbyDecision = nil
                        switch decision {
                        case .kick: if room.guest == decisionTarget { changeRoom(room, "kick") }
                        case .withdraw: if matchmaker.offeredFriendKey == decisionTarget { matchmaker.cancelRoomFriendOffer() }
                        case .leave:
                            if room.code == decisionTarget {
                                if room.host != nil { changeRoom(room, "leave") }
                                else { matchmaker.cancelSearch() }
                            }
                        }
                    }, onCancel: { lobbyDecision = nil })
            } else if let code = matchmaker.notice {
                BrassModalBackdrop(onBackdropTap: { matchmaker.notice = nil }) {
                    BrassModalPanel(tint: Theatre.brass) {
                        VStack(alignment: .leading, spacing: 12) {
                            Text(L.t("online.playOnline", "Play online"))
                                .appFont(.title3, weight: .semibold)
                                .foregroundStyle(Theatre.ivory)
                            Text(noticeMessage(for: code))
                                .appFont(.subheadline)
                                .foregroundStyle(Theatre.ivoryDim)
                                .fixedSize(horizontal: false, vertical: true)
                            Button(L.t("common.ok", "OK")) {
                                matchmaker.notice = nil
                            }
                            .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                            .frame(maxWidth: .infinity)
                        }
                    }
                }
                .zIndex(5)
            }
        }
        .onReceive(ticker) { instant in
            matchmaker.tick(now: instant)
            settleIfFinished()
        }
        .onAppear {
            switch matchmaker.state {
            case .signedOut, .failed:
                matchmaker.authenticate()
            default:
                if !app.service.isSignedIn && !app.service.isConnecting {
                    Task { await app.announceOnline() }
                } else if app.service.isSignedIn {
                    app.service.startEvents()
                }
            }
            if SharedContainer.takeInvitation() != nil { matchmaker.notice = "invite-unknown" }
            consumePendingInviteCodeIfReady()
            #if DEBUG
            stageDrawOfferForScreenshot()
            stagePlayersForScreenshot()
            runDebugLaunchActionIfReady()
            #endif
        }
        .onChange(of: app.service.isSignedIn) { _, signedIn in
            if signedIn {
                app.service.startEvents()
                consumePendingInviteCodeIfReady()
                #if DEBUG
                runDebugLaunchActionIfReady()
                #endif
            }
        }
        .onChange(of: matchmaker.activeInviteCode?.code) { _, _ in choosingFriends = false; lobbyDecision = nil }
        .onChange(of: matchmaker.activeInviteCode?.guest) { _, _ in choosingFriends = false; lobbyDecision = nil }
        .onChange(of: matchmaker.offeredFriendKey) { _, _ in if lobbyDecision == .withdraw { lobbyDecision = nil } }
        .task(id: matchmaker.activeInviteCode?.code) {
            while !Task.isCancelled, let room = matchmaker.activeInviteCode, room.host != nil {
                do { try await Task.sleep(for: .seconds(1)) } catch { return }
                if !updatingRoom { await matchmaker.updateRoom(room, action: "status") }
            }
        }
        .onChange(of: navigator.pendingInviteCode) { _, _ in
            consumePendingInviteCodeIfReady()
        }
        .task(id: timeControl) {
            UserDefaults.standard.set(timeControl.rawValue, forKey: Self.clockStorageKey)
            await app.boards.refreshLooking(using: app.service)
        }
        .appCover(item: $people) { kind in
            PeopleScreen(kind: kind, clock: timeControl)
        }
        .onDisappear {
            if people == nil {
                matchmaker.cancelSearch()
            }
            activity.release()
        }
        #if canImport(UIKit)
        .appCover(item: Binding(
            get: { matchmaker.pendingAuthController },
            set: { matchmaker.pendingAuthController = $0 }
        )) { item in
            HostedController(controller: item.controller)
        }
        #endif
    }

    private func noticeMessage(for code: String) -> String {
        switch code {
        case "unknown", "no-invite", "invite-unknown":
            L.t("online.codeUnknown", "Nobody is waiting on that code. Ask for a new one.")
        case "own-code":
            L.t("online.ownCode", "That is your own invitation code. Share it with somebody else.")
        case "busy", "in-match":
            L.t("online.busy", "Finish the game under way first.")
        default:
            L.t("online.offline", "The server cannot be reached. Check the connection and try again.")
        }
    }

    private func consumePendingInviteCodeIfReady() {
        if navigator.pendingInviteCode == nil, let stored = SharedContainer.takeInviteCode() {
            navigator.pendingInviteCode = stored
        }
        guard let pending = navigator.pendingInviteCode,
              app.service.isSignedIn,
              matchmaker.session == nil,
              !isSearching
        else { return }
        navigator.pendingInviteCode = nil
        inviteCodeInput = pending
        matchmaker.joinServiceInvite(code: pending)
    }

    // MARK: - Lobby

    private var lobbyTitle: String {
        if showsOnlineProfile { return L.t("settings.title", "Profile") }
        if choosingFriends { return L.t("online.inviteFriends", "Invite friends") }
        if isPrivateLobby, matchmaker.activeInviteCode != nil { return L.t("online.privateLobby", "Private lobby") }
        return navigator.playMode.label
    }

    private func changeRoom(_ room: OnlineInviteCode, _ action: String, ready: Bool = false) {
        guard !updatingRoom else { return }
        updatingRoom = true
        Task {
            defer { updatingRoom = false }
            await matchmaker.updateRoom(room, action: action, ready: ready)
        }
    }

    private func backFromLobby() {
        if lobbyDecision != nil {
            lobbyDecision = nil
        } else if matchmaker.notice != nil {
            matchmaker.notice = nil
        } else if showsOnlineProfile {
            showsOnlineProfile = false
        } else if choosingFriends {
            choosingFriends = false
        } else if let room = matchmaker.activeInviteCode {
            decisionTarget = room.code
            lobbyDecision = .leave
        } else if matchmaker.activeInviteCode != nil || isSearching {
            matchmaker.cancelSearch()
        } else {
            navigator.goToMenu()
        }
    }

    private var lobby: some View {
        ScrollView {
            VStack(spacing: 12) {
                if matchmaker.activeInviteCode == nil { clockCard }
                if isPrivateLobby {
                    inviteCard.disabled(!matchmaker.isAuthenticated && !app.service.isSignedIn)
                } else { profileCard }
                if isPrivateLobby && isSearching && matchmaker.activeInviteCode == nil {
                    HStack(spacing: 8) {
                        BrassActivityIndicator(size: 15)
                        if let invitee = matchmaker.invitee {
                            Text(verbatim: invitee)
                        }
                    }
                } else if isSearching && !isPrivateLobby {
                    Button(role: .destructive) {
                        backFromLobby()
                    } label: {
                        HStack(spacing: 8) {
                            BrassActivityIndicator(size: 15)
                            if let invitee = matchmaker.invitee {
                                Text(L.t("online.waitingForTapToCancel", "Waiting for %@ — tap to cancel", invitee))
                            } else {
                                Text(L.t("online.searchingTapToCancel", "Searching — tap to cancel"))
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .danger))
                } else if !isPrivateLobby || (!matchmaker.isAuthenticated && !app.service.isSignedIn) {
                    Button {
                        if isPrivateLobby { matchmaker.authenticate() } else { search(timeControl) }
                    } label: {
                        Text(matchmaker.isAuthenticated
                             ? L.t("online.findOpponent", "Find opponent")
                             : L.t("online.signIn", "Sign in to Game Center"))
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .solid))
                    .disabled(matchmaker.activeInviteCode != nil)
                }
            }
            .padding(12)
        }
    }

    private var clockCard: some View {
        Card {
            Text(L.t("online.clock", "Clock")).appFont(.caption).textCase(.uppercase).foregroundStyle(Theatre.ivoryDim)
            BrassSegmentedPicker(
                L.t("online.clock", "Clock"),
                selection: $timeControl,
                options: Array(TimeControl.allCases)
            ) { control in
                Text(verbatim: "\(control.minutes)")
            }
            .disabled(isSearching || matchmaker.activeInviteCode != nil)
            if !isPrivateLobby {
                Text(L.t("online.clockExplanation", "%@ each — %@. You are only paired with players who chose the same clock.", timeControl.label, timeControl.name.lowercased()))
                .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
                LookingNow(count: app.boards.lookingNow[timeControl], control: timeControl)
            }
        }

    }

    private var profileCard: some View {
        Card {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Button { showsOnlineProfile = true } label: {
                        Text(displayLocalName).appFont(.subheadline, weight: .semibold)
                    }
                    .buttonStyle(.plain)
                    .accessibilityHint(L.t("settings.title", "Profile"))
                    .disabled(isSearching)
                    Text(verbatim: "\(displayedRating(for: timeControl))")
                        .appFont(size: 22, weight: .semibold).monospacedDigit()
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 2) {
                    Text(L.t("online.record", "Record")).appFont(.caption2).textCase(.uppercase).foregroundStyle(Theatre.ivoryDim)
                    Text(verbatim: "\(app.progress.onlineWins)–\(app.progress.onlineLosses)–\(app.progress.onlineDraws)")
                        .appFont(.subheadline).monospacedDigit().foregroundStyle(Theatre.ivoryDim)
                }
            }
            if app.service.isConnecting {
                HStack(spacing: 8) {
                    BrassActivityIndicator(size: 14)
                    Text(L.t("online.connecting", "Connecting…"))
                        .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
                }
            } else if let offline = app.service.offlineReason, !app.service.isSignedIn {
                VStack(alignment: .leading, spacing: 8) {
                    Text(L.t("online.offline", "The server cannot be reached. Check the connection and try again."))
                        .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
                    Button(L.t("common.tryAgain", "Try again")) {
                        Task { await app.announceOnline() }
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .ghost, usesBodySize: true))
                }
                .accessibilityIdentifier("offline-\(offline)")
            } else {
                Text(matchmaker.status).appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            }
        }

    }

    private var displayLocalName: String {
        app.service.alias.isEmpty ? matchmaker.localName : app.service.alias
    }

    private func displayedRating(for control: TimeControl) -> Int {
        if app.service.isSignedIn, let rec = app.service.records[control.minutes] {
            return rec.rating
        }
        return app.progress.rating(.online(minutes: control.minutes))
    }

    private func search(_ control: TimeControl) {
        matchmaker.findOpponent(timeControl: control)
    }

    // MARK: - Invitations (Service Codes & App Clip Links)

    @ViewBuilder
    private var inviteCard: some View {
        if let active = matchmaker.activeInviteCode {
            if choosingFriends {
                RoomFriendsPicker(service: app.service) { friend in
                    guard matchmaker.activeInviteCode == active, !isSearching,
                          let clock = TimeControl(rawValue: active.minutes) else { return }
                    choosingFriends = false
                    matchmaker.offerServiceFriend(key: friend.id, alias: friend.alias, timeControl: clock, inRoom: active)
                }
            } else {
                Card {
                    HStack {
                        Slug(text: L.t("online.inviteCode", "Invitation code"))
                        Spacer()
                        Text((TimeControl(rawValue: active.minutes) ?? timeControl).label)
                            .appFont(.subheadline).foregroundStyle(Theatre.ivoryDim)
                    }
                    Text(verbatim: active.code.uppercased())
                        .appFont(size: 30, weight: .semibold)
                        .monospacedDigit()
                        .tracking(5)
                        .foregroundStyle(Theatre.brassHot)
                        .padding(.vertical, 4)
                    Button {
                        let code = active.code.uppercased()
                        #if canImport(UIKit)
                        UIPasteboard.general.string = code
                        #elseif canImport(AppKit)
                        NSPasteboard.general.clearContents()
                        NSPasteboard.general.setString(code, forType: .string)
                        #endif
                        copiedRoomCode = active.code
                    } label: {
                        Label(copiedRoomCode == active.code ? L.t("online.copied", "Copied") : L.t("online.copy", "Copy"),
                              brassIcon: copiedRoomCode == active.code ? "checkmark" : "doc.on.doc")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .ghost, usesBodySize: true))
                }
                let hasGuest = active.guest?.isEmpty == false
                let host = active.host == nil || active.host == app.service.account
                Card {
                    HStack {
                        Slug(text: L.t("online.players", "Players"))
                        Spacer()
                        Text(verbatim: hasGuest ? "2 / 2" : "1 / 2").monospacedDigit()
                    }
                    Label(active.hostAlias ?? displayLocalName, brassIcon: "crown.fill").appFont(.headline)
                    if hasGuest {
                        let alias = active.guestAlias ?? L.t("online.opponent", "Opponent")
                        let row = HStack {
                            Text(verbatim: alias)
                            Spacer()
                            Text(active.ready == true ? L.t("online.roomReady", "Ready") : L.t("online.roomNotReady", "Not ready"))
                                .foregroundStyle(Theatre.ivoryDim)
                        }
                        if host {
                            PlayerActionsRow(alias: alias, title: LobbyDecision.kick.title, action: {
                                decisionTarget = active.guest ?? ""
                                lobbyDecision = .kick
                            }) { row }
                        } else { row }
                    } else if let alias = matchmaker.invitee {
                        PlayerActionsRow(alias: alias, title: LobbyDecision.withdraw.title, action: {
                            decisionTarget = matchmaker.offeredFriendKey ?? ""
                            lobbyDecision = .withdraw
                        }) {
                            Text(L.t("online.inviting", "Inviting %@…", alias))
                            Spacer()
                        }
                    }
                }
                if host && !hasGuest {
                    Button {
                        choosingFriends = true
                    } label: {
                        Label(L.t("online.inviteFriends", "Invite friends"), brassIcon: "person.badge.plus")
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                    .disabled(isSearching)
                }
                if active.host != nil {
                    Button {
                        changeRoom(active, host ? "start" : "ready", ready: active.ready != true)
                    } label: {
                        Text(host ? L.t("play.startGame", "Start game") : active.ready == true ? L.t("online.roomNotReady", "Not ready") : L.t("online.roomReady", "Ready"))
                            .frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                    .disabled(updatingRoom || (host && (!hasGuest || active.ready != true)))
                }
            }
        } else {
            Card {
                Button {
                    matchmaker.createServiceInvite(timeControl: timeControl)
                } label: {
                    Text(L.t("online.createRoom", "Create room"))
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(PillButtonStyle(emphasis: .ghost))
                .disabled(isSearching)

            }
            Card {

                Text(L.t("online.joinWithCode", "Have a code?"))
                    .appFont(.caption)
                    .textCase(.uppercase)
                    .foregroundStyle(Theatre.ivoryDim)

                HStack(spacing: 8) {
                    TextField(
                        L.t("online.inviteCode", "Invitation code"),
                        text: $inviteCodeInput
                    )
                    .appFont(.subheadline, weight: .semibold)
                    .monospacedDigit()
                    .textFieldStyle(.plain)
                    .autocorrectionDisabled()
                    #if canImport(UIKit)
                    .textInputAutocapitalization(.characters)
                    #endif
                    .onChange(of: inviteCodeInput) { _, raw in
                        let filtered = String(
                            raw.uppercased().unicodeScalars.filter {
                                ($0.value >= 65 && $0.value <= 90) || ($0.value >= 48 && $0.value <= 57)
                            }.prefix(6)
                        )
                        if filtered != raw { inviteCodeInput = filtered }
                    }
                    .onSubmit {
                        if inviteCodeInput.count == 6 && !isSearching {
                            matchmaker.joinServiceInvite(code: inviteCodeInput)
                        }
                    }
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background { BrassPlateShape(cut: 8).fill(Theatre.ink2) }
                    .overlay { BrassPlateShape(cut: 8).strokeBorder(Theatre.brassDeep.opacity(0.5), lineWidth: 0.7) }

                    Button {
                        matchmaker.joinServiceInvite(code: inviteCodeInput)
                    } label: {
                        Text(L.t("online.join", "Join"))
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                    .disabled(isSearching || inviteCodeInput.count != 6)
                }
            }
        }
    }

    #if DEBUG
    private func runDebugLaunchActionIfReady() {
        guard !didRunDebugLaunchAction, app.service.isSignedIn else { return }
        let debug = OnlineDebugOptions.current
        if let seekMinutes = debug.autoSeekMinutes {
            didRunDebugLaunchAction = true
            let control = TimeControl(rawValue: seekMinutes) ?? .five
            timeControl = control
            search(control)
        } else if let joinCode = debug.autoJoinCode {
            didRunDebugLaunchAction = true
            inviteCodeInput = joinCode
            matchmaker.joinServiceInvite(code: joinCode)
        } else if let inviteMinutes = debug.autoCreateInviteMinutes {
            didRunDebugLaunchAction = true
            let control = TimeControl(rawValue: inviteMinutes) ?? .five
            timeControl = control
            matchmaker.createServiceInvite(timeControl: control)
        } else if let rankMinutes = debug.autoShowRanksMinutes {
            didRunDebugLaunchAction = true
            let control = TimeControl(rawValue: rankMinutes) ?? .five
            timeControl = control
            Task { @MainActor in
                await app.boards.refresh(using: app.service)
                people = .ranks
            }
        }
    }

    private func stagePlayersForScreenshot() {
        switch ScreenshotScene.requested {
        case .onlineLobby:
            app.boards.fillWithSamples()
        case .players:
            app.boards.fillWithSamples()
            people = .ranks
        case .playersAll:
            app.boards.fillWithSamples()
            people = .players
        case .friends:
            app.boards.fillWithSamples()
            people = .friends
        case .friendOffer:
            app.boards.fillWithSamples()
            Task { @MainActor in
                try? await Task.sleep(for: .seconds(2))
                app.heard([FriendInvite(id: String(repeating: "c", count: 32), alias: "Ana P.", minutes: 10)])
            }
        case .onlineRematch:
            guard matchmaker.session == nil else { return }
            matchmaker.startLoopbackMatch(timeControl: timeControl,
                                          rating: app.progress.rating(.online(minutes: timeControl.minutes)),
                                          games: 3)
            Task { @MainActor in
                while !(matchmaker.session.map(isPlaying) ?? false) {
                    try? await Task.sleep(for: .milliseconds(200))
                }
                try? await Task.sleep(for: .seconds(1.5))
                matchmaker.resignAndAskForRematchFromLoopback()
            }
        default:
            break
        }
    }

    private func stageDrawOfferForScreenshot() {
        guard ScreenshotScene.requested == .onlineDraw, matchmaker.session == nil else { return }
        matchmaker.startLoopbackMatch(
            timeControl: timeControl,
            rating: app.progress.rating(.online(minutes: timeControl.minutes)),
            games: 0
        )
        Task { @MainActor in
            try? await Task.sleep(for: .seconds(1.5))
            matchmaker.offerDrawFromLoopback()
        }
    }

    private func performAutoMoveIfNeeded(_ session: MatchSession) async {
        let debug = OnlineDebugOptions.current
        guard !debug.autoMoves.isEmpty || debug.autoPlayAny else { return }
        guard case .playing = session.phase, session.isMyTurn else { return }
        let turnKey = "\(ObjectIdentifier(session))-\(session.gameNumber)-\(session.uciMoves.count)"
        guard lastAutoPlayedTurn != turnKey else { return }

        try? await Task.sleep(for: .milliseconds(250))
        guard !Task.isCancelled, case .playing = session.phase, session.isMyTurn else { return }
        guard lastAutoPlayedTurn != turnKey else { return }

        let legalMoves = session.position.legalMoves()
        guard !legalMoves.isEmpty else { return }

        if autoMoveCursor < debug.autoMoves.count {
            let candidateUCI = debug.autoMoves[autoMoveCursor]
            autoMoveCursor += 1
            if let parsed = Move(uci: candidateUCI),
               let legal = legalMoves.first(where: { $0.matchesNotation(of: parsed) }) {
                lastAutoPlayedTurn = turnKey
                session.play(from: legal.from, to: legal.to, promotion: legal.promotion)
                return
            }
        }

        // Also check if any remaining scripted move is immediately legal before falling back.
        while autoMoveCursor < debug.autoMoves.count {
            let candidateUCI = debug.autoMoves[autoMoveCursor]
            if let parsed = Move(uci: candidateUCI),
               let legal = legalMoves.first(where: { $0.matchesNotation(of: parsed) }) {
                autoMoveCursor += 1
                lastAutoPlayedTurn = turnKey
                session.play(from: legal.from, to: legal.to, promotion: legal.promotion)
                return
            }
            if !debug.autoPlayAny {
                autoMoveCursor += 1
            } else {
                break
            }
        }

        guard debug.autoPlayAny else { return }
        // Prefer an immediate checkmate, then a capture, then the first legal move.
        let chosen = legalMoves.first { move in
            var next = session.position
            next.make(move)
            return next.isCheckmate
        } ?? legalMoves.first { move in
            session.position[move.to] != nil
        } ?? legalMoves[0]

        lastAutoPlayedTurn = turnKey
        session.play(from: chosen.from, to: chosen.to, promotion: chosen.promotion)
    }
    #endif

    private var isSearching: Bool {
        if case .searching = matchmaker.state { return true }
        return false
    }

    // MARK: - The Game

    private func connecting(_ session: MatchSession) -> some View {
        let opponent = matchmaker.serviceMatch?.info.opponent.alias ?? L.t("online.opponent", "Opponent")
        return VStack(spacing: 16) {
            BrassNavigationHeader(title: navigator.playMode.label, backShortcut: .cancelAction, onBack: matchmaker.leaveMatch)
            HStack(spacing: 8) {
                if session.opponentLeft {
                    Text(L.t("online.opponentLeft", "%@ has left.", opponent))
                } else {
                    BrassActivityIndicator(size: 16)
                    Text(L.t("online.joining", "Joining %@…", opponent))
                }
            }
            .appFont(.subheadline)
            .foregroundStyle(Theatre.ivoryDim)
            Spacer()
        }
        .screenWidth(.reading)
        .accessibilityAction(.escape, matchmaker.leaveMatch)
    }

    private func game(_ session: MatchSession) -> some View {
        let opponentName = session.opponent?.name
            ?? matchmaker.serviceMatch?.info.opponent.alias
            ?? L.t("online.opponent", "Opponent")
        let opponentRating = session.opponent?.rating
            ?? matchmaker.serviceMatch?.info.opponent.record.rating

        return TrainingLayout { width in
            BoardStage(
                width: width,
                top: PlayerBar(
                    name: opponentName,
                    rating: opponentRating,
                    color: session.myColor.opponent,
                    material: MaterialBalance(session.position)
                ),
                bottom: PlayerBar(
                    name: displayLocalName,
                    rating: displayedRating(for: session.timeControl),
                    color: session.myColor,
                    material: MaterialBalance(session.position)
                )
            ) {
                GameBoard(
                    position: session.position,
                    orientation: session.myColor,
                    legalDestinations: session.legalDestinations,
                    lastMove: session.lastMove,
                    premoveDestinations: isPlaying(session) && !session.isMyTurn
                        ? premoves.destinations(in: session.position, for: session.myColor)
                        : [:],
                    premove: isPlaying(session) ? premoves.squares : nil,
                    onMove: { from, to, promotion in
                        premoves.clear()
                        session.play(from: from, to: to, promotion: promotion)
                    },
                    onPremove: { from, to, promotion in
                        guard isPlaying(session), !session.isMyTurn else { return }
                        premoves.queue(from: from, to: to, promotion: promotion, in: session.position, for: session.myColor)
                    }
                )
            }
        } notice: {
            drawOffer(session)
        } panel: {
            statusCard(session, opponentName: opponentName)
            Card {
                Text(L.t("online.moves", "Moves")).appFont(.caption).textCase(.uppercase).foregroundStyle(Theatre.ivoryDim)
                MoveList(moves: session.moves.map { (san: $0, grade: nil) })
            }
        } controls: {
            controls(session)
        }
        .appCover(isPresented: completionIsPresented(session)) {
            if case .finished(let result) = session.phase {
                CompletionOverlay(
                    result: completion(for: settled ?? result, session: session),
                    primaryTitle: L.t("online.backToTheLobby", "Back to the lobby"),
                    onPrimary: {
                        matchmaker.leaveMatch()
                        settled = nil
                        ratingCall = nil
                        scoring = nil
                    },
                    onRetry: nil,
                    accessory: AnyView(RematchPanel(
                        session: session,
                        isClosed: matchmaker.isMatchClosed,
                        hello: { hello(for: session) }
                    )),
                    primaryEmphasis: session.opponentLeft || matchmaker.isMatchClosed || session.rematchDeclined ? .solid : .ghost
                )
                .presentationBackground(.clear)
                .interactiveDismissDisabled()
            }
        }
        .animation(.easeOut(duration: 0.2), value: session.drawOffered)
        .onChange(of: session.gameNumber) { _, _ in
            settled = nil
            scoring = nil
            premoves.clear()
            #if DEBUG
            autoMoveCursor = 0
            lastAutoPlayedTurn = ""
            #endif
        }
        .onChange(of: session.moves.count) { _, _ in
            SoundBoard.shared.play(.move)
            playQueuedPremoveIfReady(session)
        }
        .onChange(of: session.isMyTurn) { _, isMyTurn in
            if isMyTurn {
                playQueuedPremoveIfReady(session)
            }
        }
        .onAppear {
            #if DEBUG
            autoMoveCursor = 0
            lastAutoPlayedTurn = ""
            #endif
            if isPlaying(session) {
                decideRating(session)
            }
        }
        .onChange(of: isPlaying(session)) { _, playing in
            if playing {
                decideRating(session)
            } else {
                premoves.clear()
                activity.release()
            }
        }
        #if DEBUG
        .task(id: "\(ObjectIdentifier(session))-\(session.gameNumber)-\(isPlaying(session))-\(session.isMyTurn)-\(session.uciMoves.count)") {
            await performAutoMoveIfNeeded(session)
        }
        #endif
        .animation(.spring(duration: 0.35), value: settled)
    }

    @ViewBuilder
    private func drawOffer(_ session: MatchSession) -> some View {
        if session.drawOffered {
            BrassModalPanel(tint: Theatre.brass) {
                Text(L.t("online.drawOffered", "Draw offered."))
                    .appFont(size: 17, weight: .semibold)
                    .foregroundStyle(Theatre.ivory)
                Text(L.t("online.offersADraw", "%@ offers a draw.",
                         session.opponent?.name ?? L.t("online.opponent", "Opponent")))
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.ivoryDim)
                    .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 8) {
                    Button(L.t("online.accept", "Accept")) {
                        session.respondToDraw(accept: true)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .solid))
                    Button(L.t("online.playOn", "Play on")) {
                        session.respondToDraw(accept: false)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .danger))
                }
            }
            .transition(.opacity.combined(with: .move(edge: .top)))
        }
    }

    private func completionIsPresented(_ session: MatchSession) -> Binding<Bool> {
        Binding(
            get: {
                if case .finished = session.phase { return true }
                return false
            },
            set: { _ in }
        )
    }

    private func statusCard(_ session: MatchSession, opponentName: String) -> some View {
        Card {
            Text(statusText(session)).appFont(size: 22, weight: .semibold)
            Text(L.t("online.gameSummary", "%@ · %@ · you are %@", session.timeControl.label, session.timeControl.name, L.color(session.myColor)))
                .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            if isPlaying(session), let reason = unratedReason(session) {
                Text(reason.text).appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            }
            if isPlaying(session), !matchmaker.isOpponentConnected {
                Text(L.t("online.opponentAway", "%@ has lost the connection — waiting for them to come back.", opponentName))
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.warn)
            }
            if session.drawOfferSent {
                Text(L.t("online.drawOfferedWaitingForAn", "Draw offered — waiting for an answer."))
                    .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            }
            if isPlaying(session), premoves.count > 0 {
                Label {
                    Text(premoves.count == 1
                         ? L.t("play.oneQueued", "1 move queued — it plays as soon as the engine has moved.")
                         : L.t("play.movesQueued", "%lld moves queued — they play in order, and stop if one becomes impossible.", premoves.count))
                } icon: {
                    BrassIcon("bolt.horizontal.circle", size: 18)
                }
                .appFont(.footnote)
                .foregroundStyle(Theatre.brass)
            } else if isPlaying(session), premoves.wasDropped {
                Label {
                    Text(L.t("play.theQueueWasDroppedThe", "The queue was dropped — the engine's move made it impossible."))
                } icon: {
                    BrassIcon("exclamationmark.triangle", size: 18)
                }
                .appFont(.footnote)
                .foregroundStyle(Theatre.ivoryDim)
            }
        }
    }

    private func statusText(_ session: MatchSession) -> String {
        switch session.phase {
        case .waiting:
            L.t("online.connecting", "Connecting…")
        case .playing:
            session.isMyTurn
                ? L.t("play.yourMove", "Your move.")
                : L.t("board.toMove", "%@ to move.", L.color(session.position.sideToMove))
        case .finished(let result):
            result.headline
        }
    }

    private func playQueuedPremoveIfReady(_ session: MatchSession) {
        guard isPlaying(session), session.isMyTurn, premoves.count > 0 else { return }
        if let queued = premoves.next(in: session.position) {
            session.play(from: queued.from, to: queued.to, promotion: queued.promotion)
        }
    }

    private func controls(_ session: MatchSession) -> some View {
        var playingItems: [ActionItem] = [
            ActionItem(title: L.t("online.resign", "Resign"), iconName: "flag.fill", emphasis: .destructive) {
                requestResignation(session)
            },
            ActionItem(title: L.t("online.offerDraw", "Offer draw"), iconName: "equal.circle",
                       isEnabled: !session.drawOfferSent) {
                session.offerDraw()
            },
        ]
        if premoves.count > 0 {
            playingItems.append(
                ActionItem(title: L.t("play.cancelPremoves", "Cancel %lld", premoves.count), iconName: "xmark.circle",
                           emphasis: .destructive) {
                    premoves.clear()
                }
            )
        }
        return ActionBar(items: isPlaying(session)
            ? playingItems
            : [
                ActionItem(title: L.t("online.lobby", "Lobby"), iconName: "chevron.backward", emphasis: .primary) {
                    matchmaker.leaveMatch()
                    settled = nil
                },
            ]
        )
    }

    private func holdWhilePlaying(_ session: MatchSession) {
        activity.hold(
            title: L.t("online.leaveTheGame", "Leave the game?"),
            reason: unratedReason(session) == nil
                ? L.t("online.leavingAnOnlineGameLoses", "Leaving an online game loses it and costs you rating.")
                : L.t("online.leavingAFriendlyGame", "Leaving loses the game, but this one is not rated.")
        )
    }

    private func unratedReason(_ session: MatchSession) -> UnratedReason? {
        if let call = ratingCall, call.session == ObjectIdentifier(session), call.game == session.gameNumber {
            return call.reason
        }
        if let reason = session.unratedByMatch { return reason }
        let opponentID = matchmaker.serviceMatch?.info.opponent.id ?? session.opponent?.playerID
        if let opponentID, !app.progress.canRate(against: opponentID) {
            return .sameOpponentToday
        }
        return nil
    }

    private func decideRating(_ session: MatchSession) {
        let game = RatingCall(session: ObjectIdentifier(session), game: session.gameNumber, reason: nil)
        guard ratingCall?.session != game.session || ratingCall?.game != game.game else { return }
        ratingCall = RatingCall(session: game.session, game: game.game, reason: unratedReason(session))
    }

    private func isPlaying(_ session: MatchSession) -> Bool {
        if case .playing = session.phase { return true }
        return false
    }

    private func hello(for session: MatchSession) -> MatchPacket.Hello {
        let rated = RatedPool.online(minutes: session.timeControl.minutes)
        let rec = app.service.records[session.timeControl.minutes]
        return MatchPacket.Hello(
            playerID: session.me.playerID,
            name: displayLocalName,
            rating: rec?.rating ?? app.progress.rating(rated),
            games: rec?.games ?? app.progress.gamesPlayed(rated),
            deviation: rec?.deviation ?? app.progress.deviation(rated)
        )
    }

    private func settleIfFinished() {
        guard let session = matchmaker.session, settled == nil,
              case .finished(let finished) = session.phase else { return }
        let control = session.timeControl
        decideRating(session)
        settled = finished
        activity.release()
        matchmaker.onMatchFinished?(finished)

        // Service matches are scored authoritatively by the server (`OnlineGameResult`).
        guard !matchmaker.isServiceMatch else { return }

        var reason = unratedReason(session)
        #if DEBUG
        let loopback = matchmaker.isLoopback
        #else
        let loopback = false
        #endif
        if reason == nil, session.uciMoves.count < 2, !loopback { reason = .aborted }
        if let reason {
            scoring = .unrated(reason)
            return
        }
        let mine = app.progress.onlineRecord(control)
        let theirs = session.opponentAsTheySaid
        guard let (rated, record) = session.settle(mine, against: theirs) else { return }
        settled = rated
        let theirsAfter = theirs.after(1 - rated.score, against: mine)
        app.recordOnline(record, result: rated, at: control, against: session.opponent?.playerID,
                         opponentAfter: theirsAfter)
        scoring = .rated(before: mine.rating, after: record.rating, delta: rated.ratingDelta)
    }

    private func effectiveScoring(for session: MatchSession) -> Scoring? {
        if matchmaker.isServiceMatch {
            if let serverResult = matchmaker.serviceResult, serverResult.game == session.gameNumber {
                if serverResult.rated {
                    let after = serverResult.record.rating
                    let before = after - serverResult.delta
                    return .rated(before: before, after: after, delta: serverResult.delta)
                }
                return .unrated(serverResult.unratedReason)
            }
            if let reason = session.unratedByMatch {
                return .unrated(reason)
            }
            return nil
        }
        return scoring
    }

    private func completion(for result: MatchResult, session: MatchSession) -> CompletionResult {
        let verdict: CompletionResult.Verdict = switch result.outcome {
        case .win: .success
        case .draw: .partial
        case .loss: .failure
        }
        let activeScoring = effectiveScoring(for: session)
        return CompletionResult(
            verdict: verdict,
            title: result.headline,
            detail: activeScoring.map { item in
                switch item {
                case .rated(let before, let after, let delta):
                    let sign = delta >= 0 ? "+" : "−"
                    return L.t("online.ratingChange", "Rating %1$@ → %2$lld", "\(before)", after)
                        + "  (\(sign)\(abs(delta)))"
                case .unrated(let reason):
                    return reason.text
                }
            },
            line: nil
        )
    }
}

private struct RematchPanel: View {
    let session: MatchSession
    let isClosed: Bool
    let hello: () -> MatchPacket.Hello

    private var name: String { session.opponent?.name ?? L.t("online.opponent", "Opponent") }
    private var nextColour: String { L.color(session.myColor.opponent) }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            if session.opponentLeft || isClosed {
                Text(L.t("online.opponentLeft", "%@ has left.", name))
                    .appFont(.subheadline)
                    .foregroundStyle(Theatre.ivoryDim)
            } else if session.rematchOffered {
                Text(L.t("online.rematchOffered", "%1$@ wants another game. You would play %2$@.", name, nextColour))
                    .appFont(.subheadline, weight: .semibold)
                    .foregroundStyle(Theatre.ivory)
                    .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 10) {
                    Button {
                        session.respondToRematch(accept: true, as: hello())
                    } label: {
                        Text(L.t("online.accept", "Accept")).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                    Button {
                        session.respondToRematch(accept: false)
                    } label: {
                        Text(L.t("online.decline", "Decline")).frame(maxWidth: .infinity)
                    }
                    .buttonStyle(PillButtonStyle(emphasis: .danger, usesBodySize: true))
                }
            } else if session.rematchOfferSent {
                HStack(spacing: 9) {
                    BrassActivityIndicator(size: 15)
                    Text(L.t("online.rematchWaiting", "Asking %@ for another game…", name))
                        .appFont(.subheadline)
                        .foregroundStyle(Theatre.ivoryDim)
                }
            } else if session.rematchDeclined {
                Text(L.t("online.rematchDeclined", "%@ does not want another game.", name))
                    .appFont(.subheadline)
                    .foregroundStyle(Theatre.ivoryDim)
            } else {
                Button {
                    session.offerRematch(as: hello())
                } label: {
                    Label {
                        Text(L.t("online.playAgain", "Play again"))
                    } icon: {
                        BrassIcon("arrow.clockwise", size: 17)
                    }
                    .frame(maxWidth: .infinity)
                }
                .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                Text(L.t("online.rematchDetail", "The same clock, colours swapped: you would play %@.", nextColour))
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.ivoryDim)
                    .fixedSize(horizontal: false, vertical: true)
                Text(UnratedReason.rematch.text)
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.ivoryDim)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .animation(.easeOut(duration: 0.2), value: session.rematchOffered)
        .animation(.easeOut(duration: 0.2), value: session.rematchOfferSent)
    }
}

private struct RatingCall {
    let session: ObjectIdentifier
    let game: Int
    let reason: UnratedReason?
}

private enum Scoring: Equatable {
    case rated(before: Int, after: Int, delta: Int)
    case unrated(UnratedReason)
}

private struct RoomFriendsPicker: View {
    @Environment(AppModel.self) private var app
    let service: OnlineService
    let invite: (OnlinePlayer) -> Void
    @State private var friends: [OnlinePlayer]?
    @State private var failed = false
    @State private var attempt = 0

    var body: some View {
        Card {
            Slug(text: L.t("online.yourFriends", "Your friends"))
            if let message = service.friendAccessMessage {
                Text(message).appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            }
            if let friends {
                if friends.isEmpty {
                    Text(L.t("online.noFriendsYet", "No friends yet."))
                        .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
                }
                ForEach(friends) { friend in
                    HStack {
                        VStack(alignment: .leading) {
                            Text(verbatim: friend.alias).appFont(.headline)
                            Text(app.boards.presence[friend.id]?.label ?? L.t("online.friendOffline", "Offline"))
                                .appFont(.caption).foregroundStyle(Theatre.ivoryDim)
                        }
                        Spacer()
                        Button(L.t("online.invite", "Invite")) { invite(friend) }
                            .buttonStyle(PillButtonStyle(emphasis: .solid, usesBodySize: true))
                            .disabled(app.boards.presence[friend.id]?.word != "online" ||
                                (service.isGameCenterFriendOnly(friend.id) &&
                                 (!app.progress.appearance.showsOnline || app.boards.presence[friend.id] == nil)))
                    }
                }
            } else if failed {
                Button(L.t("common.tryAgain", "Try again")) { attempt += 1 }
                    .buttonStyle(PillButtonStyle(emphasis: .ghost, usesBodySize: true))
            } else {
                BrassActivityIndicator(size: 16)
            }
        }
        .task(id: attempt) {
            failed = false
            let list = await service.friends(requestGameCenterAccess: true)
            guard !Task.isCancelled else { return }
            friends = list?.friends.sorted { $0.alias.localizedCaseInsensitiveCompare($1.alias) == .orderedAscending }
            failed = list == nil
            await app.boards.refreshPresence(using: service)
        }
    }
}

private struct OnlineProfileControls: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        Card {
            BrassToggle(
                L.t("settings.showOnline", "Show when I'm online"),
                isOn: Binding(
                    get: { app.progress.appearance.showsOnline },
                    set: { on in app.update { $0.appearance.showsOnline = on } }
                )
            )
            Text(L.t("settings.showOnlineNote", "While Brass Pawn is on your screen, players can see that you are online, looking for a game or in one, so an invitation reaches you when you are there to play. It is forgotten five minutes after you leave."))
                .appFont(.footnote)
                .foregroundStyle(Theatre.ivoryDim)
                .fixedSize(horizontal: false, vertical: true)
        }
    }
}
