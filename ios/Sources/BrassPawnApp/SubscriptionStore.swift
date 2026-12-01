import ChessTraining
import Foundation
import Observation
import StoreKit
#if canImport(UIKit)
import UIKit
#endif

/// What the app sells, and whether this person has bought it.
///
/// Three products: a month at a time for someone trying the trainer out, a
/// year for someone who means to stay and would rather pay once a year, and a
/// one-off unlock for someone who has decided. They are offered as a way of
/// supporting the app as much as of buying the training — Brass Pawn is open
/// source and has no ads, and this is what pays for it.
@MainActor
@Observable
public final class SubscriptionStore {
    public enum ProductID {
        public static let monthly = "com.artesoft.brasspawn.pro.monthly"
        public static let yearly = "com.artesoft.brasspawn.pro.yearly"
        public static let lifetime = "com.artesoft.brasspawn.pro.lifetime"
        public static let all = [monthly, yearly, lifetime]
        fileprivate static let subscriptionGroup = "22324080"
    }

    public enum Activity: Equatable { case loading, purchasing, restoring, managing }

    /// What this person owns, as the App Store says it: which plan, until
    /// when, and what happens then. Shown on the paywall and in Settings, so a
    /// subscriber can see the plan and change it.
    public struct Ownership: Equatable {
        public let productID: String
        /// The end of the period paid for; nil for the one-off unlock.
        public let expires: Date?
        /// Whether the subscription renews at the end of it.
        public let willRenew: Bool
        /// The plan it moves to at the next renewal, when a change is waiting.
        public let nextProductID: String?

        public var isLifetime: Bool { productID == ProductID.lifetime }
    }

    /// True once anything on the list has been bought. The lifetime unlock and
    /// the two subscriptions grant exactly the same thing; nothing downstream
    /// needs to know which one paid for it.
    public private(set) var isPro = false
    public private(set) var ownership: Ownership?
    public private(set) var entitlementJWS: String?
    public private(set) var isCheckingEntitlement = true
    public private(set) var monthly: Product?
    public private(set) var yearly: Product?
    public private(set) var lifetime: Product?
    public private(set) var activity: Activity?
    public private(set) var message: String?
    public private(set) var messageIsError = false
    /// Set once a load has finished, successfully or not, so the paywall can
    /// stop spinning and offer to try again instead.
    public private(set) var hasAttemptedLoad = false

    private(set) var offers: [String: Product.SubscriptionOffer] = [:]

    private var entitlementRefresh: Task<Void, Never>?
    private var updates: Task<Void, Never>?

    public var isBusy: Bool { isCheckingEntitlement || activity != nil }

    public init() {
        updates = Task { [weak self] in
            // Purchases made on another device, renewals, refunds and family
            // sharing all arrive here rather than through a purchase call.
            for await result in Transaction.updates {
                guard !Task.isCancelled, case .verified(let transaction) = result,
                      ProductID.all.contains(transaction.productID) else { continue }
                guard let self else { return }
                await self.deliver(result, transaction: transaction)
            }
        }
    }

    /// Stop listening. The store lives as long as the app does, so this exists
    /// for tests rather than for teardown.
    public func stop() {
        updates?.cancel()
        updates = nil
    }

    public func prepare() async {
        await refreshEntitlement()
        await loadProducts()
        await refreshOffers()
    }

    private struct VerifiedPlan {
        let transaction: Transaction
        let jws: String

        init?(_ result: VerificationResult<Transaction>) {
            guard case .verified(let transaction) = result,
                  ProductID.all.contains(transaction.productID),
                  transaction.revocationDate == nil, !transaction.isUpgraded else { return nil }
            self.transaction = transaction
            self.jws = result.jwsRepresentation
        }

        func outranks(_ other: VerifiedPlan?) -> Bool {
            guard let other else { return true }
            if transaction.productID != other.transaction.productID {
                if transaction.productID == ProductID.lifetime { return true }
                if other.transaction.productID == ProductID.lifetime { return false }
            }
            return transaction.purchaseDate > other.transaction.purchaseDate
        }
    }

    private func deliver(_ result: VerificationResult<Transaction>, transaction: Transaction) async {
        await refreshEntitlement(delivery: result)
        await transaction.finish()
        await refreshOffers()
    }

    public func refreshEntitlement() async {
        await refreshEntitlement(delivery: nil)
    }

    private func refreshEntitlement(delivery: VerificationResult<Transaction>?) async {
        #if DEBUG
        guard !stagedForScreenshot else { isCheckingEntitlement = false; return }
        #endif
        while let refresh = entitlementRefresh {
            await refresh.value
            if delivery == nil { return }
        }
        isCheckingEntitlement = true
        let refresh = Task {
            await readEntitlement(delivery: delivery)
            isCheckingEntitlement = false
            entitlementRefresh = nil
        }
        entitlementRefresh = refresh
        await refresh.value
    }

