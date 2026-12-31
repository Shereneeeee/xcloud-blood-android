/* xCloud Suite v5.2.0 — Anti-Blocky Bitrate Floor, Maintain-Res & Zero-Alloc Engine
 * Isolated World Bridge + Docked Edge Handle + Clean Statistics HUD
 * Zero legacy rectangle button walls. Real toggle switches, icon tiles, bottom tab bar,
 * proper runnable-track sliders, and 6 distinct theme presets.
 */
(function () {
  'use strict';

  if (window.__XNC_BRIDGE_V142__) return;
  window.__XNC_BRIDGE_V142__ = true;

  const STORAGE_KEY = 'xncConfig';
  const MSG_SOURCE_BRIDGE = 'XNC_BRIDGE';
  const MSG_SOURCE_INJECT = 'XNC_INJECT';

  const DEFAULT_CONFIG = Object.freeze({
    enabled: true,
    codec: 'auto',
    codecProfile: 'high',
    maxBitrateMbps: 20,
    adaptiveBitrate: true,
    targetResolution: '1080p',
    lock1080p: true,
    targetFps: 60,
    jitterBufferMode: 'balanced',

    scalerEnabled: true,
    preferWebGL2: true,
    scalerMode: 'catmull_rom',
    singlePassMode: true,
    sharpness: 0.45,
    maxPixelsPreset: 'mobile_fhd',
    maxPixels: 2592000,
    anti1FpsWatchdog: true,

    videoFit: 'contain',
    colorProfile: 'auto',
    lockTouchGestures: false,
    keepAwake: false,

    performanceBoost: true,
    zenMode: false,
    showHud: true,
    compactHud: false,
    hudPosition: 'top-right',
    hudOpacity: 90,
    muteAudio: false,
    autoFullscreen: false,
    audioBoostMode: 'off',
    edgeGuard: false,
    hapticUi: true,

    uaSpoof: 'tizen',
    experimentalSpoof: 'off',
    regionBypass: false,
    regionPreset: 'sg',
    customRegionIp: '',

    uiTheme: 'obsidian',
    fabEnabled: true,
    fabPosition: { x: null, y: null }
  });

  const MAX_PIXELS_MAP = Object.freeze({
    '720p': 921600,
    '1080p': 2073600,
    'mobile_fhd': 2592000,
    'native': 0
  });

  const QUICK_PROFILES = Object.freeze({
    balanced: {
      targetResolution: '1080p', lock1080p: true, targetFps: 60,
      maxBitrateMbps: 20, adaptiveBitrate: true, jitterBufferMode: 'balanced',
      colorProfile: 'auto', scalerEnabled: true, scalerMode: 'catmull_rom'
    },
    smooth: {
      targetResolution: '720p', lock1080p: false, targetFps: 60,
      maxBitrateMbps: 10, adaptiveBitrate: true, jitterBufferMode: 'stable',
      colorProfile: 'normal', scalerEnabled: false, scalerMode: 'off'
    },
    ultra: {
      targetResolution: '1080p', lock1080p: true, targetFps: 60,
      maxBitrateMbps: 35, adaptiveBitrate: false, jitterBufferMode: 'low_latency',
      colorProfile: 'clarity', scalerEnabled: true, scalerMode: 'easu'
    }
  });

  const THEME_LIST = [
    { id: 'obsidian',       name: 'Obsidian',  swatch: 'linear-gradient(135deg,#09090b 52%,#22c55e 52%)' },
    { id: 'studio_light',   name: 'Porcelain', swatch: 'linear-gradient(135deg,#f4f4f6 52%,#2563eb 52%)' },
    { id: 'cyber_brutal',   name: 'Brutalist', swatch: 'linear-gradient(135deg,#ffe600 52%,#111111 52%)' },
    { id: 'vapor_synth',    name: 'Synthwave', swatch: 'linear-gradient(135deg,#ec4899 50%,#22d3ee 50%)' },
    { id: 'retro_dos',      name: 'Terminal',  swatch: 'linear-gradient(135deg,#030a05 52%,#4ade80 52%)' },
    { id: 'warm_nord',      name: 'Espresso',  swatch: 'linear-gradient(135deg,#241c19 52%,#e07a5f 52%)' },
    { id: 'crimson_oled',   name: 'Crimson',   swatch: 'linear-gradient(135deg,#000000 52%,#ff2d55 52%)' },
    { id: 'emerald_forest', name: 'Forest',    swatch: 'linear-gradient(135deg,#0b1612 52%,#4ade80 52%)' },
    { id: 'amber_noir',     name: 'Amber',     swatch: 'linear-gradient(135deg,#14100b 52%,#f59e0b 52%)' },
    { id: 'arctic_frost',   name: 'Arctic',    swatch: 'linear-gradient(135deg,#0d1520 52%,#38bdf8 52%)' },
    { id: 'blueprint_cad',  name: 'Blueprint', swatch: 'linear-gradient(135deg,#0b2a52 52%,#e0f2fe 52%)' },
    { id: 'sakura_paper',   name: 'Sakura',    swatch: 'linear-gradient(135deg,#fdf6f0 52%,#e11d48 52%)' }
  ];

  // Crisp inline SVG icons
  const ICON = {
    dock:   '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M4 7h10M18 7h2M4 12h4M12 12h8M4 17h12M20 17h0"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="12" r="2"/><circle cx="18" cy="17" r="2"/></svg>',
    close:  '<svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M6 6l12 12M18 6L6 18"/></svg>',
    min:    '<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M6 12h12"/></svg>',
    plus:   '<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"><path d="M12 6v12M6 12h12"/></svg>',
    play:   '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="6 4 20 12 6 20 6 4"/></svg>',
    video:  '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="5" width="20" height="14" rx="2"/><circle cx="12" cy="12" r="3"/></svg>',
    more:   '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><circle cx="5" cy="12" r="1.5"/><circle cx="12" cy="12" r="1.5"/><circle cx="19" cy="12" r="1.5"/></svg>',
    bolt:   '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/></svg>',
    eyeOff: '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M1 12s4-7 11-7 11 7 11 7-4 7-11 7S1 12 1 12z"/><circle cx="12" cy="12" r="3"/></svg>',
    chart:  '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M4 19V11M10 19V5M16 19v-7M22 19V9"/></svg>',
    mute:   '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M11 5L6 9H2v6h4l5 4V5z"/><path d="M15.5 8.5a5 5 0 0 1 0 7"/></svg>',
    expand: '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><path d="M15 3h6v6M9 21H3v-6M21 3l-7 7M3 21l7-7"/></svg>',
    lock:   '<svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round"><rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/></svg>'
  };

  let currentConfig = Object.assign({}, DEFAULT_CONFIG);
  let lastStats = {
    fps: 0, glFps: 0, width: 0, height: 0,
    codec: '-', codecShort: '-', decoderImpl: '', decoderTier: '?',
    bitrateMbps: 0, effectiveCapMbps: 0,
    rttMs: 0, jitterMs: 0, lossPct: 0, framesDropped: 0, nacksSent: 0,
    renderBackend: 'Native', glContext: 'None', gpuMaxTex: 0,
    scalerActive: 'off', singlePass: true, pipelineLabel: 'Native',
    watchdogState: 'ok', videoFit: 'contain', colorProfile: 'auto',
    videoActive: false, isFullscreen: false
  };

  let shadowHost = null;
  let shadowRoot = null;
  let dockEl = null;
  let backdropEl = null;
  let sheetEl = null;
  let hudEl = null;
  let sheetOpen = false;
  let activeTab = 'play'; // 'play' | 'video' | 'more'
  let hudDismissedSession = false;

  const isPlayRoute = () => {
    const h = (location.hostname || '').toLowerCase();
    const p = (location.pathname || '').toLowerCase();
    return h === 'play.xbox.com' || p.includes('/play');
  };

  const num = (v, fb = 0) => (Number.isFinite(Number(v)) ? Number(v) : fb);

  function mergeConfig(stored) {
    const m = Object.assign({}, DEFAULT_CONFIG, stored && typeof stored === 'object' ? stored : {});
    if (Object.prototype.hasOwnProperty.call(MAX_PIXELS_MAP, m.maxPixelsPreset)) {
      m.maxPixels = MAX_PIXELS_MAP[m.maxPixelsPreset];
    }
    m.hudOpacity = Math.min(100, Math.max(25, Math.round(num(m.hudOpacity, 90))));
    if (!THEME_LIST.some((t) => t.id === m.uiTheme)) m.uiTheme = 'obsidian';
    return m;
  }

  function postToInject(type, payload) {
    try { window.postMessage(Object.assign({ source: MSG_SOURCE_BRIDGE, type }, payload || {}), '*'); } catch (_) {}
  }

  const REVERSE_HISTORY_KEY = '__xcs_rollback_v1';
  const BRIDGE_REGION_IPS = Object.freeze({
    sg: '13.76.0.10',
    jp: '13.78.0.10',
    kr: '52.231.0.10',
    us: '104.40.0.10',
    uk: '51.140.0.10',
    au: '13.70.0.10',
    br: '191.232.0.10'
  });

  function pushRollbackSnapshot(cfg) {
    try {
      const raw = window.localStorage && window.localStorage.getItem(REVERSE_HISTORY_KEY);
      const list = raw ? JSON.parse(raw) : [];
      const arr = Array.isArray(list) ? list : [];
      arr.push({ ts: Date.now(), cfg: Object.assign({}, cfg) });
      while (arr.length > 15) arr.shift();
      window.localStorage.setItem(REVERSE_HISTORY_KEY, JSON.stringify(arr));
    } catch (_) {}
  }

  function getActiveRegionIp(cfg) {
    if (!cfg || !cfg.regionBypass) return '';
    const custom = String(cfg.customRegionIp || '').trim();
    if (/^(?:\d{1,3}\.){3}\d{1,3}$/.test(custom)) return custom;
    return BRIDGE_REGION_IPS[cfg.regionPreset] || BRIDGE_REGION_IPS.sg;
  }

  function syncAndroidRegion(cfg) {
    try {
      if (window.AndroidBridge && typeof window.AndroidBridge.setRegionIp === 'function') {
        window.AndroidBridge.setRegionIp(getActiveRegionIp(cfg));
      }
    } catch (_) {}
  }

  async function reverseLastChange() {
    try {
      const raw = window.localStorage && window.localStorage.getItem(REVERSE_HISTORY_KEY);
      const list = raw ? JSON.parse(raw) : [];
      if (!Array.isArray(list) || !list.length) return false;
      const last = list.pop();
      window.localStorage.setItem(REVERSE_HISTORY_KEY, JSON.stringify(list));
      if (!last || !last.cfg) return false;
      currentConfig = mergeConfig(last.cfg);
      postToInject('CONFIG_UPDATE', { config: currentConfig });
      syncAndroidRegion(currentConfig);
      syncUi();
      try { await chrome.storage.local.set({ [STORAGE_KEY]: currentConfig }); } catch (_) {}
      if (window.AndroidBridge && typeof window.AndroidBridge.showToast === 'function') {
        window.AndroidBridge.showToast('Reverse: pengaturan dikembalikan');
      }
      return true;
    } catch (_) { return false; }
  }

  async function savePatch(patch, skipHistory) {
    if (!skipHistory) pushRollbackSnapshot(currentConfig);
    if (Object.prototype.hasOwnProperty.call(patch, 'showHud')) {
      hudDismissedSession = !patch.showHud;
    }
    currentConfig = mergeConfig(Object.assign({}, currentConfig, patch));
    postToInject('CONFIG_UPDATE', { config: currentConfig });
    if (Object.prototype.hasOwnProperty.call(patch, 'regionBypass') ||
        Object.prototype.hasOwnProperty.call(patch, 'regionPreset') ||
        Object.prototype.hasOwnProperty.call(patch, 'customRegionIp')) {
      syncAndroidRegion(currentConfig);
    }
    syncUi();
    try { await chrome.storage.local.set({ [STORAGE_KEY]: currentConfig }); } catch (_) {}
  }

  function toggleFullscreen() {
    if (document.fullscreenElement) {
      document.exitFullscreen().catch(() => postToInject('TOGGLE_FULLSCREEN', {}));
    } else if (document.documentElement?.requestFullscreen) {
      document.documentElement.requestFullscreen().catch(() => postToInject('TOGGLE_FULLSCREEN', {}));
    } else {
      postToInject('TOGGLE_FULLSCREEN', {});
    }
  }

  function buildStyles() {
    return `
      :host {
        all: initial;
        --bg: #0c0d10;
        --sheet: #131418;
        --card: #1c1d22;
        --card-hi: #25272e;
        --line: rgba(255,255,255,0.08);
        --text: #f4f4f5;
        --muted: #8e929f;
        --accent: #22c55e;
        --accent-bg: rgba(34,197,94,0.16);
        --accent-ink: #ffffff;
        --r-sheet: 22px;
        --r-card: 16px;
        --r-btn: 12px;
        --shadow: 0 -12px 48px rgba(0,0,0,0.68);
        --font: -apple-system, BlinkMacSystemFont, "SF Pro Text", "Segoe UI", Roboto, sans-serif;
      }

      /* 2. Porcelain Light */
      :host([data-theme="studio_light"]) {
        --bg: #f3f4f6;
        --sheet: #ffffff;
        --card: #f4f5f7;
        --card-hi: #e8eaee;
        --line: rgba(15,23,42,0.09);
        --text: #0f172a;
        --muted: #64748b;
        --accent: #2563eb;
        --accent-bg: rgba(37,99,235,0.13);
        --accent-ink: #ffffff;
        --shadow: 0 -10px 40px rgba(15,23,42,0.16);
      }

      /* 3. Tokyo Brutalist */
      :host([data-theme="cyber_brutal"]) {
        --bg: #f5efe0;
        --sheet: #ffe600;
        --card: #ffffff;
        --card-hi: #fff8c2;
        --line: #111111;
        --text: #111111;
        --muted: #333333;
        --accent: #ff3b5c;
        --accent-bg: #ff3b5c;
        --accent-ink: #ffffff;
        --r-sheet: 0px;
        --r-card: 0px;
        --r-btn: 0px;
        --shadow: 0 -4px 0 #111111;
        --font: "Arial Black", "Segoe UI", system-ui, sans-serif;
      }

      /* 4. Synthwave Outrun */
      :host([data-theme="vapor_synth"]) {
        --bg: #110626;
        --sheet: #190a36;
        --card: #24104a;
        --card-hi: #301660;
        --line: rgba(236,72,153,0.26);
        --text: #fdf2f8;
        --muted: #a5b4fc;
        --accent: #ec4899;
        --accent-bg: rgba(236,72,153,0.28);
        --accent-ink: #ffffff;
        --r-sheet: 18px;
        --r-card: 12px;
        --r-btn: 10px;
        --shadow: 0 -10px 36px rgba(236,72,153,0.28);
      }

      /* 5. CRT Terminal */
      :host([data-theme="retro_dos"]) {
        --bg: #020804;
        --sheet: #041008;
        --card: #06160b;
        --card-hi: #0b2413;
        --line: rgba(34,197,94,0.42);
        --text: #86efac;
        --muted: #22c55e;
        --accent: #22c55e;
        --accent-bg: #22c55e;
        --accent-ink: #020804;
        --r-sheet: 2px;
        --r-card: 2px;
        --r-btn: 2px;
        --shadow: none;
        --font: ui-monospace, "JetBrains Mono", Consolas, monospace;
      }

      /* 6. Warm Espresso */
      :host([data-theme="warm_nord"]) {
        --bg: #191311;
        --sheet: #231b18;
        --card: #2d231f;
        --card-hi: #382c27;
        --line: rgba(245,235,224,0.1);
        --text: #f5ebe0;
        --muted: #c2a999;
        --accent: #e07a5f;
        --accent-bg: rgba(224,122,95,0.22);
        --accent-ink: #191311;
        --r-sheet: 24px;
        --r-card: 18px;
        --r-btn: 14px;
        --shadow: 0 -12px 40px rgba(0,0,0,0.5);
        --font: Georgia, "Times New Roman", serif;
      }

      /* 7. Crimson OLED (Pure AMOLED Black + Racing Red) */
      :host([data-theme="crimson_oled"]) {
        --bg: #000000;
        --sheet: #050507;
        --card: #101014;
        --card-hi: #18181f;
        --line: rgba(255,45,85,0.22);
        --text: #f8fafc;
        --muted: #94a3b8;
        --accent: #ff2d55;
        --accent-bg: rgba(255,45,85,0.20);
        --accent-ink: #ffffff;
        --r-sheet: 16px;
        --r-card: 12px;
        --r-btn: 9px;
        --shadow: 0 -10px 36px rgba(255,45,85,0.18);
      }

      /* 8. Forest Moss (Deep Pine + Mint) */
      :host([data-theme="emerald_forest"]) {
        --bg: #07110d;
        --sheet: #0b1612;
        --card: #12241d;
        --card-hi: #193127;
        --line: rgba(74,222,128,0.16);
        --text: #ecfdf5;
        --muted: #86efac;
        --accent: #4ade80;
        --accent-bg: rgba(74,222,128,0.20);
        --accent-ink: #052e16;
        --r-sheet: 22px;
        --r-card: 15px;
        --r-btn: 11px;
        --shadow: 0 -12px 36px rgba(0,0,0,0.52);
      }

      /* 9. Amber Noir (Cinema Espresso + Tungsten Gold) */
      :host([data-theme="amber_noir"]) {
        --bg: #0d0a07;
        --sheet: #14100b;
        --card: #1f1810;
        --card-hi: #2a2116;
        --line: rgba(245,158,11,0.18);
        --text: #fef3c7;
        --muted: #d6b87c;
        --accent: #f59e0b;
        --accent-bg: rgba(245,158,11,0.20);
        --accent-ink: #1a1205;
        --r-sheet: 18px;
        --r-card: 13px;
        --r-btn: 10px;
        --shadow: 0 -10px 36px rgba(245,158,11,0.14);
      }

      /* 10. Arctic Frost (Slate Ice + Glacier Cyan) */
      :host([data-theme="arctic_frost"]) {
        --bg: #080f18;
        --sheet: #0d1520;
        --card: #152233;
        --card-hi: #1c2e45;
        --line: rgba(56,189,248,0.20);
        --text: #f0f9ff;
        --muted: #93c5fd;
        --accent: #38bdf8;
        --accent-bg: rgba(56,189,248,0.20);
        --accent-ink: #082f49;
        --r-sheet: 20px;
        --r-card: 14px;
        --r-btn: 10px;
        --shadow: 0 -12px 36px rgba(14,165,233,0.18);
      }

      /* 11. CAD Blueprint (Engineering Graph Paper) */
      :host([data-theme="blueprint_cad"]) {
        --bg: #071e3d;
        --sheet: #0b2a52;
        --card: rgba(255,255,255,0.06);
        --card-hi: rgba(125,211,252,0.16);
        --line: rgba(224,242,254,0.45);
        --text: #f0f9ff;
        --muted: #bae6fd;
        --accent: #e0f2fe;
        --accent-bg: rgba(224,242,254,0.22);
        --accent-ink: #071e3d;
        --r-sheet: 0px;
        --r-card: 0px;
        --r-btn: 0px;
        --shadow: 0 -6px 0 rgba(7,30,61,0.9);
        --font: ui-monospace, "SFMono-Regular", Consolas, monospace;
      }

      /* 12. Washi Sakura (Japanese Paper + Hanko Stamp Shadow) */
      :host([data-theme="sakura_paper"]) {
        --bg: #f6ebe3;
        --sheet: #fdf6f0;
        --card: #ffffff;
        --card-hi: #fce7f3;
        --line: #f9a8d4;
        --text: #2d1b24;
        --muted: #8a566b;
        --accent: #e11d48;
        --accent-bg: #ffe4e6;
        --accent-ink: #ffffff;
        --r-sheet: 16px;
        --r-card: 10px;
        --r-btn: 8px;
        --shadow: 0 -8px 28px rgba(225,29,72,0.14);
        --font: "Trebuchet MS", "Segoe UI", system-ui, sans-serif;
      }

      /* ===== STRUCTURAL DIFFERENTIATION PER THEME (NOT JUST RECOLOR!) ===== */
      /* Crimson OLED: Carbon-fiber weave + chamfered racing corners + top red laser bar */
      :host([data-theme="crimson_oled"]) .sheet {
        background-image: linear-gradient(180deg, rgba(255,45,85,0.08) 0%, transparent 18%),
                          repeating-linear-gradient(135deg, rgba(255,255,255,0.014) 0 1px, transparent 1px 7px);
        border-top: 1.5px solid rgba(255,45,85,0.75);
      }
      :host([data-theme="crimson_oled"]) .preset,
      :host([data-theme="crimson_oled"]) .tile,
      :host([data-theme="crimson_oled"]) .metric {
        clip-path: polygon(5px 0, 100% 0, 100% calc(100% - 5px), calc(100% - 5px) 100%, 0 100%, 0 5px);
        border-top: 1px solid rgba(255,45,85,0.55);
      }
      :host([data-theme="crimson_oled"]) .s-title,
      :host([data-theme="crimson_oled"]) .lbl { letter-spacing: 0.12em; text-transform: uppercase; }
      :host([data-theme="crimson_oled"]) .sw,
      :host([data-theme="crimson_oled"]) .sw::after { border-radius: 3px; }

      /* Forest Moss: Organic soft pill cards + subtle radial botanical sheen */
      :host([data-theme="emerald_forest"]) .sheet {
        background-image: radial-gradient(circle at 20% 0%, rgba(74,222,128,0.09), transparent 48%);
        border-radius: 24px 24px 0 0;
        border-top: 1px solid rgba(74,222,128,0.28);
      }
      :host([data-theme="emerald_forest"]) .metric,
      :host([data-theme="emerald_forest"]) .preset,
      :host([data-theme="emerald_forest"]) .tile {
        border-radius: 20px;
        box-shadow: inset 0 1px 0 rgba(167,243,208,0.14);
      }
      :host([data-theme="emerald_forest"]) .seg,
      :host([data-theme="emerald_forest"]) .sel { border-radius: 999px; }

      /* Amber Noir: Retro Hi-Fi analog scanlines + double-ruled inner frame + squared switches */
      :host([data-theme="amber_noir"]) .sheet {
        background-image: linear-gradient(180deg, rgba(245,158,11,0.06) 0%, transparent 20%);
        border-top: 1.5px solid rgba(245,158,11,0.65);
      }
      :host([data-theme="amber_noir"]) .group,
      :host([data-theme="amber_noir"]) .spark-card,
      :host([data-theme="amber_noir"]) .slider-card {
        border-radius: 4px;
        outline: 1px solid rgba(245,158,11,0.10);
        outline-offset: -2px;
      }
      :host([data-theme="amber_noir"]) .metric b {
        font-family: ui-monospace, Consolas, monospace;
        color: #fbbf24;
        text-shadow: 0 0 10px rgba(245,158,11,0.35);
      }
      :host([data-theme="amber_noir"]) .sw,
      :host([data-theme="amber_noir"]) .sw::after { border-radius: 2px; }

      /* Arctic Frost: Ice blueprint micro-grid + beveled glass top sheen */
      :host([data-theme="arctic_frost"]) .sheet {
        background-image: linear-gradient(rgba(125,211,252,0.035) 1px, transparent 1px),
                          linear-gradient(90deg, rgba(125,211,252,0.035) 1px, transparent 1px);
        background-size: 24px 24px;
        border-top: 1px solid rgba(125,211,252,0.35);
      }
      :host([data-theme="arctic_frost"]) .metric,
      :host([data-theme="arctic_frost"]) .group,
      :host([data-theme="arctic_frost"]) .spark-card,
      :host([data-theme="arctic_frost"]) .slider-card,
      :host([data-theme="arctic_frost"]) .preset,
      :host([data-theme="arctic_frost"]) .tile {
        border-radius: 8px;
        box-shadow: inset 0 1px 0 rgba(224,242,254,0.22);
      }

      /* CAD Blueprint: Full drafting grid + razor 0px technical lines + dashed group dividers */
      :host([data-theme="blueprint_cad"]) .sheet {
        background-image: linear-gradient(rgba(224,242,254,0.09) 1px, transparent 1px),
                          linear-gradient(90deg, rgba(224,242,254,0.09) 1px, transparent 1px);
        background-size: 32px 32px;
        border: 1px solid rgba(224,242,254,0.55);
        border-bottom: none;
      }
      :host([data-theme="blueprint_cad"]) .row + .row { border-top-style: dashed; }
      :host([data-theme="blueprint_cad"]) .sw,
      :host([data-theme="blueprint_cad"]) .sw::after { border-radius: 0; }
      :host([data-theme="blueprint_cad"]) .dock { border: 1.5px solid #e0f2fe; border-radius: 0; }

      /* Washi Sakura: Diagonal blossom paper + crisp offset stamp shadow */
      :host([data-theme="sakura_paper"]) .sheet {
        background-image: linear-gradient(180deg, rgba(244,114,182,0.06) 0%, transparent 18%);
        border-top: 2px solid #e11d48;
      }
      :host([data-theme="sakura_paper"]) .preset,
      :host([data-theme="sakura_paper"]) .tile,
      :host([data-theme="sakura_paper"]) .group,
      :host([data-theme="sakura_paper"]) .spark-card,
      :host([data-theme="sakura_paper"]) .slider-card,
      :host([data-theme="sakura_paper"]) .metric {
        box-shadow: 0 2px 6px rgba(225,29,72,0.08), 1px 1px 0 rgba(244,114,182,0.32);
      }
      :host([data-theme="sakura_paper"]) .preset.active,
      :host([data-theme="sakura_paper"]) .tile.on {
        box-shadow: 2px 2px 0 #9f1239;
      }

      * { box-sizing: border-box; font-family: var(--font); -webkit-tap-highlight-color: transparent; }

      /* ===== v5.1.0 LIGHTWEIGHT GPU LIVE BACKGROUNDS (paused when closed!) ===== */
      @keyframes xncLiveDrift {
        0%   { transform: translate3d(-4%, -3%, 0) scale(1.0); }
        50%  { transform: translate3d(4%, 3%, 0) scale(1.06); }
        100% { transform: translate3d(-4%, -3%, 0) scale(1.0); }
      }
      .sheet {
        position: fixed;
        isolation: isolate;
      }
      .sheet::before {
        content: "";
        position: absolute;
        inset: -12%;
        z-index: -1;
        pointer-events: none;
        opacity: 0;
        will-change: transform;
        transition: opacity 0.25s ease;
      }
      .sheet.open::before {
        animation: xncLiveDrift 14s ease-in-out infinite;
      }
      .sheet:not(.open)::before {
        animation: none !important;
      }

      /* Vapor Synth: drifting dual-neon aurora + interactive spotlight */
      :host([data-theme="vapor_synth"]) .sheet.open::before {
        opacity: 1;
        background:
          radial-gradient(260px circle at var(--mx, 50%) var(--my, 35%), rgba(236,72,153,0.18), transparent 65%),
          radial-gradient(320px circle at 20% 15%, rgba(34,211,238,0.14), transparent 62%),
          radial-gradient(280px circle at 85% 85%, rgba(168,85,247,0.15), transparent 62%);
      }

      /* Arctic Frost: cool northern-lights shimmer + interactive ice spotlight */
      :host([data-theme="arctic_frost"]) .sheet.open::before {
        opacity: 1;
        background:
          radial-gradient(250px circle at var(--mx, 50%) var(--my, 35%), rgba(56,189,248,0.16), transparent 62%),
          radial-gradient(340px circle at 75% 15%, rgba(14,165,233,0.11), transparent 65%);
      }

      /* Crimson OLED: subtle pulsing racing horizon + interactive red glow */
      :host([data-theme="crimson_oled"]) .sheet.open::before {
        opacity: 1;
        background:
          radial-gradient(240px circle at var(--mx, 50%) var(--my, 30%), rgba(255,45,85,0.14), transparent 62%),
          radial-gradient(320px circle at 50% 0%, rgba(255,45,85,0.10), transparent 55%);
      }

      /* Forest Moss: calm breathing botanical glow + interactive mint light */
      :host([data-theme="emerald_forest"]) .sheet.open::before {
        opacity: 1;
        background:
          radial-gradient(250px circle at var(--mx, 50%) var(--my, 40%), rgba(74,222,128,0.14), transparent 64%),
          radial-gradient(300px circle at 15% 80%, rgba(16,185,129,0.10), transparent 60%);
      }


      /* ---- Top-Center Dynamic Capsule Handle (matches Control Center & xCloud chrome) ---- */
      .dock {
        position: fixed;
        top: max(2px, env(safe-area-inset-top));
        left: 50%;
        transform: translate3d(-50%, 0, 0);
        height: 20px;
        padding: 0 8px;
        display: inline-flex;
        align-items: center;
        gap: 4px;
        border-radius: 999px;
        background: rgba(12, 14, 18, 0.56);
        color: var(--text);
        border: 1px solid rgba(255, 255, 255, 0.14);
        box-shadow: 0 2px 8px rgba(0, 0, 0, 0.24);
        opacity: 0.34;
        cursor: pointer;
        z-index: 2147483645;
        touch-action: manipulation;
        white-space: nowrap;
        font-size: 9.5px;
        font-weight: 600;
        letter-spacing: -0.01em;
        font-variant-numeric: tabular-nums;
        transition: transform 0.16s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.18s ease, box-shadow 0.16s ease;
      }
      .dock:hover, .dock:active, .dock:focus-visible { opacity: 0.96; }
      .dock:hover,
      .dock:focus-visible {
        transform: translate3d(-50%, 1px, 0) scale(1.03);
        box-shadow: 0 6px 20px rgba(0, 0, 0, 0.52);
      }
      .dock:active {
        transform: translate3d(-50%, 1px, 0) scale(0.96);
      }
      .dock-dot {
        width: 6px;
        height: 6px;
        border-radius: 999px;
        background: var(--accent);
        flex-shrink: 0;
      }
      .dock-txt {
        line-height: 1;
      }
      .dock-chev {
        width: 6px;
        height: 6px;
        border-right: 1.6px solid var(--muted);
        border-bottom: 1.6px solid var(--muted);
        transform: rotate(45deg) translateY(-1px);
        flex-shrink: 0;
      }
      .dock.off .dock-dot { background: #64748b; }
      .dock.zen { opacity: 0.28; }
      .dock.zen:hover { opacity: 1; }
      :host([data-theme="cyber_brutal"]) .dock {
        border-radius: 0px;
        border: 2px solid #111111;
        box-shadow: 2px 2px 0 #111111;
      }
      :host([data-theme="retro_dos"]) .dock {
        border-radius: 2px;
        border: 1px dashed #22c55e;
        box-shadow: none;
      }
      .dock.hidden, .dock.open { display: none; }

      /* ---- Backdrop ---- */
      .backdrop {
        position: fixed;
        inset: 0;
        background: rgba(0,0,0,0.42);
        display: none;
        z-index: 2147483646;
      }
      .backdrop.open { display: block; }

      /* ---- Brand-New Mobile Bottom Sheet ---- */
      .sheet {
        position: fixed;
        left: 0;
        right: 0;
        bottom: 0;
        margin: 0 auto;
        width: 100%;
        max-width: 460px;
        max-height: 76dvh;
        background: var(--sheet);
        color: var(--text);
        border-top: 1px solid var(--line);
        border-left: 1px solid var(--line);
        border-right: 1px solid var(--line);
        border-radius: var(--r-sheet) var(--r-sheet) 0 0;
        box-shadow: var(--shadow);
        display: flex;
        flex-direction: column;
        overflow: hidden;
        z-index: 2147483647;
        transform: translateY(105%);
        visibility: hidden;
        transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1), visibility 0.24s;
      }
      :host([data-theme="cyber_brutal"]) .sheet { border-width: 1.5px; border-bottom: none; }
      :host([data-theme="retro_dos"]) .sheet { border: 1px solid rgba(34,197,94,0.55); border-bottom: none; }
      .sheet.open { transform: translateY(0); visibility: visible; }

      .grabber {
        width: 38px;
        height: 4px;
        border-radius: 99px;
        background: var(--line);
        margin: 9px auto 4px;
        flex-shrink: 0;
      }

      .s-head {
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 4px 16px 10px;
        flex-shrink: 0;
      }
      .s-title { font-size: 16px; font-weight: 700; letter-spacing: -0.02em; }
      .s-sub { font-size: 11px; color: var(--muted); }
      .s-close {
        width: 32px;
        height: 32px;
        border-radius: 99px;
        border: 1px solid var(--line);
        background: var(--card);
        color: var(--text);
        display: inline-flex;
        align-items: center;
        justify-content: center;
        cursor: pointer;
        touch-action: manipulation;
      }

      .s-body {
        flex: 1 1 auto;
        min-height: 0;
        overflow-y: auto;
        overscroll-behavior: contain;
        padding: 4px 14px 14px;
        display: flex;
        flex-direction: column;
        gap: 12px;
      }
      .s-body > * { flex-shrink: 0; }

      .view { display: none; flex-direction: column; gap: 12px; }
      .view.active { display: flex; }

      /* Hero Telemetry Strip (4 clean numeric tiles) */
      .metrics {
        display: grid;
        grid-template-columns: repeat(4, 1fr);
        gap: 7px;
      }
      .metric {
        background: var(--card);
        border: 1px solid var(--line);
        border-radius: var(--r-btn);
        padding: 9px 6px;
        text-align: center;
        font-variant-numeric: tabular-nums;
      }
      .metric b { display: block; font-size: 14px; font-weight: 700; line-height: 1.15; }
      .metric span { font-size: 9.5px; color: var(--muted); text-transform: uppercase; letter-spacing: 0.05em; }
      .metrics-bar {
        display: grid;
        grid-template-columns: repeat(6, 1fr);
        gap: 6px;
        grid-column: 1 / -1;
      }
      .metrics-bar .metric {
        padding: 6px 4px;
      }
      .metrics-bar .metric b {
        font-size: 12.5px;
      }
      .metrics-bar .metric span {
        font-size: 8.5px;
      }
      .mini-grid {
        display: grid;
        grid-template-columns: repeat(2, 1fr);
        gap: 6px;
      }
      .mini-cell {
        background: var(--card);
        border: 1px solid var(--line);
        border-radius: var(--r-btn);
        padding: 6px 8px;
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 6px;
        font-size: 11px;
        font-weight: 600;
        min-height: 36px;
      }
      .mini-cell .sel {
        padding: 4px 6px;
        font-size: 10.5px;
        max-width: 82px;
      }
      .mini-cell .seg {
        padding: 4px 8px;
        font-size: 10.5px;
        flex: 0 0 auto;
      }
      @media (max-width: 520px) {
        .metrics-bar { grid-template-columns: repeat(3, 1fr); }
      }
      .spark-card {
        background: var(--card);
        border: 1px solid var(--line);
        border-radius: var(--r-card);
        padding: 9px 11px 8px;
        display: flex;
        flex-direction: column;
        gap: 5px;
      }
      .spark-head {
        display: flex;
        align-items: center;
        justify-content: space-between;
        font-size: 10.5px;
        font-weight: 700;
        color: var(--muted);
        text-transform: uppercase;
        letter-spacing: 0.06em;
      }
      .spark-badge {
        padding: 2px 7px;
        border-radius: 999px;
        font-size: 9.5px;
        font-weight: 700;
        background: var(--card2);
        color: var(--text);
        text-transform: none;
        letter-spacing: 0;
      }
      .spark-badge.ok { background: var(--accent-bg); color: var(--accent); }
      .spark-badge.warn { background: rgba(245, 158, 11, 0.16); color: #f59e0b; }
      .spark-badge.bad { background: rgba(239, 68, 68, 0.18); color: #ef4444; }
      .spark-canvas {
        width: 100%;
        height: 34px;
        display: block;
      }
      .spark-legend {
        display: flex;
        justify-content: space-between;
        font-size: 10px;
        color: var(--muted);
        font-variant-numeric: tabular-nums;
      }

      /* Section label */
      .lbl {
        font-size: 10px;
        font-weight: 700;
        color: var(--muted);
        text-transform: uppercase;
        letter-spacing: 0.08em;
        margin: 4px 2px -2px;
        line-height: 1.2;
      }

      /* 3 Preset Cards */
      .presets {
        display: grid;
        grid-template-columns: repeat(3, 1fr);
        gap: 8px;
      }
      .preset {
        background: var(--card);
        border: 1.5px solid var(--line);
        border-radius: var(--r-card);
        padding: 11px 9px;
        color: var(--text);
        cursor: pointer;
        text-align: left;
        touch-action: manipulation;
        transition: transform 0.1s ease, border-color 0.14s ease, background 0.14s ease;
      }
      .preset:active { transform: scale(0.96); }
      .preset.active { border-color: var(--accent); background: var(--accent-bg); }
      .preset b { display: block; font-size: 12.5px; font-weight: 700; }
      .preset small { display: block; font-size: 10px; color: var(--muted); margin-top: 2px; }

      /* iOS Control Center 2x2 Icon Tiles */
      .tiles {
        display: grid;
        grid-template-columns: repeat(4, 1fr);
        gap: 8px;
      }
      .tile {
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
        gap: 6px;
        padding: 12px 4px;
        border-radius: var(--r-card);
        border: 1px solid var(--line);
        background: var(--card);
        color: var(--text);
        font-size: 11px;
        font-weight: 600;
        cursor: pointer;
        touch-action: manipulation;
        transition: transform 0.1s ease, background 0.14s ease, border-color 0.14s ease;
      }
      .tile:active { transform: scale(0.95); }
      .tile.on {
        background: var(--accent);
        border-color: var(--accent);
        color: var(--accent-ink);
      }

      /* Grouped iOS Settings Card (real toggle switches, clean rows) */
      .group {
        background: var(--card);
        border: 1px solid var(--line);
        border-radius: var(--r-card);
        overflow: hidden;
      }
      .row {
        display: flex;
        align-items: center;
        justify-content: space-between;
        gap: 10px;
        padding: 11px 13px;
        border-top: 1px solid var(--line);
        font-size: 13px;
        font-weight: 500;
      }
      .row:first-child { border-top: none; }
      .row small { display: block; font-size: 10.5px; color: var(--muted); font-weight: 400; margin-top: 1px; }

      /* Real Tactile Toggle Switch */
      .sw {
        position: relative;
        width: 42px;
        height: 24px;
        border-radius: 99px;
        background: var(--card-hi);
        border: 1px solid var(--line);
        cursor: pointer;
        flex-shrink: 0;
        padding: 0;
        touch-action: manipulation;
        transition: background 0.18s ease, border-color 0.18s ease;
      }
      .sw::after {
        content: "";
        position: absolute;
        top: 2px;
        left: 2px;
        width: 18px;
        height: 18px;
        border-radius: 99px;
        background: #ffffff;
        box-shadow: 0 1px 4px rgba(0,0,0,0.35);
        transition: transform 0.2s cubic-bezier(0.22, 1, 0.36, 1);
      }
      .sw.on { background: var(--accent); border-color: var(--accent); }
      .sw.on::after { transform: translateX(18px); }
      :host([data-theme="cyber_brutal"]) .sw,
      :host([data-theme="cyber_brutal"]) .sw::after { border-radius: 0; }

      /* Proper Visible Range Slider (with explicit runnable-track!) */
      .slider-card {
        background: var(--card);
        border: 1px solid var(--line);
        border-radius: var(--r-card);
        padding: 12px 14px;
      }
      .slider-top {
        display: flex;
        justify-content: space-between;
        align-items: center;
        margin-bottom: 10px;
        font-size: 12.5px;
        font-weight: 600;
      }
      .slider-val {
        font-variant-numeric: tabular-nums;
        color: var(--accent);
        font-weight: 700;
      }
      input[type="range"].rng {
        -webkit-appearance: none;
        appearance: none;
        width: 100%;
        height: 22px;
        background: transparent;
        cursor: pointer;
        margin: 0;
      }
      input[type="range"].rng::-webkit-slider-runnable-track {
        width: 100%;
        height: 6px;
        border-radius: 99px;
        background: var(--card-hi);
        border: 1px solid var(--line);
      }
      input[type="range"].rng::-webkit-slider-thumb {
        -webkit-appearance: none;
        appearance: none;
        width: 18px;
        height: 18px;
        margin-top: -7px;
        border-radius: 50%;
        background: #ffffff;
        border: 2.5px solid var(--accent);
        box-shadow: 0 2px 6px rgba(0,0,0,0.45);
      }

      /* Clean Dropdown */
      .sel {
        background: var(--sheet);
        color: var(--text);
        border: 1px solid var(--line);
        border-radius: 9px;
        padding: 6px 10px;
        font-size: 12px;
        font-weight: 600;
        max-width: 165px;
      }

      /* Segmented Pill Row */
      .segs {
        display: flex;
        gap: 6px;
        flex-wrap: wrap;
      }
      .seg {
        flex: 1 1 auto;
        padding: 8px 8px;
        border-radius: var(--r-btn);
        border: 1px solid var(--line);
        background: var(--card);
        color: var(--text);
        font-size: 11.5px;
        font-weight: 600;
        cursor: pointer;
        text-align: center;
        touch-action: manipulation;
      }
      .seg.on {
        background: var(--accent);
        border-color: var(--accent);
        color: var(--accent-ink);
      }

      /* 6 Theme Cards */
      .themes {
        display: grid;
        grid-template-columns: repeat(3, 1fr);
        gap: 8px;
      }
      .tcard {
        display: flex;
        align-items: center;
        gap: 7px;
        padding: 9px 9px;
        border-radius: var(--r-btn);
        border: 1.5px solid var(--line);
        background: var(--card);
        color: var(--text);
        font-size: 11px;
        font-weight: 600;
        cursor: pointer;
        touch-action: manipulation;
      }
      .tcard.active { border-color: var(--accent); background: var(--accent-bg); }
      .tsw { width: 16px; height: 16px; border-radius: 99px; border: 1px solid rgba(255,255,255,0.25); flex-shrink: 0; }

      /* Bottom Tab Navigation Bar */
      /* INTEGRATED_PAD_CREDITS_V59 */
      .tabbar {
        display: grid;
        grid-template-columns: repeat(5, 1fr);
        border-top: 1px solid var(--line);
        background: var(--sheet);
        padding: 6px 8px max(8px, env(safe-area-inset-bottom));
        gap: 6px;
        flex-shrink: 0;
      }
      .tab {
        display: flex;
        flex-direction: column;
        align-items: center;
        justify-content: center;
        gap: 3px;
        padding: 7px 4px;
        border-radius: var(--r-btn);
        border: none;
        background: transparent;
        color: var(--muted);
        font-size: 10.5px;
        font-weight: 600;
        cursor: pointer;
        touch-action: manipulation;
      }
      .tab.active {
        background: var(--accent-bg);
        color: var(--accent);
      }

      /* ---- Statistics HUD (Clean, Single-Tap Instant) ---- */
      .hud {
        position: fixed;
        min-width: 210px;
        max-width: 276px;
        border-radius: var(--r-card);
        border: 1px solid var(--line);
        background: var(--sheet);
        color: var(--text);
        font-variant-numeric: tabular-nums;
        box-shadow: 0 8px 28px rgba(0,0,0,0.5);
        pointer-events: none;
        z-index: 2147483646;
        overflow: hidden;
      }
      .hud.pos-top-right { top: 12px; right: 12px; }
      .hud.pos-top-left { top: 12px; left: 12px; }
      .hud.pos-bottom-right { bottom: 12px; right: 12px; }
      .hud.pos-bottom-left { bottom: 12px; left: 12px; }
      .hud.hidden { display: none !important; }
      .hud-head {
        display: flex;
        align-items: center;
        justify-content: space-between;
        padding: 6px 9px;
        background: var(--card);
        border-bottom: 1px solid var(--line);
      }
      .hud-badges { display: flex; gap: 5px; font-size: 10px; font-weight: 800; }
      .pill-codec { background: var(--accent); color: var(--accent-ink); padding: 1.5px 6px; border-radius: 5px; }
      .pill-hw { background: var(--card-hi); color: var(--text); padding: 1.5px 6px; border-radius: 5px; }
      .hud-btns { display: flex; gap: 5px; pointer-events: auto !important; }
      .hbtn {
        width: 26px;
        height: 26px;
        border-radius: 7px;
        border: 1px solid var(--line);
        background: var(--sheet);
        color: var(--text);
        display: inline-flex;
        align-items: center;
        justify-content: center;
        cursor: pointer;
        padding: 0;
        pointer-events: auto !important;
        touch-action: manipulation;
      }
      .hbtn:active { transform: scale(0.9); }
      .hud-grid {
        padding: 7px 10px;
        display: grid;
        grid-template-columns: auto auto;
        gap: 3px 12px;
        font-size: 11px;
      }
      .hk { color: var(--muted); }
      .hv { font-weight: 700; text-align: right; }
      .hud-strip {
        display: none;
        align-items: center;
        gap: 8px;
        padding: 6px 9px;
        font-size: 11px;
        font-weight: 700;
        white-space: nowrap;
      }
      .hud.compact .hud-head, .hud.compact .hud-grid { display: none; }
      .hud.compact .hud-strip { display: flex; }
      .hud.compact { min-width: 0; max-width: calc(100vw - 24px); }

      /* GPU acceleration & smooth scrolling */
      .sheet {
        will-change: transform;
        transform: translate3d(0, 105%, 0);
      }
      .sheet.open {
        transform: translate3d(0, 0, 0);
      }
      .s-body {
        -webkit-overflow-scrolling: touch;
        touch-action: pan-y;
      }
      .grabber {
        touch-action: none;
        cursor: grab;
        padding: 4px 0;
        background-clip: content-box;
        height: 12px;
        width: 56px;
        margin: 4px auto 0;
      }
      .s-shell {
        display: flex;
        flex-direction: column;
        flex: 1 1 auto;
        min-height: 0;
        overflow: hidden;
      }
      .s-main {
        display: flex;
        flex-direction: column;
        flex: 1 1 auto;
        min-height: 0;
        overflow: hidden;
      }
      .col {
        display: flex;
        flex-direction: column;
        gap: 8px;
        min-width: 0;
      }

      /* LANDSCAPE COMMAND DECK — Fits comfortably with ZERO cut-off! */
      @media (orientation: landscape), (max-height: 540px) {
        .sheet {
          max-width: min(740px, 94vw);
          max-height: 90dvh;
          border-radius: var(--r-sheet) var(--r-sheet) 0 0;
        }
        .grabber { display: none; }
        .s-shell {
          flex-direction: row;
        }
        .tabbar {
          order: -1;
          grid-template-columns: 1fr;
          grid-auto-rows: min-content;
          align-content: center;
          width: 74px;
          border-top: none;
          border-right: 1px solid var(--line);
          padding: 10px 6px;
          gap: 8px;
        }
        .tab {
          padding: 10px 4px;
          font-size: 10px;
        }
        .s-head {
          padding: 9px 14px 7px;
          border-bottom: 1px solid var(--line);
        }
        .s-title { font-size: 14px; }
        .s-close { width: 28px; height: 28px; }
        .s-body {
          padding: 10px 14px 12px;
          gap: 10px;
        }
        .view[data-view="play"].active,
        .view[data-view="video"].active {
          display: grid;
          grid-template-columns: 1fr 1fr;
          gap: 14px;
          align-items: start;
        }
        .themes {
          grid-template-columns: repeat(6, 1fr);
        }
        .tcard {
          flex-direction: column;
          padding: 8px 4px;
          font-size: 9.5px;
          gap: 4px;
          text-align: center;
        }
        .tiles {
          gap: 6px;
        }
        .tile {
          padding: 9px 4px;
          font-size: 10px;
          gap: 4px;
        }
        .metrics { gap: 6px; }
        .metric { padding: 7px 4px; }
        .metric b { font-size: 13px; }
        .preset { padding: 8px 7px; }
        .slider-card { padding: 9px 11px; }
        .row { padding: 8px 11px; font-size: 12px; }
        .dock { height: 19px; padding: 0 7px; font-size: 9px; }
      }

    `;
  }

  function mount() {
    if (shadowHost && shadowHost.isConnected) return;
    if (!document.documentElement) return;

    shadowHost = document.createElement('div');
    shadowHost.id = 'xnc-shadow-host';
    shadowRoot = shadowHost.attachShadow({ mode: 'open' });

    const style = document.createElement('style');
    style.textContent = buildStyles();
    shadowRoot.appendChild(style);

    // Statistics HUD
    hudEl = document.createElement('div');
    hudEl.className = 'hud pos-top-right hidden';
    hudEl.innerHTML = `
      <div class="hud-head">
        <div class="hud-badges">
          <span class="pill-codec" id="hud-codec">-</span>
          <span class="pill-hw" id="hud-hw">?</span>
        </div>
        <div class="hud-btns">
          <button type="button" class="hbtn" id="hud-min" aria-label="Ringkas">${ICON.min}</button>
          <button type="button" class="hbtn" id="hud-close" aria-label="Tutup">${ICON.close}</button>
        </div>
      </div>
      <div class="hud-grid">
        <span class="hk">Resolusi</span><span class="hv" id="hud-res">-</span>
        <span class="hk">FPS / GL</span><span class="hv" id="hud-fps">-</span>
        <span class="hk">Bitrate</span><span class="hv" id="hud-br">-</span>
        <span class="hk">Ping / Jitter</span><span class="hv" id="hud-net">-</span>
        <span class="hk">Loss / Drop</span><span class="hv" id="hud-loss">-</span>
      </div>
      <div class="hud-strip">
        <span id="hud-strip-text">-</span>
        <div class="hud-btns">
          <button type="button" class="hbtn" id="hud-exp" aria-label="Perluas">${ICON.plus}</button>
          <button type="button" class="hbtn" id="hud-close2" aria-label="Tutup">${ICON.close}</button>
        </div>
      </div>
    `;
    shadowRoot.appendChild(hudEl);

    // Slim Docked Handle
    dockEl = document.createElement('button');
    dockEl.type = 'button';
    dockEl.className = 'dock';
    dockEl.setAttribute('aria-label', 'Buka xCloud Control Center');
    dockEl.innerHTML = `<span class="dock-dot" aria-hidden="true"></span><span class="dock-txt" id="dock-txt">xCloud</span><span class="dock-chev" aria-hidden="true"></span>`;
    shadowRoot.appendChild(dockEl);

    // Backdrop
    backdropEl = document.createElement('div');
    backdropEl.className = 'backdrop';
    shadowRoot.appendChild(backdropEl);

    // Brand-New Bottom Sheet Control Center
    const themeCardsHtml = THEME_LIST.map((t) =>
      `<button type="button" class="tcard" data-theme-id="${t.id}"><span class="tsw" style="background:${t.swatch}"></span><span>${t.name}</span></button>`
    ).join('');

    sheetEl = document.createElement('aside');
    sheetEl.className = 'sheet';
    sheetEl.innerHTML = `
      <div class="grabber" id="s-grabber"></div>
      <div class="s-shell">
      <div class="s-main">
      <div class="s-head">
        <div>
          <div class="s-title">xCloud Control Center</div>
          <div class="s-sub" id="s-sub">Siap bermain · Alt+Q</div>
        </div>
        <button type="button" class="s-close" id="s-close" aria-label="Tutup">${ICON.close}</button>
      </div>

      <div class="s-body" id="s-body">
        <!-- TAB 1: PLAY -->
        <div class="view active" data-view="play">
          <div class="metrics-bar">
            <div class="metric"><b id="m-fps">0</b><span>FPS</span></div>
            <div class="metric"><b id="m-res">-</b><span>Res</span></div>
            <div class="metric"><b id="m-br">0.0</b><span>Mbps</span></div>
            <div class="metric"><b id="m-rtt">0ms</b><span>Ping</span></div>
            <div class="metric"><b id="m-codec">-</b><span>Codec</span></div>
            <div class="metric"><b id="m-loss">0ms · 0%</b><span>Jitter</span></div>
          </div>

          <div class="col">
            <div class="lbl">Profil 1-Tap</div>
            <div class="presets">
              <button type="button" class="preset" data-profile="balanced"><b>Seimbang</b><small>1080p · 20M</small></button>
              <button type="button" class="preset" data-profile="smooth"><b>Lancar</b><small>720p · 10M</small></button>
              <button type="button" class="preset" data-profile="ultra"><b>Tajam</b><small>1080p · 35M</small></button>
            </div>

            <div class="spark-card">
              <div class="spark-head">
                <span>Grafik Ping &amp; FPS Live</span>
                <span class="spark-badge" id="spark-badge">Siaga</span>
              </div>
              <canvas class="spark-canvas" id="spark-canvas" width="280" height="34"></canvas>
              <div class="spark-legend">
                <span id="spark-fps-lbl">FPS: 0 (min 0)</span>
                <span id="spark-rtt-lbl">Ping: 0ms (max 0ms)</span>
              </div>
            </div>

            <div class="lbl">Fitur Eksklusif</div>
            <div class="mini-grid">
              <div class="mini-cell">
                <span>Audio</span>
                <select class="sel" id="s-audio">
                  <option value="off">Normal</option>
                  <option value="night">Malam</option>
                  <option value="boost">Boost+</option>
                </select>
              </div>
              <div class="mini-cell">
                <span>Shot</span>
                <button type="button" class="seg" id="btn-shot">Screenshot</button>
              </div>
              <div class="mini-cell">
                <span>Anti-Back</span>
                <button type="button" class="sw" id="sw-edge" aria-label="Edge Guard Anti-Back"></button>
              </div>
              <div class="mini-cell">
                <span>Getar UI</span>
                <button type="button" class="sw" id="sw-haptic" aria-label="Haptic UI"></button>
              </div>
              <div class="mini-cell">
                <span>Reverse</span>
                <button type="button" class="seg" id="btn-reverse">Undo</button>
              </div>
              <div class="mini-cell">
                <span>Reset</span>
                <button type="button" class="seg" id="btn-reset-safe">Default</button>
              </div>
              <div class="mini-cell">
                <span>UA HQ</span>
                <button type="button" class="seg" id="btn-ua-profile">Tizen</button>
              </div>
              <div class="mini-cell">
                <span>Stabil 60</span>
                <button type="button" class="sw" id="sw-stabil" aria-label="Mode Stabil 60 FPS"></button>
              </div>
              <div class="mini-cell">
                <span>Profil</span>
                <button type="button" class="seg" id="btn-switch-profile">Ganti</button>
              </div>
            </div>
          </div>

          <div class="col">
            <div class="lbl">Aksi Cepat</div>
            <div class="tiles">
              <button type="button" class="tile" id="t-perf">${ICON.bolt}<span>Boost</span></button>
              <button type="button" class="tile" id="t-vivid">${ICON.sun || ICON.bolt}<span>Vivid</span></button>
              <button type="button" class="tile" id="t-hud">${ICON.chart}<span>Stats</span></button>
              <button type="button" class="tile" id="t-reload">${ICON.refresh || ICON.bolt}<span>Reload</span></button>
            </div>

            <div class="slider-card">
              <div class="slider-top">
                <span>Batas Bitrate</span>
                <span class="slider-val" id="v-br">20 Mbps</span>
              </div>
              <input type="range" class="rng" id="r-br" min="0" max="50" step="1" value="20" />
            </div>

            <div class="lbl">Stream &amp; Engine</div>
            <div class="mini-grid">
              <div class="mini-cell">
                <span>Res</span>
                <select class="sel" id="s-res">
                  <option value="auto">Auto</option>
                  <option value="720p">720p</option>
                  <option value="1080p">1080p</option>
                  <option value="1440p">1440p</option>
                </select>
              </div>
              <div class="mini-cell">
                <span>FPS</span>
                <select class="sel" id="s-fps">
                  <option value="60">60 FPS</option>
                  <option value="30">30 FPS</option>
                </select>
              </div>
              <div class="mini-cell">
                <span>Jitter</span>
                <select class="sel" id="s-jitter">
                  <option value="low_latency">Low</option>
                  <option value="balanced">Bal</option>
                  <option value="stable">Stab</option>
                  <option value="auto">Auto</option>
                </select>
              </div>
              <div class="mini-cell">
                <span>1FPS Fix</span>
                <button type="button" class="sw" id="sw-watchdog" aria-label="Watchdog Anti-1FPS"></button>
              </div>
              <div class="mini-cell">
                <span>Layar</span>
                <button type="button" class="seg" id="btn-fs">Fullscreen</button>
              </div>
              <div class="mini-cell">
                <span>WebGL</span>
                <button type="button" class="seg" id="btn-retry-gl">Retry GL</button>
              </div>
            </div>
          </div>
        </div>

        <!-- TAB 2: VIDEO -->
        <div class="view" data-view="video">
          <div class="col">
          <div class="lbl">Ukuran Layar</div>
          <div class="segs">
            <button type="button" class="seg" data-fit="contain">Contain</button>
            <button type="button" class="seg" data-fit="cover">Cover</button>
            <button type="button" class="seg" data-fit="fill">Stretch</button>
          </div>

          <div class="lbl">Tone Warna</div>
          <div class="segs">
            <button type="button" class="seg" data-color="auto">Auto</button>
            <button type="button" class="seg" data-color="normal">Normal</button>
            <button type="button" class="seg" data-color="clarity">Clarity</button>
            <button type="button" class="seg" data-color="bright">Terang</button>
            <button type="button" class="seg" data-color="vivid">Vivid</button>
          </div>

          <div class="slider-card">
            <div class="slider-top">
              <span>Ketajaman (RCAS)</span>
              <span class="slider-val" id="v-sharp">45%</span>
            </div>
            <input type="range" class="rng" id="r-sharp" min="0" max="100" step="1" value="45" />
          </div>

          </div>
          <div class="col">
          <div class="group">
            <div class="row">
              <div>Codec Prioritas</div>
              <select class="sel" id="s-codec">
                <option value="auto">Auto</option>
                <option value="h264">H.264</option>
                <option value="hevc">HEVC / H.265</option>
                <option value="av1">AV1</option>
                <option value="vp9">VP9</option>
              </select>
            </div>
            <div class="row">
              <div>Upscaler Shader</div>
              <select class="sel" id="s-scaler">
                <option value="catmull_rom">Catmull-Rom</option>
                <option value="easu">EASU Lite</option>
                <option value="bilinear">Bilinear</option>
                <option value="off">Off (Native)</option>
              </select>
            </div>
            <div class="row">
              <div>Kunci 1080p</div>
              <button type="button" class="sw" id="sw-1080" aria-label="Kunci 1080p"></button>
            </div>
            <div class="row">
              <div>Bitrate Adaptif<small>Otomatis stabil saat sinyal drop</small></div>
              <button type="button" class="sw" id="sw-adapt" aria-label="Bitrate Adaptif"></button>
            </div>
            <div class="row">
              <div>Anti-Zoom Sentuh<small>Kunci cubit saat main game</small></div>
              <button type="button" class="sw" id="sw-touch" aria-label="Anti-Zoom"></button>
            </div>
            <div class="row">
              <div>Layar Tetap Menyala</div>
              <button type="button" class="sw" id="sw-awake" aria-label="Wake Lock"></button>
            </div>
          </div>
          </div>
        </div>

        
        <!-- TAB PAD: FULL CONTROLLER STUDIO (xvcSettings) -->
        <div class="view" data-view="pad">
          <div class="lbl">Virtual Controller · Handheld Pro v5.0</div>
          <div class="group">
            <div class="row">
              <div>Aktifkan Controller</div>
              <button type="button" class="sw" id="xvc-enabled" aria-label="Aktifkan Controller"></button>
            </div>
            <div class="row">
              <div>Tampilkan Overlay</div>
              <button type="button" class="sw" id="xvc-visible" aria-label="Tampilkan Overlay"></button>
            </div>
            <div class="row">
              <div>Mode Edit Layout (Geser Tombol)</div>
              <button type="button" class="sw" id="xvc-edit" aria-label="Mode Edit Layout"></button>
            </div>
            <div class="row">
              <div>Snap Grid saat Edit</div>
              <button type="button" class="sw" id="xvc-snap" aria-label="Snap Grid"></button>
            </div>
            <div class="row">
              <div>Getaran / Haptics</div>
              <button type="button" class="sw" id="xvc-haptics" aria-label="Getaran"></button>
            </div>
            <div class="row">
              <div>Zero-Blur (Performa GPU)</div>
              <button type="button" class="sw" id="xvc-zeroblur" aria-label="Zero Blur"></button>
            </div>
          </div>

          <div class="mini-grid">
            <div class="mini-cell">
              <span>Tema Pad</span>
              <select class="sel" id="xvc-theme">
                <option value="obsidian">Obsidian</option>
                <option value="carbon">Carbon</option>
                <option value="arctic">Arctic</option>
                <option value="cyber">Cyber</option>
              </select>
            </div>
            <div class="mini-cell">
              <span>Layout</span>
              <select class="sel" id="xvc-layout">
                <option value="split">Pro Split</option>
                <option value="classic">Classic</option>
              </select>
            </div>
            <div class="mini-cell">
              <span>Stick Kiri</span>
              <select class="sel" id="xvc-sl">
                <option value="adaptive">Adaptive</option>
                <option value="fixed">Fixed</option>
              </select>
            </div>
            <div class="mini-cell">
              <span>Stick Kanan</span>
              <select class="sel" id="xvc-sr">
                <option value="adaptive">Adaptive</option>
                <option value="fixed">Fixed</option>
              </select>
            </div>
          </div>

          <div class="slider-card">
            <div class="slider-top"><span>Transparansi Tombol</span><span class="slider-val" id="xvc-op-v">84%</span></div>
            <input type="range" class="rng" id="xvc-op" min="20" max="100" step="2" value="84" />
          </div>
          <div class="slider-card">
            <div class="slider-top"><span>Skala Ukuran Tombol</span><span class="slider-val" id="xvc-sc-v">100%</span></div>
            <input type="range" class="rng" id="xvc-sc" min="60" max="140" step="5" value="100" />
          </div>
          <div class="slider-card">
            <div class="slider-top"><span>Deadzone Analog</span><span class="slider-val" id="xvc-dz-v">0.08</span></div>
            <input type="range" class="rng" id="xvc-dz" min="0" max="35" step="1" value="8" />
          </div>
          <div class="slider-card">
            <div class="slider-top"><span>Sensitivitas Stick</span><span class="slider-val" id="xvc-sens-v">1.00×</span></div>
            <input type="range" class="rng" id="xvc-sens" min="50" max="200" step="5" value="100" />
          </div>

          <div class="lbl">Analog &amp; Keyboard/Mouse</div>
          <div class="group">
            <div class="row">
              <div>Adaptive Follow</div>
              <button type="button" class="sw" id="xvc-afollow" aria-label="Adaptive Follow"></button>
            </div>
            <div class="row">
              <div>Adaptive Wide Zone</div>
              <button type="button" class="sw" id="xvc-awide" aria-label="Adaptive Wide Zone"></button>
            </div>
            <div class="row">
              <div>Keyboard Fallback</div>
              <button type="button" class="sw" id="xvc-kbm" aria-label="Keyboard Fallback"></button>
            </div>
            <div class="row">
              <div>Cegah Scroll Tombol Panah/Space</div>
              <button type="button" class="sw" id="xvc-noscroll" aria-label="Prevent Scroll Keys"></button>
            </div>
            <div class="row">
              <div>Sembunyikan Overlay saat KBM</div>
              <button type="button" class="sw" id="xvc-hidekbm" aria-label="Hide Overlay KBM"></button>
            </div>
          </div>

          <div class="mini-grid">
            <div class="mini-cell">
              <span>Preset</span>
              <button type="button" class="seg" id="xvc-reset">Reset Pro</button>
            </div>
            <div class="mini-cell">
              <span>Status</span>
              <span id="xvc-status" style="font-weight:600;font-size:11px;opacity:.85">Aktif</span>
            </div>
          </div>
        </div>

        <!-- TAB CREDITS: LIVE AUTO-UPDATING GITHUB CARD ONLY -->
        <div class="view" data-view="credits">
          <div class="group" id="gh-card-root" style="padding:14px;display:flex;flex-direction:column;gap:12px;">
            <div style="display:flex;align-items:center;gap:12px;">
              <img id="gh-avatar" src="data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='64' height='64'%3E%3Crect width='64' height='64' fill='%231b1f27'/%3E%3Ctext x='50%25' y='55%25' fill='%2394a3b8' font-size='24' font-family='sans-serif' text-anchor='middle' dominant-baseline='middle'%3ES%3C/text%3E%3C/svg%3E" alt="Shereneeeee" style="width:58px;height:58px;border-radius:50%;object-fit:cover;border:2px solid var(--acc);background:#1b1f27;flex-shrink:0;" />
              <div style="min-width:0;flex:1;">
                <div id="gh-name" style="font-size:15px;font-weight:700;color:var(--txt);white-space:nowrap;overflow:hidden;text-overflow:ellipsis;">Shereneeeee</div>
                <div id="gh-login" style="font-size:11.5px;color:var(--acc);font-weight:600;">@Shereneeeee</div>
                <div id="gh-meta" style="font-size:11px;opacity:.7;margin-top:2px;">Memuat profil GitHub...</div>
              </div>
              <button type="button" class="seg" id="gh-refresh" style="flex-shrink:0;width:auto;min-width:0;padding:6px 14px;">Refresh</button>
            </div>
            <div id="gh-bio" style="font-size:12px;line-height:1.45;opacity:.88;"></div>
            <div style="display:grid;grid-template-columns:repeat(3,1fr);gap:8px;text-align:center;">
              <div style="background:rgba(255,255,255,0.05);border:1px solid var(--line);border-radius:10px;padding:8px 4px;">
                <div id="gh-repos" style="font-size:15px;font-weight:700;color:var(--txt);">–</div>
                <div style="font-size:10px;opacity:.65;text-transform:uppercase;letter-spacing:.4px;">Repos</div>
              </div>
              <div style="background:rgba(255,255,255,0.05);border:1px solid var(--line);border-radius:10px;padding:8px 4px;">
                <div id="gh-followers" style="font-size:15px;font-weight:700;color:var(--txt);">–</div>
                <div style="font-size:10px;opacity:.65;text-transform:uppercase;letter-spacing:.4px;">Followers</div>
              </div>
              <div style="background:rgba(255,255,255,0.05);border:1px solid var(--line);border-radius:10px;padding:8px 4px;">
                <div id="gh-following" style="font-size:15px;font-weight:700;color:var(--txt);">–</div>
                <div style="font-size:10px;opacity:.65;text-transform:uppercase;letter-spacing:.4px;">Following</div>
              </div>
            </div>
            <div id="gh-repo-list" style="display:flex;flex-direction:column;gap:6px;"></div>
            <div style="display:flex;align-items:center;justify-content:flex-end;gap:8px;font-size:11px;padding-top:6px;border-top:1px solid var(--line);">
              <a href="https://github.com/Shereneeeee" target="_blank" rel="noopener noreferrer" style="color:var(--acc);font-weight:600;text-decoration:none;">github.com/Shereneeeee ↗</a>
            </div>
          </div>
        </div>

        <!-- TAB 3: MORE -->
        <div class="view" data-view="more">
          <div class="lbl">Tema Tampilan</div>
          <div class="themes">${themeCardsHtml}</div>

          <div class="group">
            <div class="row">
              <div>Aktifkan Ekstensi</div>
              <button type="button" class="sw" id="sw-enabled" aria-label="Aktifkan Ekstensi"></button>
            </div>
            <div class="row">
              <div>HUD Mode Ringkas</div>
              <button type="button" class="sw" id="sw-compact" aria-label="HUD Ringkas"></button>
            </div>
            <div class="row">
              <div>Posisi HUD</div>
              <select class="sel" id="s-hudpos">
                <option value="top-right">Kanan Atas</option>
                <option value="top-left">Kiri Atas</option>
                <option value="bottom-right">Kanan Bawah</option>
                <option value="bottom-left">Kiri Bawah</option>
              </select>
            </div>
            <div class="row">
              <div>UA Spoof</div>
              <select class="sel" id="s-ua">
                <option value="tizen">Samsung Tizen 8</option>
                <option value="tizen7">Samsung Tizen 7</option>
                <option value="edge_desktop">Edge Desktop</option>
                <option value="off">Off</option>
              </select>
            </div>
            <div class="row">
              <div>Bypass Region</div>
              <button type="button" class="sw" id="sw-region" aria-label="Bypass Region"></button>
            </div>
            <div class="row">
              <div>Server Region</div>
              <select class="sel" id="s-region">
                <option value="sg">Singapore (SG)</option>
                <option value="jp">Japan (JP)</option>
                <option value="kr">Korea (KR)</option>
                <option value="us">United States (US)</option>
                <option value="uk">United Kingdom (UK)</option>
                <option value="au">Australia (AU)</option>
                <option value="br">Brazil (BR)</option>
              </select>
            </div>
          </div>
        </div>
      </div>
      </div>
      <div class="tabbar" role="tablist">
        <button type="button" class="tab active" data-tab="play">${ICON.play}<span>Play</span></button>
        <button type="button" class="tab" data-tab="video">${ICON.video}<span>Video</span></button>
        <button type="button" class="tab" data-tab="pad">${ICON.pad || ICON.play}<span>Pad</span></button>
        <button type="button" class="tab" data-tab="credits">${ICON.info || ICON.more}<span>Credit</span></button>
        <button type="button" class="tab" data-tab="more">${ICON.more}<span>Lainnya</span></button>
      </div>
      </div>
    `;
    shadowRoot.appendChild(sheetEl);
    document.documentElement.appendChild(shadowHost);
    bindEvents();
  }

  const sparkFpsHist = [];
  const sparkRttHist = [];
  const MAX_SPARK = 36;
  const audioNodeMap = new WeakMap();
  const THEME_ACCENTS = {
    obsidian: '#22c55e',
    studio_light: '#2563eb',
    cyber_brutal: '#ff3b5c',
    vapor_synth: '#ec4899',
    retro_dos: '#22c55e',
    warm_nord: '#e07a5f',
    crimson_oled: '#ff2d55',
    emerald_forest: '#4ade80',
    amber_noir: '#f59e0b',
    arctic_frost: '#38bdf8',
    blueprint_cad: '#7dd3fc',
    sakura_paper: '#e11d48'
  };
  let lastAudioMode = 'off';
  let lastAudioVideo = null;
  let lastSparkDrawMs = 0;
  let lastDockText = '';

  function pulseHaptic(ms) {
    if (!currentConfig.hapticUi) return;
    try {
      if (navigator.vibrate) navigator.vibrate(ms || 8);
    } catch (_) {}
  }

  function collectMediaElements(rootNode, tagName, out) {
    if (!rootNode) return;
    try {
      rootNode.querySelectorAll(tagName).forEach((el) => out.push(el));
      rootNode.querySelectorAll('*').forEach((el) => {
        if (el !== shadowHost && el.shadowRoot) {
          collectMediaElements(el.shadowRoot, tagName, out);
        }
      });
    } catch (_) {}
  }

  function getActiveGameVideo() {
    const vids = [];
    collectMediaElements(document, 'video', vids);
    if (!vids.length) return null;
    vids.sort((a, b) => (b.videoWidth * b.videoHeight) - (a.videoWidth * a.videoHeight));
    const top = vids[0];
    return top && top.videoWidth > 0 && top.readyState >= 2 ? top : null;
  }

  function getActiveStreamSurface() {
    const vid = getActiveGameVideo();
    if (vid) return { el: vid, w: vid.videoWidth, h: vid.videoHeight };
    const canvases = [];
    collectMediaElements(document, 'canvas', canvases);
    const valid = canvases.filter((c) => c.width >= 320 && c.height >= 180);
    if (!valid.length) return null;
    valid.sort((a, b) => (b.width * b.height) - (a.width * a.height));
    return { el: valid[0], w: valid[0].width, h: valid[0].height };
  }

  function applyAudioEngine(force) {
    const mode = currentConfig.audioBoostMode || 'off';
    const vid = getActiveGameVideo();
    if (!vid) return;
    if (!force && lastAudioMode === mode && lastAudioVideo === vid) return;
    const existing = audioNodeMap.get(vid);
    if (mode === 'off' && !existing) {
      lastAudioMode = mode;
      lastAudioVideo = vid;
      return;
    }
    try {
      let chain = existing;
      if (!chain) {
        const AC = window.AudioContext || window.webkitAudioContext;
        if (!AC) return;
        const ctx = new AC();
        const src = ctx.createMediaElementSource(vid);
        const comp = ctx.createDynamicsCompressor();
        const gain = ctx.createGain();
        src.connect(comp);
        comp.connect(gain);
        gain.connect(ctx.destination);
        chain = { ctx, comp, gain };
        audioNodeMap.set(vid, chain);
      }
      if (chain.ctx.state === 'suspended' && mode !== 'off') {
        chain.ctx.resume().catch(() => {});
      }
      const t = chain.ctx.currentTime;
      if (mode === 'night') {
        chain.comp.threshold.setTargetAtTime(-28, t, 0.05);
        chain.comp.knee.setTargetAtTime(24, t, 0.05);
        chain.comp.ratio.setTargetAtTime(8, t, 0.05);
        chain.comp.attack.setTargetAtTime(0.005, t, 0.05);
        chain.comp.release.setTargetAtTime(0.18, t, 0.05);
        chain.gain.gain.setTargetAtTime(1.22, t, 0.05);
      } else if (mode === 'boost') {
        chain.comp.threshold.setTargetAtTime(-16, t, 0.05);
        chain.comp.knee.setTargetAtTime(18, t, 0.05);
        chain.comp.ratio.setTargetAtTime(4, t, 0.05);
        chain.comp.attack.setTargetAtTime(0.004, t, 0.05);
        chain.comp.release.setTargetAtTime(0.14, t, 0.05);
        chain.gain.gain.setTargetAtTime(1.3, t, 0.05);
      } else {
        chain.comp.threshold.setTargetAtTime(0, t, 0.05);
        chain.comp.ratio.setTargetAtTime(1, t, 0.05);
        chain.gain.gain.setTargetAtTime(1.0, t, 0.05);
      }
      lastAudioMode = mode;
      lastAudioVideo = vid;
    } catch (_) {}
  }

  function captureSnapshot() {
    const b = shadowRoot && shadowRoot.querySelector('#btn-shot');
    const flash = (txt) => {
      if (!b) return;
      b.textContent = txt;
      setTimeout(() => { if (b) b.textContent = 'Screenshot'; }, 1300);
    };
    const surface = getActiveStreamSurface();
    if (!surface) { flash('No Stream'); return; }
    try {
      const c = document.createElement('canvas');
      c.width = surface.w;
      c.height = surface.h;
      const g = c.getContext('2d');
      g.drawImage(surface.el, 0, 0, c.width, c.height);
      const ts = new Date().toISOString().replace(/[:.]/g, '-').slice(0, 19);
      const fname = `xcloud-shot-${ts}.png`;
      // Di Android APK, simpan langsung ke Galeri via MediaStore (blob <a download> tidak bekerja di WebView)
      if (window.AndroidBridge && typeof window.AndroidBridge.saveScreenshot === 'function') {
        try {
          const dataUrl = c.toDataURL('image/png');
          const ok = window.AndroidBridge.saveScreenshot(dataUrl, fname);
          flash(ok ? 'Saved!' : 'Error');
          return;
        } catch (_) {
          flash('Blocked');
          return;
        }
      }
      if (typeof c.toBlob === 'function') {
        c.toBlob((blob) => {
          if (!blob) { flash('Blocked'); return; }
          const blobUrl = URL.createObjectURL(blob);
          const a = document.createElement('a');
          a.href = blobUrl;
          a.download = fname;
          a.rel = 'noopener';
          document.body.appendChild(a);
          a.click();
          a.remove();
          setTimeout(() => URL.revokeObjectURL(blobUrl), 4000);
          flash('Saved!');
        }, 'image/png');
      } else {
        const url = c.toDataURL('image/png');
        const a = document.createElement('a');
        a.href = url;
        a.download = fname;
        document.body.appendChild(a);
        a.click();
        a.remove();
        flash('Saved!');
      }
    } catch (_) {
      flash('Blocked');
    }
  }

  function pushSparkSample(fps, rtt, active) {
    if (!active) return;
    sparkFpsHist.push(fps);
    sparkRttHist.push(rtt);
    if (sparkFpsHist.length > MAX_SPARK) sparkFpsHist.shift();
    if (sparkRttHist.length > MAX_SPARK) sparkRttHist.shift();
  }

  function drawSparkline(q, force) {
    if (!force && activeTab !== 'play') return;
    const now = performance.now();
    if (!force && (now - lastSparkDrawMs) < 500) return;
    lastSparkDrawMs = now;
    const cv = q('#spark-canvas');
    if (!cv) return;
    const ctx = cv.getContext('2d');
    const w = cv.width, h = cv.height;
    ctx.clearRect(0, 0, w, h);

    // Subtle baseline grid
    ctx.strokeStyle = 'rgba(148,163,184,0.16)';
    ctx.lineWidth = 1;
    ctx.beginPath();
    ctx.moveTo(0, h * 0.5);
    ctx.lineTo(w, h * 0.5);
    ctx.stroke();

    const accent = THEME_ACCENTS[currentConfig.uiTheme] || '#22c55e';
    const badge = q('#spark-badge');
    const fpsLbl = q('#spark-fps-lbl');
    const rttLbl = q('#spark-rtt-lbl');

    if (sparkFpsHist.length < 2) {
      if (badge) { badge.className = 'spark-badge'; badge.textContent = 'Siaga'; }
      if (fpsLbl) fpsLbl.textContent = 'FPS: 0 (min 0)';
      if (rttLbl) rttLbl.textContent = 'Ping: 0ms (max 0ms)';
      return;
    }

    const n = sparkFpsHist.length;
    const step = w / (MAX_SPARK - 1);
    const offsetX = (MAX_SPARK - n) * step;

    // FPS line (accent)
    const maxFps = Math.max(60, ...sparkFpsHist);
    ctx.strokeStyle = accent;
    ctx.lineWidth = 2;
    ctx.lineJoin = 'round';
    ctx.beginPath();
    sparkFpsHist.forEach((v, i) => {
      const x = offsetX + i * step;
      const y = h - 4 - Math.min(1, v / maxFps) * (h - 10);
      if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
    });
    ctx.stroke();

    // RTT line (amber)
    const maxRtt = Math.max(120, ...sparkRttHist);
    ctx.strokeStyle = 'rgba(245, 158, 11, 0.9)';
    ctx.lineWidth = 1.6;
    ctx.beginPath();
    sparkRttHist.forEach((v, i) => {
      const x = offsetX + i * step;
      const y = h - 4 - Math.min(1, v / maxRtt) * (h - 10);
      if (i === 0) ctx.moveTo(x, y); else ctx.lineTo(x, y);
    });
    ctx.stroke();

    const minFps = Math.min(...sparkFpsHist);
    const curFps = sparkFpsHist[n - 1];
    const peakRtt = Math.max(...sparkRttHist);
    const curRtt = sparkRttHist[n - 1];
    if (fpsLbl) fpsLbl.textContent = `FPS: ${curFps} (min ${minFps})`;
    if (rttLbl) rttLbl.textContent = `Ping: ${curRtt}ms (max ${peakRtt}ms)`;

    if (badge) {
      if (curRtt >= 120 || curFps < 20) {
        badge.className = 'spark-badge bad';
        badge.textContent = 'Lag';
      } else if (curRtt >= 75 || (peakRtt - curRtt) > 45 || curFps < 28) {
        badge.className = 'spark-badge warn';
        badge.textContent = 'Goyang';
      } else {
        badge.className = 'spark-badge ok';
        badge.textContent = 'Stabil';
      }
    }
  }

  // Edge Guard: block accidental back/tab close ONLY while actively streaming
  window.addEventListener('beforeunload', (e) => {
    if (currentConfig.enabled && currentConfig.edgeGuard && lastStats.videoActive) {
      e.preventDefault();
      e.returnValue = '';
    }
  });

  function onTap(el, fn) {
    if (!el) return;
    el.addEventListener('pointerdown', (e) => e.stopPropagation());
    el.addEventListener('mousedown', (e) => e.stopPropagation());
    el.addEventListener('touchstart', (e) => e.stopPropagation(), { passive: true });
    el.addEventListener('click', (e) => { e.stopPropagation(); pulseHaptic(8); fn(e); });
  }

  function bindEvents() {
    const q = (s) => shadowRoot.querySelector(s);

    onTap(dockEl, () => { sheetOpen = !sheetOpen; syncUi(); });
    onTap(backdropEl, () => { sheetOpen = false; syncUi(); });
    onTap(q('#s-close'), () => { sheetOpen = false; syncUi(); });

    // Swipe-down-to-close drawer gesture on grabber & header
    let dragY0 = null;
    const grabZone = q('#s-grabber');
    if (grabZone) {
      grabZone.addEventListener('pointerdown', (e) => {
        e.stopPropagation();
        dragY0 = e.clientY;
        sheetEl.style.transition = 'none';
        try { grabZone.setPointerCapture(e.pointerId); } catch (_) {}
      });
      grabZone.addEventListener('pointermove', (e) => {
        if (dragY0 === null) return;
        const dy = Math.max(0, e.clientY - dragY0);
        sheetEl.style.transform = `translate3d(0, ${dy}px, 0)`;
      });
      const endDrag = (e) => {
        if (dragY0 === null) return;
        const dy = Math.max(0, e.clientY - dragY0);
        dragY0 = null;
        sheetEl.style.transition = '';
        sheetEl.style.transform = '';
        if (dy > 55) {
          sheetOpen = false;
          syncUi();
        }
      };
      grabZone.addEventListener('pointerup', endDrag);
      grabZone.addEventListener('pointercancel', endDrag);
    }


    // HUD controls — clean single-tap click
    onTap(q('#hud-min'), () => savePatch({ compactHud: true }));
    onTap(q('#hud-exp'), () => savePatch({ compactHud: false }));
    onTap(q('#hud-close'), () => savePatch({ showHud: false }));
    onTap(q('#hud-close2'), () => savePatch({ showHud: false }));

    // Bottom Tabs
    shadowRoot.querySelectorAll('.tab').forEach((btn) => {
      onTap(btn, () => { activeTab = btn.dataset.tab; if (activeTab === 'pad') { try { syncPadTabUi(); } catch (_) {} } if (activeTab === 'credits') { try { fetchGhProfile(true); } catch (_) {} } syncUi(); });
    });

    // 1-Tap Profiles
    shadowRoot.querySelectorAll('[data-profile]').forEach((btn) => {
      onTap(btn, () => {
        const p = QUICK_PROFILES[btn.dataset.profile];
        if (p) savePatch(p);
      });
    });

    // Icon Tiles
    onTap(q('#t-perf'), () => savePatch({ performanceBoost: !currentConfig.performanceBoost }));
    // Fitur baru: Vivid (GPU-only Auto-HDR color pop langsung pada <video>/canvas tanpa beban FPS)
    const VIVID_STYLE_ID = '__xcs_vivid_style';
    function applyVividMode(on) {
      let st = document.getElementById(VIVID_STYLE_ID);
      if (on) {
        if (!st) {
          st = document.createElement('style');
          st.id = VIVID_STYLE_ID;
          st.textContent = 'video, canvas[data-xnc-gl], canvas#xnc-upscale-canvas { filter: contrast(1.09) saturate(1.18) brightness(1.03) !important; }';
          (document.head || document.documentElement).appendChild(st);
        }
      } else if (st) {
        st.remove();
      }
      const btn = q('#t-vivid');
      if (btn) btn.classList.toggle('on', Boolean(on));
    }
    let vividOn = false;
    try { vividOn = localStorage.getItem('__xcs_vivid_v1') === '1'; } catch (_) {}
    applyVividMode(vividOn);
    onTap(q('#t-vivid'), () => {
      vividOn = !vividOn;
      try { localStorage.setItem('__xcs_vivid_v1', vividOn ? '1' : '0'); } catch (_) {}
      applyVividMode(vividOn);
    });
    onTap(q('#t-reload'), () => {
      try { location.reload(); } catch (_) {}
    });
    onTap(q('#sw-stabil'), async () => {
      await savePatch({
        targetResolution: '1080p',
        lock1080p: true,
        maxBitrateMbps: 18,
        targetFps: 60,
        jitterBufferMode: 'balanced',
        anti1Fps: true,
        performanceBoost: true
      });
      syncUi();
    });

    // Full Controller Studio bound directly to 'xvcSettings' (controller/overlay.js)
    const XVC_KEY = 'xvcSettings';
    const XVC_FALLBACK_DEF = {
      enabled: true, visible: true, theme: 'obsidian', zeroBlur: true,
      opacity: 0.84, scale: 1.0, deadzone: 0.08, stickSensitivity: 1.0,
      stickModeLeft: 'adaptive', stickModeRight: 'fixed',
      adaptiveFollow: true, adaptiveWideZone: false,
      layout: 'split', editMode: false, snapGrid: true, haptics: true,
      keyboardFallback: false, preventScrollKeys: true, hideOverlayWhenKbm: false
    };
    let xvcCache = null;
    function readXvcSync() {
      try {
        const raw = localStorage.getItem('__xcs_store_' + XVC_KEY);
        if (raw) {
          const parsed = JSON.parse(raw);
          if (parsed && typeof parsed === 'object') return Object.assign({}, XVC_FALLBACK_DEF, parsed);
        }
      } catch (_) {}
      return Object.assign({}, XVC_FALLBACK_DEF, xvcCache || {});
    }
    async function loadXvcSettings() {
      try {
        const res = await chrome.storage.local.get([XVC_KEY]);
        const cur = res && res[XVC_KEY] && typeof res[XVC_KEY] === 'object' ? res[XVC_KEY] : null;
        if (cur) {
          xvcCache = Object.assign({}, XVC_FALLBACK_DEF, cur);
          return xvcCache;
        }
      } catch (_) {}
      xvcCache = readXvcSync();
      return xvcCache;
    }
    function applyXvcPatchSync(patch) {
      const cur = xvcCache ? Object.assign({}, XVC_FALLBACK_DEF, xvcCache) : readXvcSync();
      const next = Object.assign({}, cur, patch);
      xvcCache = next;
      try { localStorage.setItem('__xcs_store_' + XVC_KEY, JSON.stringify(next)); } catch (_) {}
      try { chrome.storage.local.set({ [XVC_KEY]: next }); } catch (_) {}
      try { window.postMessage({ source: 'xcloud-suite-bridge', type: 'XVC_SETTINGS_UPDATE', settings: next }, '*'); } catch (_) {}
      try { window.dispatchEvent(new CustomEvent('xvc-settings-changed', { detail: next })); } catch (_) {}
      try { window.dispatchEvent(new CustomEvent('xvc-internal-settings', { detail: next })); } catch (_) {}
      syncPadTabUi(next);
      return next;
    }
    async function saveXvcPatch(patch) {
      return applyXvcPatchSync(patch);
    }

    // Live Auto-Updating GitHub Profile Card (https://github.com/Shereneeeee)
    const GH_CACHE_KEY = '__xcs_gh_shereneeeee_v1';
    let ghTimer = null;
    function renderGhCard(user, repos, updatedAt) {
      if (!user) return;
      const av = q('#gh-avatar');
      if (av && (user.avatar_data_url || user.avatar_url)) av.src = user.avatar_data_url || user.avatar_url;
      const nm = q('#gh-name'); if (nm) nm.textContent = user.name || user.login || 'Shereneeeee';
      const lg = q('#gh-login'); if (lg) lg.textContent = '@' + (user.login || 'Shereneeeee');
      const metaParts = [];
      if (user.location) metaParts.push(user.location);
      if (user.company) metaParts.push(user.company);
      const mt = q('#gh-meta'); if (mt) mt.textContent = metaParts.join(' · ') || 'GitHub Developer';
      const bio = q('#gh-bio');
      if (bio) {
        bio.textContent = user.bio || '';
        bio.style.display = user.bio ? 'block' : 'none';
      }
      const rp = q('#gh-repos'); if (rp) rp.textContent = String(user.public_repos ?? '–');
      const fl = q('#gh-followers'); if (fl) fl.textContent = String(user.followers ?? '–');
      const fg = q('#gh-following'); if (fg) fg.textContent = String(user.following ?? '–');
      const list = q('#gh-repo-list');
      if (list && Array.isArray(repos)) {
        list.innerHTML = '';
        repos.slice(0, 4).forEach((r) => {
          const a = document.createElement('a');
          a.href = r.html_url || 'https://github.com/Shereneeeee';
          a.target = '_blank';
          a.rel = 'noopener noreferrer';
          a.style.cssText = 'display:flex;align-items:center;justify-content:space-between;gap:8px;padding:7px 10px;border-radius:9px;border:1px solid var(--line);background:rgba(255,255,255,0.03);color:var(--txt);text-decoration:none;font-size:11.5px;';
          const left = document.createElement('span');
          left.style.cssText = 'font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;';
          left.textContent = r.name || 'repo';
          const right = document.createElement('span');
          right.style.cssText = 'font-size:10.5px;opacity:.7;white-space:nowrap;';
          const bits = [];
          if (r.language) bits.push(r.language);
          if (typeof r.stargazers_count === 'number') bits.push('★ ' + r.stargazers_count);
          right.textContent = bits.join(' · ');
          a.appendChild(left);
          a.appendChild(right);
          list.appendChild(a);
        });
      }
      const up = q('#gh-updated');
      if (up && updatedAt) {
        const dt = new Date(updatedAt);
        up.textContent = '';
      }
    }

    window.__xcsOnGhData = function (payload) {
      const btn = q('#gh-refresh');
      if (btn) btn.textContent = 'Refresh';
      try {
        if (!payload || !payload.user) {
          const mt = q('#gh-meta');
          if (mt && mt.textContent.includes('Memuat')) mt.textContent = 'Offline — gagal memuat GitHub API';
          return;
        }
        const user = payload.user;
        const repos = Array.isArray(payload.repos) ? payload.repos : [];
        const ts = Date.now();
        try { localStorage.setItem(GH_CACHE_KEY, JSON.stringify({ user, repos, ts })); } catch (_) {}
        renderGhCard(user, repos, ts);
      } catch (_) {}
    };

    async function fetchGhProfile(force) {
      try {
        const cachedRaw = localStorage.getItem(GH_CACHE_KEY);
        if (cachedRaw) {
          const cached = JSON.parse(cachedRaw);
          if (cached && cached.user) {
            renderGhCard(cached.user, cached.repos || [], cached.ts);
            if (!force && (Date.now() - (cached.ts || 0) < 30000)) return;
          }
        }
      } catch (_) {}
      const btn = q('#gh-refresh');
      if (btn) btn.textContent = '...';
      // Di Android APK, gunakan native Kotlin HttpURLConnection agar lolos CSP connect-src & img-src xbox.com
      if (window.AndroidBridge && typeof window.AndroidBridge.fetchGitHubCard === 'function') {
        try {
          window.AndroidBridge.fetchGitHubCard('Shereneeeee');
          return;
        } catch (_) {}
      }
      try {
        const [uRes, rRes] = await Promise.all([
          fetch('https://api.github.com/users/Shereneeeee', { cache: 'no-store' }),
          fetch('https://api.github.com/users/Shereneeeee/repos?sort=updated&per_page=4', { cache: 'no-store' })
        ]);
        if (uRes.ok) {
          const user = await uRes.json();
          const repos = rRes.ok ? await rRes.json() : [];
          window.__xcsOnGhData({ user, repos });
        } else {
          window.__xcsOnGhData(null);
        }
      } catch (_) {
        window.__xcsOnGhData(null);
      }
    }

    async function syncPadTabUi(preloaded) {
      const c = preloaded || await loadXvcSettings();
      const setSw = (id, val) => { const el = q(id); if (el) el.classList.toggle('on', Boolean(val)); };
      setSw('#xvc-enabled', c.enabled);
      setSw('#xvc-visible', c.visible);
      setSw('#xvc-edit', c.editMode);
      setSw('#xvc-snap', c.snapGrid);
      setSw('#xvc-haptics', c.haptics);
      setSw('#xvc-zeroblur', c.zeroBlur);
      setSw('#xvc-afollow', c.adaptiveFollow);
      setSw('#xvc-awide', c.adaptiveWideZone);
      setSw('#xvc-kbm', c.keyboardFallback);
      setSw('#xvc-noscroll', c.preventScrollKeys);
      setSw('#xvc-hidekbm', c.hideOverlayWhenKbm);
      const setSel = (id, val) => { const el = q(id); if (el && val) el.value = val; };
      setSel('#xvc-theme', c.theme);
      setSel('#xvc-layout', c.layout);
      setSel('#xvc-sl', c.stickModeLeft);
      setSel('#xvc-sr', c.stickModeRight);
      const op = Math.round((Number(c.opacity) || 0.84) * 100);
      const sc = Math.round((Number(c.scale) || 1.0) * 100);
      const dz = Math.round((Number(c.deadzone) ?? 0.08) * 100);
      const sn = Math.round((Number(c.stickSensitivity) || 1.0) * 100);
      if (q('#xvc-op')) q('#xvc-op').value = String(op);
      if (q('#xvc-op-v')) q('#xvc-op-v').textContent = `${op}%`;
      if (q('#xvc-sc')) q('#xvc-sc').value = String(sc);
      if (q('#xvc-sc-v')) q('#xvc-sc-v').textContent = `${sc}%`;
      if (q('#xvc-dz')) q('#xvc-dz').value = String(dz);
      if (q('#xvc-dz-v')) q('#xvc-dz-v').textContent = (dz / 100).toFixed(2);
      if (q('#xvc-sens')) q('#xvc-sens').value = String(sn);
      if (q('#xvc-sens-v')) q('#xvc-sens-v').textContent = (sn / 100).toFixed(2) + '×';
      const st = q('#xvc-status');
      if (st) st.textContent = c.enabled ? (c.visible ? 'Aktif' : 'Tersembunyi') : 'Mati';
      if (activeTab === 'credits') fetchGhProfile(false);
    }

    if (!ghTimer) {
      ghTimer = setInterval(() => {
        if (sheetOpen && activeTab === 'credits' && !document.hidden) fetchGhProfile(true);
      }, 60000);
    }

    const xvcSwMap = [
      ['#xvc-enabled', 'enabled'], ['#xvc-visible', 'visible'], ['#xvc-edit', 'editMode'],
      ['#xvc-snap', 'snapGrid'], ['#xvc-haptics', 'haptics'], ['#xvc-zeroblur', 'zeroBlur'],
      ['#xvc-afollow', 'adaptiveFollow'], ['#xvc-awide', 'adaptiveWideZone'],
      ['#xvc-kbm', 'keyboardFallback'], ['#xvc-noscroll', 'preventScrollKeys'],
      ['#xvc-hidekbm', 'hideOverlayWhenKbm']
    ];
    xvcSwMap.forEach(([sel, key]) => {
      onTap(q(sel), () => {
        const el = q(sel);
        const cur = xvcCache ? xvcCache : readXvcSync();
        const curBool = typeof cur[key] === 'boolean' ? cur[key] : Boolean(XVC_FALLBACK_DEF[key]);
        const nextBool = !curBool;
        if (el) el.classList.toggle('on', nextBool);
        applyXvcPatchSync({ [key]: nextBool });
      });
    });
    [['#xvc-theme', 'theme'], ['#xvc-layout', 'layout'], ['#xvc-sl', 'stickModeLeft'], ['#xvc-sr', 'stickModeRight']].forEach(([sel, key]) => {
      const el = q(sel);
      if (el) el.addEventListener('change', () => saveXvcPatch({ [key]: el.value }));
    });
    const bindXvcRng = (id, vid, fmt, fn) => {
      const el = q(id), vEl = q(vid);
      if (!el) return;
      el.addEventListener('input', () => { if (vEl) vEl.textContent = fmt(Number(el.value)); });
      el.addEventListener('change', () => saveXvcPatch(fn(Number(el.value))));
    };
    bindXvcRng('#xvc-op', '#xvc-op-v', (v) => `${v}%`, (v) => ({ opacity: v / 100 }));
    bindXvcRng('#xvc-sc', '#xvc-sc-v', (v) => `${v}%`, (v) => ({ scale: v / 100 }));
    bindXvcRng('#xvc-dz', '#xvc-dz-v', (v) => (v / 100).toFixed(2), (v) => ({ deadzone: v / 100 }));
    bindXvcRng('#xvc-sens', '#xvc-sens-v', (v) => (v / 100).toFixed(2) + '×', (v) => ({ stickSensitivity: v / 100 }));

    onTap(q('#xvc-reset'), async () => {
      const def = Object.assign({}, XVC_FALLBACK_DEF);
      if (globalThis.XVC_DEFAULT_LAYOUTS) def.positions = globalThis.xvcClone ? globalThis.xvcClone(globalThis.XVC_DEFAULT_LAYOUTS) : globalThis.XVC_DEFAULT_LAYOUTS;
      try { await chrome.storage.local.set({ [XVC_KEY]: def }); } catch (_) {}
      syncPadTabUi(def);
      const btn = q('#xvc-reset');
      if (btn) { btn.textContent = 'Reset!'; setTimeout(() => { if (btn) btn.textContent = 'Reset Pro'; }, 900); }
    });
    onTap(q('#gh-refresh'), () => fetchGhProfile(true));
    onTap(q('#btn-switch-profile'), () => {
      if (window.AndroidBridge && typeof window.AndroidBridge.openProfilePicker === 'function') {
        window.AndroidBridge.openProfilePicker();
      } else {
        const bp = q('#btn-switch-profile');
        if (bp) { bp.textContent = 'APK Only'; setTimeout(() => { bp.textContent = 'Ganti'; }, 1000); }
      }
    });
    syncPadTabUi();

    // Sliders
    const rBr = q('#r-br');
    rBr.addEventListener('input', () => {
      const v = Number(rBr.value) || 0;
      q('#v-br').textContent = v === 0 ? 'Auto' : `${v} Mbps`;
    });
    rBr.addEventListener('change', () => savePatch({ maxBitrateMbps: Number(rBr.value) || 0 }));

    const rSharp = q('#r-sharp');
    rSharp.addEventListener('input', () => { q('#v-sharp').textContent = `${rSharp.value}%`; });
    rSharp.addEventListener('change', () => savePatch({ sharpness: Math.round(Number(rSharp.value) || 0) / 100 }));

    // Fullscreen & Selects
    onTap(q('#btn-fs'), toggleFullscreen);
    q('#s-res').addEventListener('change', (e) => {
      const v = e.target.value;
      const patch = { targetResolution: v };
      if (v === '1440p') {
        patch.lock1080p = true;
        patch.maxPixelsPreset = 'native';
        patch.maxPixels = 0;
      } else if (v === '1080p') {
        patch.lock1080p = true;
      }
      savePatch(patch);
    });
    q('#s-fps').addEventListener('change', (e) => savePatch({ targetFps: Number(e.target.value) === 30 ? 30 : 60 }));
    q('#s-jitter').addEventListener('change', (e) => savePatch({ jitterBufferMode: e.target.value }));
    q('#s-audio').addEventListener('change', (e) => {
      savePatch({ audioBoostMode: e.target.value });
      applyAudioEngine(true);
    });
    onTap(q('#btn-shot'), captureSnapshot);
    onTap(q('#btn-retry-gl'), () => {
      postToInject('RETRY_WEBGL', {});
      const b = q('#btn-retry-gl');
      if (b) { b.textContent = 'Sent!'; setTimeout(() => { if (b) b.textContent = 'Retry WebGL'; }, 900); }
    });
    onTap(q('#btn-reverse'), async () => {
      const ok = await reverseLastChange();
      const btn = q('#btn-reverse');
      if (btn) {
        btn.textContent = ok ? 'Reverted!' : 'Empty';
        setTimeout(() => { if (btn) btn.textContent = 'Undo'; }, 1000);
      }
    });
    onTap(q('#btn-reset-safe'), async () => {
      pushRollbackSnapshot(currentConfig);
      currentConfig = mergeConfig(DEFAULT_CONFIG);
      postToInject('CONFIG_UPDATE', { config: currentConfig });
      syncAndroidRegion(currentConfig);
      syncUi();
      try { await chrome.storage.local.set({ [STORAGE_KEY]: currentConfig }); } catch (_) {}
      const btn = q('#btn-reset-safe');
      if (btn) { btn.textContent = 'Reset!'; setTimeout(() => { if (btn) btn.textContent = 'Default'; }, 1000); }
    });
    onTap(q('#btn-ua-profile'), async () => {
      const nextUa = (currentConfig.uaSpoof === 'tizen' || currentConfig.uaSpoof === 'tizen7') ? 'edge' : 'tizen';
      const nextPatch = {
        uaSpoof: nextUa,
        targetResolution: nextUa === 'tizen' ? '1080p' : currentConfig.targetResolution
      };
      await savePatch(nextPatch);
      const btn = q('#btn-ua-profile');
      if (btn) btn.textContent = nextUa === 'tizen' ? 'Tizen' : 'Edge';
      if (window.AndroidBridge && typeof window.AndroidBridge.setUaMode === 'function') {
        window.AndroidBridge.setUaMode(nextUa, true);
      }
    });
    q('#s-codec').addEventListener('change', (e) => savePatch({ codec: e.target.value }));
    q('#s-scaler').addEventListener('change', (e) => savePatch({ scalerMode: e.target.value, scalerEnabled: e.target.value !== 'off' }));
    q('#s-hudpos').addEventListener('change', (e) => savePatch({ hudPosition: e.target.value }));
    q('#s-ua').addEventListener('change', (e) => savePatch({ uaSpoof: e.target.value }));
    q('#s-region').addEventListener('change', (e) => savePatch({ regionPreset: e.target.value }));

    // Fit & Color
    shadowRoot.querySelectorAll('[data-fit]').forEach((b) => onTap(b, () => savePatch({ videoFit: b.dataset.fit })));
    shadowRoot.querySelectorAll('[data-color]').forEach((b) => onTap(b, () => savePatch({ colorProfile: b.dataset.color })));

    // Switches
    onTap(q('#sw-1080'),    () => savePatch({ lock1080p: !currentConfig.lock1080p }));
    onTap(q('#sw-adapt'),    () => savePatch({ adaptiveBitrate: !currentConfig.adaptiveBitrate }));
    onTap(q('#sw-watchdog'), () => savePatch({ anti1FpsWatchdog: !currentConfig.anti1FpsWatchdog }));
    onTap(q('#sw-edge'),     () => savePatch({ edgeGuard: !currentConfig.edgeGuard }));
    onTap(q('#sw-haptic'),   () => savePatch({ hapticUi: !currentConfig.hapticUi }));
    onTap(q('#sw-touch'),   () => savePatch({ lockTouchGestures: !currentConfig.lockTouchGestures }));
    onTap(q('#sw-awake'),   () => savePatch({ keepAwake: !currentConfig.keepAwake }));
    onTap(q('#sw-enabled'), () => savePatch({ enabled: !currentConfig.enabled }));
    onTap(q('#sw-compact'), () => savePatch({ compactHud: !currentConfig.compactHud }));
    onTap(q('#sw-region'), async () => {
      const nextVal = !currentConfig.regionBypass;
      await savePatch({ regionBypass: nextVal });
      if (window.AndroidBridge && typeof window.AndroidBridge.reloadWithRegion === 'function') {
        window.AndroidBridge.reloadWithRegion(getActiveRegionIp(currentConfig));
      }
    });

    // Lightweight rAF-throttled interactive spotlight for live themes (only when sheet is open)
    let spotRaf = 0;
    let spotX = 50, spotY = 35;
    sheetEl.addEventListener('pointermove', (e) => {
      if (!sheetOpen) return;
      const r = sheetEl.getBoundingClientRect();
      if (!r.width || !r.height) return;
      spotX = Math.max(0, Math.min(100, ((e.clientX - r.left) / r.width) * 100));
      spotY = Math.max(0, Math.min(100, ((e.clientY - r.top) / r.height) * 100));
      if (!spotRaf) {
        spotRaf = requestAnimationFrame(() => {
          sheetEl.style.setProperty('--mx', spotX.toFixed(1) + '%');
          sheetEl.style.setProperty('--my', spotY.toFixed(1) + '%');
          spotRaf = 0;
        });
      }
    }, { passive: true });

    // Themes
    shadowRoot.querySelectorAll('[data-theme-id]').forEach((b) => {
      onTap(b, () => savePatch({ uiTheme: b.dataset.themeId }));
    });
  }

  function syncUi() {
    if (!isPlayRoute()) {
      if (shadowHost) shadowHost.style.display = 'none';
      return;
    }
    mount();
    if (!shadowRoot) return;

    const q = (s) => shadowRoot.querySelector(s);
    shadowHost.style.display = 'block';
    shadowHost.setAttribute('data-theme', currentConfig.uiTheme || 'obsidian');

    dockEl.classList.toggle('hidden', !currentConfig.fabEnabled);
    dockEl.classList.toggle('open', sheetOpen);
    dockEl.classList.toggle('off', !currentConfig.enabled);
    dockEl.classList.toggle('zen', Boolean(currentConfig.enabled && currentConfig.zenMode));
    const dTxt = q('#dock-txt');
    if (dTxt) {
      const nextDock = lastStats.videoActive
        ? `${Math.round(num(lastStats.fps))}fps · ${Math.round(num(lastStats.rttMs))}ms`
        : 'xCloud';
      if (nextDock !== lastDockText) {
        dTxt.textContent = nextDock;
        lastDockText = nextDock;
      }
    }
    backdropEl.classList.toggle('open', sheetOpen);
    sheetEl.classList.toggle('open', sheetOpen);

    // Tab views
    shadowRoot.querySelectorAll('.tab').forEach((b) => b.classList.toggle('active', b.dataset.tab === activeTab));
    shadowRoot.querySelectorAll('.view').forEach((v) => v.classList.toggle('active', v.dataset.view === activeTab));

    const fps = Math.round(num(lastStats.fps));
    const br = num(lastStats.bitrateMbps);
    const rtt = Math.round(num(lastStats.rttMs));
    const resShort = lastStats.height ? `${lastStats.height}p` : '-';

    // HUD (always lightweight update only if visible)
    const showHudNow = Boolean(currentConfig.enabled && currentConfig.showHud && !hudDismissedSession);
    hudEl.classList.toggle('hidden', !showHudNow);
    if (showHudNow) {
      hudEl.classList.remove('pos-top-right', 'pos-top-left', 'pos-bottom-right', 'pos-bottom-left');
      hudEl.classList.add('pos-' + (currentConfig.hudPosition || 'top-right'));
      hudEl.classList.toggle('compact', Boolean(currentConfig.compactHud));
      hudEl.style.opacity = String((Math.min(100, Math.max(25, num(currentConfig.hudOpacity, 90))) / 100).toFixed(2));
      const codecLbl = (lastStats.codecShort && lastStats.codecShort !== '-') ? lastStats.codecShort : (lastStats.codec || '-');
      q('#hud-codec').textContent = codecLbl;
      q('#hud-hw').textContent = lastStats.decoderTier || '?';
      q('#hud-res').textContent = lastStats.width && lastStats.height ? `${lastStats.width}×${lastStats.height}` : '-';
      q('#hud-fps').textContent = lastStats.renderBackend === 'Native' ? `${fps} FPS` : `${fps} / ${Math.round(num(lastStats.glFps))} GL`;
      q('#hud-br').textContent = `${br.toFixed(1)} Mbps`;
      q('#hud-net').textContent = `${rtt}ms · ${num(lastStats.jitterMs)}ms`;
      q('#hud-loss').textContent = `${num(lastStats.lossPct)}% · ${Math.round(num(lastStats.framesDropped))}`;
      q('#hud-strip-text').textContent = `${codecLbl} · ${resShort} · ${fps}fps · ${br.toFixed(1)}M · ${rtt}ms`;
    }

    // Performance boost: skip all sheet DOM writes when sheet is closed!
    if (!sheetOpen) return;

    // Metrics
    q('#m-fps').textContent = String(fps);
    q('#m-res').textContent = resShort;
    q('#m-br').textContent = br.toFixed(1);
    q('#m-rtt').textContent = `${rtt}ms`;
    const codecLblSheet = (lastStats.codecShort && lastStats.codecShort !== '-') ? lastStats.codecShort : (lastStats.codec || '-');
    const tierLbl = lastStats.decoderTier && lastStats.decoderTier !== '?' ? lastStats.decoderTier : '';
    q('#m-codec').textContent = tierLbl ? `${codecLblSheet} · ${tierLbl}` : codecLblSheet;
    q('#m-loss').textContent = `${Math.round(num(lastStats.jitterMs))}ms · ${num(lastStats.lossPct).toFixed(1)}%`;
    q('#s-sub').textContent = lastStats.videoActive ? `${resShort} · ${fps} FPS · ${rtt}ms` : 'Siap bermain · Alt+Q';

    // Active profile highlight
    const brVal = Number(currentConfig.maxBitrateMbps) || 0;
    shadowRoot.querySelectorAll('[data-profile]').forEach((b) => {
      const k = b.dataset.profile;
      const match = (k === 'smooth' && brVal === 10 && currentConfig.targetResolution === '720p')
        || (k === 'balanced' && brVal === 20 && currentConfig.targetResolution === '1080p')
        || (k === 'ultra' && brVal === 35 && currentConfig.targetResolution === '1080p');
      b.classList.toggle('active', match);
    });

    // Tiles
    q('#t-perf')?.classList.toggle('on', Boolean(currentConfig.performanceBoost));
    const _tFs = q('#t-fs'); if (_tFs) _tFs.classList.toggle('on', Boolean(document.fullscreenElement));
    q('#t-hud')?.classList.toggle('on', Boolean(currentConfig.showHud && !hudDismissedSession));
    const _swSt = q('#sw-stabil'); if (_swSt) _swSt.classList.toggle('on', Boolean(currentConfig.lock1080p && currentConfig.maxBitrateMbps >= 16 && currentConfig.maxBitrateMbps <= 20 && currentConfig.jitterBufferMode === 'balanced'));

    // Sliders & Selects
    q('#r-br').value = String(brVal);
    q('#v-br').textContent = brVal === 0 ? 'Auto' : `${brVal} Mbps`;
    const shPct = Math.round(num(currentConfig.sharpness, 0.45) * 100);
    q('#r-sharp').value = String(shPct);
    q('#v-sharp').textContent = `${shPct}%`;

    q('#s-res').value = currentConfig.targetResolution || '1080p';
    q('#s-fps').value = String(Number(currentConfig.targetFps) === 30 ? 30 : 60);
    q('#s-jitter').value = currentConfig.jitterBufferMode || 'balanced';
    q('#s-audio').value = currentConfig.audioBoostMode || 'off';
    drawSparkline(q, false);
    q('#s-codec').value = currentConfig.codec || 'auto';
    q('#s-scaler').value = currentConfig.scalerMode || 'catmull_rom';
    q('#s-hudpos').value = currentConfig.hudPosition || 'top-right';
    q('#s-ua').value = currentConfig.uaSpoof || 'tizen';
    q('#s-region').value = currentConfig.regionPreset || 'sg';
    q('#btn-fs').textContent = document.fullscreenElement ? 'Keluar' : 'Fullscreen';

    // Segmented Fit / Color
    shadowRoot.querySelectorAll('[data-fit]').forEach((b) => b.classList.toggle('on', b.dataset.fit === currentConfig.videoFit));
    shadowRoot.querySelectorAll('[data-color]').forEach((b) => b.classList.toggle('on', b.dataset.color === currentConfig.colorProfile));

    // Switches
    q('#sw-1080').classList.toggle('on', Boolean(currentConfig.lock1080p));
    q('#sw-adapt').classList.toggle('on', Boolean(currentConfig.adaptiveBitrate));
    q('#sw-watchdog')?.classList.toggle('on', Boolean(currentConfig.anti1FpsWatchdog));
    q('#sw-edge').classList.toggle('on', Boolean(currentConfig.edgeGuard));
    q('#sw-haptic').classList.toggle('on', Boolean(currentConfig.hapticUi));
    q('#sw-touch').classList.toggle('on', Boolean(currentConfig.lockTouchGestures));
    q('#sw-awake').classList.toggle('on', Boolean(currentConfig.keepAwake));
    q('#sw-enabled')?.classList.toggle('on', Boolean(currentConfig.enabled));
    q('#sw-compact')?.classList.toggle('on', Boolean(currentConfig.compactHud));
    q('#sw-region')?.classList.toggle('on', Boolean(currentConfig.regionBypass));
    const uaBtn = q('#btn-ua-profile');
    if (uaBtn) uaBtn.textContent = (currentConfig.uaSpoof === 'tizen' || currentConfig.uaSpoof === 'tizen7') ? 'Tizen' : 'Edge';

    // Theme Cards
    shadowRoot.querySelectorAll('[data-theme-id]').forEach((b) => b.classList.toggle('active', b.dataset.themeId === currentConfig.uiTheme));


  }

  // Message listeners
  window.addEventListener('message', (ev) => {
    if (ev.source !== window || !ev.data || ev.data.source !== MSG_SOURCE_INJECT) return;
    const msg = ev.data;
    if (msg.type === 'INJECT_READY') {
      postToInject('CONFIG_UPDATE', { config: currentConfig });
    } else if (msg.type === 'STATS_UPDATE' && msg.stats) {
      lastStats = Object.assign({}, lastStats, msg.stats);
      pushSparkSample(Math.round(num(lastStats.fps)), Math.round(num(lastStats.rttMs)), Boolean(lastStats.videoActive));
      if (lastStats.videoActive && currentConfig.audioBoostMode !== 'off' && lastAudioMode !== currentConfig.audioBoostMode) applyAudioEngine(false);
      if (isPlayRoute()) syncUi();
    } else if (msg.type === 'PATCH_CONFIG' && msg.patch) {
      savePatch(msg.patch);
    } else if (msg.type === 'TOGGLE_DRAWER') {
      if (isPlayRoute()) { sheetOpen = !sheetOpen; syncUi(); }
    } else if (msg.type === 'CLOSE_DRAWER') {
      if (sheetOpen) { sheetOpen = false; syncUi(); }
    }
  });

  chrome.runtime.onMessage.addListener((msg, _sender, sendResponse) => {
    if (!msg || typeof msg !== 'object') return false;
    if (msg.type === 'GET_LIVE_STATS') {
      sendResponse({ ok: true, stats: lastStats, isPlay: isPlayRoute() });
      return false;
    }
    if (msg.type === 'TOGGLE_DRAWER') {
      if (isPlayRoute()) { sheetOpen = !sheetOpen; syncUi(); sendResponse({ ok: true, open: sheetOpen }); }
      else { sendResponse({ ok: false, reason: 'not_play_route' }); }
      return false;
    }
    return false;
  });

  chrome.storage.onChanged.addListener((changes, area) => {
    if (area !== 'local' || !changes[STORAGE_KEY]) return;
    currentConfig = mergeConfig(changes[STORAGE_KEY].newValue);
    if (currentConfig.showHud) hudDismissedSession = false;
    postToInject('CONFIG_UPDATE', { config: currentConfig });
    syncUi();
  });

  document.addEventListener('fullscreenchange', syncUi);

  let lastHref = location.href;
  setInterval(() => {
    if (location.href !== lastHref) {
      lastHref = location.href;
      if (!isPlayRoute()) sheetOpen = false;
      postToInject('CONFIG_UPDATE', { config: currentConfig });
      syncUi();
    }
  }, 1200);

  chrome.storage.local.get(STORAGE_KEY).then((data) => {
    currentConfig = mergeConfig(data[STORAGE_KEY]);
    postToInject('CONFIG_UPDATE', { config: currentConfig });
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', syncUi, { once: true });
    } else {
      syncUi();
    }
  }).catch(() => undefined);
})();
