/* Larva Counter, web version (works on iPhone and Android browsers).
 * Same models, thresholds, ring and saved-file format as the Android app (app/src/main/java/...).
 * Everything runs in the browser on the phone; nothing is uploaded.
 */
"use strict";

const VERSION = "web-1.2";
const TARGET_LONG = 2212;   // photos are kept with this long side (as in training)
const MODEL_LONG = 1024;    // the model sees the photo at this long side
const KINDS = {
  eggs:   { label: "eggs",   model: "models/eggs.onnx",   thresh: 0.5 },
  larvae: { label: "larvae", model: "models/larvae.onnx", thresh: 0.35 },
};

const $ = (id) => document.getElementById(id);
const state = {
  kind: "eggs", photo: null /* canvas */, source: "", ring: null /* [cx,cy,r] px */,
  result: null, autoPoints: [], points: [], autoCount: 0, thresh: 0.5, runMs: 0,
  undo: [], added: 0, removed: 0, editBase: null, editInfo: null, savedCount: -1,
};

// ------------------------------------------------------------------ small helpers
let toastTimer = 0;
function toast(msg) {
  const t = $("toast"); t.textContent = msg; t.style.opacity = 1;
  clearTimeout(toastTimer); toastTimer = setTimeout(() => (t.style.opacity = 0), 2200);
}
function busy(on) { $("busy").classList.toggle("hidden", !on); }
const nextFrame = () => new Promise((r) => requestAnimationFrame(() => setTimeout(r, 0)));
const pad2 = (n) => String(n).padStart(2, "0");
function isoTime(d = new Date()) {
  const o = -d.getTimezoneOffset(), sign = o >= 0 ? "+" : "-", a = Math.abs(o);
  return `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}T${pad2(d.getHours())}:${pad2(d.getMinutes())}:${pad2(d.getSeconds())}${sign}${pad2(Math.floor(a / 60))}${pad2(a % 60)}`;
}
const stamp = (d = new Date()) =>
  `${d.getFullYear()}${pad2(d.getMonth() + 1)}${pad2(d.getDate())}_${pad2(d.getHours())}${pad2(d.getMinutes())}${pad2(d.getSeconds())}`;
const r1 = (v) => Math.round(v * 10) / 10;
const ptsJson = (pts) => pts.map((p) => [r1(p[0]), r1(p[1])]);
function show(screen) {
  for (const s of ["mainScreen", "camScreen", "savedScreen"]) $(s).classList.toggle("hidden", s !== screen);
  if (screen === "mainScreen") dots.resize();
}

// ------------------------------------------------------------------ model
ort.env.wasm.wasmPaths = new URL("ort/", location.href).href;   // must be a full URL (it is used in import())
ort.env.wasm.numThreads = 1;   // GitHub Pages can't enable threads; one is plenty for this model
const sessions = {};
async function getSession(kind) {
  if (!sessions[kind]) sessions[kind] = ort.InferenceSession.create(KINDS[kind].model, { executionProviders: ["wasm"] });
  return sessions[kind];
}

/** Same steps as Detector.kt: long side 1024, RGB 0..1, pad right/bottom to a multiple of 8 by repeating the edge. */
async function runModel(kind, photo) {
  const s = MODEL_LONG / Math.max(photo.width, photo.height);
  const w = Math.round(photo.width * s), h = Math.round(photo.height * s);
  const c = document.createElement("canvas"); c.width = w; c.height = h;
  const g = c.getContext("2d", { willReadFrequently: true });
  g.imageSmoothingEnabled = true; g.imageSmoothingQuality = "high";
  g.drawImage(photo, 0, 0, w, h);
  const px = g.getImageData(0, 0, w, h).data;
  const pw = Math.ceil(w / 8) * 8, ph = Math.ceil(h / 8) * 8, plane = pw * ph;
  const data = new Float32Array(3 * plane);
  for (let y = 0; y < ph; y++) {
    const sy = Math.min(y, h - 1);
    for (let x = 0; x < pw; x++) {
      const k = (sy * w + Math.min(x, w - 1)) * 4, i = y * pw + x;
      data[i] = px[k] / 255; data[plane + i] = px[k + 1] / 255; data[2 * plane + i] = px[k + 2] / 255;
    }
  }
  const sess = await getSession(kind);
  const out = await sess.run({ image: new ort.Tensor("float32", data, [1, 3, ph, pw]) });
  return { peaks: out.peaks.data, w, h, stride: pw, scale: s };
}

