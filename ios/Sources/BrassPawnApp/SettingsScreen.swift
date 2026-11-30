import BoardScene
import ChessCore
import ChessTraining
import SwiftUI

/// A slim row at the top of every training screen. The middle content is
/// centred against the whole screen, not against the space left by the back
/// button, so titles and mode pickers do not drift to the right.
struct TopBar<Content: View>: View {
    @Environment(ActivityGuard.self) private var activity
    @Environment(Navigator.self) private var navigator
    /// Set only by an online game. The row is empty during play anyway, and a
    /// clock is the one thing that has to be readable without looking away
    /// from the board.
    var clocks: ClockStrip?
    /// No title row at all — just the way out, floating in the strip above.
    ///
    /// A screen reached by tapping "Watch" does not need to be headed "Watch":
    /// nobody arrives there wondering where they are, and a row spent saying so
    /// is a row the list could have had.
    var bare = false
    @ViewBuilder var content: Content

    /// Empty training headers use Spacer/Color.clear as their centre content.
    /// Without an explicit height those flexible views consume the remaining
    /// screen and push the board away.
    nonisolated static var rowHeight: CGFloat { 30 }

    /// The strip above the bar — what the hidden status bar left free. Read
    /// rather than assumed; `BrassBackButton.headroom(strip:rowHeight:)` says
    /// why. It is the window's inset, so it does not depend on this row's own
    /// padding and reading it cannot chase its own tail.
    @State private var strip: CGFloat = 0

    private var height: CGFloat { bare ? 0 : Self.rowHeight }

    var body: some View {
        // Whatever the screen puts here — a mode picker, usually — is a way
        // out of the game as much as the tab bar is, so it goes away for
        // the same reason and comes back at the same moment.
        Group {
            if activity.isActive {
                if let clocks { clocks } else { Color.clear }
            } else {
                content
            }
        }
        .frame(maxWidth: .infinity, alignment: .center)
        // Shorter than it was, and the way out no longer sits in it.
        .frame(height: height)
        .padding(.horizontal, 54)
        .overlay(alignment: .leading) {
            // Lifted into the strip above, which the app leaves empty — it
            // hides the status bar, so the room the clock would have taken was
            // going spare. A row of its own for one round button is a row the
            // list could have had.
            //
            // How far it may rise depends on how much strip this device left,
            // so the reader is here to ask: it fills the row and reports where
            // in the window the row begins. Nothing about the layout depends on
            // the answer — only the offset does — so this costs a pass and no
            // reflow.
            GeometryReader { proxy in
                BrassBackButton {
                    if activity.isActive { activity.requestExit() } else { navigator.goToMenu() }
                }
                .frame(width: proxy.size.width, height: proxy.size.height, alignment: .leading)
                .offset(y: BrassBackButton.lift(
                    above: proxy.frame(in: .global).minY, rowHeight: proxy.size.height
                ))
            }
        }
        .padding(.horizontal, 12)
        .padding(.top, max(Mac.topBarHeadroom,
                           BrassBackButton.headroom(strip: strip, rowHeight: height)))
        .padding(.bottom, 2)
        .background {
            GeometryReader { proxy in
                Color.clear.preference(key: TopStrip.self, value: proxy.safeAreaInsets.top)
            }
            // Ignoring it is what makes it visible: a reader inside the safe
            // area is told there is none, and reports zero on every device.
            .ignoresSafeArea()
        }
        .onPreferenceChange(TopStrip.self) { [$strip] value in
            $strip.wrappedValue = value
        }
    }
}

/// How much room the window leaves above the top bar.
private struct TopStrip: PreferenceKey {
    static let defaultValue: CGFloat = 0
    static func reduce(value: inout CGFloat, nextValue: () -> CGFloat) {
        value = max(value, nextValue())
    }
}

private struct LanguageChoices: View {
    let onClose: () -> Void
    @State private var query = ""

    private func matches(_ name: String) -> Bool {
        query.isEmpty || name.localizedStandardContains(query)
    }

