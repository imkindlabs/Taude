// SPDX-License-Identifier: AGPL-3.0-only
// Copyright 2026-present the Taude contributors. See /studio/LICENSE.AGPL-3.0

// The bat, Taude's mascot, with his good side (halo) and his evil one (horns). He is a puppet: body, head, ears, halo,
// feet and each wing with shoulder, elbow and three fingers move on their own, and each follows the one it hangs on with
// a delay. 24 pictures a second on whole blocks only, so he is sharp at every size. No pictures, no dependencies.
//
// In here x runs from his middle and y up from the floor. What comes out (`blocks`) counts from the top left.
// The desktop draws him while he moves (components/bat.tsx); the phone app plays what android/mascot/frames.mts recorded.

const W = 96,
  H = 64,
  FLOOR = 6,
  FPS = 24,
  { round, sin, cos, abs, max, min, floor, PI } = Math;
const BODY = 1,
  SHADE = 2,
  INK = 3,
  MOUTH = 4,
  WHITE = 5,
  METAL = 6,
  METAL_LIGHT = 7,
  DOT = 8,
  LINE = 9,
  SPARK = 10,
  EVIL = 16;
const PAL = {
  dark: {
    bg: "#17151A",
    good: ["", "#FFF4EA", "#D3BDAF", "#17151A", "#F0A597", "#FFFFFF", "#5A5563", "#8D8798", "#5A5563", "#3B3742", "#FFD9A8"],
    evil: ["", "#FF1420", "#A90D18", "#17151A", "#FF7D6B", "#FFF4EA", "#5A5563", "#8D8798", "#6B0F18", "#3B3742", "#FF7D6B"],
  },
  light: {
    bg: "#F6F1EC",
    good: ["", "#2B2730", "#635C6C", "#F6F1EC", "#D9796A", "#FFFFFF", "#8C8694", "#B9B3C0", "#B9B3C0", "#D5CED9", "#D9796A"],
    evil: ["", "#F01220", "#A90D18", "#17151A", "#FF8D7D", "#FFFFFF", "#8C8694", "#B9B3C0", "#F3B7B4", "#D5CED9", "#F01220"],
  },
};
const EASE = {
  l: (x) => x,
  s: (x) => x * x * (3 - 2 * x),
  o: (x) => 1 - (1 - x) ** 3,
  i: (x) => x ** 3,
  b: (x) => 1 + 2.7 * (x - 1) ** 3 + 1.7 * (x - 1) ** 2,
  h: () => 0,
};
const keys = (t, ...f) => {
  if (t <= f[0][0]) return f[0][1];
  for (let i = 1; i < f.length; i++)
    if (t < f[i][0]) {
      const [a, u] = f[i - 1],
        [b, v, e] = f[i];
      return u + (v - u) * EASE[e || "s"]((t - a) / (b - a));
    }
  return f[f.length - 1][1];
};
const during = (t, ...r) => {
  for (let i = 0; i < r.length; i += 2) if (t >= r[i] && t < r[i + 1]) return true;
  return false;
};
const wave = (t, p, o = 0) => sin((t / p + o) * 2 * PI),
  mix = (a, b, u) => a + (b - a) * u,
  clamp = (v, a, b) => max(a, min(b, v)),
  rad = (d) => (d * PI) / 180;

class Picture {
  constructor(w, h, ox, oy) {
    this.w = w;
    this.h = h;
    this.ox = ox;
    this.oy = oy;
    this.d = new Uint8Array(w * h);
  }
  set(x, y, c) {
    x = round(x) + this.ox;
    y = round(y) + this.oy;
    if (x >= 0 && y >= 0 && x < this.w && y < this.h) this.d[y * this.w + x] = c;
  }
  get(x, y) {
    x += this.ox;
    y += this.oy;
    return x >= 0 && y >= 0 && x < this.w && y < this.h ? this.d[y * this.w + x] : 0;
  }
  rect(x, y, w, h, c) {
    x = round(x);
    y = round(y);
    for (let j = 0; j < h; j++) for (let i = 0; i < w; i++) this.set(x + i, y + j, c);
  }
  rows(x, y, list, c) {
    list.forEach(([a, w], j) => this.rect(x + a, y + j, w, 1, c));
  }
  poly(p, c, s = 1, ax = 0) {
    // s = -1 mirrors around ax, pixel for pixel
    let y0 = Infinity,
      y1 = -Infinity;
    for (const [, y] of p) {
      y0 = min(y0, y);
      y1 = max(y1, y);
    }
    for (let y = floor(y0); y <= y1; y++) {
      const m = y + 0.5,
        xs = [];
      for (let i = 0; i < p.length; i++) {
        const [xa, ya] = p[i],
          [xb, yb] = p[(i + 1) % p.length];
        if (ya <= m !== yb <= m) xs.push([xa + ((m - ya) / (yb - ya)) * (xb - xa), yb > ya ? 1 : -1]);
      }
      xs.sort((a, b) => a[0] - b[0]);
      for (let i = 0, w = 0; i < xs.length - 1; i++) {
        w += xs[i][1];
        if (w) for (let x = Math.ceil(xs[i][0] - 0.5); x + 0.5 < xs[i + 1][0]; x++) this.set(ax + (s > 0 ? x : -1 - x), y, c);
      }
    }
  }
  line(x0, y0, x1, y1, t, c, s = 1, ax = 0) {
    const n = max(1, Math.ceil(max(abs(x1 - x0), abs(y1 - y0)) * 1.5));
    for (let i = 0; i <= n; i++) {
      const x = round(mix(x0, x1, i / n) - t / 2),
        y = round(mix(y0, y1, i / n) - t / 2);
      for (let a = 0; a < t; a++) for (let b = 0; b < t; b++) this.set(ax + (s > 0 ? x + a : -1 - x - a), y + b, c);
    }
  }
}

