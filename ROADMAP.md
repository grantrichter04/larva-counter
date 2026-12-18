# Roadmap

Ideas in rough order. Nothing here is promised; it changes as the app gets used.

## 1. Use it and retrain (now)
Count real dishes and **Save** them, then export and retrain the models on the corrected counts.
About 1 in 10 saves is kept back as a test set, so each new model is checked on photos it never trained on.
Goal: fewer taps needed per dish with each version.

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
- **Bigger model:** only once results stop improving as more photos are added.
- **Several dishes in one photo.**