    var body: some View {
        let system = L.t("settings.systemLanguage", "System default")
        let results = L.language.supported.filter { identifier in
            matches(L.language.name(identifier))
                || matches(L.language.locale.localizedString(forIdentifier: identifier) ?? identifier)
        }

        BrassModalBackdrop(onBackdropTap: onClose) {
            BrassModalPanel {
                Text(L.t("settings.language", "Language"))
                    .appFont(.title2, weight: .semibold)
                    .foregroundStyle(Theatre.ivory)
                    .accessibilityAddTraits(.isHeader)

                HStack {
                    TextField(L.t("settings.searchLanguages", "Search languages"), text: $query)
                        .textFieldStyle(.plain)
                        .autocorrectionDisabled()
                        .accessibilityIdentifier("language.search")
                    if !query.isEmpty {
                        Button(L.t("common.clear", "Clear")) { query = "" }
                            .buttonStyle(BrassPressStyle())
                            .foregroundStyle(Theatre.brassHot)
                    }
                }
                .appFont(.body)
                .foregroundStyle(Theatre.ivory)
                .padding(.horizontal, 12)
                .frame(minHeight: 44)
                .background { BrassPlateShape(cut: 8).fill(Theatre.ink3) }
                .overlay { BrassPlateShape(cut: 8).strokeBorder(Theatre.rule, lineWidth: 1) }

                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 4) {
                        if matches(system) {
                            option("", name: system)
                        }
                        ForEach(results, id: \.self) { identifier in
                            option(identifier, name: L.language.name(identifier))
                        }
                        if results.isEmpty && !matches(system) {
                            Text(L.t("settings.noMatchingLanguages", "No matching languages"))
                                .appFont(.subheadline)
                                .foregroundStyle(Theatre.ivoryDim)
                                .padding(.vertical, 10)
                        }
                    }
                }
                .id(query)
                .frame(maxHeight: 400)

                Button(action: onClose) {
                    Text(L.t("common.cancel", "Cancel")).frame(maxWidth: .infinity)
                }
                .buttonStyle(PillButtonStyle(emphasis: .ghost, usesBodySize: true))
                .keyboardShortcut(.cancelAction)
            }
        }
        .accessibilityAction(.escape, onClose)
    }

    private func option(_ identifier: String, name: String) -> some View {
        let selected = L.language.selection == identifier
        return Button {
            L.language.selection = identifier
            onClose()
        } label: {
            Text(verbatim: name)
                .appFont(.body, weight: selected ? .semibold : .regular)
                .foregroundStyle(selected ? Theatre.brassHot : Theatre.ivory)
                .padding(.horizontal, 12)
                .frame(maxWidth: .infinity, minHeight: 44, alignment: .leading)
                .background {
                    if selected {
                        BrassPlateShape(cut: 8).fill(Theatre.brassGlow)
                    }
                }
                .contentShape(Rectangle())
        }
        .buttonStyle(BrassPressStyle())
        .accessibilityAddTraits(selected ? .isSelected : [])
        .accessibilityIdentifier(identifier.isEmpty ? "language.system" : "language.\(identifier)")
    }
}

struct SettingsScreen: View {
    @Environment(AppModel.self) private var app
    @Environment(\.dismiss) private var dismiss
    @State private var volumeBeforeMute = 0.7
    @State private var showsAbout = false
    @State private var showsLanguages = false
    @State private var confirmsDeleteOnline = false

