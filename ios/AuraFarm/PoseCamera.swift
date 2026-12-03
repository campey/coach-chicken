import AVFoundation
import AuraFarmUI
import MediaPipeTasksVision
import UIKit

/// The camera preview: a view whose layer is the capture session's preview.
final class PreviewView: UIView {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    var previewLayer: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }

    /// Keeps the preview upright for the way the screen is turned (the session is locked to landscape).
    override func layoutSubviews() {
        super.layoutSubviews()
        if let orientation = window?.windowScene?.interfaceOrientation, let connection = previewLayer.connection,
           connection.isVideoOrientationSupported {
            connection.videoOrientation = AVCaptureVideoOrientation(interface: orientation)
        }
    }
}

/// The iOS camera and pose detector for the shared session (see IosCamera.kt). The same MediaPipe pose model as Android,
/// in video mode, fed upright, unmirrored frames, so the landmarks mean the same as Android's and the same thresholds apply.
final class PoseCamera: NSObject, IosCamera, AVCaptureVideoDataOutputSampleBufferDelegate {
    private let session = AVCaptureSession()
    private let queue = DispatchQueue(label: "aurafarm.pose")
    private let output = AVCaptureVideoDataOutput()
    private var landmarker: PoseLandmarker?
    private var sink: PoseSink?
    private var lastTimestamp = -1
    private var interface: UIInterfaceOrientation = .landscapeRight

    func start(front: Bool, sink: PoseSink) -> UIView {
        let view = PreviewView()
        view.previewLayer.session = session
        view.previewLayer.videoGravity = .resizeAspect
        interface = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.interfaceOrientation }.first ?? .landscapeRight
        queue.async {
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

    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let sink = sink, let landmarker = landmarker, let pixels = CMSampleBufferGetImageBuffer(sampleBuffer),
              let image = try? MPImage(sampleBuffer: sampleBuffer) else { return }
        let timestamp = Int(CMSampleBufferGetPresentationTimeStamp(sampleBuffer).seconds * 1000)
        guard timestamp > lastTimestamp else { return } // video mode needs rising timestamps
        lastTimestamp = timestamp
        let aspect = Float(CVPixelBufferGetWidth(pixels)) / Float(CVPixelBufferGetHeight(pixels))
        guard let result = try? landmarker.detect(videoFrame: image, timestampInMilliseconds: timestamp) else { return }
        // CoreLandmark is the shared Kotlin Landmark (core module); MediaPipe has its own Landmark type
        let landmarks: [CoreLandmark]? = result.landmarks.first.map { pose in
            pose.map { CoreLandmark(x: $0.x, y: $0.y, visibility: $0.visibility?.floatValue ?? 0, presence: $0.presence?.floatValue ?? 0) }
        }
        sink.deliver(landmarks: landmarks, aspect: aspect)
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
