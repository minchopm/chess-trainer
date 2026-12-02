import ChessTraining
import SwiftUI
#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

/// Rank list, online players, and friends backed by the Brass Pawn online service.
struct PeopleScreen: View {
    enum Kind: String, CaseIterable, Identifiable {
        case ranks, players, friends
        var id: String { rawValue }

        var title: String {
            switch self {
            case .ranks: L.t("online.rankList", "Rank list")
            case .players: L.t("online.players", "Players")
            case .friends: L.t("online.friends", "Friends")
            }
        }
    }

    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State var kind: Kind
    @State var clock: TimeControl
    @State private var rankScope: OnlineBoards.Scope = .top
    @State private var sentFolder = false
    @State private var copiedCode: String?
    @State private var showsRequests = false
    @State private var friendCode = ""
    @State private var requestFeedback: String?
    @State private var sendingRequest = false
    @State private var query = ""
    @State private var searchResults: [BoardPlayer]?
    @State private var busy: Set<String> = []
    private struct FriendDecision {
        let player: BoardPlayer
        let state: OnlineBoards.FriendState
        let title: String
    }
    @State private var pendingDecision: FriendDecision?

    init(kind: Kind, clock: TimeControl) {
        _kind = State(initialValue: kind)
        _clock = State(initialValue: clock)
    }

    private var boards: OnlineBoards { app.boards }

    var body: some View {
        VStack(spacing: 0) {
            BrassNavigationHeader(
                title: showsRequests ? L.t("online.friendRequests", "Requests") : kind.title,
                backShortcut: .cancelAction
            ) {
                if showsRequests { showsRequests = false } else { dismiss() }
            }
            ScrollView {
                LazyVStack(alignment: .leading, spacing: kind == .friends ? 16 : 12) {
                    if kind == .friends {
                        Group { friends }
                            .foregroundStyle(Theatre.ivory)
                            .appFont(.subheadline, weight: .semibold)
                            .buttonStyle(BrassPressStyle())
                    } else {
                        BrassSegmentedPicker(
                            L.t("common.mode", "Mode"),
                            selection: $kind,
                            options: [.ranks, .players]
                        ) { tab in
                            Text(tab.title)
                        }

                        Card {
                            Text(L.t("online.clock", "Clock")).appFont(.caption).textCase(.uppercase)
                                .foregroundStyle(Theatre.ivoryDim)
                            BrassSegmentedPicker(L.t("online.clock", "Clock"), selection: $clock,
                                                 options: Array(TimeControl.allCases)) { control in
                                Text(verbatim: "\(control.minutes)")
                            }
                            LookingNow(count: boards.lookingNow[clock], control: clock)
                        }

                        BrassSearchField(placeholder: L.t("online.searchPlayers", "Search by nickname"), text: $query)

                        if !boards.hasLoaded && boards.isLoading {
                            HStack(spacing: 9) {
                                BrassActivityIndicator(size: 15)
                                Text(L.t("online.loadingLists", "Reading the lists…"))
                                    .appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 20)
                        } else {
                            switch kind {
                            case .ranks: ranks
                            case .players: players
                            case .friends: friends
                            }
                        }

                        Text(L.t("online.friendlyNote", "Invitations and rematches are friendly games, and only one game a day against the same opponent is rated: a place on the list is won against whoever the search finds."))
                            .appFont(.caption2)
                            .foregroundStyle(Theatre.ivoryFaint)
                            .fixedSize(horizontal: false, vertical: true)
                            .padding(.horizontal, 4)
                            .padding(.top, 6)

                        Text(L.t("online.servicePlayersNote", "Nicknames and ratings are kept by Brass Pawn's own game service, the same for iPhone, iPad, Mac and Android. Online now means the app is on their screen."))
                            .appFont(.caption2)
                            .foregroundStyle(Theatre.ivoryFaint)
                            .fixedSize(horizontal: false, vertical: true)
                            .padding(.horizontal, 4)
                    }
                }
                .padding(12)
                .padding(.bottom, 30)
            }
            .refreshable {
                if kind != .friends {
                    await boards.refresh(using: app.service)
                    await boards.loadScope(rankScope, on: clock, using: app.service)
                }
                app.heard(await boards.refreshFriends(using: app.service, requestGameCenterAccess: kind == .friends))
            }
        }
        .playerActionsPresenter()
        .disabled(pendingDecision != nil)
        .accessibilityHidden(pendingDecision != nil)
        .screenWidth(.reading)
        .background(Theatre.ink.ignoresSafeArea())
        .overlay {
            if let decision = pendingDecision {
                BrassConfirmationOverlay(
                    title: decision.title, message: decision.player.alias,
                    confirmTitle: decision.title, cancelTitle: L.t("common.back", "Back"),
                    onConfirm: {
                        pendingDecision = nil
                        guard boards.friendState(of: decision.player) == decision.state else { return }
                        change(decision.player) { await boards.unfriend(decision.player, using: app.service) }
                    },
                    onCancel: { pendingDecision = nil }
                )
            }
        }
        .task {
            if kind != .friends && !boards.hasLoaded {
                await boards.refresh(using: app.service)
            }
        }
        .task(id: "\(clock.minutes)-\(rankScope.rawValue)-\(app.service.isSignedIn)") {
            guard kind != .friends, app.service.isSignedIn else { return }
            await boards.loadScope(rankScope, on: clock, using: app.service)
            await boards.refreshLooking(using: app.service)
        }
        #if canImport(UIKit)
        .appCover(item: Binding(
            get: { kind == .friends ? app.matchmaker.pendingAuthController : nil },
            set: { app.matchmaker.pendingAuthController = $0 }
        )) { item in HostedController(controller: item.controller) }
        #endif
        .task(id: "\(kind.rawValue)-\(app.matchmaker.isAuthenticated)-\(app.service.account ?? "")") {
            app.heard(await boards.refreshFriends(using: app.service, requestGameCenterAccess: kind == .friends))
            if kind == .friends { await boards.refreshPresence(using: app.service) }
        }
        .task(id: "\(query)-\(clock.minutes)") {
            let trimmed = query.trimmingCharacters(in: .whitespacesAndNewlines)
            guard !trimmed.isEmpty else {
                searchResults = nil
                return
            }
            try? await Task.sleep(for: .milliseconds(250))
            guard !Task.isCancelled else { return }
            searchResults = await boards.search(query: trimmed, on: clock, using: app.service)
        }
        .task {
            while !Task.isCancelled {
                await boards.refreshPresence(using: app.service)
                try? await Task.sleep(for: .seconds(60))
            }
        }
    }

