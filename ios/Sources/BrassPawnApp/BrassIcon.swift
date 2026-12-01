import SwiftUI

/// Original artwork from the app's brass asset catalogs.
struct BrassIcon: View {
    let name: String
    let size: CGFloat
    @Environment(\.layoutDirection) private var direction

    init(_ name: String, size: CGFloat = 20) {
        self.name = name
        self.size = size
    }

    var body: some View {
        let forward = name == "chevron.forward"
        let directional = forward || name == "chevron.backward" || name == "backward.fill" ||
            name == "forward.fill" || name == "backward.end.fill" || name == "forward.end.fill"
        Image(forward ? "chevron.right" : name)
            .resizable()
            .renderingMode(.original)
            .scaledToFit()
            .frame(width: size, height: size)
            .scaleEffect(x: directional && direction == .rightToLeft ? -1 : 1, y: 1)
            .accessibilityHidden(true)
    }
}

extension Label where Title == Text, Icon == BrassIcon {
    init(_ title: String, brassIcon: String, size: CGFloat = 18) {
        self.init { Text(verbatim: title) } icon: { BrassIcon(brassIcon, size: size) }
    }
}
