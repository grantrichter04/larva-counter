# Larva Counter

Android app that counts zebrafish eggs or larvae in a dish photo, fully on the phone (no internet).

1. Pick **Eggs** or **Larvae**, tap **Photo**, hold the phone flat above the dish and line the dish's edge up with the white ring. Anything the model finds outside the ring is ignored.
2. A ring appears on each one found, with the count at the top.
3. Tap a ring to remove it, tap a missed one to add it (blue). Pinch to zoom, double-tap to zoom out. **Undo** reverses the last tap.
4. **Save** stores the photo plus the final rings in the app's own folder on the phone (kept out of the Gallery). **Gallery** counts an existing photo instead (no ring, so nothing is ignored).

**Saved** lists past counts (newest first). Tap one to reopen it with its rings, fix them, and **Save** again: it updates that count in place (keeps its original time and test/train split, adds an `edited` time).

The **Fewer / More** slider changes how sure the model must be before it counts something; moving it clears your taps.

## Install / update
Download the APK from the latest release on this repo, open it, and allow installing from the browser when Android asks. Updates install over the top; saved counts stay.

## Getting saved counts back (for retraining)
- USB: plug the phone into the PC and copy `Android/data/io.github.grantrichter04.larvacounter/files/counts/` (or `adb pull /sdcard/Android/data/io.github.grantrichter04.larvacounter/files/counts`). **Uninstalling the app deletes this folder**, so copy it off first; updates keep it.
- Or the **Export** button: zips everything and opens the share sheet.

Each save is `<time>_<type>.jpg` + `.json` with: final `points`, model `auto_points`, `count`, `auto_count`, taps `added`/`removed`, `threshold`, `ring` (dish ring cx, cy, r in photo pixels, camera photos only), and `split` (about 1 in 10 is marked `test`, to be kept out of training so the next model can be checked fairly).

## Models
`app/src/main/assets/eggs.onnx`, `larvae.onnx`: TinyUNet point detectors (~0.4 M parameters, 1.6 MB) trained in the `larvae-screening` work folder (`src/detector.py`), exported with `tools/export_onnx.py`. Input: RGB 0..1, long side 1024, padded to a multiple of 8. Output: probability at local maxima (7x7). Default thresholds: eggs 0.5, larvae 0.35.

## Build
Needs JDK 17+ and the Android SDK (`local.properties` → `sdk.dir`).
```
gradlew assembleRelease
```
Release signing reads `%USERPROFILE%\.larva-counter-signing\signing.properties` (key kept outside git; losing it means updates can't install over the old app).