function pointsAbove(r, thresh) {
  const raw = [];
  for (let y = 0; y < r.h; y++) {
    const row = y * r.stride;
    for (let x = 0; x < r.w; x++) if (r.peaks[row + x] > thresh) raw.push([x, y]);
  }
  const out = [];  // flat-topped peaks can give two neighbouring maxima: merge within 3 px
  for (const p of raw) if (!out.some((q) => (q[0] - p[0]) ** 2 + (q[1] - p[1]) ** 2 < 9)) out.push(p);
  return out.map((p) => [p[0] / r.scale, p[1] / r.scale]);
}

// ------------------------------------------------------------------ dot view (photo + rings, tap/pinch/pan)
const dots = (() => {
  const cv = $("dots"), g = cv.getContext("2d");
  let W = 0, H = 0, dpr = 1, zoom = 1, panX = 0, panY = 0;
  const base = () => Math.min(W / state.photo.width, H / state.photo.height);
  function layout() {
    const b = state.photo, s = base() * zoom, dw = b.width * s, dh = b.height * s;
    const mx = Math.max(0, (dw - W) / 2), my = Math.max(0, (dh - H) / 2);
    panX = Math.min(mx, Math.max(-mx, panX)); panY = Math.min(my, Math.max(-my, panY));
    return { s, ox: (W - dw) / 2 + panX, oy: (H - dh) / 2 + panY };
  }
  function draw() {
    g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
    const b = state.photo; if (!b) return;
    const { s, ox, oy } = layout();
    g.imageSmoothingQuality = "high";
    g.drawImage(b, ox, oy, b.width * s, b.height * s);
    if (state.ring) {
      g.save(); g.setLineDash([8, 6]); g.lineWidth = 1.5; g.strokeStyle = "rgba(255,255,255,0.6)";
      g.beginPath(); g.arc(ox + state.ring[0] * s, oy + state.ring[1] * s, state.ring[2] * s, 0, 2 * Math.PI); g.stroke(); g.restore();
    }
    const r = Math.max(5, (9 * s * b.width) / 1660);
    g.lineWidth = 2.2;
    state.points.forEach((p, i) => {
      g.strokeStyle = i < state.autoCount ? "#ff00ff" : "#00c8ff";
      g.beginPath(); g.arc(ox + p[0] * s, oy + p[1] * s, r, 0, 2 * Math.PI); g.stroke();
    });
  }
  function resize() {
    const rc = cv.getBoundingClientRect(); dpr = window.devicePixelRatio || 1;
    W = rc.width; H = rc.height; cv.width = Math.round(W * dpr); cv.height = Math.round(H * dpr); draw();
  }
  function reset() { zoom = 1; panX = 0; panY = 0; draw(); }

  function tap(x, y) {
    const b = state.photo; if (!b) return;
    const { s, ox, oy } = layout();
    const px = (x - ox) / s, py = (y - oy) / s;
    if (px < 0 || py < 0 || px >= b.width || py >= b.height) return;
    const tol = 18 / s; let best = -1, bestD = tol * tol;
    state.points.forEach((p, i) => { const d = (p[0] - px) ** 2 + (p[1] - py) ** 2; if (d < bestD) { bestD = d; best = i; } });
    if (best >= 0) {
      const p = state.points.splice(best, 1)[0], wasAuto = best < state.autoCount;
      if (wasAuto) state.autoCount--;
      state.undo.push({ type: "removed", p, index: best, wasAuto }); state.removed++;
    } else {
      const p = [px, py]; state.points.push(p); state.undo.push({ type: "added", p }); state.added++;
    }
    draw(); updateCount();
  }

  // pointer gestures: 1 finger = tap or pan, 2 fingers = pinch zoom, double-tap = reset zoom
  const ptrs = new Map(); let start = null, moved = false, pinch = null, lastTap = null, tapTimer = 0;
  cv.addEventListener("pointerdown", (e) => {
    cv.setPointerCapture(e.pointerId); ptrs.set(e.pointerId, { x: e.offsetX, y: e.offsetY });
    if (ptrs.size === 1) { start = { x: e.offsetX, y: e.offsetY, t: performance.now(), px: panX, py: panY }; moved = false; }
    if (ptrs.size === 2) {
      const [a, b] = [...ptrs.values()];
      pinch = { d: Math.hypot(a.x - b.x, a.y - b.y), zoom, panX, panY, fx: (a.x + b.x) / 2, fy: (a.y + b.y) / 2 }; moved = true;
    }
  });
  cv.addEventListener("pointermove", (e) => {
    if (!ptrs.has(e.pointerId) || !state.photo) return;
    ptrs.set(e.pointerId, { x: e.offsetX, y: e.offsetY });
    if (ptrs.size >= 2 && pinch) {
      const [a, b] = [...ptrs.values()];
      const nz = Math.min(8, Math.max(1, pinch.zoom * Math.hypot(a.x - b.x, a.y - b.y) / pinch.d));
      const f = nz / pinch.zoom, cx = pinch.fx - W / 2, cy = pinch.fy - H / 2;
      const mx = (a.x + b.x) / 2 - pinch.fx, my = (a.y + b.y) / 2 - pinch.fy;
      zoom = nz; panX = cx - (cx - pinch.panX) * f + mx; panY = cy - (cy - pinch.panY) * f + my; draw();
    } else if (ptrs.size === 1 && start) {
      const dx = e.offsetX - start.x, dy = e.offsetY - start.y;
      if (moved || Math.hypot(dx, dy) > 8) { moved = true; panX = start.px + dx; panY = start.py + dy; draw(); }
    }
  });
  const up = (e) => {
    if (!ptrs.has(e.pointerId)) return;
    ptrs.delete(e.pointerId);
    if (ptrs.size < 2) pinch = null;
    if (ptrs.size === 1) { const [a] = [...ptrs.values()]; start = { x: a.x, y: a.y, t: performance.now(), px: panX, py: panY }; return; }
    if (ptrs.size > 0 || moved || !start || e.type === "pointercancel" || performance.now() - start.t > 500) return;
    const x = e.offsetX, y = e.offsetY, now = performance.now();
    if (lastTap && now - lastTap.t < 300 && Math.hypot(x - lastTap.x, y - lastTap.y) < 30) {
      clearTimeout(tapTimer); lastTap = null; reset(); return;   // double-tap: reset zoom
    }
    lastTap = { x, y, t: now };
    tapTimer = setTimeout(() => { lastTap = null; tap(x, y); }, 260);
  };
  cv.addEventListener("pointerup", up); cv.addEventListener("pointercancel", up);
  window.addEventListener("resize", resize);
  return { draw, resize, reset };
})();