    var body: some View {
        VStack(spacing: 0) {
            BrassNavigationHeader(title: L.t("settings.settings", "Settings")) { dismiss() }

            ScrollView {
                VStack(alignment: .leading, spacing: 22) {
                    section(L.t("settings.engine", "Engine")) { EnginePicker() }
                    section(L.t("settings.sounds", "Move sounds")) { sound }
                    section(L.t("settings.dimension", "Board")) { DimensionChoice() }
                    if !app.progress.appearance.dimension.isDimensional {
                        section(L.t("settings.pieces", "Pieces")) { PieceSetGallery() }
                        section(L.t("settings.squares", "Squares")) { BoardGallery() }
                        section(L.t("settings.lightSide", "Light side")) { LightToneGallery() }
                    }
                    section(L.t("settings.coordinates", "Coordinates")) { CoordinatesSwitch() }
                    section(L.t("settings.training", "Training")) { SummarySwitch() }
                    section(L.t("settings.online", "Online play")) {
                        OnlineSwitch { confirmsDeleteOnline = true }
                    }
                    section(L.t("settings.font", "Application font")) { TypefaceChoice() }
                    section(L.t("settings.language", "Language")) { languagePicker }
                    // About carries the licences and the address to write to.
                    // It used to be reachable only from the paywall, which put
                    // the way of getting in touch behind the way of paying.
                    section(L.t("about.about", "About")) {
                        Button { showsAbout = true } label: {
                            Text(L.t("about.licencesAndContact", "Licences, credits and how to get in touch"))
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(PillButtonStyle(emphasis: .ghost))
                    }
                }
                .padding(16)
                .padding(.bottom, 30)
            }
            .background(Theatre.ink.ignoresSafeArea())
        }
        .accessibilityHidden(showsLanguages)
        .disabled(showsLanguages)
        .appCover(isPresented: $showsAbout) { AboutScreen() }
        .overlay {
            if showsLanguages {
                LanguageChoices { showsLanguages = false }
            } else if confirmsDeleteOnline {
                BrassConfirmationOverlay(
                    title: L.t("online.deleteAccount", "Delete online account"),
                    message: L.t("online.deleteAccountNote", "Removes your nickname, ratings and friends from the game service. It cannot be undone."),
                    confirmTitle: L.t("online.delete", "Delete"),
                    cancelTitle: L.t("common.cancel", "Cancel"),
                    onConfirm: {
                        confirmsDeleteOnline = false
                        Task { await app.deleteOnlineAccount() }
                    },
                    onCancel: { confirmsDeleteOnline = false }
                )
            }
        }
        .animation(.easeOut(duration: 0.2), value: confirmsDeleteOnline)
    }

    private func section<Content: View>(
        _ title: String, @ViewBuilder content: () -> Content
    ) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Slug(text: title)
            content()
        }
    }

    private var languagePicker: some View {
        let identifier = L.language.selection
        let name = identifier.isEmpty ? L.t("settings.systemLanguage", "System default") : L.language.name(identifier)
        return Button { showsLanguages = true } label: {
            Text(verbatim: name).frame(maxWidth: .infinity)
        }
        .buttonStyle(PillButtonStyle(emphasis: .ghost, usesBodySize: true))
        .accessibilityLabel(L.t("settings.language", "Language"))
        .accessibilityValue(name)
        .accessibilityHint(L.t("access.showChoices", "Show choices"))
        .accessibilityIdentifier("settings.language")
    }

    private var sound: some View {
        let soundIsOn = app.progress.appearance.soundsOn
            && app.progress.appearance.volume > 0

        return Panel {
            Text(L.t("settings.soundsOn", "Play sounds"))
                .appFont(.subheadline)
                .foregroundStyle(Theatre.ivory)

            HStack(spacing: 10) {
                Button {
                    withAnimation(.spring(response: 0.24, dampingFraction: 0.78)) {
                        if soundIsOn {
                            volumeBeforeMute = app.progress.appearance.volume
                            app.update {
                                $0.appearance.soundsOn = false
                                $0.appearance.volume = 0
                            }
                        } else {
                            app.update {
                                $0.appearance.soundsOn = true
                                $0.appearance.volume = max(volumeBeforeMute, 0.1)
                            }
                        }
                    }
                } label: {
                    BrassIcon(soundIsOn
                              ? "speaker.wave.2.fill"
                              : "speaker.slash.fill", size: 22)
                        .opacity(soundIsOn ? 1 : 0.55)
                        .frame(width: 44, height: 44)
                        .background {
                            Circle()
                                .fill(soundIsOn
                                      ? Theatre.ink4
                                      : Theatre.ink2)
                        }
                        .overlay {
                            Circle()
                                .strokeBorder(soundIsOn
                                              ? Theatre.brassHot
                                              : Theatre.brassDeep.opacity(0.65),
                                              lineWidth: 1)
                        }
                        .shadow(color: soundIsOn
                                ? Theatre.brassGlow
                                : .clear,
                                radius: 7)
                        .contentShape(Circle())
                        .contentTransition(.symbolEffect(.replace))
                }
                .buttonStyle(BrassPressStyle())
                .accessibilityLabel(L.t("settings.soundsOn", "Play sounds"))
                .accessibilityValue(soundIsOn ? L.t("common.on", "On") : L.t("common.off", "Off"))

                BrassSlider(
                    value: Binding(
                        get: { app.progress.appearance.volume },
                        set: { level in
                            if level > 0 { volumeBeforeMute = level }
                            app.update {
                                $0.appearance.volume = level
                                $0.appearance.soundsOn = level > 0
                            }
                        }
                    ),
                    in: 0...1
                ) { editing in
                    // A sample on release, so the slider can be judged by ear
                    // rather than by the number next to it.
                    if !editing { SoundBoard.shared.play(.move) }
                }
            }
        }
        .onAppear {
            let currentVolume = app.progress.appearance.volume
            if app.progress.appearance.soundsOn, currentVolume > 0 {
                volumeBeforeMute = currentVolume
            } else if currentVolume > 0 {
                volumeBeforeMute = currentVolume
                app.update { $0.appearance.volume = 0 }
            }
        }
    }

}