    private func readEntitlement(delivery: VerificationResult<Transaction>?) async {
        func listedPlan(_ result: VerificationResult<Transaction>) -> VerifiedPlan? {
            // A refund or upgrade may arrive before the list reflects it.
            if case .verified(let update) = delivery, case .verified(let listed) = result,
               update.id == listed.id, update.signedDate >= listed.signedDate,
               update.revocationDate != nil || update.isUpgraded { return nil }
            return VerifiedPlan(result)
        }

        var plan: VerifiedPlan?
        for await result in Transaction.currentEntitlements {
            if let candidate = listedPlan(result), candidate.outranks(plan) { plan = candidate }
        }
        // A verified purchase can arrive before StoreKit indexes it as a current entitlement.
        if let delivery, let purchased = VerifiedPlan(delivery),
           purchased.transaction.expirationDate.map({ $0 > Date() }) ?? true,
           purchased.outranks(plan) {
            plan = purchased
        }
        if plan == nil {
            if let latest = await Transaction.latest(for: ProductID.lifetime) {
                plan = listedPlan(latest)
            }
            if plan == nil {
                let statuses = try? await Product.SubscriptionInfo.status(for: ProductID.subscriptionGroup)
                for status in statuses ?? [] where status.state == .subscribed || status.state == .inGracePeriod {
                    if let candidate = listedPlan(status.transaction), candidate.outranks(plan) { plan = candidate }
                }
            }
        }

        var owned: Ownership?
        if let transaction = plan?.transaction {
            var willRenew = false
            var next: String?
            if transaction.productID != ProductID.lifetime {
                willRenew = true
                if let status = await transaction.subscriptionStatus, case .verified(let renewal) = status.renewalInfo {
                    willRenew = renewal.willAutoRenew
                    if let preference = renewal.autoRenewPreference, preference != transaction.productID { next = preference }
                }
            }
            owned = Ownership(productID: transaction.productID, expires: transaction.expirationDate,
                              willRenew: willRenew, nextProductID: next)
        }
        ownership = owned
        entitlementJWS = plan?.jws
        isPro = owned != nil
    }

    /// The loaded StoreKit product for a product identifier, when available.
    public func product(for id: String) -> Product? {
        switch id {
        case ProductID.monthly: monthly
        case ProductID.yearly: yearly
        case ProductID.lifetime: lifetime
        default: nil
        }
    }

    /// Verified StoreKit 2 JWS tokens for server-verified Pro quota checks.
    public func verifiedJWS() async -> (entitlement: String?, appTransaction: String?) {
        await refreshEntitlement()
        let appTxJWS = (try? await AppTransaction.shared)?.jwsRepresentation
        return (entitlementJWS, appTxJWS)
    }

    /// Whether this product can be bought now: anything but the plan already
    /// held, and nothing once the one-off unlock is. A subscriber may move
    /// between the monthly and the yearly plan, which share one group — the
    /// App Store makes the change at the next renewal — or buy the unlock.
    public func canBuy(_ product: Product) -> Bool {
        guard let ownership else { return true }
        return !ownership.isLifetime && product.id != ownership.productID
    }

    public func loadProducts() async {
        guard monthly == nil || yearly == nil || lifetime == nil else { return }
        activity = .loading
        defer {
            activity = nil
            hasAttemptedLoad = true
        }

        do {
            let products = try await Product.products(for: ProductID.all)
            monthly = products.first { $0.id == ProductID.monthly }
            yearly = products.first { $0.id == ProductID.yearly }
            lifetime = products.first { $0.id == ProductID.lifetime }
            if monthly == nil, yearly == nil, lifetime == nil {
                show(L.t("store.unavailable", "The store is unavailable right now. Please try again."), error: true)
            }
        } catch {
            show(L.t("store.appStoreUnreachable", "Could not reach the App Store: %@", error.localizedDescription), error: true)
        }
    }

    func refreshOffers() async {
        var available: [String: Product.SubscriptionOffer] = [:]
        for product in [monthly, yearly].compactMap({ $0 }) where canBuy(product) {
            available[product.id] = await eligibleOffer(for: product)
        }
        offers = available
    }