// ------------------------------------------------------------------ main screen
function setThresh(t) { state.thresh = t; $("sens").value = Math.round((0.85 - t) * 100); }

function updateCount() {
  $("count").textContent = state.photo ? String(state.points.length) : "–";
  const edits = state.added + state.removed > 0 ? ` · you +${state.added} −${state.removed}` : "";
  let s;
  if (!state.photo) s = state.savedCount < 0 ? "" : `${state.savedCount} saved on this phone`;
  else if (state.editBase) s = `Editing saved count · model ${state.autoPoints.length}${edits}`;
  else s = `Model ${state.autoPoints.length} in ${state.runMs} ms${edits}`;
  $("status").textContent = s;
}

function showResult() {
  const r = state.result; if (!r) return;
  const c = state.ring;
  state.autoPoints = pointsAbove(r, state.thresh).filter((p) => !c || (p[0] - c[0]) ** 2 + (p[1] - c[1]) ** 2 <= (c[2] * 1.05) ** 2);
  state.points = state.autoPoints.map((p) => p.slice());
  state.autoCount = state.autoPoints.length;
  state.undo = []; state.added = 0; state.removed = 0;
  dots.draw(); updateCount();
}

async function detect(apply = true) {
  const photo = state.photo, kind = state.kind; if (!photo) return;
  busy(true);
  if (!sessions[kind]) $("status").textContent = "Loading model…";
  await nextFrame();
  try {
    const t0 = performance.now();
    const r = await runModel(kind, photo);
    const ms = Math.round(performance.now() - t0);
    if (photo === state.photo && kind === state.kind) {
      state.result = r; state.runMs = ms;
      if (apply) showResult(); else updateCount();
    }
  } catch (e) { toast("Counting failed: " + e.message); console.error(e); }
  busy(false);
}