// ---- wings
const folded = { o: 0 };
/** A held wing: how high the arm points, how wide the fingers are. */
const held = (a, spread = 1, o = 1, bend = 12, lag = 0) => ({ o, a1: a, a2: a - bend + lag * 0.4, a3: a - bend - 14 + lag, spread });
/** One beat: wide and hard on the way down, folded and quick on the way up. */
function beat(ph, top = 68, low = -40, o = 1) {
  ph = ((ph % 1) + 1) % 1;
  const down = ph < 0.46,
    u = EASE.s(down ? ph / 0.46 : (ph - 0.46) / 0.54),
    z = sin(PI * u),
    a = down ? mix(top, low, u) : mix(low, top, u),
    fold = down ? 0 : z,
    lag = down ? 34 * z : -26 * z;
  return { o, a1: a, a2: a - 10 - 52 * fold + lag * 0.5, a3: a - 22 - 72 * fold + lag, spread: 1 - 0.5 * fold };
}
const lift = (ph) => {
  ph = ((ph % 1) + 1) % 1;
  return ph < 0.46 ? mix(-1, 1, EASE.s(ph / 0.46)) : mix(1, -1, EASE.s((ph - 0.46) / 0.54));
};
function wing(P, w, s, x, y, e, c) {
  const k = 0.45 + 0.55 * w.o,
    a1 = mix(-70, w.a1, EASE.o(w.o)),
    a2 = mix(-80, w.a2, EASE.o(w.o)),
    a3 = mix(-86, w.a3, EASE.o(w.o)),
    at = ([px, py], a, l) => [px + cos(rad(a)) * l, py + sin(rad(a)) * l];
  const sh = [4, y + 9],
    el = at(sh, a1, 7 * k),
    wr = at(el, a2, 8 * k),
    f = w.spread,
    t1 = at(wr, a3, 10 * k),
    t2 = at(wr, a3 - 48 * f, 11 * k),
    t3 = at(wr, a3 - 96 * f, 10 * k),
    hip = [4, y + 3],
    dip = e ? 0.36 : 0.2,
    part = (a, b, u) => [mix(a[0], b[0], u), mix(a[1], b[1], u)],
    scoop = (a, b) => {
      const m = [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2];
      return [mix(m[0], wr[0], dip), mix(m[1], wr[1], dip)];
    };
  P.poly([sh, el, wr, t1, scoop(t1, t2), t2, scoop(t2, t3), t3, scoop(t3, hip), hip], SHADE + c, s, x);
  P.line(...wr, ...part(wr, t2, e ? 1 : 0.7), 1, BODY + c, s, x);
  P.line(...wr, ...part(wr, t3, e ? 1 : 0.7), 1, BODY + c, s, x);
  P.line(...sh, ...el, 2, BODY + c, s, x);
  P.line(...el, ...wr, 2, BODY + c, s, x);
  P.line(...wr, ...t1, 2, BODY + c, s, x);
  if (e) {
    const cl = at(wr, a2 + 70, 3);
    P.line(...wr, ...cl, 1, BODY + c, s, x);
  }
}
/** A wing used as an arm: a bent limb with a small hand, skin hanging below it. */
function arm(P, x0, y0, x1, y1, bow, c, skin, out) {
  const mx = out ?? (x0 + x1) / 2,
    my = (y0 + y1) / 2 + bow;
  if (skin)
    P.poly(
      [
        [x0, y0],
        [mx, my],
        [x1, y1],
        [mix(x0, x1, 0.45), min(y0, y1) + (bow > 0 ? 1 : -4)],
        [x0, y0 - 6],
      ],
      SHADE + c,
    );
  let px = x0,
    py = y0;
  for (let i = 1; i <= 8; i++) {
    const u = i / 8,
      qx = mix(mix(x0, mx, u), mix(mx, x1, u), u),
      qy = mix(mix(y0, my, u), mix(my, y1, u), u);
    P.line(px, py, qx, qy, 2, BODY + c);
    px = qx;
    py = qy;
  }
  P.rows(
    round(x1) - 2,
    round(y1) - 1,
    [
      [0, 4],
      [0, 5],
      [0, 4],
    ],
    BODY + c,
  );
}

// ---- face
function eye(P, x, y, kind, inner, c, far = 0) {
  // x: left edge, y: lower edge of a 4 by 4 eye; inner: which side the nose is on; far: turned away, so narrower
  const d = INK + c;
  if (far) {
    const Q = new Picture(8, 12, 0, 4);
    eye(Q, 1, 0, kind, inner, c);
    for (let j = -4; j < 8; j++)
      for (let i = 0; i < 4; i++) {
        const v = Q.get(1 + i, j),
          k = far > 0 ? i : i;
        if (v && (far > 0 ? i > 0 : i < 3)) P.set(x + k, y + j, v);
      }
    return;
  }
  if (kind === "shut") return P.rect(x, y + 1, 4, 1, d);
  if (kind === "happy") {
    P.rect(x, y + 1, 1, 1, d);
    P.rect(x + 1, y + 2, 2, 1, d);
    P.rect(x + 3, y + 1, 1, 1, d);
    return;
  }
  if (kind === "tight") {
    P.rect(x + (inner > 0 ? 0 : 2), y + 2, 2, 1, d);
    P.rect(x + (inner > 0 ? 2 : 0), y + 1, 2, 1, d);
    return;
  }
  if (kind === "slit") return P.rect(x, y, 4, 2, d);
  if (kind === "wide") return P.rect(x, y - 1, 4, 6, d);
  P.rect(x, y, 4, 4, d);
  if (kind === "mad") {
    P.rect(x + (inner > 0 ? 2 : 0), y + 3, 2, 1, BODY + c);
    P.rect(inner > 0 ? x + 3 : x, y + 2, 1, 1, BODY + c);
  }
  if (kind === "sad") {
    P.rect(x + (inner > 0 ? 0 : 2), y + 3, 2, 1, BODY + c);
    P.rect(inner > 0 ? x : x + 3, y + 2, 1, 1, BODY + c);
  }
}
function mouth(P, x, y, kind, e, c) {
  const d = INK + c,
    w = WHITE + c;
  if (kind === "smile") {
    P.rect(x - 2, y + 1, 1, 1, d);
    P.rect(x - 1, y, 2, 1, d);
    P.rect(x + 1, y + 1, 1, 1, d);
  }
  if (kind === "pout") {
    P.rect(x - 2, y, 1, 1, d);
    P.rect(x - 1, y + 1, 2, 1, d);
    P.rect(x + 1, y, 1, 1, d);
  }
  if (kind === "o") P.rect(x - 1, y, 2, 2, d);
  if (kind === "open") {
    P.rect(x - 3, y, 6, 2, d);
    P.rect(x - 2, y - 1, 4, 1, d);
    P.rect(x - 1, y - 1, 2, 1, MOUTH + c);
  }
  if (kind === "yawn") {
    P.rect(x - 3, y - 2, 6, 4, d);
    P.rect(x - 2, y - 2, 4, 1, MOUTH + c);
  }
  if (kind === "grin") {
    P.rect(x - 4, y, 8, 2, d);
    P.rect(x - 5, y + 1, 1, 1, d);
    P.rect(x + 4, y + 1, 1, 1, d);
  }
  if (kind === "fang") {
    P.rect(x - 3, y + 1, 6, 1, d);
    P.rect(x - 2, y, 1, 1, w);
    P.rect(x + 1, y, 1, 1, w);
    return;
  }
  if (e && kind !== "none" && kind !== "o") {
    P.rect(x - 3, kind === "yawn" || kind === "open" || kind === "grin" ? y : y - 1, 1, 2, w);
    P.rect(x + 2, kind === "yawn" || kind === "open" || kind === "grin" ? y : y - 1, 1, 2, w);
  }
}

