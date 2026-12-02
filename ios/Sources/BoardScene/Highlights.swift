import ChessCore
import SceneKit

/// What the board says back: the square you have picked up, where it may go,
/// and where the last move came from.
///
/// Discs laid on the wood rather than squares tinted in the texture, because
/// the texture is one image shared by all sixty-four squares — and because a
/// disc catches the key light the same way a piece does, so the marks belong to
/// the same room as everything else.
@MainActor
final class Highlights {
    let node = SCNNode()

    private var destinations: [SCNNode] = []
    private var captures: [SCNNode] = []
    private var premoves: [SCNNode] = []
    private var selection = SCNNode()
    private var trail: [SCNNode] = []

    private static let lift: Float = 0.006

    init() {
        selection = Self.square(colour: Colour.make(0xD9A441), opacity: 0.52, additive: false)
        selection.renderingOrder = 12
        selection.isHidden = true
        node.addChildNode(selection)

        for _ in 0..<2 {
            let mark = Self.square(colour: Colour.make(0xD6A95F), opacity: 0.24, additive: false)
            mark.isHidden = true
            trail.append(mark)
            node.addChildNode(mark)
        }

        // Twenty-eight is the most squares a single piece can reach — a queen
        // on an open board — so the pool never has to grow mid-move.
        for _ in 0..<28 {
            let dot = Self.dot()
            dot.isHidden = true
            destinations.append(dot)
            node.addChildNode(dot)

            let ring = Self.captureRing()
            ring.isHidden = true
            captures.append(ring)
            node.addChildNode(ring)
        }
    }

    func show(
        selected: Square?,
        destinations squares: [Square],
        occupied: Set<Square> = [],
        premoves premoveSquares: [Square] = [],
        lastMove: (from: Square, to: Square)?
    ) {
        if let selected {
            selection.isHidden = false
            place(selection, on: selected, lift: Self.lift + 0.001)
        } else {
            selection.isHidden = true
        }

        var dotIndex = 0
        var captureIndex = 0
        var marked: Set<Square> = []
        for sq in squares where marked.insert(sq).inserted {
            if occupied.contains(sq), captureIndex < captures.count {
                let ring = captures[captureIndex]
                ring.isHidden = false
                place(ring, on: sq, lift: Self.lift + 0.004)
                captureIndex += 1
            } else if dotIndex < destinations.count {
                let dot = destinations[dotIndex]
                dot.isHidden = false
                place(dot, on: sq, lift: Self.lift + 0.004)
                dotIndex += 1
            }
        }
        for i in dotIndex..<destinations.count { destinations[i].isHidden = true }
        for i in captureIndex..<captures.count { captures[i].isHidden = true }

        var uniquePremoves: [Square] = []
        for sq in premoveSquares where !uniquePremoves.contains(sq) {
            uniquePremoves.append(sq)
        }
        while premoves.count < uniquePremoves.count {
            let mark = Self.square(colour: Colour.make(0x5B9BD5), opacity: 0.55, additive: false)
            mark.isHidden = true
            mark.renderingOrder = 11
            premoves.append(mark)
            node.addChildNode(mark)
        }

        for (index, mark) in premoves.enumerated() {
            if index < uniquePremoves.count {
                mark.isHidden = false
                place(mark, on: uniquePremoves[index], lift: Self.lift + 0.002)
            } else {
                mark.isHidden = true
            }
        }

        let trailSquares = lastMove.map { [$0.from, $0.to] } ?? []
        for (index, mark) in trail.enumerated() {
            if index < trailSquares.count {
                mark.isHidden = false
                place(mark, on: trailSquares[index], lift: Self.lift)
            } else {
                mark.isHidden = true
            }
        }
    }

    private func place(_ node: SCNNode, on square: Square, lift: Float = Highlights.lift) {
        let point = PlayingBoard.position(of: square)
        node.position = SCNVector3(point.x, lift, point.z)
    }

    private static func square(colour: Colour.Native, opacity: CGFloat, additive: Bool = true) -> SCNNode {
        let plane = SCNPlane(width: 0.96, height: 0.96)
        let material = plane.firstMaterial!
        material.lightingModel = .constant
        material.diffuse.contents = colour
        material.blendMode = additive ? .add : .alpha
        material.writesToDepthBuffer = false
        material.isDoubleSided = true
        let node = SCNNode(geometry: plane)
        node.opacity = opacity
        node.eulerAngles.x = -.pi / 2
        node.renderingOrder = 10
        return node
    }

    private static func dot() -> SCNNode {
        let container = SCNNode()
        let rim = SCNCylinder(radius: 0.17, height: 0.004)
        let rimMat = rim.firstMaterial!
        rimMat.lightingModel = .constant
        rimMat.diffuse.contents = Colour.make(0x14161C)
        rimMat.blendMode = .alpha
        rimMat.writesToDepthBuffer = false
        let rimNode = SCNNode(geometry: rim)
        rimNode.opacity = 0.72
        rimNode.renderingOrder = 13
        container.addChildNode(rimNode)

        let disc = SCNCylinder(radius: 0.13, height: 0.006)
        let material = disc.firstMaterial!
        material.lightingModel = .constant
        material.diffuse.contents = Colour.make(0xF2D296)
        material.blendMode = .alpha
        material.writesToDepthBuffer = false
        let discNode = SCNNode(geometry: disc)
        discNode.opacity = 0.95
        discNode.renderingOrder = 14
        container.addChildNode(discNode)
        return container
    }

    private static func captureRing() -> SCNNode {
        let container = SCNNode()
        let rim = SCNTorus(ringRadius: 0.405, pipeRadius: 0.0575)
        let rimMat = rim.firstMaterial!
        rimMat.lightingModel = .constant
        rimMat.diffuse.contents = Colour.make(0x14161C)
        rimMat.blendMode = .alpha
        rimMat.writesToDepthBuffer = false
        let rimNode = SCNNode(geometry: rim)
        rimNode.opacity = 0.72
        rimNode.renderingOrder = 13
        container.addChildNode(rimNode)

        let torus = SCNTorus(ringRadius: 0.405, pipeRadius: 0.034)
        let material = torus.firstMaterial!
        material.lightingModel = .constant
        material.diffuse.contents = Colour.make(0xF2D296)
        material.blendMode = .alpha
        material.writesToDepthBuffer = false
        let node = SCNNode(geometry: torus)
        node.opacity = 0.95
        node.renderingOrder = 14
        container.addChildNode(node)
        return container
    }
}