/** Show a new photo (canvas) and count it. ringFrac = [cx/W, cy/H, r/W] from the camera screen, or null. */
function usePhoto(canvas, source, ringFrac) {
  state.editBase = null; state.editInfo = null;
  state.photo = canvas; state.source = source; state.result = null;
  state.ring = ringFrac ? [ringFrac[0] * canvas.width, ringFrac[1] * canvas.height, ringFrac[2] * canvas.width] : null;
  state.points = []; state.autoPoints = []; state.autoCount = 0;
  $("hint").classList.add("hidden");
  dots.reset(); detect();
}

function undoLast() {
  const e = state.undo.pop(); if (!e) return;
  if (e.type === "added") { const i = state.points.indexOf(e.p); if (i >= 0) state.points.splice(i, 1); state.added--; }
  else { state.points.splice(Math.min(e.index, state.points.length), 0, e.p); if (e.wasAuto) state.autoCount++; state.removed--; }
  dots.draw(); updateCount();
}

function clearPhoto() {
  Object.assign(state, { photo: null, result: null, autoPoints: [], points: [], autoCount: 0, ring: null,
    undo: [], added: 0, removed: 0, editBase: null, editInfo: null });
  $("hint").classList.remove("hidden"); dots.draw(); refreshSavedCount();
}

// ------------------------------------------------------------------ storage (IndexedDB: photo blob + JSON per count)
let dbp = null;
function db() {
  if (!dbp) dbp = new Promise((res, rej) => {
    const q = indexedDB.open("larva-counter", 1);
    q.onupgradeneeded = () => q.result.createObjectStore("counts", { keyPath: "base" });
    q.onsuccess = () => res(q.result); q.onerror = () => rej(q.error);
  });
  return dbp;
}
async function tx(mode, fn) {
  const d = await db();
  return new Promise((res, rej) => {
    const t = d.transaction("counts", mode), st = t.objectStore("counts"); let out;
    const q = fn(st); if (q) q.onsuccess = () => (out = q.result);
    t.oncomplete = () => res(out); t.onerror = () => rej(t.error); t.onabort = () => rej(t.error);
  });
}
const putCount = (rec) => tx("readwrite", (st) => st.put(rec));
const getCount = (base) => tx("readonly", (st) => st.get(base));
const allCounts = async () => ((await tx("readonly", (st) => st.getAll())) || []).sort((a, b) => (a.base < b.base ? 1 : -1));
async function refreshSavedCount() {
  try { state.savedCount = await tx("readonly", (st) => st.count()); } catch { state.savedCount = -1; }
  updateCount();
}
const toJpeg = (canvas) => new Promise((res) => canvas.toBlob(res, "image/jpeg", 0.92));