    // MARK: - Searching

    private var hasQuery: Bool {
        !query.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty
    }

    private func matches(_ player: BoardPlayer) -> Bool {
        let wanted = query.trimmingCharacters(in: .whitespacesAndNewlines)
        return wanted.isEmpty || player.alias.localizedStandardContains(wanted)
    }

    private func mergedSearch(with local: [BoardPlayer]) -> [BoardPlayer] {
        var seen = Set<String>()
        var combined: [BoardPlayer] = []
        for p in local where seen.insert(p.key ?? p.id).inserted {
            combined.append(p)
        }
        for p in (searchResults ?? []) where seen.insert(p.key ?? p.id).inserted {
            combined.append(p)
        }
        return combined
    }

    // MARK: - Rank List

    @ViewBuilder
    private var ranks: some View {
        BrassSegmentedPicker(
            L.t("online.rankList", "Rank list"),
            selection: $rankScope,
            options: Array(OnlineBoards.Scope.allCases)
        ) { scope in
            Text(scope.title)
        }

        let baseEntries = boards.entries(for: clock, scope: rankScope).filter(matches)
        let entries = hasQuery ? mergedSearch(with: baseEntries) : baseEntries

        if !hasQuery {
            Card {
                HStack(alignment: .firstTextBaseline) {
                    VStack(alignment: .leading, spacing: 3) {
                        Text(L.t("online.yourPlace", "Your place")).appFont(.caption).textCase(.uppercase)
                            .foregroundStyle(Theatre.ivoryDim)
                        if let me = boards.myEntry(for: clock, scope: rankScope), let rank = me.rank {
                            Text(L.t("online.placeOf", "%1$lld of %2$lld", rank, max(rank, boards.total(for: clock, scope: rankScope))))
                                .appFont(size: 22, weight: .semibold).monospacedDigit()
                        } else {
                            Text(L.t("online.rankEmptyMe", "Play a rated game on this clock to get a place."))
                                .appFont(.footnote)
                                .foregroundStyle(Theatre.ivoryDim)
                        }
                    }
                    Spacer()
                    if let me = boards.myEntry(for: clock, scope: rankScope), let rating = me.rating {
                        Text(verbatim: "\(rating)")
                            .appFont(size: 22, weight: .semibold).monospacedDigit()
                            .foregroundStyle(Theatre.brassHot)
                    }
                }
            }
        }

        if entries.isEmpty {
            empty(hasQuery
                  ? L.t("online.noMatch", "Nobody by that nickname among the players read so far.")
                  : L.t("online.nobodyRanked", "Nobody has a rating on this clock yet. The first game played on it starts the list."))
        } else {
            rows(entries, showsRank: !hasQuery)
        }
    }