/// The family is applied live at RootView, so choosing from the compact menu
/// immediately redraws this screen and every destination with the same face.
private struct TypefaceChoice: View {
    @Environment(AppModel.self) private var app
    @State private var isExpanded = false

    /// The picker is the last control in Settings. Expanding it in the normal
    /// layout direction put the choices below the visible scroll area, which
    /// made the tap appear to do nothing. Keep the menu floating above its
    /// trigger instead, like a compact custom pop-up.
    private let menuGap: CGFloat = 8
    private let menuHeight: CGFloat = 135

    var body: some View {
        Button {
            withAnimation(.spring(response: 0.26, dampingFraction: 0.82)) {
                isExpanded.toggle()
            }
        } label: {
            HStack(spacing: 12) {
                Text(app.progress.appearance.typeface.name)
                    .appFont(.subheadline, weight: .semibold)
                    .foregroundStyle(Theatre.ivory)

                Spacer(minLength: 8)

                BrassIcon("chevron.down", size: 16)
                    .foregroundStyle(Theatre.brassHot)
                    .rotationEffect(.degrees(isExpanded ? 180 : 0))
            }
            .padding(.horizontal, 14)
            .frame(maxWidth: .infinity, minHeight: 48, alignment: .leading)
            .background {
                BrassPlateShape(cut: 10)
                    .fill(isExpanded ? Theatre.ink4 : Theatre.ink3)
            }
            .overlay {
                BrassPlateShape(cut: 10)
                    .strokeBorder(
                        isExpanded ? Theatre.brassHot : Theatre.brassDeep.opacity(0.62),
                        lineWidth: isExpanded ? 1.2 : 0.8
                    )
            }
            .shadow(color: isExpanded ? Theatre.brassGlow : .clear, radius: 8)
        }
        .buttonStyle(BrassPressStyle())
        .accessibilityLabel(L.t("settings.font", "Application font"))
        .accessibilityValue(app.progress.appearance.typeface.name)
        .accessibilityHint(isExpanded ? L.t("access.closeChoices", "Close choices") : L.t("access.showChoices", "Show choices"))
        .overlay(alignment: .top) {
            if isExpanded {
                optionsMenu
                    .frame(height: menuHeight)
                    .offset(y: -(menuHeight + menuGap))
                    .transition(
                        .move(edge: .bottom)
                            .combined(with: .opacity)
                            .combined(with: .scale(scale: 0.96, anchor: .bottom))
                    )
            }
        }
        .zIndex(isExpanded ? 10 : 0)
    }

    private var optionsMenu: some View {
        VStack(spacing: 0) {
            ForEach(AppTypeface.allCases) { typeface in
                option(typeface)

                if typeface != AppTypeface.allCases.last {
                    Rectangle()
                        .fill(Theatre.brassDeep.opacity(0.35))
                        .frame(height: 0.5)
                        .padding(.horizontal, 12)
                }
            }
        }
        .padding(.vertical, 4)
        .background {
            ZStack {
                // Mask the section title underneath the floating menu,
                // including behind its clipped decorative corners.
                Theatre.ink
                BrassPlateShape(cut: 10)
                    .fill(Theatre.ink2)
            }
        }
        .overlay {
            BrassPlateShape(cut: 10)
                .strokeBorder(Theatre.brassHot.opacity(0.8), lineWidth: 1)
        }
        .shadow(color: Theatre.shadow.opacity(0.72), radius: 18, y: 8)
    }

