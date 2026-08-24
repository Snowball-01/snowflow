import AVFoundation
import AVKit
import MediaPlayer
import SwiftUI
import UIKit

struct PlayerLayerView: UIViewRepresentable {
    let player: AVPlayer
    let fillVideo: Bool
    let pictureInPictureRequestID: Int
    let onPictureInPictureActiveChanged: (Bool) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(onPictureInPictureActiveChanged: onPictureInPictureActiveChanged)
    }

    func makeUIView(context: Context) -> PlayerContainerView {
        let view = PlayerContainerView()
        view.playerLayer.player = player
        view.playerLayer.videoGravity = fillVideo ? .resizeAspectFill : .resizeAspect
        context.coordinator.attach(to: view.playerLayer)
        return view
    }

    func updateUIView(_ uiView: PlayerContainerView, context: Context) {
        if uiView.playerLayer.player !== player { uiView.playerLayer.player = player }
        uiView.playerLayer.videoGravity = fillVideo ? .resizeAspectFill : .resizeAspect
        context.coordinator.onPictureInPictureActiveChanged = onPictureInPictureActiveChanged
        context.coordinator.handlePictureInPictureRequest(pictureInPictureRequestID)
    }

    static func dismantleUIView(_ uiView: PlayerContainerView, coordinator: Coordinator) {
        coordinator.detach()
        uiView.playerLayer.player = nil
    }

    final class Coordinator: NSObject, AVPictureInPictureControllerDelegate {
        private var pictureInPictureController: AVPictureInPictureController?
        private var handledRequestID = 0
        var onPictureInPictureActiveChanged: (Bool) -> Void

        init(onPictureInPictureActiveChanged: @escaping (Bool) -> Void) {
            self.onPictureInPictureActiveChanged = onPictureInPictureActiveChanged
        }

        func attach(to layer: AVPlayerLayer) {
            guard AVPictureInPictureController.isPictureInPictureSupported() else { return }
            pictureInPictureController = AVPictureInPictureController(playerLayer: layer)
            pictureInPictureController?.canStartPictureInPictureAutomaticallyFromInline = true
            pictureInPictureController?.requiresLinearPlayback = false
            pictureInPictureController?.delegate = self
        }

        func handlePictureInPictureRequest(_ requestID: Int) {
            guard requestID > handledRequestID else { return }
            handledRequestID = requestID
            pictureInPictureController?.startPictureInPicture()
        }

        func detach() {
            if pictureInPictureController?.isPictureInPictureActive == true {
                pictureInPictureController?.stopPictureInPicture()
            }
            pictureInPictureController = nil
        }

        func pictureInPictureControllerDidStartPictureInPicture(
            _ pictureInPictureController: AVPictureInPictureController
        ) {
            onPictureInPictureActiveChanged(true)
        }

        func pictureInPictureControllerDidStopPictureInPicture(
            _ pictureInPictureController: AVPictureInPictureController
        ) {
            onPictureInPictureActiveChanged(false)
        }

        func pictureInPictureController(
            _ pictureInPictureController: AVPictureInPictureController,
            failedToStartPictureInPictureWithError error: Error
        ) {
            onPictureInPictureActiveChanged(false)
        }
    }
}

struct VLCPlayerLayerView: UIViewRepresentable {
    let engine: VLCPlayerEngine
    let fillVideo: Bool

    func makeUIView(context: Context) -> VLCPlayerContainerView {
        let view = VLCPlayerContainerView()
        view.backgroundColor = .black
        view.clipsToBounds = true
        view.contentMode = fillVideo ? .scaleAspectFill : .scaleAspectFit
        view.engine = engine
        engine.attach(to: view)
        return view
    }

    func updateUIView(_ uiView: VLCPlayerContainerView, context: Context) {
        uiView.contentMode = fillVideo ? .scaleAspectFill : .scaleAspectFit
        uiView.engine = engine
        engine.attach(to: uiView)
    }

    static func dismantleUIView(_ uiView: VLCPlayerContainerView, coordinator: Void) {
        uiView.engine?.detach(from: uiView)
        uiView.engine = nil
    }
}

final class VLCPlayerContainerView: UIView {
    weak var engine: VLCPlayerEngine?
}

final class PlayerContainerView: UIView {
    override class var layerClass: AnyClass { AVPlayerLayer.self }
    var playerLayer: AVPlayerLayer { layer as! AVPlayerLayer }
}

