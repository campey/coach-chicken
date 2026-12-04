#import <UIKit/UIKit.h>

NS_ASSUME_NONNULL_BEGIN

/// The rigged 3D character drawn by Filament (Metal) on a transparent layer: the iPhone's half of issue #14, the same renderer,
/// lighting and model as Android's CharacterPlayer. The shared Kotlin code poses it (core's CharacterRig) through CharacterStage.swift.
@interface AFCharacterView : UIView

/// Loads the character's .glb; [names] are the rig's nodes, in the order of every later -setRotations:offset: call.
- (nullable instancetype)initWithGlb:(NSData *)glb nodeNames:(NSArray<NSString *> *)names;

/// Each node's local rotation, 4 floats per node (w x y z, in nodeNames' order), keeping its rest translation and scale; the
/// first node (the scene root) also moves by [offset] (3 floats, glTF space).
- (void)setRotations:(const float *)wxyz offset:(const float *)offset;

/// An orthographic camera (CharacterPose.frameFor): eye, forward and up (3 doubles each), then left, right, bottom, top.
- (void)setCamera:(const double *)eyeForwardUp bounds:(const double *)leftRightBottomTop;

/// Multiplies the character's colour (sRGB, 0..1): the grade's.
- (void)setTintRed:(float)red green:(float)green blue:(float)blue;

@end

NS_ASSUME_NONNULL_END
