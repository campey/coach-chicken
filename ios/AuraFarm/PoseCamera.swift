import AVFoundation
import AuraFarmUI
import MediaPipeTasksVision
import QuartzCore
import UIKit

/// The camera preview: a view whose layer is the capture session's preview.
final class PreviewView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }

    /// Told the screen's orientation at every layout, so the detector's frames turn with it (see PoseCamera.turn).
    var onOrientation: ((UIInterfaceOrientation) -> Void)?

    /// Keeps the preview upright for the way the screen is turned (the session is locked to landscape).
    override func layoutSubviews() {
        super.layoutSubviews()
        guard let orientation = window?.windowScene?.interfaceOrientation else { return }
        if let connection = previewLayer.connection, connection.isVideoOrientationSupported {
            connection.videoOrientation = AVCaptureVideoOrientation(interface: orientation)
        }
        onOrientation?(orientation)
    }
}

/// The iOS camera and pose detector for the shared session (see IosCamera.kt). MediaPipe's heavy pose model on the GPU, as Android's
/// (lite on the CPU if it can't load), in video mode, fed upright, unmirrored frames, so the landmarks mean the same as Android's and
/// the same thresholds apply.
final class PoseCamera: NSObject, IosCamera, AVCaptureVideoDataOutputSampleBufferDelegate {
    private let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "aurafarm.pose")
    private let output = AVCaptureVideoDataOutput()
    private var landmarker: PoseLandmarker?
    private var model = "heavy"
    private var sink: PoseSink?
    private var lastTimestamp = -1
    private var interface: UIInterfaceOrientation = .landscapeRight

    func start(front: Bool, model: String, sink: PoseSink) -> UIView {
        let view = PreviewView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspect
        let now = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.interfaceOrientation }.first ?? .landscapeRight
        // The screen turns to landscape just after the session opens, so the orientation read here is often still portrait.
        // Taken only once, the detector got portrait frames under a landscape screen: a person standing looked to it like one
        // lying down (graded a plank), and the skeleton was drawn sideways outside the picture (a tester's report, Dec 2026).
        view.onOrientation = { [weak self] orientation in self?.queue.async { self?.turn(to: orientation) } }
        queue.async {
            self.interface = now
            self.model = model
            self.sink = sink
            self.configure(front: front)
            self.session.startRunning()
        }
        return view
    }

    func stop() {
        queue.async {
            self.session.stopRunning()
            self.sink = nil
        }
    }

    private func configure(front: Bool) {
        if landmarker == nil { landmarker = load(model, gpu: true) ?? load("lite", gpu: false) }
        session.beginConfiguration()
        session.sessionPreset = .vga640x480 // 4:3, like Android's analysis frames; plenty for pose detection
        session.inputs.forEach { session.removeInput($0) }
        if let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: front ? .front : .back),
           let input = try? AVCaptureDeviceInput(device: device), session.canAddInput(input) {
            session.addInput(input)
        }
        if !session.outputs.contains(output), session.canAddOutput(output) {
            output.alwaysDiscardsLateVideoFrames = true
            output.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
            output.setSampleBufferDelegate(self, queue: queue)
            session.addOutput(output)
        }
        if let connection = output.connection(with: .video) {
            // upright frames for the way the screen is turned, and never mirrored (Android analyses the raw picture too;
            // the overlay mirrors the skeleton for the front camera, as the preview is mirrored)
            if connection.isVideoOrientationSupported { connection.videoOrientation = AVCaptureVideoOrientation(interface: interface) }
            if connection.isVideoMirroringSupported { connection.automaticallyAdjustsVideoMirroring = false; connection.isVideoMirrored = false }
        }
        session.commitConfiguration()
    }

    /// Turns the detector's frames to the screen's [orientation] when it changes (on the session queue).
    private func turn(to orientation: UIInterfaceOrientation) {
        guard orientation != interface else { return }
        interface = orientation
        if let connection = output.connection(with: .video), connection.isVideoOrientationSupported {
            connection.videoOrientation = AVCaptureVideoOrientation(interface: orientation)
        }
    }

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let sink = sink, let landmarker = landmarker, let pixels = CMSampleBufferGetImageBuffer(sampleBuffer),
              let image = try? MPImage(sampleBuffer: sampleBuffer) else { return }
        let timestamp = Int(CMSampleBufferGetPresentationTimeStamp(sampleBuffer).seconds * 1000)
        guard timestamp > lastTimestamp else { return } // video mode needs rising timestamps
        lastTimestamp = timestamp
        let aspect = Float(CVPixelBufferGetWidth(pixels)) / Float(CVPixelBufferGetHeight(pixels))
        let started = CACurrentMediaTime()
        guard let result = try? landmarker.detect(videoFrame: image, timestampInMilliseconds: timestamp) else { return }
        sink.time(ms: Int64((CACurrentMediaTime() - started) * 1000))
        // CoreLandmark is the shared Kotlin Landmark (core module); MediaPipe has its own Landmark type
        let world = result.worldLandmarks.first // 3D, metres, for the rigged character
        let landmarks: [CoreLandmark]? = result.landmarks.first.map { pose in
            pose.enumerated().map { i, l in
                let w: CoreVec3? = world.flatMap { i < $0.count ? CoreVec3(x: Double($0[i].x), y: Double($0[i].y), z: Double($0[i].z)) : nil }
                return CoreLandmark(x: l.x, y: l.y, visibility: l.visibility?.floatValue ?? 0, presence: l.presence?.floatValue ?? 0, world: w)
            }
        }
        sink.deliver(landmarks: landmarks, aspect: aspect)
    }

    /// MediaPipe's pose model [name] ("heavy", "lite"), on the GPU or the CPU, or nil if it can't load there; the pose log says which.
    private func load(_ name: String, gpu: Bool) -> PoseLandmarker? {
        let on = gpu ? "gpu" : "cpu"
        guard let path = Bundle.main.path(forResource: "pose_landmarker_\(name)", ofType: "task") else {
            log("DETECTOR_FAILED \(name) \(on) missing")
            return nil
        }
        let options = PoseLandmarkerOptions()
        options.baseOptions.modelAssetPath = path
        options.baseOptions.delegate = gpu ? .GPU : .CPU
        options.runningMode = .video
        options.numPoses = 1
        let started = CACurrentMediaTime()
        do {
            let landmarker = try PoseLandmarker(options: options)
            log("DETECTOR_LOADED \(name) \(on) ms=\(Int((CACurrentMediaTime() - started) * 1000))")
            return landmarker
        } catch {
            log("DETECTOR_FAILED \(name) \(on) \(type(of: error))")
            return nil
        }
    }

    /// An event line in the pose log (the shared session's debug sink), from the session queue.
    private func log(_ text: String) {
        _ = SessionDebug.shared.sink?(text)
    }
}

private extension AVCaptureVideoOrientation {
    /// The interface orientation's matching capture orientation (for interface orientations the names line up).
    init(interface: UIInterfaceOrientation) {
        switch interface {
        case .landscapeLeft: self = .landscapeLeft
        case .landscapeRight: self = .landscapeRight
        case .portraitUpsideDown: self = .portraitUpsideDown
        default: self = .portrait
        }
    }
}