    private func option(_ typeface: AppTypeface) -> some View {
        let chosen = app.progress.appearance.typeface == typeface

        return Button {
            app.update { $0.appearance.typeface = typeface }
            withAnimation(.spring(response: 0.24, dampingFraction: 0.84)) {
                isExpanded = false
            }
        } label: {
            Text(typeface.name)
                // Each name is also its own preview. This is intentionally the
                // one place where rows do not inherit the active app family.
                .font(
                    AppTypography.font(
                        for: typeface,
                        style: .subheadline,
                        weight: chosen ? .semibold : .regular
                    )
                )
                .foregroundStyle(chosen ? Theatre.brassHot : Theatre.ivoryDim)
                .padding(.horizontal, 14)
                .frame(maxWidth: .infinity, minHeight: 42, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(BrassPressStyle())
        .accessibilityAddTraits(chosen ? .isSelected : [])
    }
}

/// The sets, shown as themselves on a real square. Nobody picks "Ivory &
/// sapphire" from a word.
private struct PieceSetGallery: View {
    @Environment(AppModel.self) private var app
    @Environment(\.horizontalSizeClass) private var horizontalSizeClass

    /// Keep the choices readable instead of letting a wide screen squeeze all
    /// five sets into one long, shallow strip. Compact windows get two cards
    /// per row; iPad-sized windows get three.
    private var columns: [GridItem] {
        let count = horizontalSizeClass == .regular ? 3 : 2
        return Array(
            repeating: GridItem(.flexible(minimum: 0, maximum: .infinity), spacing: 10),
            count: count
        )
    }

    private var previewPieceSize: CGFloat {
        horizontalSizeClass == .regular ? 42 : 30
    }

    var body: some View {
        LazyVGrid(columns: columns, spacing: 10) {
            ForEach(PieceSet.allCases) { set in
                let chosen = app.progress.appearance.pieces == set
                Button {
                    app.update { $0.appearance.pieces = set }
                } label: {
                    VStack(spacing: 8) {
                        HStack(spacing: 0) {
                            ForEach([PieceKind.king, .knight], id: \.rawValue) { kind in
                                PieceView(piece: Piece(.white, kind), size: previewPieceSize)
                                    .frame(maxWidth: .infinity)
                            }
                            ForEach([PieceKind.knight, .king], id: \.rawValue) { kind in
                                PieceView(piece: Piece(.black, kind), size: previewPieceSize)
                                    .frame(maxWidth: .infinity)
                            }
                        }
                        .environment(\.pieceSet, set)
                        .frame(maxWidth: .infinity)
                        // Four preview files are four squares, on every width.
                        .aspectRatio(4, contentMode: .fit)
                        .background {
                            previewBoard.clipShape(RoundedRectangle(cornerRadius: 8))
                        }

                        Text(set.name)
                            .appFont(size: 9, weight: .medium)
                            .tracking(1.2)
                            .textCase(.uppercase)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                            .foregroundStyle(chosen ? Theatre.brass : Theatre.ivoryDim)
                    }
                    .padding(9)
                    .frame(maxWidth: .infinity)
                    .background {
                        BrassPlateShape(cut: 10)
                            .fill(chosen ? Theatre.brassGlow : Theatre.ink3)
                    }
                    .overlay {
                        BrassPlateShape(cut: 10)
                            .strokeBorder(chosen ? Theatre.brass : Theatre.brassDeep.opacity(0.45),
                                          lineWidth: chosen ? 1 : 0.6)
                    }
                    .shadow(color: chosen ? Theatre.brassGlow : .clear, radius: 10)
                }
                .buttonStyle(BrassPressStyle())
            }
        }
    }

    /// The chosen board, so the pieces are judged where they will be seen.
    private var previewBoard: some View {
        let theme = BoardTheme(style: app.progress.appearance.board,
                               lightTone: app.progress.appearance.lightTone)
        return HStack(spacing: 0) {
            ForEach(0..<4, id: \.self) { column in
                ZStack {
                    (column % 2 == 0 ? theme.lightSquare : theme.darkSquare)
                    if let textures = theme.textures {
                        Image(column % 2 == 0 ? textures.light : textures.dark)
                            .resizable().scaledToFill()
                    }
                }
            }
        }
    }
}

private struct BoardGallery: View {
    @Environment(AppModel.self) private var app

    private let columns = [GridItem(.adaptive(minimum: 96), spacing: 10)]

    var body: some View {
        LazyVGrid(columns: columns, spacing: 10) {
            ForEach(BoardStyle.allCases) { style in
                let chosen = app.progress.appearance.board == style
                Button {
                    app.update { $0.appearance.board = style }
                } label: {
                    VStack(spacing: 7) {
                        MiniBoard(style: style)
                        Text(style.name)
                            .appFont(size: 9, weight: .medium)
                            .tracking(1.2)
                            .textCase(.uppercase)
                            .foregroundStyle(chosen ? Theatre.brass : Theatre.ivoryDim)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                    }
                    .padding(8)
                    .frame(maxWidth: .infinity)
                    .background {
                        BrassPlateShape(cut: 10)
                            .fill(chosen ? Theatre.brassGlow : Theatre.ink3)
                    }
                    .overlay {
                        BrassPlateShape(cut: 10)
                            .strokeBorder(chosen ? Theatre.brass : Theatre.brassDeep.opacity(0.45),
                                          lineWidth: chosen ? 1 : 0.6)
                    }
                    .shadow(color: chosen ? Theatre.brassGlow : .clear, radius: 10)
                }
                .buttonStyle(BrassPressStyle())
            }
        }
    }
}

/// Four squares of the real thing, textures and all, with a piece standing on
/// it — a board is judged by what a piece looks like on it.
private struct MiniBoard: View {
    @Environment(\.pieceSet) private var pieceSet
    let style: BoardStyle
    var lightTone: LightTone = .boxwood
    /// Which side stands on it. A board is judged by the dark piece and the
    /// light side by the light one.
    var side: PieceColor = .black

    var body: some View {
        let theme = BoardTheme(style: style, lightTone: lightTone)
        ZStack {
            VStack(spacing: 0) {
                ForEach(0..<2, id: \.self) { row in
                    HStack(spacing: 0) {
                        ForEach(0..<2, id: \.self) { column in
                            let isLight = (row + column) % 2 == 0
                            ZStack {
                                (isLight ? theme.lightSquare : theme.darkSquare)
                                if let textures = theme.textures {
                                    Image(isLight ? textures.light : textures.dark)
                                        .resizable().scaledToFill()
                                        .modifier(LightShade(tone: isLight ? lightTone : .boxwood))
                                }
                            }
                            .frame(width: 34, height: 34)
                        }
                    }
                }
            }
            PieceView(piece: Piece(side, .knight), size: 34, lightTone: lightTone)
                .offset(x: -17, y: 17)
        }
        .clipShape(RoundedRectangle(cornerRadius: 7))
        .overlay(RoundedRectangle(cornerRadius: 7).strokeBorder(Theatre.rule, lineWidth: 0.5))
    }
}


/// Files and ranks round the edge of the board.
/// Which engine plays, grades and labels.
///
/// The two are not equivalent and the card says so rather than presenting them
/// as a matter of taste: Stockfish can be asked to play at a rating and Reckless
/// cannot, so choosing Reckless takes the opponent ladder down to one rung.
/// Somebody who picks it and then finds Play offering no strengths should have
/// been told here, not left to work it out.
private struct EnginePicker: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        VStack(spacing: 10) {
            ForEach(EngineChoice.allCases) { choice in
                // `engineChoice` rather than the saved preference: if an engine
                // failed to build, the app is still playing the other one, and
                // the tick belongs against whichever is actually playing.
                let chosen = app.engineChoice == choice
                Button {
                    // Through the model rather than `update`: the stored
                    // preference and the engine actually running have to change
                    // together, and the model is what owns that.
                    Task { await app.chooseEngine(choice) }
                } label: {
                    VStack(alignment: .leading, spacing: 5) {
                        HStack(spacing: 8) {
                            Text(choice.name)
                                .appFont(.subheadline, weight: .semibold)
                                .foregroundStyle(chosen ? Theatre.brass : Theatre.ivory)
                            Spacer(minLength: 8)
                            if chosen {
                                BrassIcon("checkmark", size: 14)
                                    .foregroundStyle(Theatre.brassHot)
                            }
                        }
                        Text(choice.summary)
                            .appFont(.footnote)
                            .foregroundStyle(Theatre.ivoryFaint)
                            .multilineTextAlignment(.leading)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .padding(12)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .background {
                        BrassPlateShape(cut: 10)
                            .fill(chosen ? Theatre.brassGlow : Theatre.ink3)
                    }
                    .overlay {
                        BrassPlateShape(cut: 10)
                            .strokeBorder(chosen ? Theatre.brass : Theatre.brassDeep.opacity(0.45),
                                          lineWidth: chosen ? 1 : 0.6)
                    }
                }
                .buttonStyle(BrassPressStyle())
            }

            // The version of what is actually loaded, not the name of what was
            // chosen — so a mismatch between the two is visible rather than
            // silent.
            Text(L.t("settings.engine.running", "Playing now: %@", app.engineDescription))
                .appFont(size: 11)
                .foregroundStyle(Theatre.ivoryFaint)
                .frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

/// Whether a solved puzzle stops to be congratulated.
///
/// Also offered on the congratulation itself, which is where most people will
/// turn it off. It is repeated here because a setting changed from a panel
/// that then stops appearing is a setting somebody cannot find again.
private struct SummarySwitch: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        Card {
            BrassToggle(
                L.t("settings.showCompletionSummary", "Congratulate a solved puzzle"),
                isOn: Binding(
                    get: { app.progress.appearance.showsCompletionSummary },
                    set: { on in app.update { $0.appearance.showsCompletionSummary = on } }
                )
            )
        }
    }
}

/// Whether other players see this one as online, plus online account deletion.
private struct OnlineSwitch: View {
    @Environment(AppModel.self) private var app
    let onRequestDeleteAccount: () -> Void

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

            if app.service.isSignedIn {
                Divider().overlay(Theatre.ruleSoft).padding(.vertical, 2)
                Button(role: .destructive, action: onRequestDeleteAccount) {
                    Text(L.t("online.deleteAccount", "Delete online account"))
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(PillButtonStyle(emphasis: .danger, usesBodySize: true))
            }
        }
    }
}

private struct CoordinatesSwitch: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        Card {
            BrassToggle(
                L.t("settings.showFilesAndRanks", "Show files and ranks"),
                isOn: Binding(
                    get: { app.progress.appearance.showsCoordinates },
                    set: { on in app.update { $0.appearance.showsCoordinates = on } }
                )
            )
        }
    }
}

