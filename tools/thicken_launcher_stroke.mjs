#!/usr/bin/env node
/**
 * Thickens the MakeOut monogram stroke without moving or resizing the artwork.
 *
 * The launcher mark is raster art (see tools/generate_brand_assets.py): there is
 * no vector path to re-stroke, and redrawing the monogram is explicitly out of
 * scope. So the stroke is thickened on the ink's own alpha mask:
 *
 *   1. decode the master PNG and find the ink bounding box;
 *   2. grow the mask by `radius` px on every side (a max filter, which rounds
 *      the stroke endings the way a round line cap does);
 *   3. paint the grown pixels with the nearest original ink colour, so the
 *      black-to-magenta gradient continues instead of being flattened;
 *   4. resample the result back to the exact original bounding box, so the
 *      outer dimensions, position and alignment are pixel-identical;
 *   5. write the master PNG.
 *
 * Net effect: the stroke gains ~radius*2 px of weight at master scale while the
 * artwork footprint does not change. All densities are then re-derived from the
 * master by tools/scale_launcher_icons.ps1, which keeps their existing size.
 *
 * Usage:
 *   node tools/thicken_launcher_stroke.mjs --measure
 *   node tools/thicken_launcher_stroke.mjs --radius 2 [--write]
 */
import fs from "node:fs";
import path from "node:path";
import zlib from "node:zlib";

// ---------------------------------------------------------------------------
// PNG
// ---------------------------------------------------------------------------

const SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a]);

let crcTable = null;
function crc32(buf) {
  if (!crcTable) {
    crcTable = new Int32Array(256);
    for (let n = 0; n < 256; n++) {
      let c = n;
      for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
      crcTable[n] = c;
    }
  }
  let c = -1;
  for (let i = 0; i < buf.length; i++) c = crcTable[(c ^ buf[i]) & 0xff] ^ (c >>> 8);
  return (c ^ -1) >>> 0;
}

function decodePng(file) {
  const buf = fs.readFileSync(file);
  if (!buf.subarray(0, 8).equals(SIGNATURE)) throw new Error(`${file} is not a PNG`);
  let pos = 8;
  let width = 0;
  let height = 0;
  let bitDepth = 0;
  let colorType = 0;
  const idat = [];
  while (pos < buf.length) {
    const length = buf.readUInt32BE(pos);
    const type = buf.toString("ascii", pos + 4, pos + 8);
    const data = buf.subarray(pos + 8, pos + 8 + length);
    if (type === "IHDR") {
      width = data.readUInt32BE(0);
      height = data.readUInt32BE(4);
      bitDepth = data[8];
      colorType = data[9];
      if (data[12] !== 0) throw new Error("interlaced PNG is not supported");
    } else if (type === "IDAT") {
      idat.push(data);
    } else if (type === "IEND") {
      break;
    }
    pos += 12 + length;
  }
  if (bitDepth !== 8) throw new Error(`unsupported bit depth ${bitDepth}`);
  const channels = colorType === 6 ? 4 : colorType === 2 ? 3 : 0;
  if (!channels) throw new Error(`unsupported colour type ${colorType}`);

  const raw = zlib.inflateSync(Buffer.concat(idat));
  const stride = width * channels;
  const out = Buffer.alloc(width * height * 4);
  const prior = Buffer.alloc(stride);
  const line = Buffer.alloc(stride);

  for (let y = 0; y < height; y++) {
    const filter = raw[y * (stride + 1)];
    raw.copy(line, 0, y * (stride + 1) + 1, y * (stride + 1) + 1 + stride);
    for (let i = 0; i < stride; i++) {
      const a = i >= channels ? line[i - channels] : 0;
      const b = prior[i];
      const c = i >= channels ? prior[i - channels] : 0;
      let value = line[i];
      switch (filter) {
        case 0: break;
        case 1: value += a; break;
        case 2: value += b; break;
        case 3: value += (a + b) >> 1; break;
        case 4: {
          const p = a + b - c;
          const pa = Math.abs(p - a);
          const pb = Math.abs(p - b);
          const pc = Math.abs(p - c);
          value += pa <= pb && pa <= pc ? a : pb <= pc ? b : c;
          break;
        }
        default: throw new Error(`unknown filter ${filter}`);
      }
      line[i] = value & 0xff;
    }
    line.copy(prior);
    for (let x = 0; x < width; x++) {
      const s = x * channels;
      const d = (y * width + x) * 4;
      out[d] = line[s];
      out[d + 1] = line[s + 1];
      out[d + 2] = line[s + 2];
      out[d + 3] = channels === 4 ? line[s + 3] : 255;
    }
  }
  return { width, height, pixels: out };
}

