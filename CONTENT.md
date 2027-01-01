# Content licence

The **source code** in this repository is open source under the [Apache License, Version 2.0](LICENSE).

The app's **content is not**. Content means everything that is seen or heard rather than run, including:

- art, the rubber chicken mascot, icons and illustrations;
- characters, skins, outfits and other cosmetics;
- scenes and locations (the farm and any that follow);
- sounds and music;
- 3D models, textures, materials and animations;
- items sold or given in the app's store, now or later.

Unless a file says otherwise, the content is © 2023-2027 David Campey, all rights reserved. It may be used only as part of the
official Aura Farm app, under that app's terms. It may not be copied, redistributed or used in other apps, including forks of
this code. Items from the app's store come with their own terms.

## Where the content is

Most of it lives in a separate, private repository and is added to the app when it is built
([docs/CHARACTERS.md](docs/CHARACTERS.md)). A little is still in this repository, and is covered by this file all the same:

- the chicken sounds: `android/app/src/main/res/raw/`;
- the mascot, icon and notification art: `android/app/src/main/res/drawable/ic_*.xml`, `android/app/src/main/res/mipmap-*/`,
  `ios/AuraFarm/Assets.xcassets/`, and the generators that draw them in `tools/`;
- screenshots of the app in `docs/images/`.

## Other people's content

Some content in the app belongs to others and stays under their own licences, not this file and not Apache-2.0:

| What | From | Licence |
|---|---|---|
| The skeleton character | Stylized Skeleton, Hotstrike Studio | the asset's own licence: use in the app, no redistribution |
| The farm | Quaternius (Low Poly Farm Buildings, Ultimate Nature Pack) | CC0 |
| The pose models (`pose_landmarker_*.task`) | Google MediaPipe | Apache-2.0 |

Each third-party asset's source, licence and credit are recorded beside it in the private repository (`SOURCE.md`).

## Forks

You are welcome to use the code under Apache-2.0. A fork needs its own content and its own name: see
[TRADEMARKS.md](TRADEMARKS.md).