/// The shading applied to a light square or a white piece.
///
/// The same numbers the board itself is drawn with, so a swatch in the settings
/// is the thing rather than an impression of it.
private struct LightShade: ViewModifier {
    let tone: LightTone

    func body(content: Content) -> some View {
        let (multiply, lift) = tone.shading
        return content
            .colorMultiply(Color(red: multiply.0, green: multiply.1, blue: multiply.2))
            .brightness(lift)
    }
}

/// How light the light side is: snow, through the boxwood the set was
/// photographed in, to a pale blue.
///
/// Its own choice rather than part of the board, because it shades the pieces
/// as well as the squares — and somebody who finds ivory on cream hard to read
/// wants both moved, not one of them.
private struct LightToneGallery: View {
    @Environment(AppModel.self) private var app

    private let columns = [GridItem(.adaptive(minimum: 96), spacing: 10)]

    var body: some View {
        LazyVGrid(columns: columns, spacing: 10) {
            ForEach(LightTone.allCases) { tone in
                let chosen = app.progress.appearance.lightTone == tone
                Button {
                    app.update { $0.appearance.lightTone = tone }
                } label: {
                    VStack(spacing: 7) {
                        MiniBoard(style: app.progress.appearance.board, lightTone: tone, side: .white)
                        Text(tone.name)
                            .appFont(size: 9, weight: .medium)
                            .tracking(1.2)
                            .textCase(.uppercase)
                            .foregroundStyle(chosen ? Theatre.brass : Theatre.ivoryDim)
                            .lineLimit(1)
                            .minimumScaleFactor(0.85)
                    }
                    .padding(8)
                    .frame(maxWidth: .infinity)
                    .background {
                        BrassPlateShape(cut: 10)
                            .fill(chosen ? Theatre.brassGlow : Theatre.ink3)
                    }
                    .overlay {
                        BrassPlateShape(cut: 10)
                            .strokeBorder(chosen ? Theatre.brass : Theatre.brassDeep.opacity(0.45),
                                          lineWidth: chosen ? 1 : 0.6)
                    }
                    .shadow(color: chosen ? Theatre.brassGlow : .clear, radius: 10)
                }
                .buttonStyle(BrassPressStyle())
            }
        }
    }
}

