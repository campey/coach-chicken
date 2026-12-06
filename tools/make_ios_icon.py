#!/usr/bin/env python3
"""Make the iOS app icon from the Android icon layers, so both stores show the same AF.

    cd android && gradle :app:testDebugUnitTest --tests '*IosIconTest*'   # renders the layers full bleed
    python3 tools/make_ios_icon.py                                         # copies it into the iOS app

Takes the newest IosIconTest image from the Paparazzi report, flattens it to RGB (the App Store refuses icons with an
alpha channel) at 1024 x 1024, and writes ios/AuraFarm/Assets.xcassets/AppIcon.appiconset/AppIcon.png.
Needs Pillow (`pip install pillow`): the one tool here that isn't standard library only.
"""
import glob
import os
import re

from PIL import Image

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REPORT = os.path.join(ROOT, "android/app/build/reports/paparazzi/debug")
OUT = os.path.join(ROOT, "ios/AuraFarm/Assets.xcassets/AppIcon.appiconset/AppIcon.png")

runs = sorted((r for r in glob.glob(os.path.join(REPORT, "runs/*.js")) if "IosIconTest" in open(r).read()), key=os.path.getmtime)
if not runs:
    raise SystemExit("No IosIconTest run found: run the Paparazzi test first (see the docstring).")
image = re.search(r"images/[0-9a-f]+\.png", open(runs[-1]).read()).group(0)
icon = Image.open(os.path.join(REPORT, image)).convert("RGB").resize((1024, 1024), Image.LANCZOS)
os.makedirs(os.path.dirname(OUT), exist_ok=True)
icon.save(OUT, optimize=True)
print("wrote", os.path.relpath(OUT, ROOT), icon.size, icon.mode)