// ---- the whole animal, feet on y = 0, into its own picture
function animal(p, e, side) {
  const P = new Picture(W, 92, W / 2, 22),
    c = side ? EVIL : 0,
    sq = p.sq,
    hs = round(sq / 2),
    bs = round(sq) - hs,
    x = 0;
  const wide = max(7, 8 - round(sq / 3)),
    top = 10 + hs,
    head = 9 + bs + round(p.hy),
    at = (y) => round(p.bend * y),
    hx = round(p.hx + p.bend * 12),
    k = p.tilt + p.bend * 6;
  const R = (x, y, w, h, c) => {
    for (let j = 0; j < h; j++) P.rect(x + at(y + j), y + j, w, 1, c);
  };
  [-1, 1].forEach((s, i) => {
    const w = p.wing[i];
    if (w.o > 0.12) wing(P, w, s, x + at(9), bs * 0.5, e, c);
  });
  if (p.arm && p.arm.far)
    arm(P, 4, 8 + bs, p.arm.far[0], p.arm.far[1], p.arm.far[2] || 3, c, 0),
      P.d.forEach((v, i) => {
        if (v === BODY + c) P.d[i] = SHADE + c;
      });
  [-1, 1].forEach((s, i) => P.rect((s < 0 ? -4 : 1) + round(p.fx), round(p.fy) + (p.foot ? p.foot[i] : 0), 3, 4, SHADE + c)); // feet
  R(-5, 2, 10, 8 + bs, BODY + c);
  R(-4, 1, 8, 1, BODY + c); // body
  [-1, 1].forEach((s, i) => {
    const o = p.wing[i].o;
    if (o > 0.12 || p.hide || (p.arm && p.arm.near && s > 0)) return;
    const X = (a, w) => (s < 0 ? -a - w : a);
    R(X(4, 5), 2, 5, 7 + bs, SHADE + c);
    R(X(4, 3), 1, 3, 1, SHADE + c);
    R(X(7, 2), 3, 2, 7 + bs, BODY + c);
    R(X(5, 2), 8 + bs, 2, 2, BODY + c);
  });
  // the head is drawn upright beside, then set on with its tilt, so ears and face turn with it
  const Q = new Picture(48, 44, 24, 10),
    t = round(p.turn);
  Q.rect(-wide, 1, wide * 2, top - 1, BODY + c);
  Q.rect(1 - wide, 0, wide * 2 - 2, 1, BODY + c);
  Q.rect(1 - wide, top, wide * 2 - 2, 1, BODY + c);
  [-1, 1].forEach((s, i) => {
    const { a, d, z } = p.ear[i],
      g = top + 1;
    if (d > 0.5 && p.cloak > 16 && p.close === 1) return;
    const shape = e
        ? [
            [3, 5],
            [3, 5],
            [4, 5],
            [5, 4],
            [6, 3],
            [7, 2],
            [7, 2],
            [8, 1],
          ]
        : [
            [2, 6],
            [2, 6],
            [2, 6],
            [3, 5],
            [3, 4],
            [4, 3],
            [4, 2],
          ],
      n = max(2, round((shape.length + z) * (1 - 0.6 * d)));
    for (let j = 0; j < n; j++) {
      const [l, w] = shape[min(shape.length - 1, floor((j * shape.length) / n))],
        u = j / (shape.length - 1),
        dx = round(s * a * u * u * 1.2 + s * d * 5 * u),
        X = s < 0 ? -l - w : l;
      Q.rect(X + dx, g + j, w, 1, BODY + c);
      if (!e && w > 3 && j < n - 2) Q.rect((s < 0 ? -l - w + 2 : l + 2) + dx, g + j, w - 4 || 1, 1, MOUTH + c);
      if (e && j < 2) Q.rect((s < 0 ? -6 : 5) + dx, g + j, 1, 1, SHADE + c);
    }
  });
  // slid row by row, then column by column: that turns it without a hole
  const T = new Picture(48, 44, 24, 10);
  for (let j = 0; j < Q.h; j++)
    for (let i = 0; i < Q.w; i++) {
      const v = Q.d[j * Q.w + i];
      if (v) T.set(i - Q.ox + round((k * (j - Q.oy - 3)) / 6), j - Q.oy, v);
    }
  for (let j = 0; j < T.h; j++)
    for (let i = 0; i < T.w; i++) {
      const v = T.d[j * T.w + i];
      if (v) P.set(i - T.ox + hx, head + j - T.oy - round((k * (i - T.ox + 0.5)) / 9), v);
    }
  // the face keeps its straight edges and only moves along
  const set = (x, y, w) => {
    const m = x + w / 2,
      X = m + round((k * (y + 2 - 3)) / 6);
    return [X - w / 2 + hx, head + y - round((k * X) / 9)];
  };
  const ey = top - 5 + round(p.lookY),
    far = abs(k) > 0.6 ? 1 : 2,
    ex = clamp(round((p.turn + p.lookX) * 0.6), -far, far);
  const nar = max(0, 8 - wide);
  eye(P, ...set(-6 + ex + nar, ey, 4), p.eye[0], 1, c, ex < -1 ? 1 : 0);
  eye(P, ...set(2 + ex - nar, ey, 4), p.eye[1], -1, c, ex > 1 ? -1 : 0);
  if (p.blush) {
    P.rect(...set(-8 + ex, ey - 2, 2), 2, 1, MOUTH + c);
    P.rect(...set(6 + ex, ey - 2, 2), 2, 1, MOUTH + c);
  }
  mouth(P, ...set(ex, ey - (p.mouth === "grin" || p.mouth === "open" ? 4 : 3), 0), e && p.mouth === "none" ? "fang" : p.mouth, e, c);
  // halo
  if (!e && p.halo) {
    const { x: ax, y: ay, t: ht } = p.halo,
      y = head + top + 9 + round(ay),
      X = hx + round(ax + k * 2.6),
      put = (dx, dy, w) => {
        for (let i = 0; i < w; i++) P.set(X + dx + i, y + dy - round(((k + ht) * (dx + i + 0.5)) / 7), BODY + c);
      };
    put(-5, 3, 10);
    put(-7, 2, 3);
    put(4, 2, 3);
    put(-7, 1, 3);
    put(4, 1, 3);
    put(-5, 0, 10);
  }
  if (p.arm)
    for (const n of ["near", "other"])
      if (p.arm[n])
        arm(P, p.arm[n][3] ?? (n === "near" ? 5 : -5), 8 + bs, p.arm[n][0], p.arm[n][1], p.arm[n][2] || 3, c, p.way === "up", p.arm[n][4]);
  // the cloak: both wings closed in front of him
  if (p.cloak > 0) {
    const h = round(p.cloak),
      cw = max(9, wide),
      n = round(cw * p.close),
      m = round(p.seam),
      col = (a, b, up) => {
        if (b <= a) return;
        R(a, 2, b - a, h - 2 + up, SHADE + c);
        for (let i = a; i < b; i++) if ((i + 40) % 6 > 0) P.set(i + at(1), 1, SHADE + c);
        R(a, h + up - 1, b - a, 1, BODY + c);
        if (a === -cw) P.set(a + at(h + up - 1), h + up - 1, 0);
        if (b === cw) P.set(b - 1 + at(h + up - 1), h + up - 1, 0);
      };
    if (p.close < 1) {
      col(-cw, n - cw, 0);
      col(cw - n, cw, 0);
      R(n - cw - 1, 2, 1, h - 2, BODY + c);
      R(cw - n, 2, 1, h - 2, BODY + c);
    } else {
      col(-cw, m, 1);
      col(m, cw, 0);
      R(m - 1, 1, 1, h, BODY + c);
    }
  }
  return P;
}

// ---- scenes. Each says where the parts want to be; the followers (ears, halo, feet) are worked out from that.
const REST = () => ({
  x: 0,
  y: 0,
  sq: 0,
  hx: 0,
  hy: 0,
  tilt: 0,
  turn: 0,
  lookX: 0,
  lookY: 0,
  eye: ["open", "open"],
  mouth: "none",
  ear: [
    [0, 0],
    [0, 0],
  ],
  wing: [folded, folded],
  cloak: 0,
  close: 1,
  seam: 0,
  haloUp: 0,
  haloTilt: 0,
  swing: 0,
  bend: 0,
  way: "up",
  fx: [],
});
const both = (v) => [v, v],
  lids = (t, base, ...r) => both(during(t, ...r) ? "shut" : base);