    // MARK: - Players & Friends

    @ViewBuilder
    private var players: some View {
        if hasQuery {
            let localMatches = (boards.onlineNow() + boards.active() + boards.inactive()).filter(matches)
            let found = mergedSearch(with: localMatches)
            if found.isEmpty {
                empty(L.t("online.noMatch", "Nobody by that nickname among the players read so far."))
            } else {
                rows(found, showsRank: false)
            }
        } else {
            let online = boards.onlineNow()
            let active = boards.active()
            let inactive = boards.inactive()
            if online.isEmpty && active.isEmpty && inactive.isEmpty {
                empty(L.t("online.nobodyYet", "Nobody else has played online yet. Invite somebody with a link from the lobby."))
            }
            section(L.t("online.presence.online", "Online now"), online)
            section(L.t("online.activeThisWeek", "Active this week"), active)
            section(L.t("online.notSeenThisWeek", "Not seen this week"), inactive)
        }
    }

    @ViewBuilder
    private var friends: some View {
        if showsRequests {
            HStack(spacing: 10) {
                folderButton(false, L.t("online.received", "Received"), "tray.and.arrow.down.fill")
                folderButton(true, L.t("online.friendsSent", "Sent"), "paperplane.fill")
            }
            let requests = sentFolder ? boards.outgoing : boards.incoming
            if requests.isEmpty {
                Text(L.t("online.noRequests", "No pending requests.")).foregroundStyle(Theatre.ivoryDim)
            } else {
                rows(requests, showsRank: false)
            }
        } else {
            VStack(alignment: .leading, spacing: 14) {
                HStack {
                    Text(L.t("online.yourCode", "Your code")).appFont(.title3, weight: .bold)
                    Spacer()
                    if let key = app.service.myKey {
                        let copied = copiedCode == key
                        Button {
                            #if canImport(UIKit)
                            UIPasteboard.general.string = key.uppercased()
                            #elseif canImport(AppKit)
                            NSPasteboard.general.clearContents()
                            NSPasteboard.general.setString(key.uppercased(), forType: .string)
                            #endif
                            copiedCode = key
                        } label: {
                            Label(copied ? L.t("online.copied", "Copied") : L.t("online.copy", "Copy"),
                                  brassIcon: copied ? "checkmark" : "doc.on.doc")
                                .appFont(.subheadline, weight: .semibold)
                                .foregroundStyle(Theatre.brassHot)
                                .padding(.horizontal, 12).padding(.vertical, 7)
                                .background(.black.opacity(0.25), in: Capsule())
                                .overlay { Capsule().strokeBorder(Theatre.brass.opacity(0.35)) }
                                .frame(minHeight: 44)
                        }
                    }
                }
                if let key = app.service.myKey {
                    Text(verbatim: key.uppercased())
                        .font(.system(.body, design: .monospaced, weight: .semibold))
                        .lineLimit(1).minimumScaleFactor(0.35)
                        .padding(.horizontal, 8).padding(.vertical, 13)
                        .frame(maxWidth: .infinity)
                        .background(.black.opacity(0.26), in: RoundedRectangle(cornerRadius: 13))
                        .overlay { RoundedRectangle(cornerRadius: 13).strokeBorder(Theatre.brass.opacity(0.2)) }
                } else {
                    Text(L.t("online.signInPrompt", "Sign in to Game Center to play online."))
                        .foregroundStyle(Theatre.ivoryDim)
                }
            }
            .padding(16)
            .friendSurface(radius: 22, selected: true)

            HStack(spacing: 8) {
                TextField(L.t("online.friendCode", "Friend code"), text: $friendCode)
                    .textFieldStyle(.plain).autocorrectionDisabled()
                    #if canImport(UIKit)
                    .textInputAutocapitalization(.characters)
                    #endif
                    .onChange(of: friendCode) { _, newValue in
                        requestFeedback = nil
                        let filtered = String(
                            newValue.uppercased().unicodeScalars.filter {
                                ($0.value >= 48 && $0.value <= 57) || ($0.value >= 65 && $0.value <= 70)
                            }.prefix(32)
                        )
                        if filtered != newValue { friendCode = filtered }
                    }
                    .onSubmit { if app.service.isSignedIn { sendFriendRequest() } }
                    .padding(.horizontal, 12).frame(minHeight: 48)
                    .friendSurface()
                Button { sendFriendRequest() } label: {
                    Text(L.t("online.addAsFriend", "Add as friend"))
                        .fixedSize(horizontal: true, vertical: false)
                        .padding(.horizontal, 12).frame(minHeight: 48)
                        .friendSurface(selected: true)
                }
                .disabled(!app.service.isSignedIn || sendingRequest || !validFriendCode)
                .opacity(app.service.isSignedIn && validFriendCode ? 1 : 0.55)
            }
            Button {
                sentFolder = false
                showsRequests = true
            } label: {
                HStack(spacing: 10) {
                    Label(L.t("online.friendRequests", "Requests"), brassIcon: "envelope")
                    Spacer()
                    if !boards.incoming.isEmpty {
                        Text(verbatim: String(boards.incoming.count))
                            .padding(5).background(Theatre.brass, in: Circle()).foregroundStyle(Theatre.ink)
                    }
                    BrassIcon("chevron.forward", size: 12)
                }
                .padding(.horizontal, 14).frame(minHeight: 48).friendSurface()
            }
            if let requestFeedback {
                Text(requestFeedback).appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            }
            Text(L.t("online.yourFriends", "Your friends")).appFont(.headline, weight: .bold)
                .accessibilityAddTraits(.isHeader)
            if let message = app.service.friendAccessMessage {
                Text(message).appFont(.footnote).foregroundStyle(Theatre.ivoryDim)
            }
            if boards.friends.isEmpty {
                Text(L.t("online.noFriendsYet", "No friends yet.")).foregroundStyle(Theatre.ivoryDim)
            } else {
                rows(boards.friends, showsRank: false)
            }
        }
    }

