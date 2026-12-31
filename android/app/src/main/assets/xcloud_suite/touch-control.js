/* xCloud Suite Touch Control v7.0.0 — Rebuilt from scratch
 * Clean, zero-dependency, synchronous Xbox Gamepad emulator + Shadow DOM touch overlay.
 * Floating / Follow-Finger analog sticks are STRICTLY OFF by default and mathematically
 * pinned to their home center coordinates unless explicitly enabled by the user.
 */
(function () {
  'use strict';
  if (window.__XCTOUCH_V7_LOADED__) return;
  window.__XCTOUCH_V7_LOADED__ = true;

  const STORE_KEY = '__xcs_touch_v7';

  // Percentage coordinates (center of each control relative to viewport width/height)
  const PRESET_POSITIONS = {
    standard: {
      lt: [10, 13], lb: [21, 13],
      rb: [79, 13], rt: [90, 13],
      view: [39, 11], guide: [50, 11], menu: [61, 11],
      lstick: [16, 48], l3: [9, 31], dpad: [24, 76],
      rstick: [74, 74], r3: [88, 36], abxy: [88, 66]
    },
    compact: {
      lt: [9, 12], lb: [19, 12],
      rb: [81, 12], rt: [91, 12],
      view: [41, 10], guide: [50, 10], menu: [59, 10],
      lstick: [15, 50], l3: [8.5, 33], dpad: [23, 76],
      rstick: [75, 75], r3: [89, 38], abxy: [89, 66]
    },
    shooter: {
      lt: [10, 13], lb: [21, 13],
      rb: [79, 13], rt: [89, 24],
      view: [39, 10], guide: [50, 10], menu: [61, 10],
      lstick: [15, 49], l3: [9, 32], dpad: [23, 76],
      rstick: [73, 60], r3: [88, 41], abxy: [88, 72]
    }
  };

  const DEFAULT_CFG = {
    enabled: true,
    visible: true,
    onlyInStream: true,    // Only show overlay inside active game stream (or Edit Mode)
    floatingLeft: false,   // STRICTLY FIXED by default (never moves/follows finger)
    floatingRight: false,  // STRICTLY FIXED by default
    editMode: false,
    haptics: true,
    opacity: 0.78,
    scale: 0.95,
    deadzone: 0.08,
    sensitivity: 1.0,
    preset: 'standard',
    theme: 'xbox',
    positionsVersion: 2,
    positions: clone(PRESET_POSITIONS.standard)
  };

  const THEMES = {
    xbox: {
      bg: 'rgba(18, 22, 28, 0.72)',
      border: 'rgba(255, 255, 255, 0.24)',
      active: 'rgba(34, 197, 94, 0.42)',
      activeBorder: '#4ade80',
      text: '#f1f5f9',
      ring: 'rgba(255, 255, 255, 0.22)',
      knob: 'rgba(241, 245, 249, 0.88)'
    },
    oled: {
      bg: 'rgba(0, 0, 0, 0.78)',
      border: 'rgba(255, 255, 255, 0.16)',
      active: 'rgba(255, 255, 255, 0.28)',
      activeBorder: '#ffffff',
      text: '#e2e8f0',
      ring: 'rgba(255, 255, 255, 0.15)',
      knob: 'rgba(255, 255, 255, 0.75)'
    },
    ghost: {
      bg: 'rgba(255, 255, 255, 0.08)',
      border: 'rgba(255, 255, 255, 0.28)',
      active: 'rgba(56, 189, 248, 0.35)',
      activeBorder: '#38bdf8',
      text: 'rgba(255, 255, 255, 0.9)',
      ring: 'rgba(255, 255, 255, 0.2)',
      knob: 'rgba(255, 255, 255, 0.72)'
    },
    crimson: {
      bg: 'rgba(28, 12, 16, 0.76)',
      border: 'rgba(244, 63, 94, 0.38)',
      active: 'rgba(244, 63, 94, 0.46)',
      activeBorder: '#fb7185',
      text: '#ffe4e6',
      ring: 'rgba(244, 63, 94, 0.28)',
      knob: 'rgba(251, 113, 133, 0.88)'
    }
  };

  function clone(obj) {
    return JSON.parse(JSON.stringify(obj));
  }

  function clamp(v, lo, hi) {
    return v < lo ? lo : (v > hi ? hi : v);
  }

  function loadCfg() {
    try {
      const raw = localStorage.getItem(STORE_KEY);
      if (raw) {
        const p = JSON.parse(raw);
        if (p && typeof p === 'object') {
          const out = Object.assign({}, DEFAULT_CFG, p);
          out.enabled = p.enabled === false ? false : true;
          out.visible = p.visible === false ? false : true;
          out.onlyInStream = p.onlyInStream === false ? false : true;
          out.floatingLeft = p.floatingLeft === true;
          out.floatingRight = p.floatingRight === true;
          out.editMode = p.editMode === true;
          out.haptics = p.haptics === false ? false : true;
          out.opacity = clamp(Number(p.opacity) || DEFAULT_CFG.opacity, 0.15, 1.0);
          out.scale = clamp(Number(p.scale) || DEFAULT_CFG.scale, 0.65, 1.35);
          out.deadzone = clamp(Number(p.deadzone ?? DEFAULT_CFG.deadzone), 0, 0.30);
          out.sensitivity = clamp(Number(p.sensitivity) || DEFAULT_CFG.sensitivity, 0.5, 2.0);
          out.preset = PRESET_POSITIONS[p.preset] ? p.preset : 'standard';
          out.theme = THEMES[p.theme] ? p.theme : 'xbox';
          const basePos = clone(PRESET_POSITIONS[out.preset]);
          out.positionsVersion = 2;
          if (Number(p.positionsVersion || 0) >= 2 && p.positions && typeof p.positions === 'object') {
            Object.keys(basePos).forEach((k) => {
              const pair = p.positions[k];
              if (Array.isArray(pair) && pair.length === 2 && isFinite(pair[0]) && isFinite(pair[1])) {
                basePos[k] = [clamp(Number(pair[0]), 4, 96), clamp(Number(pair[1]), 4, 96)];
              }
            });
          }
          out.positions = basePos;
          return out;
        }
      }
    } catch (_) {}
    return clone(DEFAULT_CFG);
  }

  let cfg = loadCfg();
  const listeners = new Set();

  function saveCfg() {
    try { localStorage.setItem(STORE_KEY, JSON.stringify(cfg)); } catch (_) {}
  }

  function vibrate(ms) {
    if (!cfg.haptics) return;
    try { if (navigator.vibrate) navigator.vibrate(ms || 8); } catch (_) {}
  }

  // ==================== Standard Xbox Gamepad API Emulator ====================
  const btnPressed = new Array(17).fill(false);
  const btnValue = new Array(17).fill(0);
  const axesState = [0, 0, 0, 0];
  let gpTimestamp = performance.now();

  const virtualGamepad = {
    id: 'Xbox Wireless Controller (STANDARD GAMEPAD Vendor: 045e Product: 0b12)',
    index: 0,
    connected: false,
    mapping: 'standard',
    get timestamp() { return gpTimestamp; },
    get axes() { return axesState.slice(); },
    get buttons() {
      return btnPressed.map((p, i) => ({
        pressed: p,
        touched: p || btnValue[i] > 0.01,
        value: btnValue[i]
      }));
    },
    vibrationActuator: null,
    hapticActuators: []
  };

  function touchTimestamp() {
    gpTimestamp = performance.now();
  }

  function setButton(idx, down, val) {
    const v = down ? (typeof val === 'number' ? clamp(val, 0, 1) : 1) : 0;
    if (btnPressed[idx] !== down || btnValue[idx] !== v) {
      btnPressed[idx] = down;
      btnValue[idx] = v;
      touchTimestamp();
    }
  }

  function applyDeadzone(x, y) {
    const dz = cfg.deadzone;
    const sens = cfg.sensitivity;
    const mag = Math.hypot(x, y);
    if (mag <= dz) return [0, 0];
    const norm = Math.min(1, ((mag - dz) / (1 - dz)) * sens);
    return [(x / mag) * norm, (y / mag) * norm];
  }

  function setStickAxes(isLeft, rawX, rawY) {
    const [ax, ay] = applyDeadzone(rawX, rawY);
    const i = isLeft ? 0 : 2;
    if (axesState[i] !== ax || axesState[i + 1] !== ay) {
      axesState[i] = ax;
      axesState[i + 1] = ay;
      touchTimestamp();
    }
  }

  function resetAllInputs() {
    for (let i = 0; i < 17; i++) { btnPressed[i] = false; btnValue[i] = 0; }
    for (let i = 0; i < 4; i++) axesState[i] = 0;
    touchTimestamp();
  }

  const origGetGamepads = typeof navigator.getGamepads === 'function'
    ? navigator.getGamepads.bind(navigator)
    : () => [];

  try {
    navigator.getGamepads = function () {
      const list = [];
      try {
        const real = origGetGamepads();
        if (real) {
          for (let i = 0; i < real.length; i++) list.push(real[i] || null);
        }
      } catch (_) {}
      if (cfg.enabled) {
        virtualGamepad.connected = true;
        if (!list.length) {
          list[0] = virtualGamepad;
        } else {
          // Prefer slot 0 if empty, else replace first null or append
          if (!list[0]) list[0] = virtualGamepad;
          else {
            const free = list.indexOf(null);
            virtualGamepad.index = free !== -1 ? free : list.length;
            list[virtualGamepad.index] = virtualGamepad;
          }
        }
      } else {
        virtualGamepad.connected = false;
      }
      return list;
    };
  } catch (_) {}

  function emitGamepadEvent(type) {
    try {
      const ev = new Event(type);
      ev.gamepad = virtualGamepad;
      window.dispatchEvent(ev);
    } catch (_) {}
  }

  // ==================== Shadow DOM Touch Overlay ====================
  let hostEl = null;
  let root = null;
  let layerEl = null;
  let editBannerEl = null;
  const controlEls = {}; // id -> element
  const stickMeta = {
    left: { el: null, knob: null, pointerId: null, originX: 0, originY: 0, radius: 42 },
    right: { el: null, knob: null, pointerId: null, originX: 0, originY: 0, radius: 42 }
  };

  function buildStyles() {
    const t = THEMES[cfg.theme] || THEMES.xbox;
    return `
      :host { all: initial; }
      * { box-sizing: border-box; user-select: none; -webkit-user-select: none; touch-action: none; }
      .layer {
        position: fixed; inset: 0; z-index: 2147483500;
        pointer-events: none; overflow: hidden;
        opacity: ${cfg.opacity};
        transition: opacity 0.14s ease;
      }
      .layer.is-hidden { display: none !important; }
      .ctrl {
        position: fixed;
        transform: translate(-50%, -50%) scale(${cfg.scale});
        transform-origin: center center;
        pointer-events: auto;
        font-family: system-ui, -apple-system, Roboto, sans-serif;
      }
      .layer.is-edit .ctrl {
        outline: 1.5px dashed #4ade80;
        outline-offset: 4px;
        border-radius: 14px;
        cursor: move;
      }
      .btn {
        display: flex; align-items: center; justify-content: center;
        background: ${t.bg}; border: 1.5px solid ${t.border};
        color: ${t.text}; font-weight: 700; letter-spacing: 0.3px;
        border-radius: 14px;
        transition: transform 0.05s ease, background 0.06s ease, border-color 0.06s ease;
      }
      .btn.active {
        background: ${t.active};
        border-color: ${t.activeBorder};
        transform: translate(-50%, -50%) scale(${(cfg.scale * 0.94).toFixed(3)});
      }
      .shoulder { width: 74px; height: 32px; font-size: 12px; border-radius: 11px; }
      .mini { width: 34px; height: 34px; font-size: 11px; border-radius: 50%; }
      .stick-btn { width: 46px; height: 30px; font-size: 11.5px; border-radius: 10px; }
      .guide-btn {
        width: 38px; height: 38px; border-radius: 50%;
        font-size: 15px; color: #4ade80; border-color: rgba(74, 222, 128, 0.5);
      }

      /* Analog Stick */
      .stick-zone {
        width: 96px; height: 96px; border-radius: 50%;
        border: 1.5px solid ${t.ring};
        background: rgba(12, 16, 22, 0.24);
        display: flex; align-items: center; justify-content: center;
      }
      .stick-zone::before, .stick-zone::after {
        content: ''; position: absolute; background: rgba(255,255,255,0.12); pointer-events: none;
      }
      .stick-zone::before { width: 100%; height: 1px; }
      .stick-zone::after { width: 1px; height: 100%; }
      .stick-knob {
        position: relative; z-index: 2;
        width: 42px; height: 42px; border-radius: 50%;
        background: ${t.knob};
        border: 2px solid rgba(255, 255, 255, 0.45);
        box-shadow: 0 3px 10px rgba(0, 0, 0, 0.45);
        pointer-events: none;
        will-change: transform;
      }
      .stick-zone.is-floating-active {
        border-color: ${t.activeBorder};
        background: rgba(34, 197, 94, 0.12);
      }

      /* ABXY Diamond */
      .abxy {
        width: 112px; height: 112px;
        position: relative;
      }
      .abxy-btn {
        position: absolute; width: 38px; height: 38px; border-radius: 12px;
        display: flex; align-items: center; justify-content: center;
        background: ${t.bg}; border: 1.8px solid ${t.border};
        font-size: 15px; font-weight: 800; color: ${t.text};
      }
      .abxy-btn.a { left: 37px; bottom: 0; border-color: rgba(74, 222, 128, 0.65); color: #4ade80; }
      .abxy-btn.b { right: 0; top: 37px; border-color: rgba(248, 113, 113, 0.65); color: #f87171; }
      .abxy-btn.x { left: 0; top: 37px; border-color: rgba(96, 165, 250, 0.65); color: #60a5fa; }
      .abxy-btn.y { left: 37px; top: 0; border-color: rgba(251, 191, 36, 0.65); color: #fbbf24; }
      .abxy-btn.active { background: ${t.active}; transform: scale(0.92); }

      /* D-Pad */
      .dpad {
        width: 96px; height: 96px; position: relative;
        display: flex; align-items: center; justify-content: center;
      }
      .dpad-arm {
        position: absolute; background: ${t.bg}; border: 1.5px solid ${t.border};
        display: flex; align-items: center; justify-content: center;
        color: ${t.text}; font-size: 12px; border-radius: 8px; pointer-events: none;
      }
      .dpad-arm.up { width: 30px; height: 30px; top: 2px; left: 33px; }
      .dpad-arm.down { width: 30px; height: 30px; bottom: 2px; left: 33px; }
      .dpad-arm.left { width: 30px; height: 30px; left: 2px; top: 33px; }
      .dpad-arm.right { width: 30px; height: 30px; right: 2px; top: 33px; }
      .dpad-arm.active { background: ${t.active}; border-color: ${t.activeBorder}; }

      .edit-banner {
        position: fixed; top: 10px; left: 50%; transform: translateX(-50%);
        z-index: 2147483501; pointer-events: auto;
        background: rgba(16, 185, 129, 0.92); color: #052e16;
        padding: 6px 14px; border-radius: 18px;
        font: 700 12px/1.2 system-ui, -apple-system, sans-serif;
        display: none; gap: 10px; align-items: center;
        box-shadow: 0 4px 16px rgba(0, 0, 0, 0.45);
      }
      .edit-banner.show { display: flex; }
      .edit-banner button {
        border: none; background: #052e16; color: #fff;
        padding: 4px 10px; border-radius: 12px; font-weight: 700; font-size: 11px;
      }
    `;
  }

  function applyPositions() {
    Object.keys(controlEls).forEach((id) => {
      const el = controlEls[id];
      const pos = cfg.positions[id] || PRESET_POSITIONS.standard[id];
      if (!el || !pos) return;
      el.style.left = `${pos[0]}%`;
      el.style.top = `${pos[1]}%`;
    });
  }

  function attachEditDrag(id, el) {
    let dragging = false;
    let pid = null;
    el.addEventListener('pointerdown', (e) => {
      if (!cfg.editMode) return;
      e.preventDefault();
      e.stopPropagation();
      dragging = true;
      pid = e.pointerId;
      try { el.setPointerCapture(pid); } catch (_) {}
    });
    el.addEventListener('pointermove', (e) => {
      if (!dragging || e.pointerId !== pid || !cfg.editMode) return;
      e.preventDefault();
      const vw = window.innerWidth || 1280;
      const vh = window.innerHeight || 720;
      const px = clamp((e.clientX / vw) * 100, 4, 96);
      const py = clamp((e.clientY / vh) * 100, 4, 96);
      cfg.positions[id] = [Math.round(px * 10) / 10, Math.round(py * 10) / 10];
      el.style.left = `${cfg.positions[id][0]}%`;
      el.style.top = `${cfg.positions[id][1]}%`;
    });
    const end = (e) => {
      if (!dragging || (pid !== null && e.pointerId !== pid)) return;
      dragging = false;
      pid = null;
      saveCfg();
    };
    el.addEventListener('pointerup', end);
    el.addEventListener('pointercancel', end);
  }

  function makeButton(id, label, cls, gpIndex) {
    const el = document.createElement('div');
    el.className = `ctrl btn ${cls}`;
    el.textContent = label;
    const held = new Set();

    el.addEventListener('pointerdown', (e) => {
      if (cfg.editMode) return;
      e.preventDefault();
      e.stopPropagation();
      held.add(e.pointerId);
      try { el.setPointerCapture(e.pointerId); } catch (_) {}
      el.classList.add('active');
      setButton(gpIndex, true, 1);
      vibrate(8);
    });
    const release = (e) => {
      if (cfg.editMode) return;
      held.delete(e.pointerId);
      if (held.size === 0) {
        el.classList.remove('active');
        setButton(gpIndex, false, 0);
      }
    };
    el.addEventListener('pointerup', release);
    el.addEventListener('pointercancel', release);
    el.addEventListener('lostpointercapture', release);

    attachEditDrag(id, el);
    controlEls[id] = el;
    return el;
  }

  function makeAbxyCluster() {
    const wrap = document.createElement('div');
    wrap.className = 'ctrl abxy';
    const defs = [
      { k: 'y', label: 'Y', idx: 3 },
      { k: 'x', label: 'X', idx: 2 },
      { k: 'b', label: 'B', idx: 1 },
      { k: 'a', label: 'A', idx: 0 }
    ];
    defs.forEach((d) => {
      const b = document.createElement('div');
      b.className = `abxy-btn ${d.k}`;
      b.textContent = d.label;
      b.addEventListener('pointerdown', (e) => {
        if (cfg.editMode) return;
        e.preventDefault();
        e.stopPropagation();
        try { b.setPointerCapture(e.pointerId); } catch (_) {}
        b.classList.add('active');
        setButton(d.idx, true, 1);
        vibrate(8);
      });
      const rel = () => {
        b.classList.remove('active');
        setButton(d.idx, false, 0);
      };
      b.addEventListener('pointerup', rel);
      b.addEventListener('pointercancel', rel);
      b.addEventListener('lostpointercapture', rel);
      wrap.appendChild(b);
    });
    attachEditDrag('abxy', wrap);
    controlEls.abxy = wrap;
    return wrap;
  }

  function makeDpad() {
    const wrap = document.createElement('div');
    wrap.className = 'ctrl dpad';
    const arms = {
      up: document.createElement('div'),
      down: document.createElement('div'),
      left: document.createElement('div'),
      right: document.createElement('div')
    };
    arms.up.className = 'dpad-arm up'; arms.up.textContent = '▲';
    arms.down.className = 'dpad-arm down'; arms.down.textContent = '▼';
    arms.left.className = 'dpad-arm left'; arms.left.textContent = '◀';
    arms.right.className = 'dpad-arm right'; arms.right.textContent = '▶';
    Object.values(arms).forEach((a) => wrap.appendChild(a));

    let pid = null;
    function updateDir(clientX, clientY) {
      const r = wrap.getBoundingClientRect();
      const dx = clientX - (r.left + r.width / 2);
      const dy = clientY - (r.top + r.height / 2);
      const dead = 12;
      const u = dy < -dead;
      const d = dy > dead;
      const l = dx < -dead;
      const rt = dx > dead;
      arms.up.classList.toggle('active', u);
      arms.down.classList.toggle('active', d);
      arms.left.classList.toggle('active', l);
      arms.right.classList.toggle('active', rt);
      setButton(12, u, u ? 1 : 0);
      setButton(13, d, d ? 1 : 0);
      setButton(14, l, l ? 1 : 0);
      setButton(15, rt, rt ? 1 : 0);
    }
    function clearDir() {
      pid = null;
      Object.values(arms).forEach((a) => a.classList.remove('active'));
      setButton(12, false, 0);
      setButton(13, false, 0);
      setButton(14, false, 0);
      setButton(15, false, 0);
    }

    wrap.addEventListener('pointerdown', (e) => {
      if (cfg.editMode) return;
      e.preventDefault();
      e.stopPropagation();
      pid = e.pointerId;
      try { wrap.setPointerCapture(pid); } catch (_) {}
      updateDir(e.clientX, e.clientY);
      vibrate(6);
    });
    wrap.addEventListener('pointermove', (e) => {
      if (cfg.editMode || e.pointerId !== pid) return;
      e.preventDefault();
      updateDir(e.clientX, e.clientY);
    });
    wrap.addEventListener('pointerup', (e) => { if (e.pointerId === pid) clearDir(); });
    wrap.addEventListener('pointercancel', (e) => { if (e.pointerId === pid) clearDir(); });

    attachEditDrag('dpad', wrap);
    controlEls.dpad = wrap;
    return wrap;
  }

  function makeStick(side) {
    const isLeft = side === 'left';
    const id = isLeft ? 'lstick' : 'rstick';
    const el = document.createElement('div');
    el.className = 'ctrl stick-zone';
    const knob = document.createElement('div');
    knob.className = 'stick-knob';
    el.appendChild(knob);

    const st = stickMeta[side];
    st.el = el;
    st.knob = knob;

    function isFloating() {
      return isLeft ? cfg.floatingLeft === true : cfg.floatingRight === true;
    }

    function snapHomeVisual() {
      const pos = cfg.positions[id] || PRESET_POSITIONS.standard[id];
      el.style.left = `${pos[0]}%`;
      el.style.top = `${pos[1]}%`;
      el.classList.remove('is-floating-active');
      knob.style.transform = 'translate3d(0px, 0px, 0px)';
    }

    function updateFromPointer(clientX, clientY) {
      const r = st.radius;
      let dx = clientX - st.originX;
      let dy = clientY - st.originY;
      let dist = Math.hypot(dx, dy);

      if (dist > r) {
        if (isFloating()) {
          // Only shift origin when Floating is EXPLICITLY ON
          const shift = dist - r;
          st.originX += (dx / dist) * shift;
          st.originY += (dy / dist) * shift;
          const vw = window.innerWidth || 1280;
          const vh = window.innerHeight || 720;
          st.originX = clamp(st.originX, 60, vw - 60);
          st.originY = clamp(st.originY, 60, vh - 60);
          el.style.left = `${(st.originX / vw) * 100}%`;
          el.style.top = `${(st.originY / vh) * 100}%`;
          dx = clientX - st.originX;
          dy = clientY - st.originY;
          dist = Math.hypot(dx, dy);
        }
        if (dist > r) {
          dx = (dx / dist) * r;
          dy = (dy / dist) * r;
        }
      }

      knob.style.transform = `translate3d(${dx.toFixed(1)}px, ${dy.toFixed(1)}px, 0px)`;
      setStickAxes(isLeft, dx / r, dy / r);
    }

    el.addEventListener('pointerdown', (e) => {
      if (cfg.editMode) return;
      e.preventDefault();
      e.stopPropagation();
      st.pointerId = e.pointerId;
      try { el.setPointerCapture(e.pointerId); } catch (_) {}

      const rect = el.getBoundingClientRect();
      st.radius = Math.max(26, (rect.width * 0.38));

      if (isFloating()) {
        // Floating ON: recenter ring to touch point
        const vw = window.innerWidth || 1280;
        const vh = window.innerHeight || 720;
        st.originX = clamp(e.clientX, 60, vw - 60);
        st.originY = clamp(e.clientY, 60, vh - 60);
        el.style.left = `${(st.originX / vw) * 100}%`;
        el.style.top = `${(st.originY / vh) * 100}%`;
        el.classList.add('is-floating-active');
      } else {
        // Floating OFF: STRICTLY LOCK origin to the exact fixed CSS ring center
        st.originX = rect.left + rect.width / 2;
        st.originY = rect.top + rect.height / 2;
        el.classList.remove('is-floating-active');
      }

      updateFromPointer(e.clientX, e.clientY);
    });

    el.addEventListener('pointermove', (e) => {
      if (cfg.editMode || e.pointerId !== st.pointerId) return;
      e.preventDefault();
      updateFromPointer(e.clientX, e.clientY);
    });

    const end = (e) => {
      if (e.pointerId !== st.pointerId) return;
      st.pointerId = null;
      snapHomeVisual();
      setStickAxes(isLeft, 0, 0);
    };
    el.addEventListener('pointerup', end);
    el.addEventListener('pointercancel', end);
    el.addEventListener('lostpointercapture', end);

    attachEditDrag(id, el);
    controlEls[id] = el;
    return el;
  }

  let lastStreamState = false;
  function isStreamActiveNow() {
    try {
      const path = (location.pathname || '').toLowerCase();
      if (path.indexOf('/play/launch/') !== -1) return true;
      const vids = document.querySelectorAll('video');
      for (let i = 0; i < vids.length; i++) {
        const v = vids[i];
        if (!v) continue;
        const r = v.getBoundingClientRect();
        if (r.width >= 300 && r.height >= 180 && (v.readyState >= 2 || v.videoWidth >= 320 || v.srcObject)) {
          return true;
        }
      }
      const streamContainer = document.querySelector('#game-stream, [data-testid="media-container"], [class*="StreamContainer"]');
      if (streamContainer) {
        const sr = streamContainer.getBoundingClientRect();
        if (sr.width >= 300 && sr.height >= 180) return true;
      }
    } catch (_) {}
    return false;
  }

  function shouldShowOverlay() {
    if (!cfg.enabled || !cfg.visible) return false;
    if (cfg.editMode) return true;
    if (!cfg.onlyInStream) return true;
    return isStreamActiveNow();
  }

  function refreshVisibility() {
    const active = isStreamActiveNow();
    if (active !== lastStreamState) {
      lastStreamState = active;
      notify();
    }
    if (layerEl) {
      layerEl.classList.toggle('is-hidden', !shouldShowOverlay());
    }
  }

  function renderAll() {
    if (!root) return;
    const styleEl = root.querySelector('#xct-style');
    if (styleEl) styleEl.textContent = buildStyles();
    const showNow = shouldShowOverlay();
    if (layerEl) {
      layerEl.classList.toggle('is-hidden', !showNow);
      layerEl.classList.toggle('is-edit', cfg.editMode);
    }
    if (editBannerEl) {
      editBannerEl.classList.toggle('show', cfg.enabled && cfg.editMode);
    }
    applyPositions();
    if (!cfg.enabled) {
      resetAllInputs();
      virtualGamepad.connected = false;
    } else {
      virtualGamepad.connected = true;
    }
  }

  function mount() {
    if (hostEl && hostEl.isConnected) return;
    if (!document.documentElement) return;

    hostEl = document.createElement('div');
    hostEl.id = 'xcs-touch-control-host';
    root = hostEl.attachShadow({ mode: 'open' });

    const styleEl = document.createElement('style');
    styleEl.id = 'xct-style';
    styleEl.textContent = buildStyles();
    root.appendChild(styleEl);

    layerEl = document.createElement('div');
    layerEl.className = 'layer';

    layerEl.appendChild(makeButton('lt', 'LT', 'shoulder', 6));
    layerEl.appendChild(makeButton('lb', 'LB', 'shoulder', 4));
    layerEl.appendChild(makeButton('rb', 'RB', 'shoulder', 5));
    layerEl.appendChild(makeButton('rt', 'RT', 'shoulder', 7));

    layerEl.appendChild(makeButton('view', '⧉', 'mini', 8));
    layerEl.appendChild(makeButton('guide', '⊗', 'guide-btn', 16));
    layerEl.appendChild(makeButton('menu', '≡', 'mini', 9));

    layerEl.appendChild(makeStick('left'));
    layerEl.appendChild(makeButton('l3', 'L3', 'stick-btn', 10));
    layerEl.appendChild(makeDpad());

    layerEl.appendChild(makeStick('right'));
    layerEl.appendChild(makeButton('r3', 'R3', 'stick-btn', 11));
    layerEl.appendChild(makeAbxyCluster());

    root.appendChild(layerEl);

    editBannerEl = document.createElement('div');
    editBannerEl.className = 'edit-banner';
    editBannerEl.innerHTML = '<span>Geser tombol untuk atur posisi</span><button type="button" id="xct-done">Selesai</button>';
    editBannerEl.querySelector('#xct-done').addEventListener('click', () => {
      window.XCTouch.set({ editMode: false });
    });
    root.appendChild(editBannerEl);

    document.documentElement.appendChild(hostEl);
    renderAll();
    if (cfg.enabled) emitGamepadEvent('gamepadconnected');
  }

  function notify() {
    const snap = clone(cfg);
    listeners.forEach((fn) => {
      try { fn(snap); } catch (_) {}
    });
  }

  // ==================== Public Synchronous API ====================
  window.XCTouch = {
    get() {
      return clone(cfg);
    },
    set(patch) {
      if (!patch || typeof patch !== 'object') return clone(cfg);
      const prevEnabled = cfg.enabled;
      if ('enabled' in patch) cfg.enabled = Boolean(patch.enabled);
      if ('visible' in patch) cfg.visible = Boolean(patch.visible);
      if ('onlyInStream' in patch) cfg.onlyInStream = Boolean(patch.onlyInStream);
      if ('floatingLeft' in patch) cfg.floatingLeft = Boolean(patch.floatingLeft);
      if ('floatingRight' in patch) cfg.floatingRight = Boolean(patch.floatingRight);
      if ('editMode' in patch) cfg.editMode = Boolean(patch.editMode);
      if ('haptics' in patch) cfg.haptics = Boolean(patch.haptics);
      if ('opacity' in patch) cfg.opacity = clamp(Number(patch.opacity) || 0.78, 0.15, 1.0);
      if ('scale' in patch) cfg.scale = clamp(Number(patch.scale) || 1.0, 0.65, 1.35);
      if ('deadzone' in patch) cfg.deadzone = clamp(Number(patch.deadzone), 0, 0.30);
      if ('sensitivity' in patch) cfg.sensitivity = clamp(Number(patch.sensitivity) || 1.0, 0.5, 2.0);
      if ('theme' in patch && THEMES[patch.theme]) cfg.theme = patch.theme;
      if ('preset' in patch && PRESET_POSITIONS[patch.preset]) {
        cfg.preset = patch.preset;
        cfg.positions = clone(PRESET_POSITIONS[patch.preset]);
      }
      saveCfg();
      renderAll();
      if (prevEnabled !== cfg.enabled) {
        emitGamepadEvent(cfg.enabled ? 'gamepadconnected' : 'gamepaddisconnected');
      }
      notify();
      return clone(cfg);
    },
    resetPositions() {
      cfg.positions = clone(PRESET_POSITIONS[cfg.preset] || PRESET_POSITIONS.standard);
      saveCfg();
      renderAll();
      notify();
      return clone(cfg);
    },
    reset() {
      cfg = clone(DEFAULT_CFG);
      saveCfg();
      renderAll();
      notify();
      return clone(cfg);
    },
    isStreamActive() { return isStreamActiveNow(); },
    subscribe(fn) {
      if (typeof fn === 'function') listeners.add(fn);
      return () => listeners.delete(fn);
    }
  };

  if (document.documentElement) mount();
  else document.addEventListener('DOMContentLoaded', mount, { once: true });

  // Re-attach if SPA replaces root
  const obs = new MutationObserver(() => {
    if (!hostEl || !hostEl.isConnected) mount();
  });
  if (document.documentElement) obs.observe(document.documentElement, { childList: true, subtree: false });


  // Lightweight stream-route / video-element visibility watcher
  setInterval(refreshVisibility, 900);
  window.addEventListener('popstate', refreshVisibility);
  window.addEventListener('hashchange', refreshVisibility);
  document.addEventListener('fullscreenchange', refreshVisibility);
  window.addEventListener('blur', resetAllInputs);
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) resetAllInputs();
  });
})();