const SCENES = {
  idle: [
    6,
    (t, e) => {
      const p = REST(),
        open = keys(t, [3.75, 0], [4, 1, "b"], [4.95, 1], [5.12, 0, "i"]),
        up = keys(t, [3.45, 0], [3.7, -3, "s"], [3.95, 3, "o"], [4.9, 2], [5.1, -2, "i"], [5.35, 0.6], [5.6, 0]);
      p.sq = up + (during(t, 3.45, 5.5) ? 0 : 0.9 * wave(t, 1.5));
      p.turn = keys(t, [0.9, 0], [1.02, -2, "o"], [1.9, -2], [2.06, 2, "o"], [2.95, 2], [3.1, 0, "o"]);
      p.lookX = keys(t, [0.84, 0], [0.92, -1, "o"], [1.85, -1], [1.95, 1, "o"], [2.9, 1], [3.02, 0]);
      p.tilt = keys(t, [1.95, 0], [2.15, 1, "o"], [2.9, 1], [3.1, 0], [4, 0], [4.3, e ? 0 : -1], [4.8, e ? 0 : -1], [5, 0]);
      p.ear = [
        [during(t, 1.35, 1.45, 1.52, 1.6) ? 3 : 0, 0],
        [during(t, 2.2, 2.3, 2.36, 2.44) ? 3 : 0, 0],
      ];
      p.eye = lids(t, e ? "mad" : "open", 0.88, 1, 1.95, 2.06, 3.2, 3.3, 3.38, 3.46);
      if (during(t, 3.95, 4.9)) {
        p.eye = both(e ? "mad" : "tight");
        p.mouth = e ? "grin" : "yawn";
      }
      if (open > 0) {
        const shake = during(t, 4.45, 4.85) ? 9 * wave(t, 0.125) : 0;
        p.wing = both(held(keys(t, [3.75, -20], [4.05, 48, "o"], [4.8, 40]) + shake, 1, clamp(open, 0, 1), 14, keys(t, [3.75, -50], [4.2, 0, "o"])));
      }
      return p;
    },
  ],
  work: [
    5,
    (t, e) => {
      const p = REST(),
        fast = during(t, 2.7, 4.05),
        busy = t < 1.75 || fast,
        rate = fast ? 12 : 8,
        k = floor(t * rate),
        up = (t * rate) % 1 < 0.5,
        spot = (i) => [8, 14, 10, 16, 7, 13, 11, 15][i & 7];
      p.x = -14;
      p.turn = 2;
      p.lookY = -1;
      p.lookX = 1;
      const lean = keys(t, [1.75, 0], [2, 3, "o"], [2.35, 3], [2.5, -1, "o"], [2.75, 1], [4, 1], [4.25, -2, "o"], [4.4, 2, "i"], [4.75, 0]);
      p.bend = lean * 0.1;
      p.hx = lean * 0.3;
      p.sq = busy
        ? (k % 2 ? -0.8 : 0) - (fast ? 1 : 0)
        : keys(t, [1.75, 0], [2, -1], [2.35, -1], [2.5, 1, "o"], [2.7, -1], [4.05, -1], [4.3, 2, "o"], [4.42, -3, "i"], [4.7, 1], [4.95, 0]);
      p.eye = during(t, 2, 2.35) ? both("slit") : lids(t, e ? "mad" : "open", 0.8, 0.92, 2.4, 2.5);
      if (during(t, 4.45, 4.95)) p.eye = both(e ? "mad" : "happy");
      p.mouth = during(t, 4.45, 4.95) ? (e ? "grin" : "smile") : during(t, 2.45, 2.7) ? "o" : "none";
      p.blush = during(t, 4.45, 4.95) && !e;
      p.ear = [
        [0, 0],
        [during(t, 2.05, 2.35) ? 2 : 0, 0],
      ];
      const hit = (n, r) => {
        const h = k % 2 === n;
        return [spot(k + n) + 14 - 9, h && !up ? 3 : fast ? 8 : 6, 4, r];
      };
      let near = busy ? hit(0) : [10, 4, 4],
        far = busy ? hit(1) : [16, 4, 4];
      if (during(t, 4.05, 4.42))
        near = [keys(t, [4.05, 12], [4.25, 15, "o"], [4.3, 15], [4.4, 19, "i"]), keys(t, [4.05, 5], [4.25, 27, "o"], [4.32, 28], [4.4, 3, "i"]), 2];
      if (during(t, 4.42, 5)) near = [keys(t, [4.42, 19], [4.9, 12]), keys(t, [4.42, 3], [4.9, 6]), 4];
      p.arm = { near, far };
      p.wing = [folded, folded];
      p.armSide = 1;
      p.lap = [keys(t, [4.4, 0], [4.5, e ? 4 : 2, "o"], [4.62, 0, "i"], [4.68, 1], [4.74, 0]) + (fast && !up ? (e ? 1 : 0) : 0), busy ? k : 0];
      if (busy && !up) p.fx.push(["pop", spot(k + (k % 2 ? 1 : 0)) - 6 + (k % 3), 5 + (k % 2), (((t * rate) % 1) - 0.5) * 2]);
      if (during(t, 4.4, 4.9)) p.fx.push(["burst", 6, 6, (t - 4.4) / 0.5, 7, 15, "up"]);
      return p;
    },
  ],
  think: [
    6,
    (t, e) => {
      const p = REST();
      p.way = "hang";
      p.swing = 7 * wave(t, 3);
      p.cloak = 11;
      p.hide = 1;
      p.lookX = keys(t, [0, 1], [0.7, 1], [0.85, -2, "o"], [2.2, -2], [2.35, 2, "o"], [3.6, 2], [3.75, -1, "o"], [5.6, -1], [5.75, 1]);
      p.lookY = during(t, 3.75, 5.6) ? 1 : 0;
      p.turn = p.lookX * 0.6;
      p.eye = lids(t, e ? "mad" : "open", 0.78, 0.9, 2.28, 2.4, 3.66, 3.8, 5.62, 5.76);
      if (during(t, 4.1, 5.4)) p.eye = ["slit", e ? "mad" : "open"];
      p.ear = [
        [during(t, 1.4, 1.5, 1.56, 1.64) ? 3 : 0, 0],
        [during(t, 4.6, 4.7) ? 3 : 0, 0],
      ];
      p.sq = 0.7 * wave(t, 3, 0.3);
      if (during(t, 2.9, 5.5)) {
        const u = keys(t, [2.9, 0], [3.15, 1, "o"], [5.2, 1], [5.45, 0, "i"]),
          tap = during(t, 3.3, 5.1) && wave(t, 0.42) > 0.2 ? 1 : 0;
        p.arm = { near: [mix(8, 11 - tap, u), mix(5, 21, u), 2, 8, mix(9, 17, u)] };
      }
      p.fx.push(["dots", 0, 0, t]);
      return p;
    },
  ],
  done: [
    4.6,
    (t, e) => {
      const p = REST(),
        air = during(t, 0.42, 2.95),
        glide = during(t, 1.75, 2.95),
        g = clamp((t - 1.75) / 1.2, 0, 1);
      p.y = keys(t, [0.42, 0], [0.78, 15, "o"], [0.95, 13], [1.2, 21, "o"], [1.5, 22], [1.75, 21], [2.95, 0, "l"]);
      p.x = glide ? 7 * sin(g * 2.5 * PI) * (1 - g * 0.5) : 0;
      p.tilt = glide ? 2 * cos(g * 2.5 * PI) * (1 - g * 0.6) : 0;
      p.sq = keys(
        t,
        [0, 0],
        [0.3, -4, "s"],
        [0.4, -4],
        [0.48, 5, "o"],
        [0.8, 1],
        [1.2, 2],
        [1.4, -1],
        [1.72, -2],
        [1.8, 2, "o"],
        [2.4, 0],
        [2.93, 1],
        [3.03, -5, "o"],
        [3.25, 2],
        [3.45, 0],
      );
      if (t < 0.42) p.wing = both(held(keys(t, [0, -40], [0.3, 62, "o"]), 0.8, keys(t, [0, 0], [0.14, 0], [0.34, 1, "o"]), 16, -20));
      else if (t < 1.24) p.wing = both(beat((t - 0.42) / 0.41, 72, -48));
      else if (!glide) p.wing = both(folded);
      else {
        const r = 10 * wave(t, 0.3);
        p.wing = [held(38 + 14 * cos(g * 2.5 * PI) + r * 0.3, 1, 1, 6, 20), held(38 - 14 * cos(g * 2.5 * PI) + r * 0.3, 1, 1, 6, 20)];
      }
      if (during(t, 1.24, 1.75)) {
        p.cloak = 19;
        p.hide = 1;
        const u = (t - 1.24) / 0.51;
        p.seam = round(8 * cos(u * 6 * PI));
        p.pleat = 1;
      }
      if (t >= 2.95) p.wing = both(held(20, 0.7, keys(t, [2.95, 1], [3.12, 0, "i"])));
      p.eye =
        during(t, 0.5, 1.24) || during(t, 1.75, 4.3)
          ? both(e ? (during(t, 1.75, 4.3) ? "mad" : "slit") : "happy")
          : both(e ? "mad" : during(t, 0.1, 0.42) ? "tight" : "open");
      p.mouth = during(t, 0.45, 1.24, 1.75, 3) ? (e ? "grin" : "open") : during(t, 3, 4.3) ? (e ? "grin" : "smile") : "none";
      p.blush = during(t, 1.75, 4.3) && !e;
      if (during(t, 3.5, 4.35)) {
        p.wing = both(folded);
        p.hide = 1;
        p.arm = { near: [9, 5, 2, 5], other: [-9, 5, 2, -5] };
        p.tilt = 1.2 * wave(t, 0.42);
        p.sq = abs(wave(t, 0.42)) * -1;
      }
      if (during(t, 0.42, 0.8)) p.fx.push(["dust", 0, 0, (t - 0.42) / 0.38]);
      if (during(t, 1.75, 2.35)) p.fx.push(["burst", 0, 34, (t - 1.75) / 0.6, 12, 26, 0]);
      if (during(t, 2.95, 3.3)) p.fx.push(["dust", p.x, 0, (t - 2.95) / 0.35]);
      p.air = air;
      return p;
    },
  ],
  oops: [
    4.6,
    (t, e) => {
      const p = REST(),
        hid = during(t, 0.42, 3.95),
        shiver = during(t, 0.7, 1.75) ? (floor(t * 24) % 4 < 2 ? 1 : 0) : 0;
      p.y = keys(t, [0.06, 0], [0.2, 6, "o"], [0.36, 0, "i"]);
      p.sq = keys(
        t,
        [0, 0],
        [0.06, -2],
        [0.16, 4, "o"],
        [0.36, 2],
        [0.46, -5, "o"],
        [1.8, -5],
        [2.05, -2, "o"],
        [2.75, -2],
        [3.1, 1],
        [3.5, -3],
        [4, -2],
        [4.3, 0],
      );
      p.x = shiver;
      if (during(t, 0.06, 0.3)) p.wing = both(held(keys(t, [0.06, 10], [0.2, 62, "o"]), 1, 1, -10, 25));
      else if (during(t, 0.3, 0.42)) {
        p.cloak = 18;
        p.close = (t - 0.3) / 0.12;
        p.wing = both(folded);
      }
      if (hid) {
        p.hide = 1;
        p.cloak = keys(t, [0.42, 21], [1.85, 21], [2.05, 11.5, "o"], [2.75, 11.5], [3.1, 8], [3.95, 8]) + (during(t, 2.4, 2.46) ? 1 : 0);
      }
      p.turn = p.lookX = keys(t, [2.1, 0], [2.2, -2, "o"], [2.5, -2], [2.6, 2, "o"], [2.9, 2], [3, 0, "o"]);
      p.eye = t < 0.42 ? both("wide") : lids(t, during(t, 3, 4.1) ? "sad" : "open", 0.42, 1.95, 2.52, 2.6, 2.94, 3.04, 3.4, 3.62);
      p.mouth = t < 0.42 ? "o" : during(t, 3.05, 4.1) ? "pout" : "none";
      if (e && during(t, 2, 3)) p.eye = both("open");
      const d = keys(t, [0.42, 0], [0.56, 0.9, "o"], [1.8, 0.9], [2.05, 0.35, "o"], [2.9, 0.35], [3.1, 1, "o"], [4.05, 1], [4.2, 0, "b"]);
      p.ear = [
        [during(t, 2.2, 2.5) ? 1 : 0, d],
        [during(t, 2.6, 2.9) ? 1 : 0, d],
      ];
      p.haloUp = keys(t, [0.06, 0], [0.22, 7, "o"], [0.5, -1, "i"], [3, -1], [3.2, -3], [4.05, -3], [4.3, 0, "b"]);
      p.haloTilt = keys(t, [3, 0], [3.2, 2.4, "o"], [4.05, 2.4], [4.3, 0, "b"]);
      if (during(t, 0, 0.3)) p.fx.push(["shock", 0, 34, t / 0.3]);
      if (during(t, 3.5, 4)) p.fx.push(["puff", 6, 12, (t - 3.5) / 0.5]);
      return p;
    },
  ],
  sleep: [
    4,
    (t, e) => {
      const p = REST();
      p.way = "hang";
      p.hide = 1;
      p.cloak = 13;
      p.sq = 1.2 * wave(t, 2);
      p.swing = 0.8 * wave(t, 2, 0.2);
      p.eye = both("shut");
      p.mouth = wave(t, 2) > 0 ? "o" : "none";
      p.fx.push(["zz", 0, 0, t]);
      return p;
    },
  ],
  nap: [
    7,
    (t, e) => {
      const p = REST();
      if (t < 3.45) {
        p.way = "hang";
        p.cloak = keys(t, [2.55, 13], [2.7, 11]);
        p.hide = 1;
        p.sq = 1.2 * wave(t, 2);
        p.swing = keys(t, [0, 0], [1.9, 0], [2.05, 5, "o"], [2.3, -3], [2.5, 1], [2.7, 0]) + 0.8 * wave(t, 2, 0.2);
        p.eye = both("shut");
        p.mouth = t < 1.9 && wave(t, 2) > 0 ? "o" : "none";
        p.foot = [0, during(t, 1.9, 3.45) ? 3 : 0];
        p.ear = both([0, 0]);
        if (t > 2.45) p.eye = ["open", "shut"];
        if (t > 2.62) p.eye = lids(t, "open", 2.72, 2.8);
        if (t > 2.9) {
          p.eye = both("wide");
          p.lookY = 1;
          p.mouth = "o";
          p.foot = [during(t, 3.1, 9) ? 3 : 0, 3];
        }
        if (t > 3.1) p.y = 1 + (t - 3.1) * 2;
        if (t < 2) p.fx.push(["zz", 0, 0, t]);
        return p;
      }
      const f = t - 3.45;
      p.y = keys(t, [3.45, 18], [3.58, 15], [3.85, 3, "i"], [3.95, 3], [4.4, 11, "o"], [5, 8], [5.35, 0, "i"]);
      p.x = keys(t, [3.95, 0], [4.3, 5], [4.75, -4], [5.2, 0]);
      p.air = t < 5.35;
      p.way = f < 0.1 ? "hang2" : f < 0.22 ? "side" : "up";
      if (f < 0.22) {
        p.wing = both(held(60, 0.5, 0.8));
        p.eye = both("wide");
        p.mouth = "o";
        return p;
      }
      if (t < 5.3) {
        const r = t < 4.35 ? 0.19 : 0.36,
          from = t < 4.35 ? 3.67 : 4.35;
        p.wing = both(beat((t - from) / r, 74, -46));
        if (t >= 4.35) p.y += 2 * lift((t - from) / r);
      } else p.wing = both(held(24, 0.7, keys(t, [5.3, 1], [5.45, 0, "i"])));
      p.eye = t < 4.4 ? both("wide") : t < 5.3 ? both("tight") : lids(t, e ? "mad" : "open", 5.62, 5.72, 6.02, 6.12);
      p.mouth = t < 4.4 ? "open" : t < 5.3 ? "pout" : during(t, 6.35, 6.9) ? (e ? "grin" : "smile") : "none";
      p.sq = keys(t, [3.7, 3], [4, -1], [4.4, 1], [5.3, 1], [5.42, -5, "o"], [5.62, 1.5], [5.8, 0]);
      p.turn = p.lookX = keys(t, [5.64, 0], [5.74, -2, "o"], [6.02, -2], [6.12, 2, "o"], [6.35, 2], [6.45, 0, "o"]);
      p.tilt = keys(t, [3.95, 0], [4.3, 1.5], [4.75, -1.5], [5.2, 0]);
      p.blush = during(t, 6.35, 6.9) && !e;
      if (during(t, 5.35, 5.7)) p.fx.push(["dust", 0, 0, (t - 5.35) / 0.35]);
      return p;
    },
  ],
  fly: [
    2.4,
    (t, e) => {
      const p = REST(),
        ph = t / 0.4;
      p.air = 1;
      p.wing = both(beat(ph));
      p.y = 11 + 2.6 * lift(ph + 0.04) + 1.5 * wave(t, 2.4);
      p.x = 5 * wave(t, 2.4, 0.1);
      p.tilt = 1.3 * wave(t, 2.4, 0.35);
      p.sq = -1.1 * lift(ph + 0.12);
      p.lookX = p.turn = round(1.6 * wave(t, 2.4, 0.3));
      p.eye = lids(t, e ? "mad" : "open", 1.1, 1.2);
      p.mouth = e ? "grin" : "smile";
      return p;
    },
  ],
  flip: [
    2,
    (t, e) => {
      const p = REST(),
        side = t < 1.02 ? e : 1 - e;
      p.sq = keys(t, [0, 0], [0.16, 2, "o"], [0.34, -3, "i"], [0.95, -6], [1.04, 6, "h"], [1.14, 5, "o"], [1.4, -2], [1.6, 1], [1.8, 0]);
      if (during(t, 0.08, 0.26)) p.wing = both(held(56, 1, keys(t, [0.08, 0], [0.2, 1, "o"]), 10, 10));
      if (during(t, 0.26, 1.02)) {
        p.hide = 1;
        p.cloak = keys(t, [0.26, 17], [0.36, 22, "o"], [0.95, 17]);
        p.close = keys(t, [0.26, 0.2], [0.34, 1]);
        const u = keys(t, [0.36, 0], [1.02, 1, "i"]);
        p.seam = round(8 * cos(u * 9 * PI));
        p.pleat = 1;
        p.x = during(t, 0.7, 1.02) ? (floor(t * 24) % 2 ? 1 : 0) : 0;
        p.flood = keys(t, [0.4, 0], [0.95, 1, "l"]);
      }
      if (during(t, 1.02, 1.62))
        p.wing = both(
          held(
            keys(t, [1.02, 20], [1.12, 66, "o"], [1.5, 40]) + (side ? 0 : 5 * wave(t, 0.16)),
            1,
            keys(t, [1.02, 0.8], [1.08, 1], [1.45, 1], [1.62, 0, "i"]),
            8,
            keys(t, [1.02, -60], [1.2, 14, "o"], [1.4, 0]),
          ),
        );
      p.y = keys(t, [1.02, 0], [1.14, 4, "o"], [1.32, 0, "i"]);
      p.eye = both(during(t, 1.02, 1.8) ? (side ? "mad" : "happy") : during(t, 0.1, 0.3) ? "tight" : side ? "mad" : "open");
      p.mouth = during(t, 1.02, 1.85) ? (side ? "grin" : "open") : "none";
      p.haloUp = side || !e ? 0 : keys(t, [1.02, 20], [1.36, 0, "i"]);
      p.ear = both([0, keys(t, [0.26, 0], [0.4, 0.8], [1.02, 0.9], [1.1, 0, "b"])]);
      if (during(t, 1.02, 1.6)) p.fx.push(["burst", 0, 14, (t - 1.02) / 0.58, 14, 30, 0.25]);
      if (!e && during(t, 1.02, 1.7)) p.fx.push(["ring", 0, 38, (t - 1.02) / 0.68]);
      p.side = side;
      return p;
    },
  ],
};