/// Flat or in the round, and which set stands on the round one.
///
/// Two choices rather than one list, because they are not alternatives: the
/// flat board's pieces and the turned board's pieces are different things made
/// in different ways, and the sets offered for one have nothing to say about
/// the other.
struct DimensionChoice: View {
    @Environment(AppModel.self) private var app

    var body: some View {
        @Bindable var model = app
        VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 9) {
                choice(
                    .flat,
                    L.t("settings.flat", "Flat"),
                    L.t("settings.flatNote", "Read from above. Arrows, hints and dragging a piece across the squares."),
                    "square.grid.3x3"
                )
                choice(
                    .dimensional,
                    L.t("settings.dimensional", "In the round"),
                    L.t("settings.dimensionalNote", "A turned set in a lit room. Drag to turn the board, tap to move."),
                    "cube"
                )
            }

            if app.progress.appearance.dimension.isDimensional {
                Text(L.t("settings.carving", "Set").uppercased())
                    .appFont(size: 9).tracking(2.2)
                    .foregroundStyle(Theatre.ivoryFaint)
                HStack(spacing: 9) {
                    carving(.banded, L.t("settings.banded", "Brass banded"))
                    carving(.plain, L.t("settings.plainSet", "Boxwood & ebony"))
                }
                // The walnut set gets its own row rather than a third of one.
                // Two reasons, and the layout is the smaller: three of these
                // labels across a phone wrap to three lines each. The other is
                // that this is the only choice here that changes the board as
                // well as the pieces, and a note saying so does not fit under a
                // button a third of the screen wide.
                carving(.parlour, L.t("settings.parlourSet", "Boxwood & walnut"))
                Text(L.t("settings.parlourNote",
                         "The walnut set comes with its own board: a framed maple board on a table, under a lamp."))
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.ivoryFaint)