async function save() {
  const b = state.photo; if (!b) return toast("Take a photo first");
  const now = isoTime(), old = state.editInfo, k = KINDS[state.kind];
  const info = old ? JSON.parse(JSON.stringify(old)) : {};
  info.type = k.label;
  if (old) info.edited = now; else info.time = now;
  info.app_version = VERSION; info.platform = "web";
  info.model = k.model.split("/").pop(); info.threshold = state.thresh;
  if (!old) info.source = state.source;
  info.width = b.width; info.height = b.height;
  info.auto_count = state.autoPoints.length; info.count = state.points.length;
  info.added = state.added; info.removed = state.removed;
  if (state.ring) info.ring = [r1(state.ring[0]), r1(state.ring[1]), r1(state.ring[2])];
  if (!old) info.split = Math.random() < 0.1 ? "test" : "train";   // ~1 in 10 kept aside to test the next model fairly
  info.points = ptsJson(state.points); info.auto_points = ptsJson(state.autoPoints);
  busy(true);
  try {
    let rec;
    if (state.editBase) { rec = await getCount(state.editBase); }
    else { const base = `${stamp()}_${k.label}`; rec = { base, jpg: await toJpeg(b) }; }
    info.image = rec.base + ".jpg"; rec.info = info;
    await putCount(rec);
    toast(`${state.editBase ? "Updated" : "Saved"}: ${state.points.length} ${k.label}`);
    clearPhoto();
  } catch (e) { toast("Save failed: " + e.message); console.error(e); }
  busy(false);
}

async function loadSaved(base) {
  busy(true);
  try {
    const rec = await getCount(base), info = rec.info;
    const canvas = await blobToCanvas(rec.jpg);
    state.editBase = base; state.editInfo = info;
    state.photo = canvas; state.source = info.source || ""; state.result = null; state.runMs = 0;
    state.ring = info.ring ? info.ring.slice() : null;
    state.kind = info.type === "larvae" ? "larvae" : "eggs";
    document.querySelector(`input[name=kind][value=${state.kind}]`).checked = true;
    setThresh(info.threshold ?? KINDS[state.kind].thresh);
    state.autoPoints = (info.auto_points || []).map((p) => p.slice());
    state.points = (info.points || []).map((p) => p.slice());
    state.added = info.added || 0; state.removed = info.removed || 0;
    state.autoCount = Math.max(0, Math.min(state.points.length, state.points.length - state.added));
    state.undo = [];
    $("hint").classList.add("hidden");
    show("mainScreen"); dots.reset(); updateCount();
    detect(false);   // quietly, so the slider still works
  } catch (e) { toast("Couldn't open saved count: " + e.message); console.error(e); }
  busy(false);
}

// ------------------------------------------------------------------ photos in
function loadImage(src) {
  return new Promise((res, rej) => { const im = new Image(); im.onload = () => res(im); im.onerror = () => rej(new Error("not an image")); im.src = src; });
}
/** Draw an image (browsers turn it upright from EXIF) into a canvas with long side at most 2212. */
function toCanvas(im, sx = 0, sy = 0, sw = im.naturalWidth || im.videoWidth || im.width, sh = im.naturalHeight || im.videoHeight || im.height) {
  const s = Math.min(1, TARGET_LONG / Math.max(sw, sh));
  const c = document.createElement("canvas"); c.width = Math.round(sw * s); c.height = Math.round(sh * s);
  const g = c.getContext("2d"); g.imageSmoothingQuality = "high";
  g.drawImage(im, sx, sy, sw, sh, 0, 0, c.width, c.height);
  return c;
}
async function blobToCanvas(blob) {
  const url = URL.createObjectURL(blob);
  try { return toCanvas(await loadImage(url)); } finally { URL.revokeObjectURL(url); }
}

$("fileInput").addEventListener("change", async (e) => {
  const f = e.target.files[0]; e.target.value = ""; if (!f) return;
  busy(true);
  try { usePhoto(await blobToCanvas(f), "gallery", null); }
  catch (err) { busy(false); toast("Couldn't open photo: " + err.message); }
});

