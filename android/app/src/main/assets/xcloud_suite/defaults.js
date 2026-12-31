// Always-On Xbox Controller v1.1.0 - Shared Defaults (idempotent across MV3 worlds)
// Includes full Keyboard & Mouse emulation defaults, custom keybind schema, and presets.
if (!globalThis.__XVC_DEFAULTS_READY_V110__) {
  globalThis.__XVC_DEFAULTS_READY_V110__ = true;
  globalThis.__XVC_DEFAULTS_READY_V103__ = true;

  globalThis.XVC_THEMES = ['obsidian', 'carbon', 'arctic', 'cyber'];

  globalThis.XVC_DEFAULT_LAYOUTS = {
    // v5.0.0 Top-Shoulder Handheld Pro (Zero Legacy Overlap — clears bottom center for HUD/subtitles)
    split: {
      lt:       { ax: 'left',   ay: 'top',    dx: 64,   dy: 54,   scale: 1.0 },
      lb:       { ax: 'left',   ay: 'top',    dx: 152,  dy: 54,   scale: 0.96 },
      rt:       { ax: 'right',  ay: 'top',    dx: -64,  dy: 54,   scale: 1.0 },
      rb:       { ax: 'right',  ay: 'top',    dx: -152, dy: 54,   scale: 0.96 },
      edit:     { ax: 'center', ay: 'top',    dx: -116, dy: 48,   scale: 0.84 },
      view:     { ax: 'center', ay: 'top',    dx: -60,  dy: 48,   scale: 0.86 },
      guide:    { ax: 'center', ay: 'top',    dx: 0,    dy: 48,   scale: 0.92 },
      menu:     { ax: 'center', ay: 'top',    dx: 60,   dy: 48,   scale: 0.86 },
      collapse: { ax: 'center', ay: 'top',    dx: 116,  dy: 48,   scale: 0.84 },
      l3:       { ax: 'left',   ay: 'bottom', dx: 88,   dy: -186, scale: 0.94 },
      lstick:   { ax: 'left',   ay: 'bottom', dx: 88,   dy: -94,  scale: 1.0 },
      dpad:     { ax: 'left',   ay: 'bottom', dx: 204,  dy: -110, scale: 0.98 },
      r3:       { ax: 'right',  ay: 'bottom', dx: -88,  dy: -186, scale: 0.94 },
      btnY:     { ax: 'right',  ay: 'bottom', dx: -88,  dy: -140, scale: 0.98 },
      btnA:     { ax: 'right',  ay: 'bottom', dx: -88,  dy: -48,  scale: 0.98 },
      btnX:     { ax: 'right',  ay: 'bottom', dx: -134, dy: -94,  scale: 0.98 },
      btnB:     { ax: 'right',  ay: 'bottom', dx: -42,  dy: -94,  scale: 0.98 },
      rstick:   { ax: 'right',  ay: 'bottom', dx: -204, dy: -110, scale: 0.98 }
    },
    classic: {
      lt:       { ax: 'center', ay: 'top',    dx: -248, dy: 54,   scale: 0.98 },
      lb:       { ax: 'center', ay: 'top',    dx: -162, dy: 54,   scale: 0.94 },
      rt:       { ax: 'center', ay: 'top',    dx: 248,  dy: 54,   scale: 0.98 },
      rb:       { ax: 'center', ay: 'top',    dx: 162,  dy: 54,   scale: 0.94 },
      edit:     { ax: 'center', ay: 'top',    dx: -102, dy: 48,   scale: 0.82 },
      view:     { ax: 'center', ay: 'top',    dx: -50,  dy: 48,   scale: 0.84 },
      guide:    { ax: 'center', ay: 'top',    dx: 0,    dy: 48,   scale: 0.90 },
      menu:     { ax: 'center', ay: 'top',    dx: 50,   dy: 48,   scale: 0.84 },
      collapse: { ax: 'center', ay: 'top',    dx: 102,  dy: 48,   scale: 0.82 },
      l3:       { ax: 'center', ay: 'bottom', dx: -222, dy: -182, scale: 0.90 },
      lstick:   { ax: 'center', ay: 'bottom', dx: -222, dy: -94,  scale: 0.96 },
      dpad:     { ax: 'center', ay: 'bottom', dx: -110, dy: -74,  scale: 0.94 },
      r3:       { ax: 'center', ay: 'bottom', dx: 222,  dy: -182, scale: 0.90 },
      rstick:   { ax: 'center', ay: 'bottom', dx: 110,  dy: -74,  scale: 0.94 },
      btnY:     { ax: 'center', ay: 'bottom', dx: 222,  dy: -138, scale: 0.95 },
      btnA:     { ax: 'center', ay: 'bottom', dx: 222,  dy: -50,  scale: 0.95 },
      btnX:     { ax: 'center', ay: 'bottom', dx: 178,  dy: -94,  scale: 0.95 },
      btnB:     { ax: 'center', ay: 'bottom', dx: 266,  dy: -94,  scale: 0.95 }
    }
  };

  // Canonical keybind actions (Gamepad buttons 0..16 + Left/Right Stick + Mouse Lock hotkey)
  globalThis.XVC_DEFAULT_KEYBINDS = {
    // Left Stick
    ls_up:    'KeyW',
    ls_down:  'KeyS',
    ls_left:  'KeyA',
    ls_right: 'KeyD',
    // Right Stick (keyboard fallback when not using mouse)
    rs_up:    'ArrowUp',
    rs_down:  'ArrowDown',
    rs_left:  'ArrowLeft',
    rs_right: 'ArrowRight',
    // Face Buttons
    btn_0: 'Space',       // A (Jump / Confirm)
    btn_1: 'KeyC',        // B (Crouch / Back)
    btn_2: 'KeyR',        // X (Reload / Action)
    btn_3: 'KeyF',        // Y (Weapon / Interact)
    // Bumpers & Triggers
    btn_4: 'KeyQ',        // LB
    btn_5: 'KeyE',        // RB
    btn_6: 'MouseRight',  // LT (Aim / Brake)
    btn_7: 'MouseLeft',   // RT (Fire / Throttle)
    // System Buttons
    btn_8:  'Tab',        // View / Back
    btn_9:  'Enter',      // Menu / Start
    btn_10: 'ShiftLeft',  // L3 (Sprint)
    btn_11: 'MouseMiddle',// R3 (Melee / Lock-On)
    // D-Pad
    btn_12: 'Digit1',     // D-Pad Up
    btn_13: 'Digit2',     // D-Pad Down
    btn_14: 'Digit3',     // D-Pad Left
    btn_15: 'Digit4',     // D-Pad Right
    // Guide
    btn_16: 'KeyG',       // Xbox Guide
    // Special Hotkey
    mouse_lock: 'Backquote' // Toggle Pointer Lock (~ / `)
  };

  globalThis.XVC_DEFAULT_MOUSE_CONFIG = {
    enabled: false,
    targetStick: 'right',        // 'right' | 'left'
    lockMode: 'pointerlock',     // 'pointerlock' | 'drag' | 'cursor'
    sensitivityX: 1.15,
    sensitivityY: 1.0,
    invertX: false,
    invertY: false,
    deadzone: 0.02,
    smoothing: 0.25,
    preventContextMenu: true,
    wheelUpAction: 'btn_4',      // 'none' | 'btn_0'..'btn_16'
    wheelDownAction: 'btn_5',    // 'none' | 'btn_0'..'btn_16'
    wheelPulseMs: 75
  };

  globalThis.XVC_KBM_PRESETS = {
    fps: {
      label: 'FPS / Shooter',
      keyboardFallback: true,
      preventScrollKeys: true,
      hideOverlayWhenKbm: true,
      keybinds: Object.assign({}, globalThis.XVC_DEFAULT_KEYBINDS),
      mouseConfig: Object.assign({}, globalThis.XVC_DEFAULT_MOUSE_CONFIG, {
        enabled: true,
        targetStick: 'right',
        lockMode: 'pointerlock',
        sensitivityX: 1.25,
        sensitivityY: 1.05,
        wheelUpAction: 'btn_4',
        wheelDownAction: 'btn_5'
      })
    },
    action: {
      label: 'Action / RPG',
      keyboardFallback: true,
      preventScrollKeys: true,
      hideOverlayWhenKbm: true,
      keybinds: Object.assign({}, globalThis.XVC_DEFAULT_KEYBINDS, {
        btn_0: 'Space',
        btn_1: 'ShiftLeft',
        btn_2: 'MouseLeft',
        btn_3: 'MouseRight',
        btn_4: 'KeyQ',
        btn_5: 'KeyE',
        btn_6: 'KeyZ',
        btn_7: 'KeyX',
        btn_10: 'ControlLeft',
        btn_11: 'KeyF'
      }),
      mouseConfig: Object.assign({}, globalThis.XVC_DEFAULT_MOUSE_CONFIG, {
        enabled: true,
        targetStick: 'right',
        lockMode: 'pointerlock',
        sensitivityX: 1.1,
        sensitivityY: 0.95,
        wheelUpAction: 'btn_12',
        wheelDownAction: 'btn_13'
      })
    },
    racing: {
      label: 'Racing / Driving',
      keyboardFallback: true,
      preventScrollKeys: true,
      hideOverlayWhenKbm: true,
      keybinds: Object.assign({}, globalThis.XVC_DEFAULT_KEYBINDS, {
        ls_up: '',
        ls_down: '',
        ls_left: 'KeyA',
        ls_right: 'KeyD',
        rs_up: 'ArrowUp',
        rs_down: 'ArrowDown',
        rs_left: 'ArrowLeft',
        rs_right: 'ArrowRight',
        btn_0: 'Space',       // Handbrake
        btn_1: 'ShiftLeft',   // Nitro
        btn_2: 'KeyX',
        btn_3: 'KeyC',        // Camera
        btn_4: 'KeyQ',        // Shift Down
        btn_5: 'KeyE',        // Shift Up
        btn_6: 'KeyS',        // Brake / Reverse (LT)
        btn_7: 'KeyW',        // Accelerate (RT)
        btn_11: 'KeyV'
      }),
      mouseConfig: Object.assign({}, globalThis.XVC_DEFAULT_MOUSE_CONFIG, {
        enabled: false,
        targetStick: 'left',
        lockMode: 'drag',
        wheelUpAction: 'btn_5',
        wheelDownAction: 'btn_4'
      })
    },
    classic_kbd: {
      label: 'Classic Keyboard',
      keyboardFallback: true,
      preventScrollKeys: true,
      hideOverlayWhenKbm: false,
      keybinds: Object.assign({}, globalThis.XVC_DEFAULT_KEYBINDS, {
        btn_0: 'KeyJ',
        btn_1: 'KeyK',
        btn_2: 'KeyU',
        btn_3: 'KeyI',
        btn_4: 'KeyQ',
        btn_5: 'KeyE',
        btn_6: 'Digit1',
        btn_7: 'Digit3',
        btn_8: 'Backspace',
        btn_9: 'Enter',
        btn_10: 'KeyF',
        btn_11: 'KeyH',
        btn_12: 'KeyT',
        btn_13: 'KeyG',
        btn_14: 'KeyV',
        btn_15: 'KeyB',
        btn_16: 'Escape'
      }),
      mouseConfig: Object.assign({}, globalThis.XVC_DEFAULT_MOUSE_CONFIG, {
        enabled: false,
        targetStick: 'right',
        lockMode: 'pointerlock',
        wheelUpAction: 'none',
        wheelDownAction: 'none'
      })
    }
  };

  globalThis.XVC_KEYBIND_META = [
    { group: 'Analog Kiri (Gerak)', items: [
      { id: 'ls_up',    label: 'L-Stick Atas' },
      { id: 'ls_down',  label: 'L-Stick Bawah' },
      { id: 'ls_left',  label: 'L-Stick Kiri' },
      { id: 'ls_right', label: 'L-Stick Kanan' }
    ]},
    { group: 'Analog Kanan (Kamera)', items: [
      { id: 'rs_up',    label: 'R-Stick Atas' },
      { id: 'rs_down',  label: 'R-Stick Bawah' },
      { id: 'rs_left',  label: 'R-Stick Kiri' },
      { id: 'rs_right', label: 'R-Stick Kanan' }
    ]},
    { group: 'Tombol Aksi (Face)', items: [
      { id: 'btn_0', label: 'A (Bottom)' },
      { id: 'btn_1', label: 'B (Right)' },
      { id: 'btn_2', label: 'X (Left)' },
      { id: 'btn_3', label: 'Y (Top)' }
    ]},
    { group: 'Bumper & Trigger', items: [
      { id: 'btn_4', label: 'LB (L1)' },
      { id: 'btn_5', label: 'RB (R1)' },
      { id: 'btn_6', label: 'LT (L2)' },
      { id: 'btn_7', label: 'RT (R2)' }
    ]},
    { group: 'D-Pad', items: [
      { id: 'btn_12', label: 'D-Pad Atas' },
      { id: 'btn_13', label: 'D-Pad Bawah' },
      { id: 'btn_14', label: 'D-Pad Kiri' },
      { id: 'btn_15', label: 'D-Pad Kanan' }
    ]},
    { group: 'Stick Click & Menu', items: [
      { id: 'btn_10', label: 'L3 (Tekan Stick Kiri)' },
      { id: 'btn_11', label: 'R3 (Tekan Stick Kanan)' },
      { id: 'btn_8',  label: 'View / Back' },
      { id: 'btn_9',  label: 'Menu / Start' },
      { id: 'btn_16', label: 'Xbox Guide' }
    ]},
    { group: 'Sistem KB & Mouse', items: [
      { id: 'mouse_lock', label: 'Toggle Mouse Lock' }
    ]}
  ];

  globalThis.XVC_BUTTON_OPTIONS = [
    { id: 'none',   label: 'Nonaktif' },
    { id: 'btn_4',  label: 'LB (L1)' },
    { id: 'btn_5',  label: 'RB (R1)' },
    { id: 'btn_6',  label: 'LT (L2)' },
    { id: 'btn_7',  label: 'RT (R2)' },
    { id: 'btn_0',  label: 'A' },
    { id: 'btn_1',  label: 'B' },
    { id: 'btn_2',  label: 'X' },
    { id: 'btn_3',  label: 'Y' },
    { id: 'btn_12', label: 'D-Pad Atas' },
    { id: 'btn_13', label: 'D-Pad Bawah' },
    { id: 'btn_14', label: 'D-Pad Kiri' },
    { id: 'btn_15', label: 'D-Pad Kanan' },
    { id: 'btn_10', label: 'L3' },
    { id: 'btn_11', label: 'R3' },
    { id: 'btn_8',  label: 'View' },
    { id: 'btn_9',  label: 'Menu' }
  ];

  globalThis.xvcFormatKeyCode = function xvcFormatKeyCode(code) {
    if (!code) return '—';
    const map = {
      MouseLeft: 'LMB',
      MouseRight: 'RMB',
      MouseMiddle: 'MMB',
      Mouse4: 'M4',
      Mouse5: 'M5',
      Space: 'Space',
      ArrowUp: '↑',
      ArrowDown: '↓',
      ArrowLeft: '←',
      ArrowRight: '→',
      ShiftLeft: 'L-Shift',
      ShiftRight: 'R-Shift',
      ControlLeft: 'L-Ctrl',
      ControlRight: 'R-Ctrl',
      AltLeft: 'L-Alt',
      AltRight: 'R-Alt',
      Backquote: '~ / `',
      Backspace: 'Bksp',
      Escape: 'Esc',
      Enter: 'Enter',
      Tab: 'Tab',
      CapsLock: 'Caps',
      Minus: '-',
      Equal: '=',
      BracketLeft: '[',
      BracketRight: ']',
      Backslash: '\\',
      Semicolon: ';',
      Quote: "'",
      Comma: ',',
      Period: '.',
      Slash: '/'
    };
    if (map[code]) return map[code];
    if (code.startsWith('Key')) return code.slice(3);
    if (code.startsWith('Digit')) return code.slice(5);
    if (code.startsWith('Numpad')) return 'Num' + code.slice(6);
    return code;
  };

  globalThis.xvcClone = function xvcClone(obj) {
    return JSON.parse(JSON.stringify(obj));
  };

  globalThis.XVC_DEFAULT_SETTINGS = {
    schemaVersion: 5,
    enabled: true,
    visible: true,
    theme: 'obsidian',
    zeroBlur: true,
    opacity: 0.84,
    scale: 1.0,
    deadzone: 0.08,
    stickSensitivity: 1.0,
    stickModeLeft: 'adaptive',
    stickModeRight: 'fixed',
    adaptiveFollow: true,
    adaptiveWideZone: false,
    layout: 'split',
    editMode: false,
    snapGrid: true,
    haptics: true,
    keyboardFallback: false,
    preventScrollKeys: true,
    hideOverlayWhenKbm: false,
    activeKbmPreset: 'fps',
    keybinds: globalThis.xvcClone(globalThis.XVC_DEFAULT_KEYBINDS),
    mouseConfig: globalThis.xvcClone(globalThis.XVC_DEFAULT_MOUSE_CONFIG),
    miniCollapsed: false,
    positions: globalThis.xvcClone(globalThis.XVC_DEFAULT_LAYOUTS)
  };

  globalThis.xvcMergeLayout = function xvcMergeLayout(base, override) {
    const out = {};
    for (const id of Object.keys(base)) {
      const def = base[id];
      const ov = override && override[id];
      if (ov && typeof ov === 'object') {
        out[id] = {
          ax: ov.ax === 'left' || ov.ax === 'center' || ov.ax === 'right' ? ov.ax : def.ax,
          ay: ov.ay === 'top' || ov.ay === 'bottom' ? ov.ay : def.ay,
          dx: Number.isFinite(Number(ov.dx)) ? Number(ov.dx) : def.dx,
          dy: Number.isFinite(Number(ov.dy)) ? Number(ov.dy) : def.dy,
          scale: Number.isFinite(Number(ov.scale)) ? Math.min(1.8, Math.max(0.55, Number(ov.scale))) : def.scale
        };
      } else {
        out[id] = Object.assign({}, def);
      }
    }
    return out;
  };

  function clampNum(v, min, max, fallback) {
    const n = Number(v);
    if (!Number.isFinite(n)) return fallback;
    return n < min ? min : n > max ? max : n;
  }

  globalThis.xvcMergeKeybinds = function xvcMergeKeybinds(raw) {
    const out = Object.assign({}, globalThis.XVC_DEFAULT_KEYBINDS);
    if (raw && typeof raw === 'object') {
      for (const k of Object.keys(out)) {
        if (typeof raw[k] === 'string') out[k] = raw[k].trim();
      }
    }
    return out;
  };

  globalThis.xvcMergeMouseConfig = function xvcMergeMouseConfig(raw) {
    const base = globalThis.XVC_DEFAULT_MOUSE_CONFIG;
    const src = raw && typeof raw === 'object' ? raw : {};
    const validLock = src.lockMode === 'drag' || src.lockMode === 'cursor' ? src.lockMode : 'pointerlock';
    const validStick = src.targetStick === 'left' ? 'left' : 'right';
    const validBtnIds = new Set(globalThis.XVC_BUTTON_OPTIONS.map((o) => o.id));
    return {
      enabled: typeof src.enabled === 'boolean' ? src.enabled : base.enabled,
      targetStick: validStick,
      lockMode: validLock,
      sensitivityX: clampNum(src.sensitivityX, 0.1, 4.0, base.sensitivityX),
      sensitivityY: clampNum(src.sensitivityY, 0.1, 4.0, base.sensitivityY),
      invertX: typeof src.invertX === 'boolean' ? src.invertX : base.invertX,
      invertY: typeof src.invertY === 'boolean' ? src.invertY : base.invertY,
      deadzone: clampNum(src.deadzone, 0, 0.25, base.deadzone),
      smoothing: clampNum(src.smoothing, 0, 0.85, base.smoothing),
      preventContextMenu: typeof src.preventContextMenu === 'boolean' ? src.preventContextMenu : base.preventContextMenu,
      wheelUpAction: validBtnIds.has(src.wheelUpAction) ? src.wheelUpAction : base.wheelUpAction,
      wheelDownAction: validBtnIds.has(src.wheelDownAction) ? src.wheelDownAction : base.wheelDownAction,
      wheelPulseMs: Math.round(clampNum(src.wheelPulseMs, 25, 250, base.wheelPulseMs))
    };
  };

  globalThis.xvcMergeSettings = function xvcMergeSettings(raw) {
    const src = raw && typeof raw === 'object' ? raw : {};
    const base = globalThis.xvcClone(globalThis.XVC_DEFAULT_SETTINGS);
    const merged = Object.assign(base, src);
    const oldVer = Number(src.schemaVersion || 0);
    merged.schemaVersion = 5;
    merged.layout = src.layout === 'classic' ? 'classic' : 'split';
    merged.theme = globalThis.XVC_THEMES.includes(src.theme) ? src.theme : 'obsidian';
    // BOOL_COERCE_V62: Pastikan semua boolean controller (termasuk adaptiveFollow) tersimpan presisi false/true
    merged.enabled = typeof src.enabled === 'boolean' ? src.enabled : base.enabled;
    merged.visible = typeof src.visible === 'boolean' ? src.visible : base.visible;
    merged.editMode = typeof src.editMode === 'boolean' ? src.editMode : base.editMode;
    merged.snapGrid = typeof src.snapGrid === 'boolean' ? src.snapGrid : base.snapGrid;
    merged.haptics = typeof src.haptics === 'boolean' ? src.haptics : base.haptics;
    merged.adaptiveFollow = typeof src.adaptiveFollow === 'boolean' ? src.adaptiveFollow : base.adaptiveFollow;
    merged.adaptiveWideZone = typeof src.adaptiveWideZone === 'boolean' ? src.adaptiveWideZone : base.adaptiveWideZone;
    merged.keyboardFallback = typeof src.keyboardFallback === 'boolean' ? src.keyboardFallback : base.keyboardFallback;
    merged.zeroBlur = typeof src.zeroBlur === 'boolean' ? src.zeroBlur : true;
    merged.preventScrollKeys = typeof src.preventScrollKeys === 'boolean' ? src.preventScrollKeys : true;
    merged.hideOverlayWhenKbm = typeof src.hideOverlayWhenKbm === 'boolean' ? src.hideOverlayWhenKbm : false;
    merged.activeKbmPreset = typeof src.activeKbmPreset === 'string' ? src.activeKbmPreset : 'fps';
    merged.stickModeLeft = src.stickModeLeft === 'fixed' ? 'fixed' : (src.stickModeLeft === 'adaptive' ? 'adaptive' : base.stickModeLeft);
    merged.stickModeRight = src.stickModeRight === 'adaptive' ? 'adaptive' : (src.stickModeRight === 'fixed' ? 'fixed' : base.stickModeRight);
    merged.keybinds = globalThis.xvcMergeKeybinds(src.keybinds);
    merged.mouseConfig = globalThis.xvcMergeMouseConfig(src.mouseConfig);
    // Auto-migrate to v5.0.0 Top-Shoulder Pro layout once
    if (oldVer < 5) {
      merged.positions = globalThis.xvcClone(globalThis.XVC_DEFAULT_LAYOUTS);
    } else {
      merged.positions = {
        split: globalThis.xvcMergeLayout(globalThis.XVC_DEFAULT_LAYOUTS.split, src.positions && src.positions.split),
        classic: globalThis.xvcMergeLayout(globalThis.XVC_DEFAULT_LAYOUTS.classic, src.positions && src.positions.classic)
      };
    }
    delete merged.dragMode;
    delete merged.offsetX;
    delete merged.offsetY;
    return merged;
  };
}