function encodePng(width, height, pixels) {
  const stride = width * 4;
  const raw = Buffer.alloc((stride + 1) * height);
  for (let y = 0; y < height; y++) {
    raw[y * (stride + 1)] = 0;
    pixels.copy(raw, y * (stride + 1) + 1, y * stride, y * stride + stride);
  }
  const chunk = (type, data) => {
    const head = Buffer.alloc(8);
    head.writeUInt32BE(data.length, 0);
    head.write(type, 4, "ascii");
    const crc = Buffer.alloc(4);
    crc.writeUInt32BE(crc32(Buffer.concat([head.subarray(4, 8), data])), 0);
    return Buffer.concat([head, data, crc]);
  };
  const ihdr = Buffer.alloc(13);
  ihdr.writeUInt32BE(width, 0);
  ihdr.writeUInt32BE(height, 4);
  ihdr[8] = 8;
  ihdr[9] = 6;
  return Buffer.concat([
    SIGNATURE,
    chunk("IHDR", ihdr),
    chunk("IDAT", zlib.deflateSync(raw, { level: 9 })),
    chunk("IEND", Buffer.alloc(0)),
  ]);
}

// ---------------------------------------------------------------------------
// Artwork analysis
// ---------------------------------------------------------------------------

const INK_ALPHA = 8;

function inkBox({ width, height, pixels }) {
  let minX = width, minY = height, maxX = -1, maxY = -1;
  for (let y = 0; y < height; y++) {
    for (let x = 0; x < width; x++) {
      if (pixels[(y * width + x) * 4 + 3] > INK_ALPHA) {
        if (x < minX) minX = x;
        if (x > maxX) maxX = x;
        if (y < minY) minY = y;
        if (y > maxY) maxY = y;
      }
    }
  }
  if (maxX < 0) throw new Error("no ink found");
  return { x: minX, y: minY, w: maxX - minX + 1, h: maxY - minY + 1 };
}

/** Median length of ink runs crossing each scanline: a stroke-weight proxy. */
function strokeProfile({ width, pixels }, box) {
  const runs = [];
  let inkSum = 0;
  for (let y = box.y; y < box.y + box.h; y++) {
    let run = 0;
    for (let x = box.x; x < box.x + box.w; x++) {
      const a = pixels[(y * width + x) * 4 + 3];
      inkSum += a;
      if (a > 128) run++;
      else if (run > 0) { runs.push(run); run = 0; }
    }
    if (run > 0) runs.push(run);
  }
  runs.sort((a, b) => a - b);
  const median = runs.length ? runs[Math.floor(runs.length / 2)] : 0;
  const coverage = inkSum / 255 / (box.w * box.h);
  return { medianRun: median, runs: runs.length, coverage: +coverage.toFixed(4) };
}

/** Enclosed transparent regions inside the bbox — the artwork's internal gaps. */
function gapCount({ width, pixels }, box) {
  const w = box.w + 2;
  const h = box.h + 2;
  const seen = new Uint8Array(w * h);
  const open = (x, y) => pixels[((box.y + y - 1) * width + (box.x + x - 1)) * 4 + 3] <= INK_ALPHA;
  const stack = [[0, 0]];
  seen[0] = 1;
  while (stack.length) {
    const [x, y] = stack.pop();
    for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
      const nx = x + dx;
      const ny = y + dy;
      if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
      if (seen[ny * w + nx]) continue;
      if (!open(nx, ny)) continue;
      seen[ny * w + nx] = 1;
      stack.push([nx, ny]);
    }
  }
  let gaps = 0;
  for (let y = 0; y < h; y++) {
    for (let x = 0; x < w; x++) {
      if (seen[y * w + x] || !open(x, y)) continue;
      gaps++;
      const fill = [[x, y]];
      seen[y * w + x] = 1;
      while (fill.length) {
        const [cx, cy] = fill.pop();
        for (const [dx, dy] of [[1, 0], [-1, 0], [0, 1], [0, -1]]) {
          const nx = cx + dx;
          const ny = cy + dy;
          if (nx < 0 || ny < 0 || nx >= w || ny >= h) continue;
          if (seen[ny * w + nx] || !open(nx, ny)) continue;
          seen[ny * w + nx] = 1;
          fill.push([nx, ny]);
        }
      }
    }
  }
  return gaps;
}