/** Hanging by his feet, awake, wings out to the sides. The next three acts begin from here. */
const READY = [26, 0.75, 0.62, 14];
Object.assign(SCENES, {
  // The phone's pull to refresh. The finger plays it: asleep, stirring, one eye, both, and his wings come out.
  wake: [
    2,
    (t, e) => {
      const p = REST(),
        out = keys(t, [1.42, 0], [1.78, 1, "b"], [2, 1]);
      p.way = "hang";
      p.hide = 1;
      p.sq = t < 0.8 ? 1.2 * wave(t, 0.8) : keys(t, [0.8, 0], [1.3, -1], [1.42, -2], [1.64, 3, "o"], [1.9, 0]);
      p.swing = keys(t, [0.55, 0], [0.72, 5, "o"], [0.9, -4], [1.06, 2], [1.2, 0]);
      p.eye = both("shut");
      p.mouth = t < 0.6 && wave(t, 0.8) > 0 ? "o" : "none";
      p.foot = [0, during(t, 0.6, 1.1) ? 3 : 0];
      if (t > 0.92) p.eye = [e ? "mad" : "open", "shut"];
      if (t > 1.18) p.eye = lids(t, e ? "mad" : "open", 1.26, 1.34);
      if (t > 1.42) p.eye = both(e ? "mad" : "wide");
      p.turn = p.lookX = keys(t, [1.05, 0], [1.2, 2, "o"], [2, 2]);
      p.lookY = during(t, 0.92, 1.42) ? 1 : 0;
      p.ear = both([0, keys(t, [0, 0.45], [0.92, 0.45], [1.1, 0, "b"])]);
      p.cloak = out > 0.35 ? 0 : keys(t, [1.1, 13], [1.3, 11], [1.42, 14]);
      if (out > 0.2) p.wing = both(held(keys(t, [1.42, -50], [1.7, READY[0] + 16, "o"], [2, READY[0]]), READY[1], clamp(out * READY[2], 0, 1), READY[3]));
      if (t < 0.8) p.fx.push(["zz", 0, 0, t * 1.6]);
      return p;
    },
  ],
  // One call: a breath in, the shout, and he listens. The waves are drawn by whoever plays it, from 0.4 s on.
  call: [
    1.25,
    (t, e) => {
      const p = REST(),
        loud = during(t, 0.4, 0.82);
      p.way = "hang";
      p.hide = 1;
      p.turn = p.lookX = 2;
      p.sq = keys(t, [0, 0], [0.3, 3, "o"], [0.42, -4, "i"], [0.6, -2], [0.85, -2], [1.05, 1], [1.25, 0]);
      p.hx = keys(t, [0, 0], [0.32, -2, "o"], [0.44, 3, "i"], [0.85, 2], [1.1, 0], [1.25, 0]);
      p.swing = keys(t, [0, 0], [0.32, -3, "o"], [0.46, 5, "i"], [0.85, 3], [1.15, 0], [1.25, 0]);
      const shake = loud ? 7 * wave(t, 0.125) : 0;
      p.wing = both(
        held(
          keys(t, [0, READY[0]], [0.3, 58, "o"], [0.44, 14, "i"], [0.85, 16], [1.15, READY[0]], [1.25, READY[0]]) + shake,
          keys(t, [0, READY[1]], [0.3, 0.55], [0.44, 1, "i"], [0.9, 1], [1.2, READY[1]]),
          keys(t, [0, READY[2]], [0.3, 0.7], [0.44, 0.95, "i"], [0.85, 0.95], [1.2, READY[2]]),
          READY[3],
          keys(t, [0.3, 0], [0.44, 10, "i"], [0.7, 0]),
        ),
      );
      p.eye = both(loud ? (e ? "slit" : "tight") : during(t, 0.12, 0.4) ? "shut" : e ? "mad" : "open");
      p.mouth = loud ? "yawn" : during(t, 0.1, 0.4) ? "o" : "none";
      p.ear = during(t, 0.9, 1.25) ? [[0, 0], [2, 0]] : both([0, loud ? 0.35 : 0]);
      return p;
    },
  ],
  // Somebody answered: he hears it, beams and flaps upside down. Held at its end.
  heard: [
    1.5,
    (t, e) => {
      const p = REST();
      p.way = "hang";
      p.hide = 1;
      p.turn = p.lookX = keys(t, [0, 2], [0.75, 2], [0.95, 0, "o"]);
      p.sq = keys(t, [0, 0], [0.12, 3, "o"], [0.3, -3], [0.45, 3], [0.6, -3], [0.75, 2], [0.95, 0]);
      p.swing = keys(t, [0.2, 0], [0.4, 5, "o"], [0.7, -4], [1, 2], [1.25, 0]);
      if (t < 0.12) p.wing = both(held(mix(READY[0], 62, t / 0.12), mix(READY[1], 1, t / 0.12), READY[2] + t * 2.7, READY[3]));
      else if (t < 1) p.wing = both(beat((t - 0.12) / 0.22, 62, 6, 0.95));
      else p.wing = both(held(keys(t, [1, 62], [1.2, READY[0], "o"]), keys(t, [1, 1], [1.2, READY[1]]), keys(t, [1, 0.95], [1.2, READY[2]]), READY[3]));
      p.eye = both(t < 0.12 ? (e ? "mad" : "wide") : e ? "mad" : "happy");
      p.mouth = e ? "grin" : t < 1 ? "open" : "smile";
      p.blush = !e;
      p.ear = both([0, 0]);
      return p;
    },
  ],
  // Nobody did: he waits, his ears sink and he wraps himself up. Held at its end.
  lost: [
    1.5,
    (t, e) => {
      const p = REST(),
        shut = keys(t, [0.5, 0], [0.8, 1, "i"]);
      p.way = "hang";
      p.hide = 1;
      p.turn = p.lookX = keys(t, [0, 2], [0.3, 2], [0.5, 0], [1.05, 0]);
      p.sq = keys(t, [0, 0], [0.35, 1], [0.8, -3, "i"], [1, -1], [1.3, -2]);
      if (shut < 0.7) p.wing = both(held(mix(READY[0], -40, shut), READY[1], READY[2] * (1 - shut * 0.7), READY[3]));
      else p.cloak = keys(t, [0.7, 14], [0.85, 9, "o"], [1.5, 9]);
      p.eye = lids(t, t < 0.45 ? "open" : "sad", 0.4, 0.5, 1.1, 1.22);
      p.mouth = t < 0.45 ? "none" : "pout";
      p.ear = both([0, keys(t, [0.3, 0], [0.8, 1, "o"])]);
      p.haloTilt = keys(t, [0.5, 0], [0.9, 2.4, "o"]);
      if (during(t, 0.95, 1.4)) p.fx.push(["puff", 4, 24, (t - 0.95) / 0.45]);
      return p;
    },
  ],
});
/** Played once and in order, so what follows his moves starts at rest. */
const ONCE = new Set(["flip", "wake", "heard", "lost"]);