    private func folderButton(_ sent: Bool, _ title: String, _ symbol: String) -> some View {
        Button { sentFolder = sent } label: {
            Label(title, brassIcon: symbol)
                .frame(maxWidth: .infinity, minHeight: 48)
                .friendSurface(selected: sentFolder == sent)
        }
        .accessibilityAddTraits(sentFolder == sent ? .isSelected : [])
    }

    private var normalizedCode: String {
        friendCode.filter { !$0.isWhitespace && $0 != "-" }.lowercased()
    }

    private var validFriendCode: Bool {
        normalizedCode.count == 32 && normalizedCode.allSatisfy { $0.isASCII && $0.isHexDigit }
            && normalizedCode != app.service.myKey?.lowercased()
    }

    private func sendFriendRequest() {
        guard validFriendCode, !sendingRequest else { return }
        let key = normalizedCode
        sendingRequest = true
        Task {
            defer { sendingRequest = false }
            if await app.service.request(key) {
                friendCode = ""
                app.heard(await boards.refreshFriends(using: app.service))
                requestFeedback = L.t("online.requestSent", "Request sent")
            } else {
                requestFeedback = L.t("online.requestFailed", "Couldn’t send the request. Check the code and try again.")
            }
        }
    }

    @ViewBuilder
    private func section(_ title: String, _ list: [BoardPlayer]) -> some View {
        if !list.isEmpty {
            Slug(text: title + " · \(list.count)")
                .padding(.horizontal, 4)
                .padding(.top, 6)
            rows(list, showsRank: false)
        }
    }

