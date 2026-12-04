#import "CharacterView.h"

#import <Metal/Metal.h>
#import <QuartzCore/QuartzCore.h>

#include <filament/Camera.h>
#include <filament/Color.h>
#include <filament/Engine.h>
#include <filament/IndirectLight.h>
#include <filament/LightManager.h>
#include <filament/MaterialInstance.h>
#include <filament/Renderer.h>
#include <filament/Scene.h>
#include <filament/SwapChain.h>
#include <filament/TransformManager.h>
#include <filament/View.h>
#include <filament/Viewport.h>
#include <gltfio/Animator.h>
#include <gltfio/AssetLoader.h>
#include <gltfio/FilamentAsset.h>
#include <gltfio/FilamentInstance.h>
#include <gltfio/ResourceLoader.h>
#include <gltfio/TextureProvider.h>
#include <gltfio/materials/uberarchive.h>
#include <utils/EntityManager.h>
#include <utils/NameComponentManager.h>

#include <cmath>
#include <vector>

using namespace filament;
using namespace filament::gltfio;
using namespace filament::math;
using utils::Entity;
using utils::EntityManager;

@implementation AFCharacterView {
    Engine *_engine;
    Renderer *_renderer;
    Scene *_scene;
    View *_view;
    Camera *_camera;
    Entity _cameraEntity;
    Entity _sun;
    IndirectLight *_indirect;
    SwapChain *_swapChain;
    MaterialProvider *_materials;
    utils::NameComponentManager *_names;
    AssetLoader *_loader;
    ResourceLoader *_resources;
    TextureProvider *_stb;
    FilamentAsset *_asset;
    std::vector<Entity> _nodes;   // per rig node (0 if the .glb lacks it)
    std::vector<float3> _restT;   // rest translation and scale: the pose only turns nodes
    std::vector<float3> _restS;
    CADisplayLink *_link;
    BOOL _framed;
}

+ (Class)layerClass {
    return [CAMetalLayer class];
}

- (nullable instancetype)initWithGlb:(NSData *)glb nodeNames:(NSArray<NSString *> *)names {
    if (!(self = [super initWithFrame:CGRectZero])) return nil;
    self.opaque = NO;
    self.backgroundColor = UIColor.clearColor;
    self.userInteractionEnabled = NO;
    self.contentScaleFactor = UIScreen.mainScreen.nativeScale;
    CAMetalLayer *layer = (CAMetalLayer *)self.layer;
    layer.pixelFormat = MTLPixelFormatBGRA8Unorm;
    layer.opaque = NO; // over the field, which Compose draws

    _engine = Engine::create(Engine::Backend::METAL);
    _swapChain = _engine->createSwapChain((__bridge void *)layer, SwapChain::CONFIG_TRANSPARENT);
    _renderer = _engine->createRenderer();
    Renderer::ClearOptions clear;
    clear.clearColor = {0.0f, 0.0f, 0.0f, 0.0f};
    clear.clear = true;
    _renderer->setClearOptions(clear);
    _scene = _engine->createScene();
    _view = _engine->createView();
    _cameraEntity = EntityManager::get().create();
    _camera = _engine->createCamera(_cameraEntity);
    _view->setScene(_scene);
    _view->setCamera(_camera);
    _view->setBlendMode(View::BlendMode::TRANSLUCENT);

    // the same light as Android: a warm sun and a constant sky-coloured fill (one band of spherical harmonics)
    _sun = EntityManager::get().create();
    LightManager::Builder(LightManager::Type::SUN)
        .color({1.0f, 0.96f, 0.88f}).intensity(100000.0f).direction({-0.4f, -1.0f, -0.5f}).castShadows(false)
        .build(*_engine, _sun);
    _scene->addEntity(_sun);
    float3 sky[1] = {{0.85f, 0.9f, 1.0f}};
    _indirect = IndirectLight::Builder().irradiance(1, sky).intensity(30000.0f).build(*_engine);
    _scene->setIndirectLight(_indirect);

    _materials = createUbershaderProvider(_engine, UBERARCHIVE_DEFAULT_DATA, UBERARCHIVE_DEFAULT_SIZE);
    _names = new utils::NameComponentManager(EntityManager::get());
    _loader = AssetLoader::create({_engine, _materials, _names, &EntityManager::get()});
    ResourceConfiguration config = {};
    config.engine = _engine;
    config.normalizeSkinningWeights = true;
    _resources = new ResourceLoader(config);
    _stb = createStbProvider(_engine);
    _resources->addTextureProvider("image/png", _stb);
    _resources->addTextureProvider("image/jpeg", _stb);
    _asset = _loader->createAsset(static_cast<const uint8_t *>(glb.bytes), static_cast<uint32_t>(glb.length));
    if (!_asset) {
        NSLog(@"AFCharacterView: Filament could not read the character's .glb");
        return self;
    }
    _resources->loadResources(_asset);
    _asset->releaseSourceData();
    _scene->addEntities(_asset->getEntities(), _asset->getEntityCount());

    auto &tm = _engine->getTransformManager();
    for (NSString *name in names) {
        Entity e = _asset->getFirstEntityByName(name.UTF8String);
        float3 t = {0, 0, 0}, s = {1, 1, 1};
        if (e) {
            mat4f m = tm.getTransform(tm.getInstance(e));
            t = m[3].xyz;
            s = {length(m[0].xyz), length(m[1].xyz), length(m[2].xyz)};
        } else {
            NSLog(@"AFCharacterView: the .glb has no node %@", name);
        }
        _nodes.push_back(e);
        _restT.push_back(t);
        _restS.push_back(s);
    }
    return self;
}

