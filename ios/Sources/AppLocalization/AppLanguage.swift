import Foundation
import Observation

/// The empty selection follows the language chosen for the app by the OS.
/// Observe lookups so existing screens and presented sheets update in place.
public final class AppLanguage: Observable, Sendable {
    public static let shared = AppLanguage()
    private let registrar = ObservationRegistrar()
    private let preference = "interfaceLanguage"
    private let bundles: [String: Bundle]

    private init() {
        bundles = Dictionary(uniqueKeysWithValues: Bundle.main.localizations.compactMap { identifier in
            guard identifier != "Base",
                  let path = Bundle.main.path(forResource: identifier, ofType: "lproj"),
                  let bundle = Bundle(path: path) else { return nil }
            return (identifier, bundle)
        })
    }

    public var supported: [String] {
        bundles.keys.sorted { name($0).localizedStandardCompare(name($1)) == .orderedAscending }
    }

    public func name(_ identifier: String) -> String {
        let native = Locale(identifier: identifier)
        return native.localizedString(forIdentifier: identifier) ?? identifier
    }

    public var selection: String {
        get {
            registrar.access(self, keyPath: \.selection)
            guard let value = UserDefaults.standard.string(forKey: preference), bundles[value] != nil else { return "" }
            return value
        }
        set {
            guard (newValue.isEmpty || bundles[newValue] != nil), newValue != selection else { return }
            registrar.withMutation(of: self, keyPath: \.selection) {
                if newValue.isEmpty { UserDefaults.standard.removeObject(forKey: preference) }
                else { UserDefaults.standard.set(newValue, forKey: preference) }
            }
        }
    }

    public var identifier: String {
        let selected = selection
        return selected.isEmpty ? (Bundle.main.preferredLocalizations.first ?? "en") : selected
    }

    public var locale: Locale {
        let selected = selection
        return selected.isEmpty ? .autoupdatingCurrent : Locale(identifier: selected)
    }

    public func text(_ key: String, _ english: String) -> String {
        (bundles[selection] ?? .main).localizedString(forKey: key, value: english, table: nil)
    }
}