// ---------------------------------------------------------------------------
// Thickening
// ---------------------------------------------------------------------------

function cropToBox(image, box) {
  const out = Buffer.alloc(box.w * box.h * 4);
  for (let y = 0; y < box.h; y++) {
    image.pixels.copy(
      out,
      y * box.w * 4,
      ((box.y + y) * image.width + box.x) * 4,
      ((box.y + y) * image.width + box.x + box.w) * 4,
    );
  }
  return { width: box.w, height: box.h, pixels: out };
}

/**
 * Max-filter the alpha channel and paint the new pixels with the colour of the
 * strongest ink pixel in the neighbourhood. Doing both passes on (alpha, index)
 * pairs keeps the gradient intact: growth copies real artwork colours instead of
 * inventing a flat one.
 */
function dilate(image, radius) {
  const { width, height, pixels } = image;
  const srcIndex = new Int32Array(width * height);
  const srcAlpha = new Uint8Array(width * height);
  for (let i = 0; i < width * height; i++) {
    srcIndex[i] = i;
    srcAlpha[i] = pixels[i * 4 + 3];
  }

  const pass = (inputIndex, inputAlpha, horizontal) => {
    const outIndex = new Int32Array(width * height);
    const outAlpha = new Uint8Array(width * height);
    const span = horizontal ? width : height;
    const lineCount = horizontal ? height : width;
    for (let l = 0; l < lineCount; l++) {
      for (let s = 0; s < span; s++) {
        const base = horizontal ? l * width + s : s * width + l;
        const step = horizontal ? 1 : width;
        let best = inputAlpha[base];
        let bestIndex = inputIndex[base];
        for (let d = -radius; d <= radius; d++) {
          const p = s + d;
          if (p < 0 || p >= span) continue;
          const idx = base + d * step;
          if (inputAlpha[idx] > best) {
            best = inputAlpha[idx];
            bestIndex = inputIndex[idx];
          }
        }
        outIndex[base] = bestIndex;
        outAlpha[base] = best;
      }
    }
    return { outIndex, outAlpha };
  };

  const horiz = pass(srcIndex, srcAlpha, true);
  const vert = pass(horiz.outIndex, horiz.outAlpha, false);

  const out = Buffer.alloc(width * height * 4);
  for (let i = 0; i < width * height; i++) {
    const from = vert.outIndex[i] * 4;
    out[i * 4] = pixels[from];
    out[i * 4 + 1] = pixels[from + 1];
    out[i * 4 + 2] = pixels[from + 2];
    out[i * 4 + 3] = vert.outAlpha[i];
  }
  return { width, height, pixels: out };
}