// ---- followers. Run once through the scene and record the second time, so a loop has no seam.
const cache = {};
function play(scene, e) {
  const key = scene + e;
  if (cache[key]) return cache[key];
  const [len, pose] = SCENES[scene],
    n = round(len * FPS),
    out = [],
    once = ONCE.has(scene);
  let q = null;
  const ear = [
      [0, 0],
      [0, 0],
    ],
    halo = [0, 0, 0, 0],
    foot = [0, 0, 0, 0],
    stretch = [0, 0];
  for (let i = 0; i < n * (once ? 1 : 2); i++) {
    const f = i % n,
      p = pose(f / FPS + 1e-4, e);
    p.bend += p.swing / 26;
    const wx = p.x + p.hx * 1 + p.tilt * 2 + p.swing,
      wy = (p.way === "up" ? p.y : 0) + p.hy + p.sq;
    if (!q || q.way !== p.way) q = { wx, wy, way: p.way, x: p.x, y: p.y };
    const vx = clamp(wx - q.wx, -4, 4),
      vy = clamp(wy - q.wy, -5, 5);
    p.ear = p.ear.map(([a, d], s) => {
      const m = ear[s],
        sg = s ? 1 : -1;
      m[1] += (a * sg - m[0]) * 0.34 - m[1] * 0.36 - vx * 0.62;
      m[0] += m[1];
      return { a: clamp(m[0] * sg, e ? -2 : -3, e ? 2 : 3), d, z: 0 };
    });
    stretch[1] += (0 - stretch[0]) * 0.4 - stretch[1] * 0.42 - vy * 0.34;
    stretch[0] += stretch[1];
    p.ear.forEach((m) => {
      m.z = clamp(round(stretch[0]), -3, 2);
    });
    halo[2] += (0 - halo[0]) * 0.2 - halo[2] * 0.3 - vx * 0.8;
    halo[0] += halo[2];
    halo[3] += (p.haloUp - halo[1]) * 0.26 - halo[3] * 0.34 - vy * 0.8;
    halo[1] += halo[3];
    if (halo[1] < -4) {
      halo[1] = -4;
      halo[3] = abs(halo[3]) * 0.45;
    }
    if (p.haloUp > 12) {
      halo[1] = p.haloUp;
      halo[3] = 0;
    }
    p.halo = { x: clamp(halo[0], -5, 5), y: halo[1], t: p.haloTilt + clamp(halo[2] * 0.3, -0.8, 0.8) };
    foot[2] += (0 - foot[0]) * 0.25 - foot[2] * 0.3 - clamp(p.x - q.x, -3, 3) * 0.5;
    foot[0] += foot[2];
    foot[3] += ((p.air ? -2 : 0) - foot[1]) * 0.3 - foot[3] * 0.3 - clamp(p.y - q.y, -4, 4) * 0.22;
    foot[1] += foot[3];
    p.fy = p.air || p.y > 0.5 ? clamp(foot[1], -4, 1) : 0;
    p.fxs = p.air ? clamp(foot[0], -2, 2) : 0;
    q = { wx, wy, way: p.way, x: p.x, y: p.y };
    if (once || i >= n) out[f] = p;
  }
  return (cache[key] = out);
}