// ------------------------------------------------------------------ camera screen with the dish ring
let stream = null;
const ringFrac = (W, H) => [0.5, 0.5, (0.46 * Math.min(W, H)) / W];
function drawRing() {
  const cv = $("ringCanvas"), rc = cv.getBoundingClientRect(), dpr = window.devicePixelRatio || 1;
  cv.width = Math.round(rc.width * dpr); cv.height = Math.round(rc.height * dpr);
  const g = cv.getContext("2d"); g.setTransform(dpr, 0, 0, dpr, 0, 0);
  const W = rc.width, H = rc.height, r = 0.46 * Math.min(W, H);
  g.fillStyle = "rgba(0,0,0,0.55)"; g.beginPath(); g.rect(0, 0, W, H); g.arc(W / 2, H / 2, r, 0, 2 * Math.PI, true); g.fill();
  g.strokeStyle = "#fff"; g.lineWidth = 3; g.beginPath(); g.arc(W / 2, H / 2, r, 0, 2 * Math.PI); g.stroke();
}
async function openCamera() {
  if (!navigator.mediaDevices?.getUserMedia) return toast("No camera access in this browser. Use Gallery instead.");
  show("camScreen"); drawRing();
  try {
    stream = await navigator.mediaDevices.getUserMedia({ audio: false,
      video: { facingMode: { ideal: "environment" }, width: { ideal: 3840 }, height: { ideal: 2160 } } });
    const v = $("video"); v.srcObject = stream; await v.play();
  } catch (e) { closeCamera(); toast("Camera not available: " + e.message); }
}
function closeCamera() {
  if (stream) stream.getTracks().forEach((t) => t.stop());
  stream = null; $("video").srcObject = null; show("mainScreen");
}
function shoot() {
  const v = $("video"); if (!v.videoWidth) return;
  // the photo is exactly what the screen showed (video is object-fit: cover), so the ring maps 1:1
  const box = $("camBox").getBoundingClientRect(), W = box.width, H = box.height;
  const c = Math.max(W / v.videoWidth, H / v.videoHeight), sw = W / c, sh = H / c;
  const canvas = toCanvas(v, (v.videoWidth - sw) / 2, (v.videoHeight - sh) / 2, sw, sh);
  const ring = ringFrac(W, H);
  closeCamera(); usePhoto(canvas, "camera", ring);
}

// ------------------------------------------------------------------ saved list
let thumbUrls = [];
async function openSaved() {
  const list = $("savedList"); list.innerHTML = "";
  thumbUrls.forEach(URL.revokeObjectURL); thumbUrls = [];
  const recs = await allCounts();
  $("savedTitle").textContent = recs.length ? `Saved counts (${recs.length}). Tap one to open and fix it.` : "Nothing saved yet";
  for (const rec of recs) {
    const o = rec.info, row = document.createElement("div"); row.className = "row";
    const img = document.createElement("img"); const u = URL.createObjectURL(rec.jpg); thumbUrls.push(u); img.src = u;
    let when = rec.base;
    try { const d = new Date(o.time.replace(/([+-]\d\d)(\d\d)$/, "$1:$2")); when = d.toLocaleString([], { day: "numeric", month: "short", hour: "2-digit", minute: "2-digit" }); } catch {}
    const type = (o.type || "").replace(/^./, (c) => c.toUpperCase());
    const txt = document.createElement("div");
    txt.innerHTML = `<div class="t1"></div><div class="t2"></div>`;
    txt.children[0].textContent = `${when}   ${type} ${o.count}`;
    txt.children[1].textContent = `model ${o.auto_count} · you +${o.added} −${o.removed}${o.edited ? " · edited" : ""}`;
    row.append(img, txt); row.onclick = () => loadSaved(rec.base);
    list.append(row);
  }
  show("savedScreen");
}