                carving(.bronze, L.t("settings.bronzeSet", "Brass & bronze"))

                // The set and the room it stands in are one thing, and neither
                // survives being described. Three names on three buttons said
                // nothing about which of them somebody would rather look at for
                // an hour, so here is the thing itself, playing, and turnable.
                #if canImport(UIKit)
                SetPreview(carving: app.progress.appearance.carving)
                Text(L.t("settings.previewNote", "Drag to turn it."))
                    .appFont(.caption2)
                    .foregroundStyle(Theatre.ivoryFaint)
                    .frame(maxWidth: .infinity, alignment: .center)
                #endif
                Text(L.t("settings.dimensionalCaveat", "Arrows and move values are drawn on the flat board only."))
                    .appFont(.footnote)
                    .foregroundStyle(Theatre.ivoryFaint)
            }
        }
    }

    private func choice(_ value: BoardDimension, _ title: String, _ note: String, _ symbol: String) -> some View {
        let chosen = app.progress.appearance.dimension == value
        return Button {
            app.update { $0.appearance.dimension = value }
        } label: {
            VStack(alignment: .leading, spacing: 7) {
                BrassIcon(symbol, size: 23)
                    .foregroundStyle(chosen ? Theatre.brass : Theatre.ivoryDim)
                Text(title)
                    .appFont(size: 11, weight: .medium).tracking(1.6)
                    .foregroundStyle(chosen ? Theatre.ivory : Theatre.ivoryDim)
                Text(note)
                    .appFont(.caption2)
                    .foregroundStyle(Theatre.ivoryFaint)
                    .multilineTextAlignment(.leading)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(13)
            .background {
                BrassPlateShape(cut: 10)
                    .fill(chosen ? Theatre.brassGlow : Theatre.ink3)
            }
            .overlay {
                BrassPlateShape(cut: 10)
                    .strokeBorder(chosen ? Theatre.brass.opacity(0.72) : Theatre.brassDeep.opacity(0.45),
                                  lineWidth: 0.8)
            }
        }
        .buttonStyle(BrassPressStyle())
    }

    private func carving(_ value: Carving, _ title: String) -> some View {
        let chosen = app.progress.appearance.carving == value
        return Button {
            app.update { $0.appearance.carving = value }
        } label: {
            Text(title)
                .appFont(size: 10, weight: .medium).tracking(1.4)
                .foregroundStyle(chosen ? Theatre.ivory : Theatre.ivoryDim)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
                .background {
                    BrassPlateShape(cut: 8)
                        .fill(chosen ? Theatre.brassGlow : Theatre.ink3)
                }
                .overlay {
                    BrassPlateShape(cut: 8)
                        .strokeBorder(chosen ? Theatre.brass.opacity(0.72) : Theatre.brassDeep.opacity(0.45),
                                      lineWidth: 0.8)
                }
        }
        .buttonStyle(BrassPressStyle())
    }
}

#if canImport(UIKit)
/// The chosen set, on its own board, playing a game and free to be turned.
///
/// The same sequence the title screen runs, at the same quality, because the
/// point of it is to answer "what will my chess look like" — and a preview that
/// is cheaper than the thing it previews answers a different question.
///
/// Rebuilt from scratch when the choice changes rather than re-dressed: a set
/// and its room are one scene, the walnut one brings its own board, and there
/// is nothing here worth the bookkeeping of swapping pieces inside a live one.
private struct SetPreview: View {
    let carving: Carving

    var body: some View {
        BoardSceneView(sequence: TitleSequence(
            quality: SceneQuality.forThisDevice,
            style: carving.style
        ))
        // A shape rather than a rectangle, so the preview sits in the same
        // brass plate as everything else on this screen.
        .frame(height: 260)
        .clipShape(BrassPlateShape(cut: 10))
        .overlay {
            BrassPlateShape(cut: 10)
                .strokeBorder(Theatre.brassDeep.opacity(0.45), lineWidth: 0.8)
        }
        // Identity by set: SwiftUI then builds a new scene when the choice
        // changes instead of handing the old one a new style it cannot apply.
        .id(carving)
    }
}
#endif
