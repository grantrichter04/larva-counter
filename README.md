# Larva Counter

Counts zebrafish **eggs** or **larvae** in a Petri dish from a photo.
Everything happens on the phone: no account, and photos are never uploaded.

Two versions, same counting:
- **Android:** an app you install (below). Fastest, and saved counts are safest.
- **iPhone (or any phone):** a web app at **https://grantrichter04.github.io/larva-counter/** (see *iPhone* below).

## Install it (Android phone)

You only do steps 3–4 the first time.

1. On your phone, open **https://github.com/grantrichter04/larva-counter/releases/latest**
2. Under **Assets**, tap the file ending in **.apk** (for example `LarvaCounter-1.2.apk`). It downloads.
3. Open the downloaded file (tap the download notification, or find it in the **Files** app under Downloads).
4. Android will say something like *"For your security, your phone is not allowed to install unknown apps from this source."*
   Tap **Settings**, switch on **Allow from this source**, then go back.
   (This allows apps from outside the Play Store, from your browser only. You can switch it off again afterwards.)
5. Tap **Install**. If Google Play Protect warns that it doesn't recognise the app, tap **More details**, then **Install anyway**.
   It warns because the app isn't in the Play Store, not because anything was found.
6. Open **Larva Counter**. The first time you take a photo it asks to use the camera: tap **While using the app**.

**Updating:** do steps 1–3 and 5 with the newer file. It installs over the old version, and your saved counts stay.
**Don't uninstall** the app unless you've copied your saved counts off first (see below), because uninstalling deletes them.

## iPhone (or any phone): the web app

1. On the iPhone, open **https://grantrichter04.github.io/larva-counter/** in **Safari**.
2. Tap the **Share** button (square with an arrow), scroll down, tap **Add to Home Screen**, then **Add**.
3. Open **Larva Counter** from the home screen from now on (not from Safari). It opens full-screen and works without internet after the first time.
4. The first time you tap **Photo** it asks to use the camera: tap **Allow**.

It works the same as the Android app (below). Differences:
- Counting takes a few seconds instead of under one.
- Saved counts are kept inside the web app on that phone. iPhones can clear a website's storage if it isn't used for weeks, so **Export** your counts regularly. Opening it from the home screen (step 3) makes that much less likely.
- Deleting the home-screen icon, or clearing Safari's website data, deletes the saved counts.
- Updates arrive by themselves: the new version loads the next time you open it with internet (sometimes the time after).

On Android you can use the web app too (open the link in Chrome, menu ⋮ → **Add to Home screen**), but the installed app is better.

## Count a dish

1. Choose **Eggs** or **Larvae** at the top.
2. Tap **Photo**. Hold the phone flat, straight above the dish, and line the dish's edge up with the white circle. Tap **Take photo**.
3. A pink ring appears on each egg or larva the app found, and the number at the top is the count.
   Anything outside the white circle is ignored.
4. Fix any mistakes:
   - **Tap a ring** to remove it (it wasn't an egg or larva).
   - **Tap a spot with no ring** to add one (it missed one). Added rings are blue.
   - **Pinch** to zoom in, **double-tap** to zoom back out, **Undo** reverses your last tap.
5. Tap **Save**. The photo and rings are kept on the phone, out of your photo Gallery.

**Gallery** counts a photo you already have instead of taking a new one.

**The Fewer / More slider** sets how sure the app must be before it counts something.
Slide towards **More** if it's missing real ones, towards **Fewer** if it's ringing specks or reflections.
Moving it redoes all the rings and clears your taps, so use it before you start fixing. Usually you can leave it alone.

**Saved** lists your past counts. Tap one to reopen it, fix the rings, and tap **Save** to update it.

### Tips for good photos
- The dish fills the white circle, phone flat (not tilted).
- No lid, or at least no glare on it. Even light, no shadow of the phone over the dish.
- If the photo is blurry, hold the phone a little higher.

## Getting saved counts off the phone

Saved counts are used to retrain the app so it gets better. On iPhone, use **Export** (it opens the share sheet: AirDrop, Mail, Save to Files, Teams...). On Android, either:
- Tap **Export**: it puts everything into one zip file and lets you send it (Drive, email, Teams, Nearby Share...), or
- Plug the phone into a computer with a USB cable, choose **File transfer** on the phone, and copy the folder
  `Android/data/io.github.grantrichter04.larvacounter/files/counts`.

See [ROADMAP.md](ROADMAP.md) for planned features.

---

## Technical details

**Saved files.** Each save is `<time>_<type>.jpg` (photo, long side 2212 px) plus `<time>_<type>.json` with: `points` (final rings), `auto_points` (what the model found), `count`, `auto_count`, `added` / `removed` (your taps), `threshold`, `ring` (dish circle cx, cy, r in photo pixels; camera photos only), `edited` (if reopened and changed), and `split`: about 1 in 10 saves is marked `test`, to be kept out of training so the next model can be checked fairly.
Command-line copy: `adb pull /sdcard/Android/data/io.github.grantrichter04.larvacounter/files/counts`.

**Models.** `app/src/main/assets/eggs.onnx` and `larvae.onnx`: small U-Net point detectors (~0.3 M parameters, 1.2 MB each) with a MobileNetV3-Small encoder that starts from ImageNet weights (torchvision), trained on hand-checked dish photos and exported with `tools/export_onnx.py`. Input: RGB 0–1, long side 1024, padded to a multiple of 8 (ImageNet normalisation is inside the model). Output: probability at local maxima (7×7). Default thresholds: eggs 0.4, larvae 0.45. Up to v1.2 the models were trained from scratch; the pretrained encoder was clearly better on eggs, equal on larvae, and about 1.8× faster. Run with ONNX Runtime on the phone's CPU.

**Web app.** `docs/` is served by GitHub Pages: `index.html` + `app.js` (the same steps as the Android code), ONNX Runtime Web (WebAssembly, single thread) in `docs/ort/`, and copies of the two models in `docs/models/` (keep them in step with `app/src/main/assets/`). Saved counts live in the browser's IndexedDB; Export writes the same `.jpg` + `.json` pairs (with `"platform": "web"`). `sw.js` caches everything for offline use: **change its `VERSION` whenever any file in `docs/` changes**, or phones keep the old copy. Test locally with any static server that serves `.mjs` as JavaScript.

**Build.** Needs JDK 17+ and the Android SDK (`local.properties` → `sdk.dir`), then `gradlew assembleRelease`.
Release builds are signed with a key kept outside the repo (path in `app/build.gradle.kts`). Updates only install over the old app if they're signed with the same key, so keep a backup of it.