- (void)didMoveToWindow {
    [super didMoveToWindow];
    [_link invalidate];
    _link = nil;
    if (self.window) { // draw once per display frame while on screen
        _link = [CADisplayLink displayLinkWithTarget:self selector:@selector(renderFrame)];
        [_link addToRunLoop:NSRunLoop.mainRunLoop forMode:NSRunLoopCommonModes];
    }
}

- (void)layoutSubviews {
    [super layoutSubviews];
    const uint32_t width = (uint32_t)(self.bounds.size.width * self.contentScaleFactor);
    const uint32_t height = (uint32_t)(self.bounds.size.height * self.contentScaleFactor);
    _view->setViewport({0, 0, width, height});
    ((CAMetalLayer *)self.layer).drawableSize = CGSizeMake(width, height);
}

- (void)setRotations:(const float *)wxyz offset:(const float *)offset {
    if (!_asset) return;
    auto &tm = _engine->getTransformManager();
    tm.openLocalTransformTransaction();
    for (size_t i = 0; i < _nodes.size(); i++) {
        if (!_nodes[i]) continue;
        float w = wxyz[4 * i], x = wxyz[4 * i + 1], y = wxyz[4 * i + 2], z = wxyz[4 * i + 3];
        float n = std::sqrt(w * w + x * x + y * y + z * z);
        if (n < 1e-6f) continue;
        w /= n; x /= n; y /= n; z /= n;
        float3 t = _restT[i];
        if (i == 0) t += float3{offset[0], offset[1], offset[2]};
        float3 s = _restS[i];
        // translate x rotate x scale, column by column (core's trsColumnMajor)
        mat4f m(float4{(1 - 2 * (y * y + z * z)) * s.x, 2 * (x * y + w * z) * s.x, 2 * (x * z - w * y) * s.x, 0},
                float4{2 * (x * y - w * z) * s.y, (1 - 2 * (x * x + z * z)) * s.y, 2 * (y * z + w * x) * s.y, 0},
                float4{2 * (x * z + w * y) * s.z, 2 * (y * z - w * x) * s.z, (1 - 2 * (x * x + y * y)) * s.z, 0},
                float4{t, 1});
        tm.setTransform(tm.getInstance(_nodes[i]), m);
    }
    tm.commitLocalTransformTransaction();
    _asset->getInstance()->getAnimator()->updateBoneMatrices(); // the skin follows the nodes
}

- (void)setCamera:(const double *)c bounds:(const double *)b {
    _camera->setProjection(Camera::Projection::ORTHO, b[0], b[1], b[2], b[3], 0.1, 30.0);
    double3 eye = {c[0], c[1], c[2]};
    double3 forward = {c[3], c[4], c[5]};
    _camera->lookAt(eye, eye + forward, double3{c[6], c[7], c[8]});
    _framed = YES;
}

- (void)setTintRed:(float)red green:(float)green blue:(float)blue {
    if (!_asset) return;
    FilamentInstance *instance = _asset->getInstance();
    MaterialInstance *const *materials = instance->getMaterialInstances();
    for (size_t i = 0; i < instance->getMaterialInstanceCount(); i++) {
        materials[i]->setParameter("baseColorFactor", RgbaType::sRGB, float4{red, green, blue, 1.0f});
    }
}

- (void)renderFrame {
    if (!_framed || !_asset) return; // nothing fitted yet: nowhere sensible to look
    if (_renderer->beginFrame(_swapChain)) {
        _renderer->render(_view);
        _renderer->endFrame();
    }
}

- (void)dealloc {
    [_link invalidate];
    if (_asset) {
        _scene->removeEntities(_asset->getEntities(), _asset->getEntityCount());
        _loader->destroyAsset(_asset);
    }
    _materials->destroyMaterials();
    delete _materials;
    AssetLoader::destroy(&_loader);
    delete _names;
    delete _resources;
    delete _stb;
    _engine->destroy(_indirect);
    _engine->destroy(_sun);
    EntityManager::get().destroy(_sun);
    _engine->destroy(_swapChain);
    _engine->destroy(_view);
    _engine->destroyCameraComponent(_cameraEntity);
    EntityManager::get().destroy(_cameraEntity);
    _engine->destroy(_scene);
    _engine->destroy(_renderer);
    Engine::destroy(&_engine);
}

@end