    private func rows(_ list: [BoardPlayer], showsRank: Bool) -> some View {
        Panel(padding: 6) {
            LazyVStack(spacing: 0) {
                ForEach(list) { player in
                    let row = PlayerRow(player: player, showsRank: showsRank, showsPresence: kind != .ranks,
                                        friendship: friendship(player), busy: busy.contains(player.id))
                    if kind != .ranks, boards.friendState(of: player) == .friend, !app.service.gameCenterFriendIDs.contains(player.id) {
                        PlayerActionsRow(alias: player.alias, title: L.t("online.removeFriend", "Remove friend"), action: {
                            pendingDecision = FriendDecision(player: player, state: .friend, title: L.t("online.removeFriend", "Remove friend"))
                        }) { row }
                    } else {
                        row
                    }
                    if player.id != list.last?.id { Rule() }
                }
            }
        }
    }

    private func friendship(_ player: BoardPlayer) -> PlayerRow.Friendship? {
        guard !player.isLocal, player.key != nil else { return nil }
        let befriend = { change(player) { await boards.befriend(player, using: app.service) } }
        switch boards.friendState(of: player) {
        case .none: return .ask(befriend)
        case .asked: return .sent { pendingDecision = FriendDecision(player: player, state: .asked, title: L.t("online.cancelRequest", "Take the request back")) }
        case .askedBy: return .answer(accept: befriend) { pendingDecision = FriendDecision(player: player, state: .askedBy, title: L.t("online.decline", "Decline")) }
        case .friend: return nil
        }
    }

    private func change(_ player: BoardPlayer, _ work: @escaping () async -> Void) {
        guard !busy.contains(player.id) else { return }
        busy.insert(player.id)
        Task {
            await work()
            busy.remove(player.id)
        }
    }

    private func empty(_ text: String) -> some View {
        Text(text)
            .appFont(.footnote)
            .foregroundStyle(Theatre.ivoryDim)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(14)
    }
}

/// One player row: avatar, nickname, status/last-seen, rating, and friend actions.
struct PlayerRow: View {
    enum Friendship {
        case ask(() -> Void)
        case sent(takeBack: () -> Void)
        case answer(accept: () -> Void, decline: () -> Void)
    }