// ---- one finished picture
function frame(scene, t, e) {
  t = max(0, t);
  const list = play(scene, e),
    p = list[min(list.length - 1, floor((t * FPS + 1e-6) % (ONCE.has(scene) ? 1e9 : list.length)))],
    side = p.side ?? e,
    C = new Picture(W, H, W / 2, FLOOR),
    c = side ? EVIL : 0;
  const A = animal({ ...p, fx: p.fxs }, side, side),
    top = 47,
    X = round(p.x),
    Y = round(p.y);
  if (p.flood > 0)
    for (let j = 0; j < A.h; j++)
      for (let i = 0; i < A.w; i++) {
        const v = A.d[j * A.w + i],
          y = j - A.oy;
        if (v && y <= p.cloak + 2 && y + ((i + j) % 2 ? 2 : 0) + (i % 3) < p.flood * 34 - 2) A.d[j * A.w + i] = (v % EVIL) + (e ? 0 : EVIL);
      }
  if (p.way !== "up" && p.way !== "side" && p.way !== "hang2") C.rect(-W / 2, top + 1, W, 1, LINE);
  else if (scene === "nap" && t % 7 < 4) C.rect(-W / 2, top + 1, W, 1, LINE);
  if (p.lap) {
    const y = round(p.lap[0]),
      x = -4;
    C.rect(x, y, 18, 2, METAL);
    C.rect(x + 1, y + 2, 14, 1, METAL_LIGHT);
    for (let j = 0; j < 14; j++) C.rect(x + 17 + floor(j / 4), y + 2 + j, 2, 1, j % 7 === 3 ? METAL_LIGHT : METAL);
    const g = p.lap[1] % 3;
    for (let j = 0; j < 3; j++) C.set(x + 15 + floor((4 + j * 3) / 4), y + 6 + j * 3, g === j ? SPARK + c : METAL_LIGHT);
  }
  for (let j = 0; j < A.h; j++)
    for (let i = 0; i < A.w; i++) {
      const v = A.d[j * A.w + i];
      if (!v) continue;
      const x = i - A.ox,
        y = j - A.oy;
      if (p.way === "up") C.set(x + X, y + Y, v);
      else if (p.way === "side") C.set(y - 12 + X, 12 - x + Y, v);
      else {
        const down = y + (p.way === "hang2" ? 0 : Y);
        C.set(x + X, (p.way === "hang2" ? Y + 26 : top) - down, v);
      }
    }
  for (const [kind, x, y, u, n, r, o] of p.fx) {
    const dot = (a, b, z, k) => C.rect(round(a - z / 2), round(b - z / 2), z, z, k);
    if (kind === "burst")
      for (let i = 0; i < n; i++) {
        const a = o === "up" ? PI * (0.12 + (0.76 * i) / (n - 1)) : (i / n + o / n) * 2 * PI,
          d = r * EASE.o(u) * (i % 2 ? 0.72 : 1);
        const z = u < 0.4 ? 3 : u < 0.75 ? 2 : 1,
          X = round(x + cos(a) * d - z / 2),
          Y = round(y + sin(a) * d - 5 * u * u - z / 2);
        if (u < 0.95) for (let j = 0; j < z; j++) for (let k = 0; k < z; k++) if (!C.get(X + k, Y + j)) C.set(X + k, Y + j, SPARK + c);
      }
    if (kind === "ring")
      for (const s of [-1, 1]) {
        const X = x + s * (4 + 16 * EASE.o(u)),
          Y = y + 22 * u - 62 * u * u;
        for (const [a, b, w] of u < 0.5
          ? [
              [0, 3, 4],
              [4, 2, 2],
              [4, 1, 2],
              [0, 0, 4],
            ]
          : [
              [0, 3, 2],
              [2, 2, 1],
              [2, 1, 1],
              [0, 0, 2],
            ])
          if (Y > 0) C.rect(s > 0 ? X + a : X - a - w, Y + b, w, 1, BODY);
      }
    if (kind === "dust")
      for (const s of [-1, 1])
        for (let i = 0; i < 3; i++) {
          const d = 7 + (6 + i * 4) * EASE.o(u);
          if (u < 0.9 - i * 0.12) dot(x + s * d, 1 + i * u * 2.4, u < 0.45 ? 2 : 1, DOT);
        }
    if (kind === "pop") C.rect(x + 2 * u, y + 5 * u, u < 0.5 ? 2 : 1, u < 0.5 ? 2 : 1, SPARK + c);
    if (kind === "shock")
      for (const [a, b] of [
        [-14, 0],
        [-9, 5],
        [9, 5],
        [14, 0],
      ])
        if (u > 0.25) C.rect(x + a * (1 + 0.3 * u), y + b + 3 * u, 2, 2, SPARK + c);
    if (kind === "puff") for (let i = 0; i < 2; i++) dot(x + 5 + 7 * u + i * 3, y + 3 * u + i, u < 0.5 ? 2 : 1, METAL_LIGHT);
    if (kind === "dots")
      for (let i = 0; i < 3; i++) {
        const q = (u / 1.5) % 1,
          lit = q > i * 0.22 && q < 0.85;
        C.rect(18 + i * 5, 14 + (lit && q < i * 0.22 + 0.12 ? 1 : 0), 3, 3, lit ? BODY + c : DOT);
      }
    if (kind === "zz")
      for (let i = 0; i < 2; i++) {
        const q = (u / 2 + i * 0.5) % 1,
          a = 15 + 9 * q + sin(q * 7) * 1.5,
          b = 26 + 18 * q;
        if (q < 0.92) {
          const z = q < 0.3 ? 3 : 4;
          C.rect(a, b + z, z, 1, DOT);
          C.rect(a, b, z, 1, DOT);
          for (let j = 1; j < z; j++) C.set(a + j - (z > 3 ? 0 : 1) + (z > 3 ? 0 : 0), b + j, DOT);
        }
      }
  }
  return C;
}

