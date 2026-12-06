#import <UIKit/UIKit.h>

NS_ASSUME_NONNULL_BEGIN

/// The rigged 3D character drawn by Filament (Metal) on a transparent layer: the iPhone's half of issue #14, the same renderer,
/// lighting and model as Android's CharacterPlayer. The shared Kotlin code poses it (core's CharacterRig) through CharacterStage.swift.
@interface AFCharacterView : UIView

/// Loads the character's .glb; [names] are the rig's nodes, in the order of every later -setMatrices: call.
- (nullable instancetype)initWithGlb:(NSData *)glb nodeNames:(NSArray<NSString *> *)names;

/// Each node's local matrix, 16 floats per node (column-major, in nodeNames' order): core's CharacterRig.matrices (rotation,
/// limb stretch, grounding).
- (void)setMatrices:(const float *)matrices;

/// A perspective camera (CharacterFrame.withPerspective): eye, forward and up (3 doubles each), then the frustum's left, right,
/// bottom, top at the near plane (CharacterFrame.frustum(CAMERA_NEAR)).
- (void)setCamera:(const double *)eyeForwardUp bounds:(const double *)leftRightBottomTop;

/// Multiplies the character's colour (sRGB, 0..1): the grade's.
- (void)setTintRed:(float)red green:(float)green blue:(float)blue;

@end

NS_ASSUME_NONNULL_END
