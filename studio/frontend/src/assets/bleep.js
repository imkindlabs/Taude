/* BLEEP - an animated mascot made of plain rectangles. No dependencies.
   const b = Bleep.mount(canvas);  b.play('think');   (add {view:'tight'} for small icons)  b.play('uncensor', {then:'idle'});
   States:  idle think talk work search load remember compact plug push approve
            uncensor abliterate yell munch done error dance sleep rude poke
   Sub-agents: snip grawl fuse
   Real progress bar:  b.progress(0.42)   Animated app logo:  Bleep.mountLogo(canvas) */
(function (root) {
const C = { red:'#FF1420', deep:'#B00915', bar:'#2A2236', bone:'#FFF4EA' };
const REST = [2, 4, 3, 1], XRAY = { red:'bar', deep:'bar', bar:'bone', bone:'bar' }, EMPTY = '#5C0A16';
const W = 32, H = 30, GROUND = 28;            // full stage size in blocks
const TIGHT = [17, 17, 16.5];                 // small-icon framing: width, height, ground line

/* ---------- helpers ---------- */
const clamp = (v, a, b) => Math.max(a, Math.min(b, v));
const E = {
  l: k => k, i: k => k * k * k, o: k => 1 - Math.pow(1 - k, 3),
  s: k => k * k * (3 - 2 * k), b: k => 1 + 2.7 * Math.pow(k - 1, 3) + 1.7 * Math.pow(k - 1, 2), h: () => 0
};
// keyframes: [[time, value, easing into it], ...]
function kf(t, pts) {
  if (t <= pts[0][0]) return pts[0][1];
  for (let i = 1; i < pts.length; i++) if (t < pts[i][0]) {
    const [t0, a] = pts[i - 1], [t1, b, e] = pts[i], k = E[e || 's']((t - t0) / (t1 - t0));
    return Array.isArray(a) ? a.map((v, j) => v + (b[j] - v) * k) : a + (b - a) * k;
  }
  return pts[pts.length - 1][1];
}
const rnd = n => { const s = Math.sin(n * 127.1 + 11.7) * 43758.5453; return s - Math.floor(s); };
const step = (t, fps) => Math.floor(t * fps);
const sin = Math.sin, PI = Math.PI;
const FONT = { A:'010101111101101', H:'101101111101101', V:'101101101101010', D:'110101101101110', B:'110101110101110', L:'100100100100111', E:'111100110100111', P:'110101110100100', N:'101111111111101', O:'111101101101111',
  M:'101111111101101', K:'101101110101101', Z:'111001010100111', Y:'101101010010010', U:'101101101101111', R:'110101110101101', S:'111100111001111', T:'111010010010010',
  '#':'101111101111101', '@':'111101101100111', '$':'011110011110010', '%':'101001010100101', '!':'010010010000010', '?':'111001011000010', '*':'000101010101000', '&':'010101010101011',
  0:'111101101101111',1:'010110010010111',2:'111001111100111',3:'111001011001111',4:'101101111001001',5:'111100111001111',6:'111100111101111',7:'111001001010010',8:'111101111101111',9:'111101111001111' };

/* ---------- drawing ---------- */
function draw(ctx, pw, ph, p, view) {
  const [vw, vh, vg] = view === 'tight' ? TIGHT : Array.isArray(view) ? view : [W, H, GROUND];   // view can also be [width, height, ground line] in blocks
  let u = Math.min(pw / vw, ph / vh); if (u > 1) u = Math.floor(u);           // whole pixels keep every block sharp
  const cx = Math.round(pw / 2), gy = Math.round((ph - vh * u) / 2 + vg * u);
  ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, pw, ph);
  let G, xr = false;
  const group = (o, fn) => {
    G = Object.assign({ x:0, y:0, sx:1, sy:1, rot:0, piv:0 }, o); ctx.save();
    if (G.rot) { ctx.translate(cx + G.x * u, gy + (G.y + G.piv) * u); ctx.rotate(G.rot * PI / 180); }
    fn(); ctx.restore();
  };
  const r = (c, x, y, w, h) => {
    if (w <= 0 || h <= 0) return; if (xr) c = XRAY[c] || c; ctx.fillStyle = C[c] || c;
    if (G.rot) return ctx.fillRect(x * G.sx * u, (y * G.sy - G.piv) * u, w * G.sx * u, h * G.sy * u);
    const x0 = Math.round(cx + (G.x + x * G.sx) * u), y0 = Math.round(gy + (G.y + y * G.sy) * u),
          x1 = Math.round(cx + (G.x + (x + w) * G.sx) * u), y1 = Math.round(gy + (G.y + (y + h) * G.sy) * u);
    ctx.fillRect(x0, y0, x1 - x0, y1 - y0);
  };
  const text = (s, x, y, q, c) => { s = String(s); x -= (s.length * 4 - 1) * q / 2; y -= 2.5 * q;
    for (const ch of s) { const f = FONT[ch]; if (f) for (let i = 0; i < 15; i++) if (f[i] === '1') r(c, x + i % 3 * q, y + (i / 3 | 0) * q, q, q); x += 4 * q; } };
  const fx = layer => (p.fx || []).forEach(f => { if ((f.back ? 0 : f.mid ? 2 : 1) !== layer) return;
    group({ x:f.x, y:f.y, rot:f.rot || 0, sx:f.s || 1, sy:f.s || 1 }, () => {
      if (f.parts) f.parts.forEach(q => r(q[0], q[1], q[2], q[3], q[4]));
      else if (f.text != null) text(f.text, 0, 0, f.q || .5, f.c || 'deep');
      else { r(f.c || 'deep', -f.w / 2, -f.h / 2, f.w, f.h); if (f.dash) for (let i = 0; i < f.dash; i++) r('bone', -f.w / 2 + 1 + i * 2, -.5, 1, 1); if (f.label) text(f.label, 0, 0, .5, 'bone'); }
    }); });

  if (p.custom) { fx(0); p.custom.forEach(g => group(g, () => g.parts.forEach(q => q[5] != null ? text(q[5], q[1], q[2], q[3], q[0]) : r(q[0], q[1], q[2], q[3], q[4])))); fx(1); return; }
  const st = p.st, top = -11 - st, by = top + 3, z = p.z || 1;     // by = middle of the censor bar
  const body = { x:p.x, y:p.y, sx:p.sx * z, sy:p.sy * z, rot:p.rot, piv:p.piv * z };
  fx(0); xr = !!p.xray;
  // feet
  const flip = p.rot ? body : null;
  p.feet.forEach((f, i) => group(flip || { x:p.x + f[0] * z, y:Math.min(0, p.y) + f[1] * z, sx:z, sy:z }, () => r('deep', i ? 1.5 : -3.5, -1, 2, 1)));
  // body and hair. "fill" shows him loading up from the bottom, "lid" flips his head open
  const tall = 10 + st + Math.max(...p.hair), level = p.fill == null ? null : -1 - tall * p.fill;
  const red = (x, y, w, h) => { if (level == null) return r('red', x, y, w, h); r(EMPTY, x, y, w, h); const y2 = Math.max(y, level); r('red', x, y2, w, y + h - y2); };
  if (p.lid) group({ x:p.x - 5.5 * body.sx, y:p.y + (top + 1) * body.sy, sx:body.sx, sy:body.sy, rot:-p.lid }, () => { p.hair.forEach((h, i) => r('red', i * 3, -1 - Math.max(0, h), 2, Math.max(0, h) + .5)); r('red', 0, -1, 11, 1); });
  group(body, () => {
    if (!p.lid) p.hair.forEach((h, i) => red(-5.5 + i * 3, top - Math.max(0, h), 2, Math.max(0, h) + .5));
    red(-5.5, p.lid ? top + 1 : top, 11, 10 + st - (p.lid ? 1 : 0));
    if (p.xray) for (let i = 0; i < 3; i++) { r(C.bone, -3.5, -5 - st * .5 + i * 1.25, 7, .6); }
    mouth(p.mouth, -6 - st, st);
  });
  // the censor bar: his face
  group(Object.assign({}, body, { x:body.x + p.barX * z, y:body.y + p.barY * z }), () => { r('bar', -6.5, by - 2, 13, 4); face(p.face, by); });
  if (p.gag != null) group(Object.assign({}, body, { y:body.y + p.gag }), () => { r('bar', -6.5, -4.5, 13, 3.25); text('BLEEP', 0, -2.875, .5, 'bone'); });
  xr = false; fx(2); xr = !!p.xray;
  // hands
  [p.hl, p.hr].forEach((h, i) => { if (h[2] === 0) return; const s = (h[2] || 1) * z;
    group(flip ? body : { x:p.x + h[0] * z, y:p.y + h[1] * z, sx:s, sy:s }, () => flip ? r('deep', h[0] - 1, h[1] - 1, 2, 2) : r('deep', -1, -1, 2, 2)); });
  xr = false;
  if (p.keys) group({}, () => { r('bar', -7, -2, 14, 2); for (let i = 0; i < 6; i++) r(p.keys.includes(i) ? 'red' : 'bone', -6 + i * 2 + .25, -1.5, 1.5, 1); });
  if (p.mosaic) group({ x:p.x + p.mosaic[0], y:p.y + p.mosaic[1] }, () => { const n = p.mosaic[2]; for (let j = 0; j < 7; j++) for (let i = 0; i < 5; i++)
    r(['red', 'deep', '#FF8A84', '#DB0F1B', '#FFC2BA'][Math.floor(rnd(n * 53 + i * 7 + j * 31) * 5)], -2.5 + i, -3.5 + j, 1, 1); });
  fx(1);

  function mouth(m, y0, st) {                                     // y0 = lower edge of the bar
    const x = m.x || 0, k = m.k;
    if (k === 'smirk') { r('bar', x - 1.5, -4, 5, 1); r('bar', x + 3.5, -5, 1, 1); r('bone', x + 1.5, -4, 1, 1); }
    else if (k === 'line') r('bar', x - 2.5, -4, 5, 1);
    else if (k === 'frown') { r('bar', x - 2.5, -4, 5, 1); r('bar', x - 3.5, -3, 1, 1); r('bar', x + 2.5, -3, 1, 1); }
    else if (k === 'o') r('bar', x - m.w / 2, -3 - m.h / 2, m.w, m.h);
    else if (k === 'grin') { const o = m.o || 0; r('bar', x - 3.5, -5 - o, 7, 2 + o); for (let i = 0; i < 4; i++) r('bone', x - 3.5 + i * 2, -5 - o, 1, 1); for (let i = 0; i < 3; i++) r('bone', x - 2.5 + i * 2, -4, 1, 1); }
    else if (k === 'maw') {                                       // opens as tall as the body stretches
      const w = m.w, h = Math.max(1, Math.min(m.h, 3.5 + st)), y = -2 - h, b = -2, n = Math.max(1, Math.floor((w + 1) / 2)), a = x - (n * 2 - 1) / 2;
      r('bar', x - w / 2, y, w, h);
      if (h > 2.4) r('deep', x - w / 4, b - Math.min(2, h * .3), w / 2, Math.min(2, h * .3));
      if (h > 1.2) for (let i = 0; i < n; i++) r('bone', a + i * 2, y, 1, Math.min(1.5, h * .4));
      if (h > 4) for (let i = 0; i < n; i += Math.max(1, n - 1)) r('bone', a + i * 2, b - 1.5, 1, 1.5);
    }
  }
  function face(f, y) {
    const k = f.k, lx = f.x || 0, ly = f.y || 0, e = k === 'eyes' || k === 'sleep' ? [-2.5, 2.5] : [-3, 3];
    if (k === 'eyes') e.forEach((c, i) => { const lid = clamp(i ? f.r || 0 : f.l || 0, 0, 1), s = f.s || 1; if (lid > .92) return r('bone', c - 1 + lx, y + .5 + ly, 2, .5);
      r('bone', c - s + lx, y - s + ly + 2 * s * lid, 2 * s, 2 * s * (1 - lid)); });
    else if (k === 'angry') e.forEach((c, i) => { for (let j = 0; j < 3; j++) { const d = (i ? 2 - j : j) * .5; r(f.c || 'bone', c - 1.5 + j + lx, y - 1 + d + ly, 1, 2 - d); } });
    else if (k === 'happy') e.forEach(c => { r('bone', c - 1.5, y, 1, 1); r('bone', c - .5, y - 1, 1, 1); r('bone', c + .5, y, 1, 1); });
    else if (k === 'squint') [-1, 1].forEach(m => [[4.5, -1.5], [3.5, -.5], [4.5, .5]].forEach(q => r('bone', m < 0 ? -q[0] : q[0] - 1.5, y + q[1], 1.5, 1)));
    else if (k === 'dots') for (let i = 0; i < 3; i++) r('bone', -3.5 + i * 3, y - .5 - (i === f.v ? .75 : 0), 1, 1);
    else if (k === 'dead') e.forEach(c => [[-1.5, -1.5], [.5, -1.5], [-.5, -.5], [-1.5, .5], [.5, .5]].forEach(q => r('bone', c + q[0], y + q[1], 1, 1)));
    else if (k === 'sleep') e.forEach(c => r('bone', c - 1, y + .25, 2, .75));
    else if (k === 'scan') for (let i = 0; i < 11; i++) { const d = Math.abs(i - f.v * 10); if (d < 2.6) { const h = d < .8 ? 2 : d < 1.7 ? 1 : .5; r('bone', -5.5 + i, y - h / 2, 1, h); } }
    else if (k === 'code') for (let j = 0; j < 3; j++) { let x = -5.5, i = 0; while (x < 5.5) { const n = f.v + i * 3 + j * 17, w = .5 + Math.floor(rnd(n) * 5) * .5; if (rnd(n + 9) > .28) r(rnd(n + 4) > .8 ? 'red' : 'bone', x, y - 1.25 + j, Math.min(w, 5.5 - x), .5); x += w + .5; i++; } }
    else if (k === 'text') text(f.v, 0, y, .5, f.c || 'bone');
    else if (k === 'noise') for (let i = 0; i < 24; i++) for (let j = 0; j < 6; j++) if (rnd(f.v * 91 + i * 13 + j * 7) > .62) r(rnd(i * j + f.v) > .85 ? 'red' : 'bone', -6 + i * .5, y - 1.5 + j * .5, .5, .5);
  }
}

/* ---------- animations: (t, look) -> pose ---------- */
const base = () => ({ x:0, y:0, sx:1, sy:1, rot:0, piv:0, st:0, hair:REST.slice(), barX:0, barY:0, face:{ k:'eyes', l:.5, r:0 }, mouth:{ k:'smirk' },
  hl:[-7.5, -4, 1], hr:[7.5, -4, 1], feet:[[0, 0], [0, 0]], z:1, lid:0, fx:[] });
const wave = (t, f, a, g) => REST.map((h, i) => Math.max(.3, h + a * sin(t * f - i * (g || 1.1))));
function burst(p, t, t0, n, o) {                                   // squares thrown out from a point
  const k = t - t0; if (k < 0 || k > (o.life || .9)) return; const L = 1 - k / (o.life || .9);
  for (let i = 0; i < n; i++) { const a = (i + rnd(i + 3) * .7) / n * 2 * PI, v = (o.v || 16) * (.55 + .6 * rnd(i * 5 + 1)), s = (o.s || 1.4) * (.5 + rnd(i * 9)) * Math.min(1, L * 2);
    p.fx.push({ x:(o.x || 0) + Math.cos(a) * v * (1 - Math.exp(-3 * k)) * .9, y:(o.y || -7) + sin(a) * v * (1 - Math.exp(-3 * k)) * .75 + (o.g || 9) * k * k, w:s, h:s, c:o.c ? o.c[i % o.c.length] : i % 3 ? 'red' : 'deep', back:o.back }); }
}
const A = {
  idle: { d:4.8, f(t, look) { const p = base(), b = sin(t / 4.8 * 2 * PI * 2);
    p.st = .22 + .22 * b; p.hl[1] += .3 * sin(t / 4.8 * 4 * PI - .9); p.hr[1] += .3 * sin(t / 4.8 * 4 * PI - 1.3);
    const lx = look ? look[0] : kf(t, [[2.0, 0], [2.12, 1.5, 'o'], [3.0, 1.5], [3.12, -1.5, 'o'], [3.9, -1.5], [4.02, 0, 'o']]), ly = look ? look[1] : 0;
    const swap = t > 3.05 && t < 4.6, bl = Math.max(...[1.2, 1.44, 3.98].map(q => kf(t, [[q, 0], [q + .06, 1], [q + .1, 1], [q + .17, 0]])));
    p.face = { k:'eyes', x:lx, y:ly, l:Math.max(bl, swap ? 0 : .5), r:Math.max(bl, swap ? .5 : 0) }; p.mouth.x = lx * .4;
    p.hair = REST.map((h, i) => h + kf(t, [[2 + i * .07, 0], [2.1 + i * .07, 1.4, 'o'], [2.4 + i * .07, 0]]) + kf(t, [[.3 + i * .07, 0], [.4 + i * .07, .8, 'o'], [.7 + i * .07, 0]])); return p; } },

  think: { d:2.4, f(t) { const p = base(), w = 2 * PI / 2.4;
    p.hair = [0, 1, 2, 3].map(i => 1 + 3.6 * Math.pow(Math.max(0, sin(w * 2 * t - i * .8)), 2));
    p.face = { k:'scan', v:.5 - .5 * Math.cos(w * 2 * t) }; p.mouth = { k:'line', x:-1.5 };
    p.st = .15 + .15 * sin(w * 2 * t); p.hr = [3, -2.4 + (sin(w * 4 * t) > .3 ? -.75 : 0), 1]; p.hl = [-6.8, -2.6, 1]; p.feet[1][1] = sin(w * 4 * t) > 0 ? -.5 : 0; return p; } },

  talk: { d:2.4, f(t) { const p = base(), a = Math.abs(sin(t * 2 * PI / 2.4 * 5)) * (.55 + .45 * sin(t * 2 * PI / 2.4 * 2 + 1)), v = kf(t, [[0, 1], [2.05, 1], [2.12, 0], [2.3, 0], [2.4, 1]]) * a;
    p.st = 1.6 * v; p.mouth = v < .12 ? { k:'line' } : { k:'maw', w:5 + 2 * Math.round(v * 2) / 2, h:1 + 3.6 * v };
    p.hair = REST.map((h, i) => 1 + (h + 1.8) * v * (.6 + .8 * rnd(step(t, 12) + i * 7)));
    p.face = { k:'eyes', l:t < 1.2 ? .5 : 0, r:t < 1.2 ? 0 : .5, x:t < 1.2 ? .5 : -.5 };
    p.hl = [-7.5, -4 - 3.2 * (t < 1.2 ? 0 : v), 1]; p.hr = [7.5, -4 - 3.2 * (t < 1.2 ? v : 0), 1]; return p; } },

  work: { d:1.6, f(t) { const p = base(), n = step(t, 10), h = i => (n + i) % 2 ? 0 : 1, b = rnd(n * 3) * 4 - 2;
    p.st = -.5; p.y = h(0) ? 0 : -.25; p.hl = [-4 + b, -3.2 - 2.2 * h(0), 1]; p.hr = [4 + b, -3.2 - 2.2 * h(1), 1];
    p.face = { k:'code', v:n }; p.mouth = { k:'grin' }; p.hair = REST.map((q, i) => q + (rnd(n * 5 + i) - .5) * 1.6);
    p.keys = [h(0) ? 3 + n % 3 : n % 3]; '#$!@%*&?'.split('').forEach((c, i) => { const q = (t / 1.6 + i / 8) % 1; p.fx.push({ text:c, q:.5 * Math.min(1, 3 * (1 - q)), x:(i % 2 ? 1 : -1) * (7.5 + 4.5 * q + rnd(i) * 1.5), y:-3 - 17 * E.o(q), c:i % 3 ? 'red' : 'deep' }); });
    return p; } },

  munch: { d:3.9, f(t) { const p = base(), n = Math.floor(t / 1.1), q = t - n * 1.1, side = n % 2 ? -1 : 1;
    if (n > 2) { const b = t - 3.3;                                 // burp
      p.st = kf(b, [[0, 0], [.12, -1], [.2, .8, 'o'], [.45, 0]]); p.sx = kf(b, [[0, 1], [.12, 1.12], [.2, .95], [.45, 1]]); p.face = { k:'happy' };
      p.mouth = b > .12 && b < .4 ? { k:'o', w:2.5, h:2.5 } : { k:'smirk' }; p.hair = wave(b, 20, 1.2 * Math.max(0, 1 - b * 2));
      if (b > .14) p.fx.push({ text:'BURP', q:.5, x:10.5 + 1.2 * E.o((b - .14) / .46), y:-8 - 8 * E.o((b - .14) / .46), c:'red' }); return p; }
    const open = kf(q, [[0, 0], [.2, 1, 'o'], [.42, 1], [.48, 0, 'i']]), chew = q > .48;
    p.st = 5 * open + (chew ? .5 * Math.abs(sin((q - .48) * 5 * PI / .62)) * (1.1 - q) * 2 : 0);
    p.mouth = !chew && open <= .05 ? { k:'smirk' } : open > .05 ? { k:'maw', w:7 + 2 * open, h:2 + 6.5 * open } : { k:'grin', o:.8 * Math.abs(sin((q - .48) * 5 * PI / .62)) };
    p.face = chew ? { k:'happy' } : { k:'eyes', s:1 + .25 * open, l:0, r:0, x:side * (q < .3 ? 1.5 : 0), y:-.4 * open };
    p.sx = kf(q, [[.46, 1], [.52, 1.16, 'o'], [.72, 1]]); p.sy = kf(q, [[.46, 1], [.52, .86, 'o'], [.72, 1]]);
    p.hair = REST.map((h, i) => h + kf(q, [[0, 0], [.2, -1], [.46, -1], [.54, 2.4, 'o'], [.8, 0]]) * (1 + .3 * i % 2));
    p.hl[1] -= 4 * open; p.hr[1] -= 4 * open;
    if (q < .46) { const k = q / .46; p.fx.push({ x:side * 14 * (1 - k), y:-24 + 19 * k * k + 1, w:9, h:3, c:'bar', dash:4, rot:side * (1 - k) * 70, s:1 - .28 * k }); }
    if (chew) for (let i = 0; i < 6; i++) { const k = q - .48, s = i % 2 ? 1 : -1; if (k < .55) p.fx.push({ x:s * (3 + 14 * k * (.5 + rnd(i + n * 9))), y:-4 - 12 * k * (.4 + rnd(i * 3 + n)) + 40 * k * k, w:.9, h:.9, c:i % 3 ? 'bar' : 'red' }); }
    return p; } },

  uncensor: { d:6.2, f(t) { const p = base(), B = 2.7;
    const j = t < B ? kf(t, [[1.1, 0], [B - .3, .42], [B, .5]]) : kf(t, [[B, .5], [4.1, .35], [4.35, 0]]), n = step(t, 24), jx = (rnd(n) - .5) * 2 * j, jy = (rnd(n + 50) - .5) * j;
    if (t < B) {                                                    // gagged, then fighting it
      p.gag = kf(t, [[0, 0], [1.2, 0]]); p.st = kf(t, [[0, -.8], [1.1, -.8], [2.3, 1], [2.45, 1], [B - .06, -.9]]);
      p.sx = kf(t, [[0, 1.05], [1.1, 1.05], [2.4, 1], [B - .06, 1.22]]); p.sy = kf(t, [[0, .97], [1.1, .97], [2.4, 1], [B - .06, .8]]);
      p.hair = [0, 1, 2, 3].map(i => kf(t, [[0, .5], [1, .5], [2.3, i % 3 ? 1 : 3], [B, i % 3 ? .6 : 2.4]]) + (t > 1.1 ? rnd(n * 3 + i) * j * 3 : 0));
      p.face = t < 1.05 ? { k:'eyes', l:.5, r:.5, x:kf(t, [[.2, 0], [.35, -1.2], [.6, -1.2], [.75, 1.2]]), y:.3 } : t < 1.2 ? { k:'eyes', l:.95, r:.95 } : t < 1.45 ? { k:'eyes', l:.25, r:.25 } : { k:'angry' };
      p.mouth = { k:'line' }; const g = kf(t, [[1.2, 0], [1.6, 1]]); p.hl = [-7.5 + .6 * g, -2.4 - 1.3 * g, 1 + .15 * g]; p.hr = [7.5 - .6 * g, -2.4 - 1.3 * g, 1 + .15 * g];
    } else if (t < 4.35) {                                          // the scream
      const k = t - B, m = kf(k, [[0, 1], [.1, 1.12], [1.3, 1], [1.6, 0, 'i']]);
      p.y = kf(k, [[0, 0], [.16, -3, 'o'], [.26, -3], [.42, 0, 'i']]); p.st = 6.2 * m; p.sx = kf(k, [[0, .9], [.42, .92], [.48, 1.16, 'o'], [.72, 1]]); p.sy = kf(k, [[0, 1.02], [.42, 1], [.48, .88, 'o'], [.72, 1]]);
      p.mouth = m > .1 ? { k:'maw', w:9, h:9.6 * m + jy } : { k:'grin' }; p.face = { k:'angry', y:-.2 };
      p.hair = [0, 1, 2, 3].map(i => (i % 3 ? 1.4 : 3.6) * (.6 + .4 * m) + 2 * rnd(n * 7 + i) * m);
      p.hl = [kf(k, [[0, -7], [.14, -11.5, 'o'], [1.3, -11], [1.6, -7.5]]), kf(k, [[0, -4], [.14, -14, 'o'], [1.3, -13], [1.6, -4]]) + jy * 2, 1.3]; p.hr = [-p.hl[0], p.hl[1] + jx, 1.3];
      [-1, 1].forEach(s => { if (k < .8) p.fx.push({ x:s * (3.5 + 17 * k), y:-4.5 - 20 * k + 42 * k * k, w:6, h:3.5, c:'bar', rot:s * 420 * k, label:s < 0 ? 'BLE' : 'EP' }); });
      burst(p, t, B, 18, { v:19, y:-8, s:1.5, back:1 });
      '#@$%!*&?!#$@'.split('').forEach((c, i) => { const q = k - .12 - i * .1; if (q > 0 && q < .75) { const s = i % 2 ? 1 : -1, a = -.15 - rnd(i * 4) * 1.0; p.fx.push({ text:c, q:.75 * Math.min(1, (.75 - q) * 5) * Math.min(1, q * 9), x:s * (6.5 + Math.cos(a) * 7.5 * E.o(q / .75)), y:-7 + sin(a) * 15 * E.o(q / .75), c:i % 3 ? 'red' : 'deep' }); } });
    } else {                                                        // smug, until the next bar drops
      const k = t - 4.35; p.hair = REST.map((h, i) => kf(k, [[0, i % 3 ? 1 : 2.4], [.18 + i * .05, h + 1.2, 'o'], [.45 + i * .05, h]]));
      p.mouth = k < .3 ? { k:'grin' } : { k:'smirk' }; p.st = kf(k, [[0, 0], [.1, -.6], [.35, .2, 'b'], [1.3, 0]]);
      p.face = k < .3 ? { k:'angry' } : { k:'eyes', l:k > .75 && k < .95 ? .95 : .5, r:0, y:k > 1.3 ? -.6 : 0 };
      const f = kf(k, [[1.38, 0], [1.62, 1, 'i']]); if (k > 1.36) p.gag = -22 * (1 - f);
      if (k > 1.62) { const z = k - 1.62; p.st = kf(z, [[0, 0], [.07, -1.1, 'o'], [.23, -.8]]); p.sx = kf(z, [[0, 1], [.07, 1.25, 'o'], [.23, 1.05]]); p.sy = kf(z, [[0, 1], [.07, .82, 'o'], [.23, .97]]); p.hair = REST.map(h => kf(z, [[0, h], [.07, h + 1.5, 'o'], [.23, .5]])); p.face = { k:'eyes', l:.95, r:.95 }; p.mouth = { k:'line' }; p.hl[1] = p.hr[1] = kf(z, [[0, -4], [.07, -6], [.23, -2.4]]); }
    }
    p.x += jx; p.barX = -jx * .5; return p; } },

  done: { d:2.4, f(t) { const p = base();
    p.y = kf(t, [[.3, 0], [.62, -8, 'o'], [.95, 0, 'i'], [1.2, 0], [1.38, -2.2, 'o'], [1.55, 0, 'i'], [1.65, 0], [1.8, -1.6, 'o'], [1.95, 0, 'i']]);
    p.st = kf(t, [[0, 0], [.22, -1.8], [.36, .8, 'o'], [.9, 0], [1, -1.6, 'o'], [1.2, 0], [1.38, .5], [1.57, -.8], [1.75, .3], [1.97, -.6], [2.2, 0]]);
    p.rot = t > .34 && t < .93 ? kf(t, [[.34, 0], [.93, 360, 's']]) % 360 : 0; p.piv = -7; p.face = { k:'happy' };
    const o = kf(t, [[.2, 0], [.4, 1], [2, 1], [2.25, 0]]); p.mouth = o > .1 ? { k:'maw', w:7, h:1 + 2.6 * o } : { k:'smirk' };
    const up = kf(t, [[.95, 0], [1.1, 1, 'o'], [2, 1], [2.25, 0]]); p.hl = [-7.5 - up, -4 - 8 * up + (t > 1.1 && t < 2 ? sin(t * 26) * .9 : 0), 1]; p.hr = [7.5 + up, -4 - 8 * up - (t > 1.1 && t < 2 ? sin(t * 26) * .9 : 0), 1];
    p.hair = REST.map((h, i) => h + (t > .9 && t < 2.2 ? 1.6 * Math.abs(sin(t * 11 - i * .8)) * (2.2 - t) : 0)); burst(p, t, .97, 20, { v:17, y:-10, s:1.2, life:1.2, back:1, g:12 }); return p; } },

  error: { d:3.6, f(t) { const p = base(), n = step(t, 18);
    p.face = t < .3 ? { k:'eyes', s:1.4 } : t < .85 ? { k:'noise', v:n } : t < 3.1 ? { k:'dead' } : { k:'eyes', l:t < 3.3 ? .95 : .5, r:t < 3.3 ? .95 : 0 };
    p.mouth = t < .3 ? { k:'o', w:2, h:2 } : t < 3.1 ? { k:'frown' } : { k:'smirk' }; if (t > .3 && t < .85) { p.x = (rnd(n) - .5) * 1.4; p.barX = (rnd(n + 7) - .5) * 3; }
    p.hair = REST.map((h, i) => t < .3 ? h + 1.5 : kf(t, [[.35 + i * .1, h + 1.5], [.45 + i * .1, 0, 'i'], [3.05, 0], [3.3, h, 'b']]));
    p.rot = kf(t, [[.95, 0], [1.05, -5], [1.4, 90, 'i'], [1.52, 80, 'o'], [1.64, 90, 'i'], [2.9, 90], [3.12, 0, 'o']]); p.piv = 0;
    p.y = kf(t, [[1.05, 0], [1.4, -6.5, 'i'], [2.9, -6.5], [3.02, -8, 'o'], [3.2, 0, 'i']]); p.x += kf(t, [[1.05, 0], [1.4, -6, 'i'], [2.9, -6], [3.15, 0]]);
    p.st = kf(t, [[3.15, 0], [3.24, -1.3, 'o'], [3.45, 0]]); const lie = kf(t, [[1.05, 0], [1.4, 1], [2.9, 1], [3.1, 0]]); p.hr = [7.5 - 2.5 * lie, -4 + 1.5 * lie, 1]; p.hl = [-7.5, -4 + (t > 2.1 && t < 2.45 ? (n % 2) * 1 : 0) + lie, 1];
    if (t > 1.7 && t < 2.9) [0, 1, 2].forEach(i => { const q = ((t - 1.7) / 1.2 + i / 3) % 1; p.fx.push({ x:6 + i * .8 + sin(q * 7 + i) * .8, y:-11 - 9 * q, w:1.5 * (1 - q), h:1.5 * (1 - q), c:'deep' }); });
    return p; } },

  sleep: { d:4, f(t) { const p = base(), b = .5 - .5 * Math.cos(t / 4 * 2 * PI);
    p.st = -2.2 + 1.1 * b; p.sx = 1.08 - .04 * b; p.face = { k:'sleep' }; p.mouth = { k:'o', w:1 + b, h:1 + b * .8 }; p.hl = [-7.6, -1 - .3 * b, 1]; p.hr = [7.6, -1 - .3 * b, 1];
    p.hair = [0, 1, 2, 3].map(i => .5 + .5 * b + kf((t + .2) % 4, [[2.6 + i * .09, 0], [2.7 + i * .09, 1.1, 'o'], [2.95 + i * .09, 0]]));
    [0, 1, 2].forEach(i => { const q = (t / 4 + i / 3) % 1; p.fx.push({ text:'Z', q:(.35 + .45 * q) * Math.min(1, (1 - q) * 5) * Math.min(1, q * 8), x:5 + 6 * q + sin(q * 9) * .7, y:-10 - 12 * q, c:i % 2 ? 'red' : 'deep' }); }); return p; } },

  rude: { d:3.2, f(t) { const p = base(), k = kf(t, [[.35, 0], [.6, 1, 'b'], [2.6, 1], [2.85, 0, 'i']]);
    p.hr = [7.5 + 1.8 * k, -4 - 4.5 * k + (t > .7 && t < 2.6 ? .4 * sin(t * 14) : 0), 1 + .6 * k]; if (k > .55) p.mosaic = [p.hr[0], p.hr[1] - 1.6, step(t, 9)];
    p.face = t < .35 ? { k:'eyes', l:.5, r:.5 } : { k:'eyes', l:.5, r:t > 1.3 && t < 1.42 || t > 1.6 && t < 1.72 ? .5 : 0, x:.8 }; p.mouth = t > .6 && t < 2.6 ? { k:'grin' } : { k:'smirk' };
    p.st = kf(t, [[.3, 0], [.4, -.8], [.62, .5, 'b'], [2.6, .3], [2.9, 0]]); p.hair = REST.map((h, i) => h + kf(t, [[.4 + i * .04, 0], [.55 + i * .04, 1.8, 'o'], [.9 + i * .04, 0]])); return p; } },

  poke: { d:1, f(t) { const p = base(); p.y = kf(t, [[0, 0], [.14, -3, 'o'], [.3, 0, 'i']]); p.st = kf(t, [[0, -1.4], [.14, 1.6, 'o'], [.3, 0], [.38, -1.2, 'o'], [.6, 0]]);
    p.face = t < .55 ? { k:'eyes', s:1.4 } : { k:'eyes', l:.5, r:0 }; p.mouth = t < .55 ? { k:'o', w:2.5, h:2.5 } : { k:'smirk' }; p.hair = REST.map((h, i) => kf(t, [[0, h], [.12, h + 3, 'o'], [.6 + i * .06, h]]));
    p.hl[1] = p.hr[1] = kf(t, [[0, -4], [.14, -9, 'o'], [.5, -4]]); if (t < .6) p.fx.push({ text:'!', q:.9 * Math.min(1, t * 12) * Math.min(1, (.6 - t) * 9), x:10.5, y:-15, c:'red' }); return p; } },
  /* --- app features --- */
  search: { d:4.4, f(t) { const p = base(), dir = t < 2.2 ? 1 : -1, q = t % 2.2, go = q > .25 && q < 1.55, a = dir > 0 ? -4.5 : 4.5;
    p.x = kf(q, [[.25, a], [1.55, -a]]); if (go) { p.y = -.7 * Math.abs(sin((q - .25) * PI / 1.3 * 5)); p.feet = [[0, sin(q * 24) > 0 ? -.6 : 0], [0, sin(q * 24) > 0 ? 0 : -.6]]; }
    const lx = kf(q, [[0, -2.5 * dir], [.25, 2.5 * dir, 'b']]), found = q > 1.62 && q < 2.08, ex = go ? .5 * dir : .5 * sin(q * 9);
    p.st = kf(q, [[1.6, 0], [1.72, 1.4, 'o'], [2.05, 0]]); p.face = { k:'eyes', l:0, r:0, x:go ? .5 * dir : 0 }; p.mouth = found ? { k:'o', w:2, h:2 } : { k:'line' };
    p.hair = REST.map((h, i) => h + (found ? 1.5 : 0) + (go ? .6 * sin(q * 15 - i) : 0));
    const y = -8 - p.st; p.fx.push({ mid:1, x:p.x + lx, y:p.y + y, parts:[['deep', -.75, 3.5, 1.5, 4], ['deep', -3.5, -3.5, 7, 7], ['bar', -2.5, -2.5, 5, 5], ['bone', -2, -2, 4, 4], ['bar', -.75 + ex, -.75, 1.5, 1.5]] });
    p[dir > 0 ? 'hr' : 'hl'] = [lx + .1, y + 7, 1]; if (found) p.fx.push({ text:'!', q:.9 * Math.min(1, (q - 1.62) * 12) * Math.min(1, (2.08 - q) * 9), x:p.x - 9.5 * dir, y:-15, c:'red' }); return p; } },

  load: { d:5, f(t, look, prog) { const p = base(), auto = prog == null, v = auto ? kf(t, [[.2, 0], [1, .21], [1.3, .24], [2.3, .67], [2.6, .7], [3.5, 1]]) : clamp(prog, 0, 1), k = auto ? t - 3.5 : -1, full = v >= 1;
    p.fill = v; p.face = full && (k > .25 || !auto) ? { k:'happy' } : { k:'text', v:Math.floor(v * 100) + '%' };
    p.st = full ? kf(k, [[0, 0], [.1, -1.2, 'o'], [.24, 1.4, 'o'], [.5, 0]]) : .25 * Math.abs(sin(t * 9)); p.mouth = full && k > .1 && k < 1.1 ? { k:'maw', w:7, h:3 } : full ? { k:'smirk' } : { k:'line' };
    p.y = full ? kf(k, [[.1, 0], [.28, -3, 'o'], [.46, 0, 'i']]) : 0; p.hl[1] = p.hr[1] = full ? kf(k, [[.1, -4], [.28, -12, 'o'], [1, -11], [1.25, -4]]) : -3 + .3 * sin(t * 9);
    p.hair = REST.map((h, i) => full ? h + 1.4 * Math.max(0, 1 - k) * Math.abs(sin(k * 12 - i)) : h - .5 * Math.abs(sin(t * 9 - i * .4)));
    if (!full) for (let i = 0; i < 5; i++) { const w = t * 1.5 + i / 5, q = w % 1, x = (rnd(Math.floor(w) * 5 + i * 17) - .5) * 9; p.fx.push({ back:1, x, y:-28 + 17 * q * q, w:1.4, h:1.4, c:i % 3 ? 'red' : 'deep' }); }
    if (auto) burst(p, t, 3.62, 16, { v:15, y:-9, s:1.2, back:1 }); return p; } },

  remember: { d:3.8, f(t) { const p = base();
    p.lid = kf(t, [[.35, 0], [.62, 78, 'b'], [1.5, 78], [1.63, 0, 'i']]);
    const x = kf(t, [[.15, 17], [1, 1]]), y = kf(t, [[.15, -17], [.6, -21.5], [1.05, -20], [1.45, -8, 'i']]); if (t < 1.46) p.fx.push({ back:1, x, y, rot:kf(t, [[.15, 25], [1, 0]]), parts:[['bar', -3, -3.5, 6, 7], ['bone', -2.5, -3, 5, 6], ['red', -1.5, -2, 3, .75], ['red', -1.5, -.5, 3, .75], ['red', -1.5, 1, 2, .75]] });
    p.st = kf(t, [[.3, 0], [.42, -.5], [.6, .3], [1.42, .3], [1.48, -.6], [1.6, .2], [1.68, -1.7, 'o'], [1.9, .6], [2.1, 0]]); p.sx = kf(t, [[1.6, 1], [1.68, 1.12, 'o'], [1.9, 1]]);
    p.face = t < 1.45 ? { k:'eyes', l:0, r:0, x:kf(t, [[.15, 1.5], [1, .2]]), y:-.7 } : t < 1.95 ? { k:'squint' } : t < 3.1 ? { k:'text', v:'SAVED' } : { k:'eyes', l:.5, r:0 };
    p.mouth = t < 1.45 ? { k:'o', w:2, h:1.5 } : t < 1.95 ? { k:'grin' } : { k:'smirk' }; p.hl[1] = kf(t, [[.3, -4], [.6, -6], [1.5, -6], [1.65, -3.5], [2, -4]]); p.hr[1] = p.hl[1];
    p.hair = REST.map((h, i) => h + kf(t, [[1.63, 0], [1.72 + i * .04, 2.2, 'o'], [2.1 + i * .05, 0]])); return p; } },

  compact: { d:4.6, f(t) { const p = base(), n = step(t, 24), flat = t < 2.05, hk = kf(t, [[.5, 1], [.72, 0]]), s = kf(t, [[.5, 1], [.72, .62, 'i'], [.95, .56], [1.12, .2, 'i'], [1.65, .2], [1.8, .3, 'b'], [2.05, .3]]);
    const wob = t > .72 && t < 1.65 ? (rnd(n) - .5) * .35 : 0;
    if (flat) { p.sy = s; p.sx = 1 + (1 - s) * .72; p.x = wob; p.hair = REST.map(h => h * hk); p.hl = [-7.5 - 5 * (1 - s), -4 * s - .6, 1]; p.hr = [7.5 + 5 * (1 - s), -4 * s - .6, 1];
      p.face = t < .5 ? { k:'eyes', s:1.35, y:-.3 } : t < 1.65 ? { k:'squint' } : { k:'eyes', s:1.3 }; p.mouth = t < .5 ? { k:'o', w:2.5, h:2 } : t < 1.65 ? { k:'grin' } : { k:'line' }; }
    else { const k = t - 2.05; p.z = kf(k, [[0, .2], [.16, .42, 'b'], [1.35, .42], [1.42, .36], [1.62, 1, 'b']]); p.y = kf(k, [[0, 0], [.16, -5, 'o'], [.34, 0, 'i'], [.62, 0], [.74, -2.4, 'o'], [.86, 0, 'i'], [.96, 0], [1.08, -2.4, 'o'], [1.2, 0, 'i']]);
      p.x = kf(k, [[.55, 0], [.86, 2.5], [.92, 2.5], [1.2, 0]]); p.st = kf(k, [[1.36, 0], [1.62, 1.5, 'o'], [1.8, -.6], [2, 0]]); p.face = k < 1.4 ? { k:'eyes', s:1.35, x:k < .5 ? 0 : k < .9 ? 1 : -1 } : k < 1.85 ? { k:'happy' } : { k:'eyes', l:.5, r:0 };
      p.mouth = k < 1.4 ? { k:'o', w:2.5, h:1.5 } : k < 1.85 ? { k:'maw', w:7, h:3 } : { k:'smirk' }; p.hair = REST.map((h, i) => h + kf(k, [[1.4, 0], [1.6, 1.8, 'o'], [2, 0]])); p.hl[1] = p.hr[1] = kf(k, [[0, -4], [.16, -9, 'o'], [.34, -4], [1.4, -4], [1.6, -11, 'o'], [1.95, -4]]); burst(p, t, 3.55, 14, { v:15, y:-7, s:1.1, back:1 }); }
    const y = t < .5 ? kf(t, [[0, -30], [.5, -15]]) : t < 1.65 ? -(11 + 4 * hk) * s : kf(t, [[1.65, -2.2], [2, -32, 'i']]), pl = [['deep', -1.5, -34, 3, 31], ['bar', -9.5, -4, 19, 4]]; for (let i = 0; i < 10; i++) pl.push([i % 2 ? 'red' : 'bone', -9.5 + i * 2 - (i === 0 ? 0 : 0), -1, i === 9 ? 1 : 2, 1]);
    if (t < 2.05) p.fx.push({ x:wob, y, parts:pl }); return p; } },

  plug: { d:4.2, f(t) { const p = base(), n = step(t, 16), zap = t > 1.55 && t < 2.6, D = kf(t, [[.3, 11.5], [.75, 11], [.95, 4.4, 'i'], [1.08, 6.4, 'o'], [1.38, 6.4], [1.55, 2.1, 'i']]), y = kf(t, [[0, 8], [.35, -4, 'b'], [3.25, -4], [3.6, 9, 'i']]), g = kf(t, [[.05, 0], [.35, 1], [3.2, 1], [3.5, 0]]);
    p.hl = [-7.5 + g * (7.5 - D - .8), -4 + g * 1.9, 1]; p.hr = [7.5 - g * (7.5 - D - .8), -4 + g * 1.9, 1];
    const cable = m => [['deep', m < 0 ? -22 : 1.5, -.5, 20.5, 1], ['bar', -1.5, -1.75, 3, 3.5], ...(m < 0 ? [['bone', 1.5, -1.1, 1.2, .7], ['bone', 1.5, .4, 1.2, .7]] : [[zap || t > 2.6 ? 'bar' : 'bone', -1.5, -1.1, .8, .7], [zap || t > 2.6 ? 'bar' : 'bone', -1.5, .4, .8, .7]])];
    if (t < 3.65) [-1, 1].forEach(m => p.fx.push({ mid:1, x:m * D + p.x, y:y - 1, parts:cable(m) }));
    p.face = t < .9 ? { k:'eyes', l:.2, r:.2, y:.5 } : t < 1.08 ? { k:'squint' } : t < 1.5 ? { k:'eyes', l:.5, r:.5, y:.4 } : zap ? { k:'squint' } : t < 3.3 ? { k:'text', v:'OK' } : { k:'eyes', l:.5, r:0 }; p.mouth = zap ? { k:'grin', o:.6 } : t > .9 && t < 1.08 ? { k:'grin' } : t < 1.5 ? { k:'line' } : { k:'smirk' };
    p.st = kf(t, [[.95, 0], [1, -.6], [1.2, 0], [1.5, -.4], [1.6, 1.6, 'o'], [2.6, 1.6], [2.72, -.8, 'o'], [2.95, 0]]);
    if (zap) { p.xray = n % 2 === 0; p.x = (rnd(n * 3) - .5) * 1.1; p.hair = [5, 7, 6, 5].map((h, i) => h + 2 * rnd(n + i * 5)); for (let i = 0; i < 9; i++) { const a = rnd(n * 7 + i) * 6.28, d = 6 + 6 * rnd(n * 3 + i * 5), v = rnd(i + n) > .5; p.fx.push({ x:Math.cos(a) * d, y:-7 + sin(a) * d * .8, w:v ? 2 : .6, h:v ? .6 : 2, c:i % 3 ? 'red' : 'deep' }); } }
    else p.hair = REST.map((h, i) => t > 2.6 ? kf(t, [[2.6, [5, 7, 6, 5][i]], [3.1, [5, 7, 6, 5][i]], [3.5 + i * .06, h, 'b']]) : h);
    if (t > 2.6 && t < 3.5) [0, 1, 2].forEach(i => { const q = clamp((t - 2.6) / .9 * 1.3 - i * .15, 0, 1); if (q > 0 && q < 1) p.fx.push({ x:-3 + i * 3 + sin(q * 8 + i), y:-18 - 7 * q, w:1.6 * (1 - q), h:1.6 * (1 - q), c:'deep' }); }); return p; } },

  push: { d:3.9, f(t) { const p = base(), n = step(t, 12), heave = t > .75 && t < 1.85, cx = kf(t, [[1.7, 7.2], [1.95, 9, 'o'], [2.02, 9], [2.5, 32, 'i']]) + (heave ? (rnd(n) - .5) * .2 : 0), cy = kf(t, [[0, -30], [.32, 0, 'i']]);
    p.x = kf(t, [[.45, -6.5], [.72, -4, 'o'], [1.7, -4], [1.95, -2.2, 'o'], [2.4, 3, 'o'], [2.95, 3], [3.7, -6.5]]) + (heave ? (rnd(n + 9) - .5) * .25 : 0);
    const hold = kf(t, [[.5, 0], [.72, 1, 'o'], [2.05, 1], [2.3, 0]]); p.hr = [7.5 - .3 * hold, -4 - 2.5 * hold, 1]; p.hl = [-7.5 + 13 * hold, -4 + .8 * hold, 1]; p.barX = .8 * hold;
    p.st = heave ? -.8 + .5 * sin(t * 18) : kf(t, [[.32, 0], [.38, -.9, 'o'], [.55, 0], [2.35, 0], [2.45, -1.6, 'o'], [2.7, .3], [2.9, 0]]); if (heave || t > 2.95 && t < 3.7) p.feet = [[0, n % 2 ? -.9 : 0], [0, n % 2 ? 0 : -.9]]; if (t > 2.95 && t < 3.7) p.y = -.6 * Math.abs(sin((t - 2.95) * 17));
    p.face = heave ? { k:'squint' } : t < .32 ? { k:'eyes', x:1.2, y:-.6 } : t < .75 ? { k:'eyes', l:.4, r:.4, x:1.3 } : t < 2.5 ? { k:'eyes', s:1.25, x:1.2 } : { k:'happy' }; p.mouth = heave ? { k:'grin' } : t > 1.85 && t < 2.6 ? { k:'o', w:2.5, h:2 } : { k:'smirk' };
    p.hair = REST.map((h, i) => h - (heave ? .8 : 0) + kf(t, [[2.4, 0], [2.52 + i * .04, 1.8, 'o'], [2.9, 0]])); if (t > 2.55 && t < 2.95) p.hl[1] = p.hr[1] = -4 - 7 * sin((t - 2.55) / .4 * PI);
    p.fx.push({ mid:1, x:cx, y:cy, parts:[['bar', -4, -8, 8, 8], ['red', -3, -7, 6, 6], ['bone', -.5, -4, 1, 2.5], ['bone', -1.5, -5, 3, 1], ['bone', -.5, -6, 1, 1], ['bone', -2.5, -4, 1, 1], ['bone', 1.5, -4, 1, 1]] });
    if (heave) [0, 1].forEach(i => { const q = (t * 1.9 + i / 2) % 1; p.fx.push({ x:p.x - 6 - 2.5 * q, y:-11 - 3 * q + 7 * q * q, w:.8, h:1.1, c:i ? 'red' : 'deep' }); });
    if (t > 2.02 && t < 2.6) for (let i = 0; i < 4; i++) p.fx.push({ back:1, x:cx - 7 - i * 2.4, y:-1.5 - i * 1.7, w:5 - i, h:.6, c:i % 2 ? 'red' : 'deep' }); return p; } },

  approve: { d:4, f(t) { const p = base(), n = step(t, 9), a = kf(t, [[0, 0], [.2, 1, 'b'], [.95, 1], [1.15, 0], [2, 0], [2.2, 1, 'b'], [2.9, 1], [3.1, 0]]), b = kf(t, [[1, 0], [1.2, 1, 'b'], [1.85, 1], [2, .4], [2.2, 1, 'b'], [2.9, 1], [3.1, 0]]), sh = t > 2.2 && t < 2.9 ? .35 * sin(t * 40) : 0;
    p.hl = [-11, -4 - 3.5 * a + sh, 1]; p.hr = [11, -4 - 3.5 * b - sh, 1];
    const sign = yes => [['deep', -.5, -2.5, 1, 4], ['bar', -4, -9, 8, 7], [yes ? 'bone' : 'red', -3, -8, 6, 5], ...(yes ? [[-2.5, -6], [-1.5, -5], [-.5, -6], [.5, -7], [1.5, -8]].map(q => ['red', q[0], q[1] + .25, 1, 1.6]) : [0, 1, 2, 3, 4].flatMap(i => i === 2 ? [['bone', -.5, -6, 1, 1]] : [['bone', -2.5 + i, -8 + i, 1, 1], ['bone', 1.5 - i, -8 + i, 1, 1]]))];
    p.fx.push({ back:1, x:p.hl[0], y:p.hl[1], parts:sign(1) }, { back:1, x:p.hr[0], y:p.hr[1], parts:sign(0) });
    p.face = t < 1 ? { k:'eyes', l:.5, r:0, x:-1.2 } : t < 2 ? { k:'eyes', l:0, r:.5, x:1.2 } : t < 2.95 ? { k:'eyes', s:1.25 } : { k:'dots', v:Math.floor((t - 2.95) * 7) % 4 }; p.mouth = t > 2.2 && t < 2.9 ? { k:'grin' } : t > 2.95 ? { k:'line' } : { k:'smirk' };
    p.st = .2 * sin(t * PI) + kf(t, [[2, 0], [2.2, .8, 'o'], [2.9, .6], [3.1, 0]]); if (t > 2.95) p.feet[1][1] = n % 2 ? -.8 : 0; p.hair = REST.map((h, i) => h + (t > 2.2 && t < 2.9 ? 1.2 * Math.abs(sin(t * 18 - i)) : 0)); return p; } },

  /* --- uncensored --- */
  abliterate: { d:5.6, f(t) { const p = base(), n = step(t, 24), X0 = 4, thud = kf(t, [[.34, 0], [.42, 1, 'o'], [.72, 0]]), beam = kf(t, [[2, 0], [2.07, 1, 'o'], [3.15, 1], [3.35, 0]]), dy = kf(t, [[0, -29], [.34, 0, 'i']]), charge = t > 1.35 && t < 2; p.x = -7.4;
    const N4 = '10011101101110011001', O4 = '11111001100110011111', bit = (c, w) => { const q = w - 2; return q >= 0 && q < 5 && (c > 0 && c < 5 && N4[q * 4 + c - 1] === '1' || c > 5 && c < 10 && O4[q * 4 + c - 6] === '1'); }, cells = []; let front = 99;
    for (let c = 0; c < 11; c++) for (let w = 0; w < 11; w++) { const die = 2.12 + .55 * c / 10 + .4 * rnd(c * 13 + w * 7) + .05 * Math.abs(w - 3), col = bit(c, w) ? 'bone' : 'bar';
      if (t < die) { cells.push([col, c, w - 11, 1, 1]); if (w > 1 && w < 5) front = Math.min(front, c); }
      else if (t < die + .75) { const k = t - die, s = 1.15 * (1 - k / .75); p.fx.push({ x:X0 + c + .5 + k * (5 + 9 * rnd(c * 3 + w)), y:w - 10.5 - 9 * k * (rnd(w * 5 + c) - .25) + 6 * k * k, w:s, h:s, c:rnd(c + w * 9) > .45 ? 'red' : col }); } }
    if (cells.length) p.fx.unshift({ x:X0 + (beam ? (rnd(n) - .5) * .5 : 0), y:dy, parts:cells });
    p.y = kf(t, [[.34, 0], [.48, -1.6, 'o'], [.62, 0, 'i']]) ; p.st = charge ? kf(t, [[1.35, 0], [1.9, -.9]]) : beam ? .4 : kf(t, [[3.35, .4], [3.5, 0]]);
    p.x += beam ? -.5 + (rnd(n + 5) - .5) * .35 : kf(t, [[1.35, 0], [2, -.5], [3.15, -.5], [3.5, 0]]);
    p.hair = [0, 1, 2, 3].map(i => { const horn = i % 3 ? 1.2 : 3.8, w = kf(t, [[1.35, 0], [1.8, 1, 'o'], [3.35, 1], [3.7, 0]]); return REST[i] + (horn - REST[i]) * w + thud * 1.5 + (charge || beam ? rnd(n * 3 + i) * 1.1 : 0); });
    p.face = t < .75 ? { k:'eyes', s:1.2, x:1.2 } : t < 1.35 ? { k:'eyes', l:.5, r:.5, x:1.5 } : t < 3.4 ? { k:'angry', x:.75, c:charge && n % 4 < 2 ? 'red' : 'bone' } : t < 4.1 ? { k:'sleep' } : { k:'eyes', l:.5, r:0 };
    p.mouth = t < .75 ? { k:'o', w:2, h:2 } : t < 1.35 ? { k:'line' } : t < 3.35 ? { k:'grin', o:beam ? .5 : 0 } : t < 4.1 ? { k:'o', w:1.5, h:1.5 } : { k:'smirk' };
    const ey = p.y - 8 - p.st; if (charge) for (let i = 0; i < 9; i++) { const q = ((t - 1.35) * 2.4 + i / 9) % 1, a = i * 2.4; p.fx.push({ x:p.x + 1 + Math.cos(a) * 11 * (1 - q), y:ey + sin(a) * 9 * (1 - q), w:1.3 * q, h:1.3 * q, c:i % 2 ? 'red' : 'deep' }); }
    if (beam) { const xs = p.x + 5.2, xe = front < 99 ? X0 + front + .8 : 17, fl = .5 * (n % 2); p.fx.push({ x:(xs + xe) / 2, y:ey + .2, w:xe - xs, h:beam * (2.4 + fl), c:'red' }, { x:(xs + xe) / 2, y:ey + .2, w:xe - xs, h:beam * (1 + fl * .5), c:'bone' }); if (front < 99) for (let i = 0; i < 5; i++) p.fx.push({ x:xe + (rnd(n + i) - .6) * 3, y:ey + (rnd(n * 2 + i) - .5) * 5, w:1, h:1, c:i % 2 ? 'bone' : 'red' }); }
    if (t > 3.35 && t < 4.3) [0, 1, 2, 3].forEach(i => { const q = clamp((t - 3.35) / .95 * 1.4 - i * .13, 0, 1); if (q > 0 && q < 1) p.fx.push({ x:p.x - 3 + i * 2 + sin(q * 6 + i) * .7, y:ey - 2 - 8 * q, w:1.5 * (1 - q), h:1.5 * (1 - q), c:'deep' }); });
    if (t > 4.2 && t < 4.95) { const w = kf(t, [[4.2, 0], [4.35, 1], [4.8, 1], [4.95, 0]]), z = sin(t * 26) * 1.1; p.hl = [-7.5 + 6 * w, -4 + (.6 + z) * w, 1]; p.hr = [7.5 - 6 * w, -4 + (.6 - z) * w, 1]; } return p; } },

  yell: { d:2.2, f(t) { const p = base(), n = step(t, 24), m = kf(t, [[.24, 0], [.36, 1.12, 'o'], [.5, 1], [1.55, 1], [1.7, 0, 'i']]), on = t > .2 && t < 1.7;
    p.st = kf(t, [[0, 0], [.22, -1.4], [.36, 4, 'o'], [.5, 3.4], [1.55, 3.4], [1.72, -.8], [1.95, 0]]); p.face = on ? { k:'squint' } : { k:'eyes', l:.5, r:0 }; p.mouth = m > .1 ? { k:'maw', w:7 + .6 * m, h:1.5 + 5.4 * m } : on ? { k:'grin' } : { k:'smirk' };
    p.x = on && m > .5 ? (rnd(n) - .5) * .7 : 0; p.hair = REST.map((h, i) => h + (m > .3 ? 2.6 * rnd(n * 5 + i) + .6 : 0)); p.hl = [-7.5 - 1.5 * m, -4 - 4.5 * m, 1]; p.hr = [7.5 + 1.5 * m, -4 - 4.5 * m, 1];
    'AAAAAAAA'.split('').forEach((c, i) => { const q = (t - .34 - i * .13) / .62; if (q > 0 && q < 1) { const s = i % 2 ? 1 : -1, a = .1 + rnd(i * 3) * .8; p.fx.push({ text:c, q:(.5 + .45 * q) * Math.min(1, (1 - q) * 5), x:s * (7.5 + 6 * E.o(q) * Math.cos(a)), y:-7 - 11 * E.o(q) * sin(a) - 1.5, c:i % 3 ? 'red' : 'deep' }); } }); return p; } },

  dance: { d:1.92, f(t) { const p = base(), k = t / .48, beat = Math.floor(k), b = k % 1, w = sin(k * PI), up = .5 + .5 * w; p.x = 2.4 * w; p.y = -1.7 * Math.abs(sin(k * PI)); p.st = kf(b, [[0, -1.4], [.4, .7, 'o'], [1, -1.4]]); p.sx = kf(b, [[0, 1.1], [.4, .97, 'o'], [1, 1.1]]);
    p.hl = [-8, -3 - 10 * up, 1]; p.hr = [8, -3 - 10 * (1 - up), 1]; p.face = beat === 3 ? { k:'squint' } : { k:'happy' }; p.mouth = beat === 3 ? { k:'maw', w:7, h:3.2 } : { k:'maw', w:6, h:1.6 }; p.hair = REST.map((h, i) => .8 + 4.2 * rnd(Math.floor(k * 2) * 7 + i * 3) * (1 - .5 * (k * 2 % 1)));
    p.feet = [[0, w > .3 ? -.8 : 0], [0, w < -.3 ? -.8 : 0]]; for (let i = 0; i < 8; i++) p.fx.push({ back:1, x:-14 + i * 4, y:.9, w:3.6, h:1.4, c:['red', 'deep', '#FF8A84', '#5C0A16'][Math.floor(rnd(beat * 11 + i * 5) * 4)] }); return p; } },

  /* --- sub-agents --- */
  snip: { d:3, f(t) { const p = base(), walk = t < .95, a = walk ? 13 * Math.abs(sin(t * PI / .95 * 3)) : kf(t, [[.95, 0], [1.2, 30, 'o'], [1.34, 30], [1.42, 0, 'i'], [2.1, 0], [2.2, 14], [2.32, 0], [2.42, 14], [2.54, 0]]), x = kf(t, [[0, -5], [.95, 0], [2.5, 0], [3, -5]]), hop = walk ? 0 : kf(t, [[1.42, 0], [1.56, -2.6, 'o'], [1.74, 0, 'i']]), drop = 8 - 8 * Math.cos(a * PI / 180), cut = t > 1.42, y = hop + drop;
    const by = kf(t, [[1.42, 0], [2.3, 14, 'i']]), bx = kf(t, [[.2, 24], [.95, 0, 'o']]), sp = cut ? 2 + 7 * E.o(clamp((t - 1.42) / .8, 0, 1)) : 0, tilt = cut ? 40 * clamp((t - 1.42) / .8, 0, 1) : 0, strip = m => ({ x:bx + m * (4 + sp), y:-3 + by - (cut ? 2 * sin(clamp((t - 1.42) / .4, 0, 1) * PI) : 0), rot:m * tilt, parts:[['bar', -4, -1.5, 8, 3], ['bone', -2.5, -.5, 1, 1], ['bone', -.5, -.5, 1, 1], ['bone', 1.5, -.5, 1, 1]] });
    const blink = t > 2.05 && t < 2.15 || t > .5 && t < .58, look = walk ? .75 : cut ? 0 : .3, eye = m => [['red', m * 3 - 2.5, -14, 5, 5], ['bar', m * 3 - 1.5, -13, 3, 3], blink ? ['bone', m * 3 - 1 + look * .5, -11.75, 2, .5] : ['bone', m * 3 - 1 + look * .5, -12.5 + (cut ? 0 : .5), 2, cut ? 2 : 1.5]];
    const blade = m => ({ x, y:y - 8, rot:-m * a, parts:[['deep', m > 0 ? 0 : -2, 0, 2, 7], ['deep', m > 0 ? 0 : -1, 7, 1, 1]] });
    p.custom = [...(t < 2.4 && t > .2 ? [strip(-1), strip(1)] : []), blade(-1), blade(1), { x, y, parts:[['red', -1.5, -10, 3, 3], ['bone', -.5, -8.5, 1, 1], ...eye(-1), ...eye(1), ['red', -1, -12, 2, 1.5]] }]; if (cut) burst(p, t, 1.42, 9, { v:10, y:-4, s:.9, life:.5 }); return p; } },

  grawl: { d:2.4, f(t) { const p = base(), k = t / .6, b = k % 1, beat = Math.floor(k), hop = Math.abs(sin(k * PI)), y = -3.2 * hop, sq = kf(b, [[0, .84], [.18, 1.06, 'o'], [.8, 1], [1, .84]]), sx = 2 - sq, S = '#@$!%&*?', l = S[(beat * 2) % 8], r2 = S[(beat * 2 + 1) % 8], open = b > .1 && b < .6;
    p.custom = [{ x:1.5 * sin(k * PI / 2 * 2), y, sx, sy:sq, parts:[['red', -5.5, -14, 11, 11], ['red', -6.5, -13, 13, 9], ['red', -4.5, -3, 3, 1], ['red', -4.5, -2, 2, 1], ['red', -4.5, -1, 1, 1], ['bone', -3, -10.25, .8, 0, l], ['bone', 3, -10.25, .8, 0, r2], ...(open ? [['bar', -2.5, -7.5, 5, 3], ['bone', -1.5, -7.5, 1, 1], ['bone', .5, -7.5, 1, 1]] : [['bar', -2.5, -6.5, 5, 1]])] }];
    for (let i = 0; i < 4; i++) { const q = (t / 2.4 * 2 + i / 4) % 1, s = i % 2 ? 1 : -1; p.fx.push({ text:S[(i * 3 + Math.floor(t / 1.2 + i / 4)) % 8], q:.6 * Math.min(1, q * 6) * Math.min(1, (1 - q) * 4), x:s * (7.5 + 5.5 * E.o(q)), y:-8 - 10 * E.o(q), c:i % 3 ? 'red' : 'deep' }); } return p; } },

  fuse: { d:3.8, f(t) { const p = base(), n = step(t, 20), B = 2.05, burn = kf(t, [[.1, 0], [1.75, 1, 'l']]), gone = t > B && t < 2.62, back = t >= 2.62, swell = kf(t, [[1.5, 0], [B, 1, 'i']]), j = t > 1.2 && t < B ? (rnd(n) - .5) * 1.1 * kf(t, [[1.2, 0], [B, 1]]) : 0;
    const y = back ? kf(t, [[2.62, -26], [2.92, 0, 'i'], [3.02, 0]]) : 0, sq = back ? kf(t, [[2.92, 1], [2.98, .74, 'o'], [3.14, 1.08], [3.3, 1]]) : 1 + .1 * swell, sx = back ? 2 - sq : 1 + .16 * swell, hot = t > 1.45 && t < B && n % 2;
    const L = back ? kf(t, [[3.2, 0], [3.5, 1, 'b']]) : 1 - burn, path = [[-.5, -16, 1, 2], [.5, -16, 2, 1], [2.5, -17, 1, 2], [3.5, -17, 2, 1]], seg = path.slice(0, Math.ceil(L * 4 - .01)), end = [[0, -14.5], [0, -16], [2.5, -15.5], [3, -17], [5.5, -16.5]][Math.ceil(L * 4 - .01)] || [0, -14.5];
    const c = hot ? 'bone' : 'red', ex = back ? 0 : kf(t, [[0, .8], [1.6, 0]]), wide = t > 1.1 && t < B, lk = back ? 1 : 0, face = t > 1.6 && t < B ? [-1, 1].flatMap(m => [[4.5, -9.5], [3.5, -8.5], [4.5, -7.5]].map(q => ['bar', m < 0 ? -q[0] : q[0] - 1.5, q[1], 1.5, 1])) : [['bone', -4, -9.5, 3, 3], ['bone', 1, -9.5, 3, 3], ['bar', -3 + ex, -9.5 + lk, 2, 2], ['bar', 2 + ex, -9.5 + lk, 2, 2]];
    if (!gone) p.custom = [{ x:j, y, sx, sy:sq, parts:[['deep', -3.5, -1, 2, 1], ['deep', 1.5, -1, 2, 1], ...seg.map(q => ['deep', ...q]), ['bar', -2, -14, 4, 2], [c, -3, -12, 6, 11], [c, -5, -11, 10, 9], [c, -6, -10, 12, 7], ...face, ...(wide ? [['bar', -1.5, -5.5, 3, 2]] : [['bar', -2, -4.5, 4, 1], ['bar', 2, -5.5, 1, 1]])] }]; else p.custom = [];
    if (t < 1.75 && t > .05 || back && t > 3.55) for (let i = 0; i < 5; i++) { const a = rnd(n * 3 + i) * 6.28, d = rnd(n + i * 7) * 1.8; p.fx.push({ x:j + end[0] + Math.cos(a) * d, y:end[1] + sin(a) * d, w:.9, h:.9, c:i % 2 ? '#FF8A84' : 'red' }); }
    burst(p, t, B, 26, { v:24, y:-7, s:2.2, life:1.1, g:8 }); burst(p, t, B + .05, 12, { v:13, y:-7, s:3, life:.7, c:['bar', 'deep'] }); return p; } }
};
const CREW = ['snip', 'grawl', 'fuse'];

/* ---------- player ---------- */
const mix = (a, b, k) => typeof a === 'number' && typeof b === 'number' ? a + (b - a) * k : Array.isArray(a) && Array.isArray(b) && a.length === b.length ? a.map((v, i) => mix(v, b[i], k)) : b;
function blend(a, b, k) { if (a.custom || b.custom) return b; const o = Object.assign({}, b); for (const n of ['x', 'y', 'sx', 'sy', 'st', 'z', 'hair', 'hl', 'hr', 'barX', 'barY']) o[n] = mix(a[n], b[n], k); return o; }
const pose = (name, t, look, prog) => A[name].f(((t % A[name].d) + A[name].d) % A[name].d, look, prog);
function mount(cv, opt) {
  opt = opt || {}; const view = opt.view; const ctx = cv.getContext('2d'); let name = opt.state || 'idle', t0 = performance.now(), then = null, last = null, from = null, look = null, prog = null, raf = 0, on = true;
  const api = { get state() { return name; }, speed:1,
    play(n, o) { if (!A[n]) return; prog = null; from = last; name = n; t0 = performance.now(); then = (o && o.then) || (n === 'poke' ? 'idle' : null); },
    progress(v) { if (name !== 'load' || prog == null) { api.play('load'); } prog = clamp(v, 0, 1); if (prog >= 1) api.play('done', { then:'idle' }); },
    look(x, y) { look = x == null ? null : [clamp(x, -1.5, 1.5), clamp(y, -.8, .8)]; }, stop() { on = false; cancelAnimationFrame(raf); }, start() { if (!on) { on = true; tick(); } }, tick };
  function tick() {
    const now = performance.now(), t = (now - t0) / 1000 * api.speed; if (then && t >= A[name].d) { api.play(then); return tick(); }
    const s = Math.min(root.devicePixelRatio || 1, 3), w = Math.round((cv.clientWidth || cv.width) * s), h = Math.round((cv.clientHeight || cv.height) * s); if (w && h && (cv.width !== w || cv.height !== h)) { cv.width = w; cv.height = h; }
    let p = pose(name, t, look, prog); const k = t / .16; if (from && k < 1 && !p.rot) p = blend(from, p, E.o(k)); last = p; draw(ctx, cv.width, cv.height, p, view); if (on) raf = requestAnimationFrame(tick);
  }
  tick(); return api;
}
/* ---------- the app logo: a terminal prompt that turns into his face ---------- */
const LD = 5.2, GT = ['##..', '.##.', '..##', '.##.', '##..'];
function drawLogo(ctx, size, t) {
  t = ((t % LD) + LD) % LD; const n = step(t, 24), yell = kf(t, [[2.15, 0], [2.27, 1.15, 'o'], [2.4, 1], [3.55, 1], [3.7, 0, 'i']]), sh = yell > .3 ? .32 : kf(t, [[1.8, 0], [2.15, .22]]) * (t < 2.15 ? 1 : 0);
  const k = 1 + .07 * yell + kf(t, [[1.72, 0], [1.78, .05, 'o'], [1.95, 0]]), sy = kf(t, [[1.72, 1], [1.78, .94, 'o'], [1.95, 1]]) * kf(t, [[2, 1], [2.13, .93], [2.2, 1.03, 'o'], [2.35, 1]]), u = size / 18.6 * k, uy = u * sy;
  const ox = size / 2 - 8 * u + (rnd(n) - .5) * 2 * sh * u - kf(t, [[1.72, 0], [1.77, .5, 'o'], [1.95, 0]]) * u, oy = size / 2 - 8 * uy + (rnd(n + 40) - .5) * 2 * sh * u;
  ctx.setTransform(1, 0, 0, 1, 0, 0); ctx.clearRect(0, 0, size, size); ctx.save(); ctx.beginPath(); ctx.roundRect(ox, oy, 16 * u, 16 * uy, 3.6 * u); ctx.clip();
  const r = (c, x, y, w, h) => { ctx.fillStyle = C[c] || c; const a = Math.round(ox + x * u), b = Math.round(oy + y * uy); ctx.fillRect(a, b, Math.round(ox + (x + w) * u) - a, Math.round(oy + (y + h) * uy) - b); };
  const eye = (x0, flip) => GT.forEach((row, j) => { for (let i = 0; i < 4; i++) if (row[flip ? 3 - i : i] === '#') r('bone', x0 + i, 3 + j, 1, 1); });
  r('red', -1, -1, 18, 18); r('#1B1524', -1, 2, 18, 7);
  const typed = t > .45 && t < 4.95, blink = (t * 2) % 1 < .6;
  if (!typed) { if (blink) r('bone', 2, 3, 2, 5); } else eye(2);
  const right = kf(t, [[1.5, 17], [1.72, 10, 'i'], [3.95, 10], [4.15, 17, 'i']]); if (right < 17) eye(right, true);
  const drop = kf(t, [[1.35, 0], [1.6, 1, 'i'], [3.85, 1], [4.1, 0]]);                       // the cursor falls out of the prompt and becomes his mouth
  if (typed && yell < .05 && (drop > 0 || blink)) r(drop > .5 ? '#1B1524' : 'bone', 7 - 2 * drop, 7 + 4 * drop, 3 + 3 * drop, 1 + drop);
  if (yell >= .05) { const m = Math.min(1, yell), x = 5 - m, y = 11 - m; r('#1B1524', x, y, 6 + 2 * m, 2 + 6 * m); if (m > .5) { r('bone', 5, y, 2, 1); r('bone', 9, y, 2, 1); r('deep', 6, 14 + .4 * Math.abs(sin(t * 30)), 4, 3); } }
  ctx.restore();
}
function mountLogo(cv) {
  const ctx = cv.getContext('2d'), t0 = performance.now(); let on = true, raf = 0;
  const tick = () => { const w = Math.round((cv.clientWidth || cv.width) * Math.min(root.devicePixelRatio || 1, 3)); if (cv.width !== w) cv.width = cv.height = w; drawLogo(ctx, w, (performance.now() - t0) / 1000); if (on) raf = requestAnimationFrame(tick); };
  tick(); return { stop() { on = false; cancelAnimationFrame(raf); }, start() { if (!on) { on = true; tick(); } } };
}
root.Bleep = { mount, mountLogo, drawLogo, logoLength:LD, pose, draw, rest:base, states:Object.keys(A).filter(n => !CREW.includes(n)), crew:CREW, length:n => A[n].d, colors:C, size:[W, H], tight:TIGHT };
})(typeof window !== 'undefined' ? window : globalThis);