/** A finished picture as few plain rectangles: [x, y, width, height, colour], from the top left of the stage. */
export function blocks(act, seconds, evil = false) {
  const picture = frame(act, seconds, evil ? 1 : 0);
  const done = [];
  let open = new Map();
  for (let y = 0; y < H; y++) {
    const next = new Map();
    for (let x = 0; x < W; ) {
      const colour = picture.d[(H - 1 - y) * W + x];
      let end = x + 1;
      while (end < W && picture.d[(H - 1 - y) * W + end] === colour) end++;
      if (colour) {
        const key = `${x} ${end} ${colour}`;
        const above = open.get(key);
        if (above) above[3]++;
        else done.push([x, y, end - x, 1, colour]);
        next.set(key, above ?? done[done.length - 1]);
      }
      x = end;
    }
    open = next;
  }
  return done;
}

/** The colours by their number, on a dark or on a light page. */
export const palette = (dark) => {
  const { good, evil } = PAL[dark ? "dark" : "light"];
  return Array.from({ length: EVIL * 2 }, (_, at) => (at < EVIL ? good : evil)[at % EVIL] || "");
};

export const STAGE = { width: W, height: H, floor: FLOOR, fps: FPS };
/** How long an act takes, in seconds. "flip" and "nap" play once and end standing; "wake", "heard" and "lost" stay as they end; the others start again without a seam. */
export const lengthOf = (act) => SCENES[act][0];
export const ACTS = Object.keys(SCENES);
/** Standing he is this many blocks tall, and he needs as much when he hangs. */
export const TALL = 34;
/** Where his square starts above the floor: some acts happen up in the air. */
export const baseOf = (act) => ({ think: 13, sleep: 13, wake: 13, call: 13, heard: 13, lost: 13, fly: 9 })[act] ?? 0;
/** The moment that shows best what he does, for when nothing may move. */
export const stillOf = (act) => ({ done: 3.3, oops: 2.3, nap: 6.5, wake: 1.9, call: 0.55, heard: 1.3, lost: 1.3 })[act] ?? 0;
