import AVFoundation
import AuraFarmUI
import MediaPipeTasksVision
import QuartzCore
import UIKit
import Vision
import simd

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

/// The iOS camera and pose detector for the shared session (see IosCamera.kt). MediaPipe's lite pose model (Android's fallback),
/// in video mode, fed upright, unmirrored frames, so the landmarks mean the same as Android's and the same thresholds apply.
/// Experimental (issue #16): Apple's own body pose (Vision) instead, its joints put where MediaPipe's would be (see visionPose).
final class PoseCamera: NSObject, IosCamera, AVCaptureVideoDataOutputSampleBufferDelegate {
    private let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "aurafarm.pose")
    private let output = AVCaptureVideoDataOutput()
    private var landmarker: PoseLandmarker?
    private var model = "lite"
    private let body2D = VNDetectHumanBodyPoseRequest()
    private lazy var body3D: VNRequest? = {
        if #available(iOS 17.0, *) { return VNDetectHumanBodyPose3DRequest() }
        return nil
    }()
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
        if landmarker == nil, let path = Bundle.main.path(forResource: "pose_landmarker_lite", ofType: "task") {
            let options = PoseLandmarkerOptions()
            options.baseOptions.modelAssetPath = path
            options.runningMode = .video
            options.numPoses = 1
            landmarker = try? PoseLandmarker(options: options)
        }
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
        if model == "vision" {
            guard let sink = sink, let pixels = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
            let aspect = Float(CVPixelBufferGetWidth(pixels)) / Float(CVPixelBufferGetHeight(pixels))
            let started = CACurrentMediaTime()
            let landmarks = visionPose(pixels)
            sink.time(ms: Int64((CACurrentMediaTime() - started) * 1000))
            sink.deliver(landmarks: landmarks, aspect: aspect)
            return
        }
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

    /// Vision's joints and MediaPipe's landmark numbers (the shared code reads MediaPipe's 33). Vision has no toes, heels or mouth
    /// corners: those stay unseen (visibility 0), as a joint out of the picture is.
    private static let joints2D: [(VNHumanBodyPoseObservation.JointName, Int)] = [
        (.nose, 0), (.leftEye, 2), (.rightEye, 5), (.leftEar, 7), (.rightEar, 8),
        (.leftShoulder, 11), (.rightShoulder, 12), (.leftElbow, 13), (.rightElbow, 14), (.leftWrist, 15), (.rightWrist, 16),
        (.leftHip, 23), (.rightHip, 24), (.leftKnee, 25), (.rightKnee, 26), (.leftAnkle, 27), (.rightAnkle, 28),
    ]

    /**
     * Apple's body pose on one upright frame, as MediaPipe's 33 landmarks: the picture's points (Vision's origin is bottom left,
     * MediaPipe's top left) with Vision's confidence as visibility and presence, and on iOS 17 the 3D joints (see world3D).
     */
    private func visionPose(_ pixels: CVPixelBuffer) -> [CoreLandmark]? {
        let handler = VNImageRequestHandler(cvPixelBuffer: pixels, orientation: .up)
        var requests: [VNRequest] = [body2D]
        if let r = body3D { requests.append(r) }
        try? handler.perform(requests)
        guard let observation = body2D.results?.first, let points = try? observation.recognizedPoints(.all) else { return nil }
        let world = world3D()
        var out = (0..<33).map { _ in CoreLandmark(x: 0, y: 0, visibility: 0, presence: 0, world: nil) }
        for (name, i) in Self.joints2D {
            guard let p = points[name], p.confidence > 0 else { continue }
            out[i] = CoreLandmark(x: Float(p.location.x), y: Float(1 - p.location.y), visibility: p.confidence, presence: p.confidence, world: world[i])
        }
        return out
    }

    /**
     * Vision's 3D joints (iOS 17) where MediaPipe puts its world points: metres from between the hips, x to the picture's right,
     * y down, z away from the camera. Vision gives each joint in the body's own space (the root, between the hips, at the origin)
     * and where the camera is in that space (cameraOriginMatrix); turned into the camera's space (x right, y up, z towards the
     * viewer, as Apple's cameras are), then y and z flipped. An assumption until a log shows it: the skeleton will say.
     */
    private func world3D() -> [Int: CoreVec3] {
        guard #available(iOS 17.0, *), let request = body3D as? VNDetectHumanBodyPose3DRequest,
              let observation = request.results?.first else { return [:] }
        let joints: [(VNHumanBodyPose3DObservation.JointName, Int)] = [
            (.leftShoulder, 11), (.rightShoulder, 12), (.leftElbow, 13), (.rightElbow, 14), (.leftWrist, 15), (.rightWrist, 16),
            (.leftHip, 23), (.rightHip, 24), (.leftKnee, 25), (.rightKnee, 26), (.leftAnkle, 27), (.rightAnkle, 28),
        ]
        let toCamera = observation.cameraOriginMatrix.inverse
        func inCamera(_ m: simd_float4x4) -> SIMD3<Float> {
            let p = toCamera * m.columns.3
            return SIMD3(p.x, p.y, p.z)
        }
        guard let root = try? observation.recognizedPoint(.root) else { return [:] }
        let origin = inCamera(root.position)
        var out: [Int: CoreVec3] = [:]
        for (name, i) in joints {
            guard let point = try? observation.recognizedPoint(name) else { continue }
            let p = inCamera(point.position) - origin
            out[i] = CoreVec3(x: Double(p.x), y: Double(-p.y), z: Double(-p.z))
        }
        return out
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
