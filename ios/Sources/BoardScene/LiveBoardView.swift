#if canImport(UIKit)
import ChessCore
import SceneKit
import SwiftUI
import UIKit

/// The playable board, hosted in SwiftUI.
///
/// A tap picks a piece up and a second tap puts it down; dragging turns the
/// room. Dragging a piece the way the flat board allows is deliberately not
/// wired: from a camera that can be anywhere, a drag has no fixed relationship
/// to a rank or a file, and a piece that follows the finger diagonally when the
/// board is turned forty degrees is worse than no drag at all.
public struct LiveBoardView: UIViewRepresentable {
    private let board: LiveBoard
    private let position: Position
    private let legalDestinations: [Square: [Square]]
    private let premoveDestinations: [Square: [Square]]
    private let premoveSquares: [Square]
    private let lastMove: (from: Square, to: Square)?
    private let orientation: PieceColor

    public init(
        board: LiveBoard,
        position: Position,
        legalDestinations: [Square: [Square]] = [:],
        premoveDestinations: [Square: [Square]] = [:],
        premoveSquares: [Square] = [],
        lastMove: (from: Square, to: Square)? = nil,
        orientation: PieceColor = .white
    ) {
        self.board = board
        self.position = position
        self.legalDestinations = legalDestinations
        self.premoveDestinations = premoveDestinations
        self.premoveSquares = premoveSquares
        self.lastMove = lastMove
        self.orientation = orientation
    }

    public func makeUIView(context: Context) -> SCNView {
        let view = SCNView()
        // Hidden until framed — see `fit`.
        view.alpha = 0
        view.scene = board.stage.scene
        view.pointOfView = board.stage.cameraNode
        view.backgroundColor = .clear
        view.antialiasingMode = .multisampling2X
        view.rendersContinuously = true
        view.allowsCameraControl = false
        view.isPlaying = true

        let tap = UITapGestureRecognizer(target: context.coordinator, action: #selector(Driver.tapped(_:)))
        view.addGestureRecognizer(tap)
        let drag = UIPanGestureRecognizer(target: context.coordinator, action: #selector(Driver.dragged(_:)))
        view.addGestureRecognizer(drag)

        context.coordinator.start(board: board, orientation: orientation)
        context.coordinator.view = view
        board.apply(position: position, legalDestinations: legalDestinations,
                    premoveDestinations: premoveDestinations, premoveSquares: premoveSquares, lastMove: lastMove)
        return view
    }

    public func updateUIView(_ view: SCNView, context: Context) {
        context.coordinator.view = view
        // As soon as SwiftUI has laid it out, rather than waiting for the first
        // display-link tick — the view is hidden until it is framed.
        context.coordinator.fit(view.bounds.size)
        context.coordinator.look(orientation)
        board.apply(position: position, legalDestinations: legalDestinations,
                    premoveDestinations: premoveDestinations, premoveSquares: premoveSquares, lastMove: lastMove)
    }

    public static func dismantleUIView(_ view: SCNView, coordinator: Driver) {
        coordinator.stop()
        view.isPlaying = false
    }

    public func makeCoordinator() -> Driver { Driver() }

    @MainActor
    public final class Driver: NSObject {
        private var link: CADisplayLink?
        private var board: LiveBoard?
        private var last = CFTimeInterval(0)
        private var orientation: PieceColor?
        private var framedFor: CGSize = .zero
        /// Display-link ticks since the size last changed.
        private var settled = 0
        weak var view: SCNView?

        func start(board: LiveBoard, orientation: PieceColor) {
            self.board = board
            self.orientation = orientation
            board.look(from: orientation)
            let link = CADisplayLink(target: self, selector: #selector(tick(_:)))
            link.add(to: .main, forMode: .common)
            self.link = link
        }

        /// Turning the board to the other player is a move of the camera, not a
        /// cut. Only done when the side actually changes: calling it on every
        /// SwiftUI update would cancel a drag the viewer was in the middle of.
        func look(_ side: PieceColor) {
            guard side != orientation, let board else { return }
            orientation = side
            SCNTransaction.begin()
            SCNTransaction.animationDuration = 0.7
            board.look(from: side)
            SCNTransaction.commit()
        }

        func stop() {
            link?.invalidate()
            link = nil
        }

        /// Framed for the shape of the view, once per shape.
        ///
        /// The view stays hidden until this has run: the camera's distance is
        /// solved from the aspect, so anything drawn before the view has a size
        /// is composed for a shape it does not have.
        func fit(_ size: CGSize) {
            guard size.width > 1, size.height > 1, size != framedFor else {
                settled += 1
                reveal()
                return
            }
            framedFor = size
            settled = 0
            board?.camera.fit(aspect: Float(size.width / size.height))
            board?.place()
        }

        /// Show the board once its size has stopped changing.
        ///
        /// Revealing on the first measurement was not enough. SwiftUI lays this
        /// out more than once on the way in, and the board was already visible
        /// when the second measurement corrected it, so the correction read as
        /// the scene jumping.
        private func reveal() {
            guard settled >= 8, let view, view.alpha == 0 else { return }
            UIView.animate(withDuration: 0.35) { view.alpha = 1 }
        }

        @objc private func tick(_ link: CADisplayLink) {
            guard let board else { return }
            fit(view?.bounds.size ?? .zero)
            if last == 0 { last = link.timestamp }
            let delta = Float(min(link.timestamp - last, 0.05))
            last = link.timestamp
            board.advance(delta: delta)
        }

        @objc func tapped(_ gesture: UITapGestureRecognizer) {
            guard let board, let view = gesture.view as? SCNView else { return }
            let point = gesture.location(in: view)
            let hits = view.hitTest(point, options: [
                .searchMode: SCNHitTestSearchMode.all.rawValue,
                .ignoreHiddenNodes: true,
            ])
            // The wood, not the piece standing on it: a tap on a rook is a tap
            // on the rook's square, and only the surface knows which square
            // that is.
            guard let hit = hits.first(where: { $0.node.name == Stage.surfaceName }) else { return }
            let world = hit.worldCoordinates
            guard let square = LiveBoard.square(at: SIMD3(Float(world.x), Float(world.y), Float(world.z)))
            else { return }
            board.tap(square)
        }

        @objc func dragged(_ gesture: UIPanGestureRecognizer) {
            guard let board, let view = gesture.view else { return }
            let translation = gesture.translation(in: view)
            gesture.setTranslation(.zero, in: view)
            let scale = Float.pi * 1.4 / Float(max(view.bounds.width, 1))
            board.camera.turn(
                by: -Float(translation.x) * scale,
                and: Float(translation.y) * scale * 0.7
            )
        }
    }
}
#endif