/** Premultiplied triangle resample — one uniform scale, so nothing stretches. */
function resample(image, targetW, targetH) {
  const { width, height, pixels } = image;
  const premul = new Float32Array(width * height * 4);
  for (let i = 0; i < width * height; i++) {
    const a = pixels[i * 4 + 3] / 255;
    premul[i * 4] = pixels[i * 4] * a;
    premul[i * 4 + 1] = pixels[i * 4 + 1] * a;
    premul[i * 4 + 2] = pixels[i * 4 + 2] * a;
    premul[i * 4 + 3] = a;
  }
  const scaleX = width / targetW;
  const scaleY = height / targetH;
  const supportX = Math.max(1, scaleX);
  const supportY = Math.max(1, scaleY);
  const out = Buffer.alloc(targetW * targetH * 4);

  for (let y = 0; y < targetH; y++) {
    const cy = (y + 0.5) * scaleY - 0.5;
    const y0 = Math.max(0, Math.ceil(cy - supportY));
    const y1 = Math.min(height - 1, Math.floor(cy + supportY));
    for (let x = 0; x < targetW; x++) {
      const cx = (x + 0.5) * scaleX - 0.5;
      const x0 = Math.max(0, Math.ceil(cx - supportX));
      const x1 = Math.min(width - 1, Math.floor(cx + supportX));
      let r = 0, g = 0, b = 0, a = 0, weight = 0;
      for (let sy = y0; sy <= y1; sy++) {
        const wy = 1 - Math.abs(sy - cy) / (supportY + 1);
        if (wy <= 0) continue;
        for (let sx = x0; sx <= x1; sx++) {
          const wx = 1 - Math.abs(sx - cx) / (supportX + 1);
          if (wx <= 0) continue;
          const w = wx * wy;
          const s = (sy * width + sx) * 4;
          r += premul[s] * w;
          g += premul[s + 1] * w;
          b += premul[s + 2] * w;
          a += premul[s + 3] * w;
          weight += w;
        }
      }
      const d = (y * targetW + x) * 4;
      const alpha = weight ? a / weight : 0;
      if (alpha > 0.0001) {
        out[d] = Math.max(0, Math.min(255, Math.round((r / weight) / alpha)));
        out[d + 1] = Math.max(0, Math.min(255, Math.round((g / weight) / alpha)));
        out[d + 2] = Math.max(0, Math.min(255, Math.round((b / weight) / alpha)));
      }
      out[d + 3] = Math.max(0, Math.min(255, Math.round(alpha * 255)));
    }
  }
  return { width: targetW, height: targetH, pixels: out };
}

/**
 * Thickens one PNG in place, keeping the canvas, the ink bounding box and the
 * artwork position identical.
 */
function thicken(file, radius, write) {
  const image = decodePng(file);
  const box = inkBox(image);
  const before = { ...box, ...strokeProfile(image, box), gaps: gapCount(image, box) };

  const grown = dilate(cropToBox(image, box), radius);
  const shrunk = resample(grown, box.w, box.h);

  // Paste back at the original origin: the footprint cannot drift.
  const out = Buffer.alloc(image.width * image.height * 4);
  for (let y = 0; y < box.h; y++) {
    shrunk.pixels.copy(
      out,
      ((box.y + y) * image.width + box.x) * 4,
      y * box.w * 4,
      (y + 1) * box.w * 4,
    );
  }
  const result = { width: image.width, height: image.height, pixels: out };

  const afterBox = inkBox(result);
  const after = { ...afterBox, ...strokeProfile(result, afterBox), gaps: gapCount(result, afterBox) };

  if (write) fs.writeFileSync(file, encodePng(image.width, image.height, out));

  const dp = (px) => +((px * 108) / image.width).toFixed(2);
  console.log(`${path.basename(file)}  canvas=${image.width}`);
  console.log(
    `  bbox before ${before.w}x${before.h}px at (${before.x},${before.y})  ` +
      `after ${after.w}x${after.h}px at (${after.x},${after.y})  unchanged=${before.w === after.w && before.h === after.h && before.x === after.x && before.y === after.y}`,
  );
  console.log(
    `  stroke run before ${before.medianRun}px (${dp(before.medianRun)}dp) -> after ${after.medianRun}px (${dp(after.medianRun)}dp)  delta=${after.medianRun - before.medianRun}px`,
  );
  console.log(
    `  ink coverage before ${before.coverage} -> after ${after.coverage}  internal gaps ${before.gaps} -> ${after.gaps}`,
  );
  return { before, after };
}

// ---------------------------------------------------------------------------

const args = process.argv.slice(2);
const write = args.includes("--write");
const radiusArg = args.indexOf("--radius");
const radius = radiusArg >= 0 ? Number(args[radiusArg + 1]) : 2;
const master = "app/src/main/res/mipmap-xxxhdpi";

if (radius <= 0) {
  for (const name of ["ic_launcher_foreground", "ic_launcher_monochrome"]) {
    const image = decodePng(path.join(master, `${name}.png`));
    const box = inkBox(image);
    console.log(name, { ...box, ...strokeProfile(image, box), gaps: gapCount(image, box) });
  }
} else {
  for (const name of ["ic_launcher_foreground", "ic_launcher_monochrome"]) {
    thicken(path.join(master, `${name}.png`), radius, write);
  }
}
