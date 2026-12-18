# Roadmap

Ideas in rough order. Nothing here is promised; it changes as the app gets used.

## 1. Use it and retrain (now)
Count real dishes and **Save** them, then export and retrain the models on the corrected counts.
About 1 in 10 saves is kept back as a test set, so each new model is checked on photos it never trained on.
Goal: fewer taps needed per dish with each version.

**Variety matters more than volume.** So far, adding a few photos from a second photographer helped more than any change to the model or its training
(egg recall on unseen photos went from 0.67–0.79 to 0.90). Saves from several people, phones, dish types and lighting set-ups are worth the most.
The models in the app were trained on every labelled photo there was, so the first batch of new saves is also the first fair test of them.

## 1b. Pretrained model (once there's a new test batch)
The current models learn from scratch on a few dozen photos. Swap the network's first half (the encoder) for a small one pretrained on ImageNet,
e.g. MobileNetV3: it should be fooled less by reflections, bench specks and textured backgrounds, which cause most false hits now.
Still a few MB and fast on the phone. Keep it only if it beats the current model on the held-back test saves.
**Tested 18/12 (v1.3):** on the photos held out at the time, clearly better on eggs, equal on larvae, ~1.8× faster, so v1.3 uses it for both.
Still to do: confirm on the first batch of test saves.

## 2. Read the lid label (later)
Read the label from the **same photo**: the lid is placed next to the dish.
- On-phone text recognition (e.g. Google ML Kit, works offline), so nothing leaves the phone.
- The photo framing needs room for the lid beside the dish (the camera ring may move to one side).
- What it reads is shown in boxes you can correct (tank ID, date, cross, initials) and saved with the count.
- Printed labels read well; handwriting much less reliably, so the correction boxes matter.
- To do first: look at typical lids (printed or handwritten, what's written).

## 3. Look up the tank (after 2)
Tank ID → fish line name from the facility list, with a warning when it doesn't match.
The facility list must **not** be put in this repo (it's public): it would be copied onto the phone and read from there.

## 4. Results as a table (after 2)
Export a CSV, one row per dish (date, tank, line, count, corrected yes/no), to paste into a spreadsheet.

## Later, if needed
- **Live vs dead eggs:** count them separately. Needs better egg imaging first: in the current photos dead and live eggs can't be told apart reliably.
- **Bigger model:** only once results stop improving as more photos are added and the pretrained model (1b) is in.
- **Several dishes in one photo.**