// ------------------------------------------------------------------ export (zip of all saves, via the share sheet)
const CRC = (() => { const t = new Uint32Array(256); for (let n = 0; n < 256; n++) { let c = n; for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1; t[n] = c >>> 0; } return t; })();
function crc32(b) { let c = 0xffffffff; for (let i = 0; i < b.length; i++) c = CRC[(c ^ b[i]) & 0xff] ^ (c >>> 8); return (c ^ 0xffffffff) >>> 0; }
/** Minimal zip writer (stored, no compression: the photos are already JPEG). */
function makeZip(files) {
  const enc = new TextEncoder(), parts = [], central = []; let off = 0;
  for (const f of files) {
    const name = enc.encode(f.name), crc = crc32(f.data), n = f.data.length;
    const h = new DataView(new ArrayBuffer(30));
    h.setUint32(0, 0x04034b50, true); h.setUint16(4, 20, true); h.setUint32(14, crc, true);
    h.setUint32(18, n, true); h.setUint32(22, n, true); h.setUint16(26, name.length, true);
    parts.push(new Uint8Array(h.buffer), name, f.data);
    const c = new DataView(new ArrayBuffer(46));
    c.setUint32(0, 0x02014b50, true); c.setUint16(4, 20, true); c.setUint16(6, 20, true); c.setUint32(16, crc, true);
    c.setUint32(20, n, true); c.setUint32(24, n, true); c.setUint16(28, name.length, true); c.setUint32(42, off, true);
    central.push(new Uint8Array(c.buffer), name);
    off += 30 + name.length + n;
  }
  const csize = central.reduce((a, p) => a + p.length, 0), e = new DataView(new ArrayBuffer(22));
  e.setUint32(0, 0x06054b50, true); e.setUint16(8, files.length, true); e.setUint16(10, files.length, true);
  e.setUint32(12, csize, true); e.setUint32(16, off, true);
  return new Blob([...parts, ...central, new Uint8Array(e.buffer)], { type: "application/zip" });
}
async function exportAll() {
  busy(true);
  try {
    const recs = await allCounts();
    if (!recs.length) { busy(false); return toast("Nothing saved yet"); }
    const files = [], enc = new TextEncoder();
    for (const r of recs.reverse()) {
      files.push({ name: r.base + ".jpg", data: new Uint8Array(await r.jpg.arrayBuffer()) });
      files.push({ name: r.base + ".json", data: enc.encode(JSON.stringify(r.info, null, 1)) });
    }
    const d = new Date(), name = `larva_counter_${stamp(d).slice(0, 13)}.zip`;
    const file = new File([makeZip(files)], name, { type: "application/zip" });
    busy(false);
    if (navigator.canShare?.({ files: [file] })) {
      try { await navigator.share({ files: [file], title: name }); } catch (e) { if (e.name !== "AbortError") throw e; }
    } else {
      const a = document.createElement("a"); a.href = URL.createObjectURL(file); a.download = name; a.click();
      setTimeout(() => URL.revokeObjectURL(a.href), 10000);
    }
  } catch (e) { busy(false); toast("Export failed: " + e.message); console.error(e); }
}

// ------------------------------------------------------------------ wiring
document.querySelectorAll("input[name=kind]").forEach((r) => r.addEventListener("change", () => {
  state.kind = r.value; setThresh(KINDS[state.kind].thresh);
  if (state.photo) detect();
}));
$("sens").addEventListener("input", () => { state.thresh = 0.85 - $("sens").value / 100; showResult(); });
$("sens").addEventListener("change", () => { if (state.added + state.removed > 0) toast("Sensitivity changed: your taps were cleared"); });
$("btnPhoto").onclick = openCamera;
$("btnGallery").onclick = () => $("fileInput").click();
$("btnUndo").onclick = undoLast;
$("btnSave").onclick = save;
$("btnSaved").onclick = openSaved;
$("btnExport").onclick = exportAll;
$("camCancel").onclick = closeCamera;
$("shutter").onclick = shoot;
$("savedBack").onclick = () => show("mainScreen");
window.addEventListener("resize", () => { if (!$("camScreen").classList.contains("hidden")) drawRing(); });

(function init() {
  setThresh(KINDS.eggs.thresh);
  const ios = /iPhone|iPad|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
  const standalone = navigator.standalone || matchMedia("(display-mode: standalone)").matches;
  if (ios && !standalone) $("hint").textContent += "\n\niPhone: tap Share, then “Add to Home Screen” to install it. It then works offline and keeps your saved counts safer.";
  navigator.storage?.persist?.();
  if ("serviceWorker" in navigator && (location.protocol === "https:" || location.hostname === "localhost")) navigator.serviceWorker.register("sw.js");
  dots.resize(); refreshSavedCount();
  getSession("eggs").catch((e) => toast("Model failed to load: " + e.message));   // warm up
  window.LC = { state, usePhoto, loadImage, toCanvas, runModel, pointsAbove };   // for testing from the console
})();
