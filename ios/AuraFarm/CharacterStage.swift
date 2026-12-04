import AuraFarmUI
import UIKit

/// The iPhone's 3D character for the shared session (see CharacterPlayer.ios.kt): Filament (Metal) through AFCharacterView,
/// drawing the character the build copied into the app (`character/`: character.glb, rig.txt; docs/CHARACTERS.md).
final class CharacterStage: NSObject, IosCharacterRenderer {
    private func bundled(_ name: String, _ type: String) -> String? {
        Bundle.main.path(forResource: name, ofType: type, inDirectory: "character")
    }

    func rigText() -> String? {
        bundled("rig", "txt").flatMap { try? String(contentsOfFile: $0, encoding: .utf8) }
    }

    func makeView(nodeNames: [String]) -> UIView? {
        guard let path = bundled("character", "glb"), let glb = FileManager.default.contents(atPath: path) else { return nil }
        return AFCharacterView(glb: glb, nodeNames: nodeNames)
    }

    func pose(view: UIView, matrices: KotlinFloatArray) {
        guard let v = view as? AFCharacterView else { return }
        let m = (0..<Int(matrices.size)).map { matrices.get(index: Int32($0)) }
        v.setMatrices(m)
    }

    func camera(view: UIView, eyeForwardUp: KotlinDoubleArray, bounds: KotlinDoubleArray) {
        guard let v = view as? AFCharacterView else { return }
        let c = (0..<9).map { eyeForwardUp.get(index: Int32($0)) }
        let b = (0..<4).map { bounds.get(index: Int32($0)) }
        v.setCamera(c, bounds: b)
    }

    func tint(view: UIView, red: Float, green: Float, blue: Float) {
        (view as? AFCharacterView)?.setTintRed(red, green: green, blue: blue)
    }
}