    @Environment(AppModel.self) private var app
    let player: BoardPlayer
    let showsRank: Bool
    var showsPresence = true
    var friendship: Friendship? = nil
    var busy = false

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 11) {
                playerInfo
            }
            if hasRequest {
                HStack(spacing: 8) { actions }
            }
        }
        .padding(.vertical, 8)
        .padding(.horizontal, 8)
        .background {
            if player.isLocal {
                BrassPlateShape(cut: 7).fill(Theatre.ink4.opacity(0.9))
            }
        }
        .accessibilityElement(children: .contain)
    }

    private var hasRequest: Bool {
        switch friendship {
        case .answer, .sent: true
        default: false
        }
    }

    @ViewBuilder
    private var playerInfo: some View {
        if showsRank {
            Text(verbatim: player.rank.map { "\($0)" } ?? "–")
                .appFont(size: 13, weight: .semibold)
                .monospacedDigit()
                .foregroundStyle((player.rank ?? 99) <= 3 ? Theatre.brassHot : Theatre.ivoryFaint)
                .frame(width: 28, alignment: .trailing)
        }
        avatar
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 5) {
                Text(verbatim: player.alias)
                    .appFont(.subheadline, weight: .semibold)
                    .foregroundStyle(player.isLocal ? Theatre.brassHot : Theatre.ivory)
                    .lineLimit(1)
                if app.boards.friendState(of: player) == .friend {
                    BrassIcon("person.2.fill", size: 11)
                        .foregroundStyle(Theatre.brassHot.opacity(0.8))
                        .accessibilityLabel(L.t("online.friend", "Friend"))
                }
            }
            if showsPresence, let line = app.boards.status(of: player)?.label ?? (app.boards.friendState(of: player) == .friend ? L.t("online.friendOffline", "Offline") : seen) {
                HStack(spacing: 5) {
                    Circle()
                        .fill(dot)
                        .frame(width: 6, height: 6)
                    Text(line)
                        .appFont(.caption2)
                        .foregroundStyle(Theatre.ivoryDim)
                        .lineLimit(1)
                }
            }
        }
        Spacer(minLength: 6)
        if !hasRequest { actions }
        if let rating = player.rating {
            Text(verbatim: "\(rating)")
                .appFont(size: 16, weight: .semibold)
                .monospacedDigit()
                .foregroundStyle(player.isLocal ? Theatre.brassHot : Theatre.ivory)
        }
    }

    @ViewBuilder
    private var actions: some View {
        if busy {
            BrassActivityIndicator(size: 15)
                .frame(width: 34, height: 34)
        } else if let friendship {
            friendButtons(friendship)
        }

    }

    @ViewBuilder
    private func friendButtons(_ friendship: Friendship) -> some View {
        switch friendship {
        case .ask(let ask):
            SquareButton(symbol: "person.badge.plus", label: L.t("online.addAsFriend", "Add as friend") + " " + player.alias,
                         action: ask)
        case .sent(let takeBack):
            decisionButton(L.t("online.cancelRequest", "Take the request back"), emphasis: .danger, action: takeBack)
        case .answer(let accept, let decline):
            decisionButton(L.t("online.accept", "Accept"), emphasis: .solid, action: accept)
            decisionButton(L.t("online.decline", "Decline"), emphasis: .danger, action: decline)
        }
    }

    private func decisionButton(_ title: String, emphasis: PillButtonStyle.Emphasis, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).frame(maxWidth: .infinity, minHeight: 20)
        }
        .buttonStyle(PillButtonStyle(emphasis: emphasis, usesBodySize: true))
    }

    @ViewBuilder
    private var avatar: some View {
            Text(verbatim: String(player.alias.prefix(1)).uppercased())
                .appFont(size: 15, weight: .semibold)
                .foregroundStyle(Theatre.brassHot)
                .frame(width: 34, height: 34)
                .background { Circle().fill(Theatre.ink4) }
                .overlay { Circle().strokeBorder(Theatre.brassDeep.opacity(0.6), lineWidth: 0.7) }
    }

    private var dot: Color {
        switch app.boards.status(of: player) {
        case .looking, .online: Theatre.good
        case .playing: Theatre.brassHot
        case nil: Theatre.ivoryFaint.opacity(0.45)
        }
    }

    private var seen: String? {
        guard player.lastSeen > .distantPast else {
            return app.boards.recent.contains { $0.id == player.id } ? L.t("online.playedRecently", "Played recently") : nil
        }
        let formatter = RelativeDateTimeFormatter()
        formatter.locale = L.language.locale
        formatter.dateTimeStyle = .named
        formatter.unitsStyle = .full
        return formatter.localizedString(for: min(player.lastSeen, Date()), relativeTo: Date())
    }
}

struct LookingNow: View {
    let count: Int?
    let control: TimeControl

    var body: some View {
        if let count, count > 0 {
            HStack(spacing: 6) {
                Circle().fill(Theatre.good).frame(width: 6, height: 6)
                Text(L.t("online.lookingNow", "Looking for a %1$@ game right now: %2$lld", control.label, count))
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.ivoryDim)
            }
        }
    }
}

private struct SquareButton: View {
    let symbol: String
    let label: String
    var dim = false
    let action: () -> Void

    var body: some View {
        Button(action: action) {
            BrassIcon(symbol, size: 13)
                .foregroundStyle(dim ? Theatre.ivoryDim : Theatre.brassHot)
                .frame(width: 34, height: 34)
                .background { BrassPlateShape(cut: 7).fill(Theatre.ink3) }
                .overlay { BrassPlateShape(cut: 7).strokeBorder(Theatre.brassDeep.opacity(dim ? 0.4 : 0.7), lineWidth: 0.8) }
        }
        .buttonStyle(BrassPressStyle())
        .accessibilityLabel(label)
    }
}

private struct Rule: View {
    var body: some View {
        Rectangle().fill(Theatre.ruleSoft).frame(height: 1).padding(.horizontal, 8)
    }
}

private extension View {
    func friendSurface(radius: CGFloat = 14, selected: Bool = false) -> some View {
        let shape = RoundedRectangle(cornerRadius: radius, style: .continuous)
        return background {
            shape.fill(LinearGradient(colors: [
                selected ? Theatre.brassDeep.opacity(0.57) : Theatre.ink4,
                Theatre.ink3, Theatre.ink2
            ], startPoint: .topLeading, endPoint: .bottomTrailing))
        }
        .overlay { shape.strokeBorder(Theatre.brass.opacity(selected ? 0.55 : 0.28)) }
        .contentShape(shape)
    }
}