struct PlayerGestureView: UIViewRepresentable {
    let gesturesEnabled: Bool
    let onSingleTap: () -> Void
    let onDoubleTapLeft: () -> Void
    let onDoubleTapRight: () -> Void
    let onGestureFeedback: (_ label: String, _ progress: Double?) -> Void

    func makeCoordinator() -> Coordinator {
        Coordinator(
            onSingleTap: onSingleTap,
            onDoubleTapLeft: onDoubleTapLeft,
            onDoubleTapRight: onDoubleTapRight,
            onGestureFeedback: onGestureFeedback,
            gesturesEnabled: gesturesEnabled
        )
    }

    func makeUIView(context: Context) -> UIView {
        let view = UIView()
        view.backgroundColor = .clear
        let single = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.singleTap))
        let double = UITapGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.doubleTap(_:)))
        double.numberOfTapsRequired = 2
        single.require(toFail: double)
        let pan = UIPanGestureRecognizer(target: context.coordinator, action: #selector(Coordinator.pan(_:)))
        pan.delegate = context.coordinator
        view.addGestureRecognizer(single)
        view.addGestureRecognizer(double)
        view.addGestureRecognizer(pan)
        return view
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        context.coordinator.gesturesEnabled = gesturesEnabled
    }

    final class Coordinator: NSObject, UIGestureRecognizerDelegate {
        let onSingleTap: () -> Void
        let onDoubleTapLeft: () -> Void
        let onDoubleTapRight: () -> Void
        let onGestureFeedback: (_ label: String, _ progress: Double?) -> Void
        private let volumeView = MPVolumeView(frame: .zero)
        private var panSide: PanSide = .brightness
        private var initialValue: Float = 0
        var gesturesEnabled: Bool

        init(
            onSingleTap: @escaping () -> Void,
            onDoubleTapLeft: @escaping () -> Void,
            onDoubleTapRight: @escaping () -> Void,
            onGestureFeedback: @escaping (_ label: String, _ progress: Double?) -> Void,
            gesturesEnabled: Bool
        ) {
            self.onSingleTap = onSingleTap
            self.onDoubleTapLeft = onDoubleTapLeft
            self.onDoubleTapRight = onDoubleTapRight
            self.onGestureFeedback = onGestureFeedback
            self.gesturesEnabled = gesturesEnabled
        }

        @objc func singleTap() { onSingleTap() }

        @objc func doubleTap(_ gesture: UITapGestureRecognizer) {
            guard let view = gesture.view else { return }
            UIImpactFeedbackGenerator(style: .light).impactOccurred()
            if gesture.location(in: view).x < view.bounds.midX {
                onDoubleTapLeft()
                onGestureFeedback("−10 seconds", nil)
            } else {
                onDoubleTapRight()
                onGestureFeedback("+10 seconds", nil)
            }
        }

        func gestureRecognizerShouldBegin(_ gestureRecognizer: UIGestureRecognizer) -> Bool {
            guard gesturesEnabled else { return false }
            guard let view = gestureRecognizer.view else { return false }
            let point = gestureRecognizer.location(in: view)
            return point.x > 24 && point.x < view.bounds.width - 24 && point.y > 16 && point.y < view.bounds.height - 36
        }

        @objc func pan(_ gesture: UIPanGestureRecognizer) {
            guard let view = gesture.view else { return }
            let location = gesture.location(in: view)
            if gesture.state == .began {
                panSide = location.x < view.bounds.midX ? .brightness : .volume
                initialValue = panSide == .brightness ? Float(UIScreen.main.brightness) : volumeSlider?.value ?? 0.5
                UIImpactFeedbackGenerator(style: .light).impactOccurred()
            }
            guard gesture.state == .began || gesture.state == .changed else { return }
            let fraction = Float(-gesture.translation(in: view).y / max(view.bounds.height, 1) * 1.25)
            let value = min(max(initialValue + fraction, 0), 1)
            switch panSide {
            case .brightness:
                UIScreen.main.brightness = CGFloat(value)
                onGestureFeedback("Brightness \(Int(value * 100))%", Double(value))
            case .volume:
                volumeSlider?.setValue(value, animated: false)
                volumeSlider?.sendActions(for: .valueChanged)
                onGestureFeedback("Volume \(Int(value * 100))%", Double(value))
            }
        }

        private var volumeSlider: UISlider? {
            volumeView.subviews.compactMap { $0 as? UISlider }.first
        }
    }

    private enum PanSide { case brightness, volume }
}