    private func eligibleOffer(for product: Product) async -> Product.SubscriptionOffer? {
        guard let info = product.subscription else { return nil }
        if #available(iOS 18, macOS 15, *), !info.winBackOffers.isEmpty {
            for status in (try? await info.status) ?? [] {
                guard case .verified(let renewal) = status.renewalInfo else { continue }
                for id in renewal.eligibleWinBackOfferIDs {
                    if let offer = info.winBackOffers.first(where: { $0.id == id }) { return offer }
                }
            }
        }
        if let intro = info.introductoryOffer, await info.isEligibleForIntroOffer { return intro }
        return nil
    }

    func redeemed(_ result: Result<Void, Error>) async {
        switch result {
        case .success:
            await prepare()
        case .failure(let error):
            if case StoreKitError.userCancelled = error { return }
            show(error.localizedDescription, error: true)
        }
    }

    public func purchase(_ product: Product) async {
        guard activity == nil, canBuy(product) else { return }
        let before = ownership
        let changingPlan = before != nil && product.id != ProductID.lifetime
        activity = .purchasing
        clear()
        defer { activity = nil }

        do {
            let displayedOffer = offers[product.id]
            let currentOffer = await eligibleOffer(for: product)
            guard displayedOffer == currentOffer else {
                offers[product.id] = currentOffer
                show(L.t("store.offerChanged", "This offer or plan has changed. Review the updated price and try again."))
                return
            }
            var options: Set<Product.PurchaseOption> = []
            if #available(iOS 18, macOS 15, *), let currentOffer, currentOffer.type == .winBack {
                options.insert(.winBackOffer(currentOffer))
            }
            switch try await buy(product, options: options) {
            case .success(let verification):
                guard case .verified(let transaction) = verification else {
                    show(L.t("store.unverified", "That purchase could not be verified."), error: true)
                    return
                }
                await deliver(verification, transaction: transaction)
                if changingPlan {
                    show(L.t("store.planChanged", "Done. Your new plan starts at your next renewal."))
                } else if isPro {
                    show(L.t("store.thankYouSupport", "Thank you for supporting Brass Pawn — the training is unlocked."))
                }
            case .pending:
                show(L.t("store.pending", "The purchase is waiting for approval."))
            case .userCancelled:
                clear()
            @unknown default:
                show(L.t("store.unknownResult", "The App Store returned a result this app does not understand."), error: true)
            }
        } catch {
            // The App Store can take the payment and still report an error —
            // the sandbox does, now and then. What the account owns is the
            // answer, not what the call said.
            await refreshEntitlement()
            if isPro, ownership != before {
                show(changingPlan
                     ? L.t("store.planChanged", "Done. Your new plan starts at your next renewal.")
                     : L.t("store.thankYouSupport", "Thank you for supporting Brass Pawn — the training is unlocked."))
            } else {
                show(L.t("store.purchaseFailed", "Purchase failed: %@", error.localizedDescription), error: true)
            }
        }
    }

    /// The purchase, confirmed in the window the paywall is in. Left to find
    /// one itself, StoreKit guesses, and on an iPad or a Mac it can guess
    /// wrong and fail with "Unable to Complete Request".
    private func buy(_ product: Product, options: Set<Product.PurchaseOption>) async throws -> Product.PurchaseResult {
        #if canImport(UIKit)
        if let scene = activeScene {
            return try await product.purchase(confirmIn: scene, options: options)
        }
        #endif
        return try await product.purchase(options: options)
    }

    #if canImport(UIKit)
    private var activeScene: UIWindowScene? {
        let scenes = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }
        return scenes.first { $0.activationState == .foregroundActive } ?? scenes.first
    }
    #endif

    public func restore() async {
        guard activity == nil else { return }
        activity = .restoring
        show(L.t("store.checkingAccount", "Checking your Apple Account…"))
        defer { activity = nil }

        do {
            try await AppStore.sync()
            await refreshEntitlement()
            show(isPro
                 ? L.t("store.restored", "Restored. The training is unlocked.")
                 : L.t("store.nothingToRestore", "No purchase was found on this Apple Account."),
                 error: !isPro)
        } catch {
            show(L.t("store.restoreFailed", "Restore failed: %@", error.localizedDescription), error: true)
        }
    }

    public func manageSubscriptions() async {
        #if canImport(UIKit)
        guard activity == nil, let scene = activeScene else { return }

        activity = .managing
        defer { activity = nil }
        do {
            try await AppStore.showManageSubscriptions(in: scene)
            await refreshEntitlement()
        } catch {
            show(L.t("store.manageFailed", "Could not open subscription management: %@", error.localizedDescription), error: true)
        }
        #endif
    }

    #if DEBUG
    /// A monthly subscriber, for `.paywallSubscribed`: the simulator has no
    /// App Store account to hold one. Never in a release build.
    private var stagedForScreenshot = false
    func stageMonthlyForScreenshot() {
        stagedForScreenshot = true
        ownership = Ownership(productID: ProductID.monthly,
                              expires: Calendar.current.date(byAdding: .day, value: 24, to: Date()),
                              willRenew: true, nextProductID: nil)
        isPro = true
    }
    #endif

    private func clear() {
        message = nil
        messageIsError = false
    }

    private func show(_ text: String, error: Bool = false) {
        message = text
        messageIsError = error
    }
}