/// Shared trailing action menu for a friend or a private-room participant.
struct PlayerActionsRow<Content: View>: View {
    let alias: String
    let title: String
    let action: () -> Void
    @ViewBuilder let content: () -> Content
    @State private var showing = false

    var body: some View {
        HStack {
            content()
            Button { showing = true } label: {
                HStack(spacing: 3) {
                    ForEach(0..<3, id: \.self) { _ in Circle().fill(Theatre.brassHot).frame(width: 4, height: 4) }
                }
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
            }
            .buttonStyle(BrassPressStyle())
            .accessibilityLabel(L.t("online.playerActions", "Actions for %@", alias))
        }
        .overlay(alignment: .leading) {
            #if canImport(UIKit)
            PlayerSecondaryClick { showing = true }
                .padding(.trailing, 44)
                .accessibilityHidden(true)
            #elseif canImport(AppKit)
            MacPlayerSecondaryClick { showing = true }
                .padding(.trailing, 44)
                .accessibilityHidden(true)
            #endif
        }
        .onLongPressGesture { showing = true }
        .accessibilityAction(named: Text(L.t("online.playerActions", "Actions for %@", alias))) { showing = true }
        .anchorPreference(key: PlayerActionAnchorKey.self, value: .bounds) { bounds in
            guard showing else { return nil }
            return PlayerActionAnchor(bounds: bounds, title: title, dismiss: { showing = false }, perform: {
                showing = false
                action()
            })
        }
    }
}

#if canImport(UIKit)
private struct PlayerSecondaryClick: UIViewRepresentable {
    var open: () -> Void

    final class Surface: UIView {
        var open: (() -> Void)?
        @objc func secondaryClick() { open?() }
    }

    func makeUIView(context: Context) -> Surface {
        let view = Surface()
        let click = UITapGestureRecognizer(target: view, action: #selector(Surface.secondaryClick))
        click.buttonMaskRequired = .secondary
        view.addGestureRecognizer(click)
        return view
    }

    func updateUIView(_ view: Surface, context: Context) { view.open = open }
}
#elseif canImport(AppKit)
private struct MacPlayerSecondaryClick: NSViewRepresentable {
    var open: () -> Void
    final class Surface: NSView {
        var open: (() -> Void)?
        override func rightMouseDown(with event: NSEvent) { open?() }
    }
    func makeNSView(context: Context) -> Surface { Surface() }
    func updateNSView(_ view: Surface, context: Context) { view.open = open }
}
#endif

private struct PlayerActionAnchor {
    let bounds: Anchor<CGRect>
    let title: String
    let dismiss: () -> Void
    let perform: () -> Void
}

private enum PlayerActionAnchorKey: PreferenceKey {
    static var defaultValue: PlayerActionAnchor? { nil }
    static func reduce(value: inout PlayerActionAnchor?, nextValue: () -> PlayerActionAnchor?) {
        if let next = nextValue() { value = next }
    }
}

private struct PlayerActionsOverlay: View {
    let target: PlayerActionAnchor
    @ScaledMetric private var menuWidth: CGFloat = 220

    var body: some View {
        GeometryReader { proxy in
            let row = proxy[target.bounds]
            let width = min(menuWidth, max(0, proxy.size.width - 16))
            let below = row.maxY + 64 <= proxy.size.height
            ZStack(alignment: .topLeading) {
                Button(action: target.dismiss) {
                    Color.clear.contentShape(Rectangle())
                }
                .buttonStyle(BrassPressStyle())
                .accessibilityLabel(L.t("common.back", "Back"))
                .keyboardShortcut(.cancelAction)
                Button(action: target.perform) {
                    Text(target.title).frame(maxWidth: .infinity, minHeight: 24)
                }
                .buttonStyle(PillButtonStyle(emphasis: .danger, usesBodySize: true))
                .frame(width: width)
                .offset(x: max(8, min(row.maxX - width, proxy.size.width - width - 8)),
                        y: max(8, below ? row.maxY + 4 : row.minY - 56))
            }
            .accessibilityAddTraits(.isModal)
        }
    }
}

extension View {
    func playerActionsPresenter() -> some View {
        overlayPreferenceValue(PlayerActionAnchorKey.self) { target in
            if let target { PlayerActionsOverlay(target: target) }
        }
    }
}
