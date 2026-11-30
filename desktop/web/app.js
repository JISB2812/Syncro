"use strict";
// ===== Syncro escritorio — UI =====
const $ = (s, r = document) => r.querySelector(s);
const esc = s => String(s ?? "").replace(/[&<>"']/g, c => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));
const I = {
  home: '<path d="M3 11l9-8 9 8v10a1 1 0 0 1-1 1h-5v-7H9v7H4a1 1 0 0 1-1-1z"/>',
  devices: '<rect x="2" y="4" width="14" height="10" rx="2"/><path d="M6 18h6"/><rect x="17" y="8" width="5" height="12" rx="1.5"/>',
  phone: '<rect x="6" y="2" width="12" height="20" rx="3"/><path d="M11 18h2"/>',
  tablet: '<rect x="3" y="3" width="18" height="18" rx="3"/><path d="M11 17h2"/>',
  pc: '<rect x="2" y="4" width="20" height="13" rx="2"/><path d="M8 21h8M12 17v4"/>',
  file: '<path d="M14 3H6a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V9z"/><path d="M14 3v6h6"/>',
  clip: '<rect x="8" y="3" width="8" height="4" rx="1"/><path d="M16 5h2a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2h2"/>',
  cont: '<path d="M4 12a8 8 0 0 1 14-5.3L20 9"/><path d="M20 4v5h-5"/><path d="M20 12a8 8 0 0 1-14 5.3L4 15"/><path d="M4 20v-5h5"/>',
  bell: '<path d="M6 8a6 6 0 1 1 12 0c0 7 3 9 3 9H3s3-2 3-9"/><path d="M10 21a2 2 0 0 0 4 0"/>',
  screen: '<rect x="2" y="3" width="20" height="14" rx="2"/><path d="M8 21h8M12 17v4M9 8l3 3 3-3"/>',
  link: '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1"/><path d="M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
  brush: '<path d="M18 2l4 4-11 11-4-4z"/><path d="M7 13l-3 3a3 3 0 0 0 4 4l3-3"/>',
  gear: '<circle cx="12" cy="12" r="3"/><path d="M19.4 15a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-2.7 1.1V21a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-2.7-1.1l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1A1.6 1.6 0 0 0 3.6 15H3a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.1-2.7l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1A1.6 1.6 0 0 0 9 3.6V3a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 2.7 1.1l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0 1.1 2.7H21a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5.3z"/>',
  bolt: '<path d="M13 2L4 14h7l-1 8 9-12h-7z"/>',
  up: '<path d="M12 19V5M5 12l7-7 7 7"/>',
  down: '<path d="M12 5v14M5 12l7 7 7-7"/>',
  net: '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3a14 14 0 0 1 0 18M12 3a14 14 0 0 0 0 18"/>',
  kb: '<rect x="2" y="6" width="20" height="12" rx="2"/><path d="M6 10h.01M10 10h.01M14 10h.01M18 10h.01M7 14h10"/>',
  x: '<path d="M18 6L6 18M6 6l12 12"/>',
  eye: '<path d="M2 12s4-7 10-7 10 7 10 7-4 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/>',
  grip: '<circle cx="9" cy="6" r="1"/><circle cx="15" cy="6" r="1"/><circle cx="9" cy="12" r="1"/><circle cx="15" cy="12" r="1"/><circle cx="9" cy="18" r="1"/><circle cx="15" cy="18" r="1"/>',
  resize: '<path d="M15 3h6v6M9 21H3v-6M21 3l-7 7M3 21l7-7"/>',
  ring: '<path d="M6 8a6 6 0 1 1 12 0c0 7 3 9 3 9H3s3-2 3-9"/><path d="M10 21a2 2 0 0 0 4 0"/><path d="M2 8c0-2 .8-3.6 2-5M22 8c0-2-.8-3.6-2-5"/>',
  lock: '<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>',
  check: '<path d="M20 6L9 17l-5-5"/>',
  shield: '<path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/><path d="M9 12l2 2 4-4"/>',
  refresh: '<path d="M21 12a9 9 0 1 1-3-6.7L21 8"/><path d="M21 3v5h-5"/>',
  zap: '<path d="M13 2L4 14h7l-1 8 9-12h-7z"/>',
};
const ic = (n, s = 18) => `<svg width="${s}" height="${s}" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">${I[n] || ""}</svg>`;

// ===== Temas =====
const PRESETS = {
  aurora:   { name: "Aurora",   bg: "#0E1020", surface: "#161931", surface2: "#1F2342", line: "#2A2F55", text: "#E8E9F5", muted: "#8C90B3", accent: "#22D3EE", accent2: "#A78BFA", onAccent: "#0E1020", radius: 16, font: "sans", bgStyle: "glow" },
  grafito:  { name: "Grafito",  bg: "#F4F4F2", surface: "#FFFFFF", surface2: "#EEEEEC", line: "#DDDDDA", text: "#111111", muted: "#6B6B68", accent: "#111111", accent2: "#6B6B68", onAccent: "#FFFFFF", radius: 12, font: "sans", bgStyle: "solid" },
  terminal: { name: "Terminal", bg: "#050505", surface: "#0D0D0D", surface2: "#161616", line: "#262626", text: "#D9D9D9", muted: "#7A7A7A", accent: "#B6F23A", accent2: "#5EEAD4", onAccent: "#050505", radius: 6, font: "mono", bgStyle: "grid" },
  arena:    { name: "Arena",    bg: "#FBF3EA", surface: "#FFFFFF", surface2: "#F5E9DC", line: "#EAD9C6", text: "#3B2A22", muted: "#8A7363", accent: "#E0674A", accent2: "#F2A65A", onAccent: "#FFFFFF", radius: 20, font: "rounded", bgStyle: "dots" },
};
const COLOR_KEYS = [["bg", "Fondo"], ["surface", "Tarjetas"], ["surface2", "Controles"], ["line", "Bordes"], ["text", "Texto"], ["muted", "Texto secundario"], ["accent", "Acento"], ["accent2", "Acento 2"], ["onAccent", "Texto sobre acento"]];
const FONTS = { sans: '"Segoe UI Variable","Segoe UI",Inter,system-ui,sans-serif', mono: '"Cascadia Code",Consolas,monospace', serif: 'Georgia,"Times New Roman",serif', rounded: '"Nunito","Segoe UI Variable Display","Segoe UI",system-ui,sans-serif' };
const WIDGETS = {
  devices: "Mis equipos", quick: "Acciones rápidas", send: "Envío rápido", clipboard: "Portapapeles", continuity: "Continuidad",
  notifs: "Notificaciones", transfers: "Transferencias", tailscale: "Conexión remota", pc: "Este PC",
};
const DEFAULT_THEME = () => ({ preset: "aurora", colors: {}, radius: null, font: null, bgStyle: null, density: "comfy",
  widgets: [{ id: "devices", size: 2, on: true }, { id: "quick", size: 1, on: true }, { id: "send", size: 1, on: true }, { id: "clipboard", size: 1, on: true },
    { id: "continuity", size: 1, on: false }, { id: "notifs", size: 1, on: false }, { id: "transfers", size: 1, on: true },
    { id: "tailscale", size: 1, on: true }, { id: "pc", size: 1, on: true }] });

let theme = DEFAULT_THEME();
const darkMQ = window.matchMedia("(prefers-color-scheme: dark)");
darkMQ.addEventListener?.("change", () => { if (theme.preset === "auto") { applyTheme(); render(); } });
function themeVals(t = theme) {
  const p = t.preset === "auto" ? (darkMQ.matches ? PRESETS.aurora : PRESETS.grafito) : (PRESETS[t.preset] || PRESETS.aurora);
  return { ...p, ...t.colors, radius: t.radius ?? p.radius, font: t.font ?? p.font, bgStyle: t.bgStyle ?? p.bgStyle };
}
function applyTheme() {
  const v = themeVals(), r = document.documentElement.style;
  r.setProperty("--bg", v.bg); r.setProperty("--surface", v.surface); r.setProperty("--surface2", v.surface2);
  r.setProperty("--line", v.line); r.setProperty("--text", v.text); r.setProperty("--muted", v.muted);
  r.setProperty("--accent", v.accent); r.setProperty("--accent2", v.accent2); r.setProperty("--on-accent", v.onAccent);
  r.setProperty("--radius", v.radius + "px"); r.setProperty("--font", FONTS[v.font] || FONTS.sans);
  r.setProperty("--gap", theme.density === "compact" ? "10px" : "16px");
  const bgs = {
    solid: "none",
    glow: `radial-gradient(900px 500px at 85% -10%, ${v.accent2}33, transparent 60%), radial-gradient(700px 400px at -10% 110%, ${v.accent}26, transparent 60%)`,
    grid: `linear-gradient(${v.line}55 1px, transparent 1px), linear-gradient(90deg, ${v.line}55 1px, transparent 1px)`,
    dots: `radial-gradient(${v.line} 1px, transparent 1.4px)`,
  };
  r.setProperty("--bgimg", bgs[v.bgStyle] || "none");
  document.body.style.backgroundSize = v.bgStyle === "grid" ? "28px 28px" : v.bgStyle === "dots" ? "18px 18px" : "auto";
}
let saveT;
function saveTheme() {
  applyTheme();
  clearTimeout(saveT);
  saveT = setTimeout(() => send({ a: "settings", s: { ...S.settings, theme } }), 400);
}

// ===== Estado y socket =====
let S = { devices: [], discovered: [], prompts: [], clip: [], notifs: [], handoffs: [], transfers: [], settings: {}, me: {}, tailscale: {} };
let remoteApps = {}, fnId = null, appQ = "", ctlErr = {}, cmdId = null;
let view = "home", ws, viewer = null, editMode = false, themeLoaded = false;
function send(m) { if (ws && ws.readyState === 1) ws.send(JSON.stringify(m)); }
function connect() {
  ws = new WebSocket(`ws://${location.host}/ws`);
  ws.binaryType = "arraybuffer";
  ws.onmessage = ev => {
    if (typeof ev.data !== "string") return onFrame(ev.data);
    const m = JSON.parse(ev.data);
    switch (m.ev) {
      case "state":
        for (const k of ["tvs", "devices", "discovered", "prompts", "clip", "notifs", "handoffs", "photos", "photoPrev", "transfers", "activity", "readlater", "controlling"]) if (!Array.isArray(m[k])) m[k] = [];
        m.me = m.me || {}; m.settings = m.settings || {}; m.tailscale = m.tailscale || {}; if (m.me.addrs == null) m.me.addrs = [];
        S = m;
        if (!themeLoaded) { themeLoaded = true; if (m.settings && m.settings.theme) { theme = { ...DEFAULT_THEME(), ...m.settings.theme }; for (const w of DEFAULT_THEME().widgets) if (!theme.widgets.some(x => x.id === w.id)) theme.widgets.push(w); } applyTheme(); }
        window.onState && onState(); render(); showPrompts(); break;
      case "toast": toast(m.text); break;
      case "qr": renderQR(m); break;
      case "pair_code": modal(`<h2>Confirma en el otro equipo</h2><p class="muted">Comprueba que este código aparece también allí y acéptalo.</p><div class="code">${esc(m.code)}</div><div class="row" style="justify-content:flex-end"><button class="btn" onclick="closeModal()">Listo</button></div>`); break;
      case "scr_info": if (viewer && viewer.id === m.peer) { viewer.w = m.w; viewer.h = m.h; } break;
      case "goto": go(m.view); break;
      case "pick_target": pickTarget(m.paths); break;
      case "apps": remoteApps[m.peer] = m.list || []; if (view === "fn") render(); break;
      case "in_err": ctlErr[m.peer] = m.reason; showCtlErr(m.peer); break;
      case "cmd_res": onCmdRes(m); break;
      case "rpc_res": window.onRpcRes && onRpcRes(m); break;
      case "tv_res": window.onTvRes && onTvRes(m); break;
      case "tv_found": window.onTvFound && onTvFound(m); break;
      case "diag": window.onDiag && onDiag(m.d); break;
      case "backup": window.onBackup && onBackup(m.data); break;
    }
  };
  ws.onclose = () => setTimeout(connect, 1500);
}

// ===== Utilidades =====
const fmtB = b => { if (b == null) return "–"; const u = ["B", "KB", "MB", "GB", "TB"]; let i = 0; b = +b; while (b >= 1024 && i < 4) { b /= 1024; i++; } return (i ? b.toFixed(1) : b) + " " + u[i]; };
const ago = ts => { const s = Math.floor(Date.now() / 1000 - ts); if (s < 60) return "ahora"; if (s < 3600) return Math.floor(s / 60) + " min"; if (s < 86400) return Math.floor(s / 3600) + " h"; return Math.floor(s / 86400) + " d"; };
const devIcon = d => d.platform === "windows" ? "pc" : (d.model || "").toLowerCase().includes("tab") ? "tablet" : "phone";
const online = () => S.devices.filter(d => d.online);
function toast(t) { if (window.speakToast) speakToast(t); const el = document.createElement("div"); el.className = "toast"; el.textContent = t; $("#toasts").append(el); setTimeout(() => el.remove(), 4000); }
function modal(html) { $("#modal").innerHTML = `<div class="box">${html}</div>`; $("#modal").classList.remove("hidden"); }
function closeModal() { $("#modal").classList.add("hidden"); $("#modal").innerHTML = ""; }
window.closeModal = closeModal;
function devSelect(id = "devSel", onlyAndroid = false) {
  const ds = online().filter(d => !onlyAndroid || d.platform === "android");
  if (!ds.length) return `<select id="${id}" disabled><option>Sin equipos conectados</option></select>`;
  return `<select id="${id}">${ds.map(d => `<option value="${d.id}">${esc(d.name)}</option>`).join("")}</select>`;
}

// ===== Navegación =====
const VIEWS = [["home", "Panel", "home"], ["devices", "Equipos", "devices"], ["files", "Archivos", "file"], ["clip", "Portapapeles", "clip"],
  ["cont", "Continuidad", "cont"], ["notifs", "Notificaciones", "bell"], ["cmds", "Comandos", "kb"], ["fn", "Funciones", "zap"], ["remote", "Control remoto", "screen"], ["kvm", "Teclado y ratón", "kb"],
  ["pair", "Vincular", "link"], ["style", "Personalizar", "brush"], ["settings", "Ajustes", "gear"]];
function go(v) { if (viewer && v !== "remote") stopViewer(); view = v; render(); }
window.go = go;
// Secciones de la barra lateral (orden y títulos).
const NAV_SECTIONS = [["", ["home", "devices"]], ["Compartir", ["files", "sync", "clip", "notifs", "cont", "later", "fs", "gallery"]],
  ["Controlar", ["remote", "kvm", "cam", "fn", "cmds", "tv"]], ["Automatizar", ["routines"]],
  ["Equipos y seguridad", ["security", "pair", "health", "activity", "diag"]], ["Aplicación", ["style", "settings"]]];
function renderNav() {
  const by = Object.fromEntries(VIEWS.map(v => [v[0], v]));
  const used = new Set(NAV_SECTIONS.flatMap(s => s[1]));
  const extra = VIEWS.filter(v => !used.has(v[0])).map(v => v[0]); // vistas nuevas no clasificadas
  const secs = NAV_SECTIONS.map(([t, ids], i) => [t, i === NAV_SECTIONS.length - 1 ? [...extra, ...ids] : ids]);
  const item = ([id, label, icn]) => {
    const badge = id === "notifs" && S.notifs.length ? `<span class="badge">${S.notifs.length}</span>` : id === "pair" && S.discovered.length ? `<span class="badge">${S.discovered.length}</span>` : id === "settings" && S.update ? `<span class="badge">1</span>` : "";
    return `<button class="${view === id ? "on" : ""}" data-v="${id}" onclick="go('${id}')">${ic(icn)}<span>${label}</span>${badge}</button>`;
  };
  const main = secs.slice(0, -1), pin = secs[secs.length - 1][1]; // «Personalizar» y «Ajustes» quedan fijos abajo
  $("#nav").innerHTML = main.map(([title, ids]) => (title ? `<div class="nav-h">${title}</div>` : "") + ids.filter(id => by[id]).map(id => item(by[id])).join("")).join("");
  $("#navPin").innerHTML = pin.filter(id => by[id]).map(id => item(by[id])).join("");
  const ts = S.tailscale || {};
  $("#sideFoot").innerHTML = `<div><span class="dot on"></span>${esc(S.me.name || "")}</div>
    <div><span class="dot ${ts.running ? "on" : ""}"></span>Tailscale ${ts.running ? "activo" : ts.installed ? "detenido" : "no instalado"}</div>
    <div>${online().length} de ${S.devices.length} equipos en línea</div>`;
}
function render() {
  renderNav();
  if (view === "remote" && viewer) { renderRemoteSide(); return; }
  const f = (window.V2 && V2[view]) || { cmds: vCmds, fn: vFn, home: vHome, devices: vDevices, files: vFiles, clip: vClip, cont: vCont, notifs: vNotifs, remote: vRemote, kvm: vKvm, pair: vPair, style: vStyle, settings: vSettings }[view];
  // No re-renderizar formularios con foco (evita perder lo escrito).
  const a = document.activeElement;
  if (a && (a.tagName === "INPUT" || a.tagName === "TEXTAREA" || a.tagName === "SELECT") && $("#main").contains(a) && a.type !== "range" && a.type !== "checkbox") return;
  $("#main").innerHTML = f();
  after();
  window.afterRender && afterRender();
}

// ===== Widgets =====
const W = {
  devices: () => `<h2>${ic("devices")}Mis equipos</h2>${S.devices.length ? S.devices.map(devRow).join("") : `<div class="empty">Aún no hay equipos. <a href="#" onclick="go('pair')">Vincula uno</a>.</div>`}`,
  send: () => `<h2>${ic("up")}Envío rápido</h2><div class="row" style="margin-bottom:10px">${devSelect("qsDev")}</div>
    <div class="drop" id="qsDrop">Arrastra archivos o carpetas aquí<br><small>o haz clic para elegir</small></div><input type="file" id="qsFile" multiple class="hidden">`,
  clipboard: () => { const c = S.clip[0]; return `<h2>${ic("clip")}Portapapeles</h2>${c ? `${c.img ? `<img class="thumb" src="data:image/jpeg;base64,${c.thumb}" alt="Imagen">` : `<div class="clip-text">${esc(c.text)}</div>`}<div class="prog" style="margin-top:6px">${esc(c.from)} · ${ago(c.ts)}</div>` : `<div class="empty">Copia algo en cualquier equipo.</div>`}
    <div class="row" style="margin-top:10px"><button class="btn sm" onclick="go('clip')">Historial</button><span class="pill ${S.settings.clipSync ? "on" : ""}">${S.settings.clipSync ? "Sincronizando" : "Pausado"}</span></div>`; },
  continuity: () => `<h2>${ic("cont")}Continuidad</h2><input type="url" id="wcUrl" placeholder="https://… (artículo, video, documento)"><div class="row" style="margin-top:8px">${devSelect("wcDev")}<button class="btn pri" onclick="contSend('wc')">Abrir allí</button></div>
    ${S.handoffs[0] ? `<div class="prog" style="margin-top:10px">Último: ${esc(S.handoffs[0].title || S.handoffs[0].url || "")} · ${esc(S.handoffs[0].from)}</div>` : ""}`,
  notifs: () => `<h2>${ic("bell")}Notificaciones</h2><div class="list">${S.notifs.slice(0, 4).map(notifRow).join("") || `<div class="empty">Sin notificaciones.</div>`}</div>`,
  transfers: () => `<h2>${ic("file")}Transferencias</h2><div class="list">${S.transfers.slice(0, 4).map(trRow).join("") || `<div class="empty">Nada por ahora.</div>`}</div>`,
  tailscale: () => { const t = S.tailscale || {}; return `<h2>${ic("net")}Conexión remota</h2>
    <div class="row between"><span>Tailscale</span><span class="pill ${t.running ? "on" : ""}">${t.running ? "Activo" : t.installed ? (t.state || "Detenido") : "No instalado"}</span></div>
    ${t.ip ? `<div class="prog mono" style="margin-top:8px">${esc(t.ip)} · ${esc(t.name || "")}</div>` : ""}
    <div class="prog" style="margin-top:8px">${t.running ? "Tus equipos se conectan aunque estés fuera de casa." : "Abre Tailscale e inicia sesión para conectar fuera de tu red."}</div>`; },
  quick: () => {
    const ds = online().filter(d => d.platform === "android");
    return `<h2>${ic("zap")}Acciones rápidas</h2>${ds.map(d => `<div class="row between" style="padding:6px 0"><span>${esc(d.name)}</span><span class="row" style="gap:6px">
      <button class="btn sm" title="Hacer sonar" onclick="cmd('${d.id}','ring')">${ic("ring", 14)}</button>
      <button class="btn sm" title="Bloquear" onclick="cmd('${d.id}','lock')">${ic("lock", 14)}</button>
      <button class="btn sm" title="Ver pantalla" onclick="startViewer('${d.id}')">${ic("screen", 14)}</button></span></div>`).join("") || `<div class="empty">Conecta tu teléfono o tablet.</div>`}`;
  },
  pc: () => { const s = S.me.status || {}; const used = s.stTotal ? (1 - s.stFree / s.stTotal) * 100 : 0; return `<h2>${ic("pc")}Este PC</h2>
    <div class="row between"><span class="muted">Almacenamiento</span><span>${fmtB(s.stFree)} libres</span></div><div class="bar"><i style="width:${used}%"></i></div>
    <div class="row between" style="margin-top:12px"><span class="muted">Memoria</span><span>${s.ram ?? "–"}%</span></div><div class="bar"><i style="width:${s.ram || 0}%"></i></div>
    ${s.bat >= 0 ? `<div class="row between" style="margin-top:12px"><span class="muted">Batería</span><span>${s.bat}%${s.chg ? " · cargando" : ""}</span></div>` : ""}`; },
};
function ring(level, charging, icon) {
  const r = 19, c = 2 * Math.PI * r, pct = level >= 0 ? level / 100 : 0;
  const col = level >= 0 && level <= 15 && !charging ? "var(--bad)" : charging ? "var(--ok)" : "var(--accent)";
  return `<div class="ring"><svg width="46" height="46" viewBox="0 0 46 46"><circle cx="23" cy="23" r="${r}" fill="none" stroke="var(--surface2)" stroke-width="4"/>
    <circle cx="23" cy="23" r="${r}" fill="none" stroke="${col}" stroke-width="4" stroke-linecap="round" stroke-dasharray="${c * pct} ${c}" transform="rotate(-90 23 23)" class="ring-arc"/></svg>
    <span>${level >= 0 ? (charging ? "⚡" : "") + level : ic(icon, 18)}</span></div>`;
}
function latency(d) {
  if (!d.online) return "";
  const good = d.rtt >= 0 && d.rtt <= 60;
  return `<span class="lat"><i style="background:${d.rtt == null || d.rtt < 0 ? "var(--muted)" : good ? "var(--ok)" : "var(--warn)"}"></i>${d.via === "tailscale" ? "Tailscale" : "Red local"}${d.rtt >= 0 ? " · " + d.rtt + " ms" : ""}${d.rtt >= 250 ? " · lenta (acércate al router o usa 5 GHz)" : ""}</span>`;
}
function devRow(d) {
  const s = d.status || {}, used = s.stTotal ? (1 - s.stFree / s.stTotal) * 100 : 0;
  const st = window.devStyleOf ? devStyleOf(d.id) : null;
  return `<div class="dev" ${st ? `style="border-left:4px solid ${st.color};padding-left:10px"` : ""}>${ring(d.online && s.bat != null ? s.bat : -1, s.chg, devIcon(d))}<div style="flex:1;min-width:0">
    <div class="row between"><span class="nm">${esc(d.name)}</span><span class="pill ${d.online ? "on" : ""}">${d.online ? "En línea" : "Desconectado"}</span></div>
    <div class="meta">${d.online ? [s.stTotal ? fmtB(s.stFree) + " libres" : "", s.ram >= 0 ? "RAM " + s.ram + "%" : "", s.net ? (s.net === "wifi" ? "Wi‑Fi" : s.net) : ""].filter(Boolean).join(" · ") : "Visto hace " + ago(d.lastSeen)}</div>
    ${latency(d)}
    ${d.online && s.stTotal ? `<div class="bar"><i style="width:${used}%"></i></div>` : ""}</div></div>`;
}
window.cmd = (id, c) => { send({ a: "cmd", id, c }); toast(c === "ring" ? "Haciendo sonar…" : c === "lock" ? "Bloqueando…" : "Enviado"); };
function notifRow(n, full) {
  const acts = n.actions || [], reply = acts.find(a => a.r), other = acts.filter(a => !a.r);
  const k = JSON.stringify(n.key).replace(/'/g, "&#39;"), fid = JSON.stringify(n.fromId);
  return `<div class="it"><div class="ic" style="color:var(--accent)">${ic("bell", 16)}</div><div class="grow"><div class="row between"><b>${esc(n.title || n.app)}</b>
    ${full ? `<button class="btn sm ghost" title="Descartar" onclick='send({a:"notif_dismiss",id:${fid},key:${k}})'>${ic("x", 14)}</button>` : ""}</div>
    <div class="clip-text muted">${esc(n.text)}</div><div class="prog">${esc(n.app)} · ${esc(n.from)} · ${ago(n.ts / 1000 > 1e10 ? n.ts / 1000 : n.ts)}</div>
    ${full && reply ? `<div class="row" style="margin-top:8px"><input type="text" placeholder="Responder…" onkeydown='if(event.key==="Enter"){notifReply(this,${fid},${k},${reply.i})}'><button class="btn sm pri" onclick='notifReply(this.previousElementSibling,${fid},${k},${reply.i})'>Enviar</button></div>` : ""}
    ${full && other.length ? `<div class="row wrap" style="margin-top:8px;gap:6px">${other.map(a => `<button class="btn sm" onclick='send({a:"notif_act",id:${fid},key:${k},i:${a.i}});toast("Hecho")'>${esc(a.t)}</button>`).join("")}</div>` : ""}
  </div></div>`;
}
window.notifReply = (inp, id, key, i) => { const t = inp.value.trim(); if (!t) return; send({ a: "notif_act", id, key, i, text: t }); inp.value = ""; toast("Respuesta enviada"); };
function trRow(t) {
  const pct = t.size ? Math.round(t.done / t.size * 100) : 0;
  const st = { run: pct + "%", ok: "Completado", error: "Error", cancel: "Cancelado" }[t.state] || "";
  const eta = t.state === "run" && t.speed > 0 ? Math.max(1, Math.ceil((t.size - t.done) / t.speed)) : 0;
  const extra = t.state === "run" && t.speed > 0 ? ` · ${fmtB(t.speed)}/s · quedan ${eta >= 60 ? Math.round(eta / 60) + " min" : eta + " s"}` : "";
  return `<div class="it"><div style="color:var(--accent)">${ic(t.dir === "in" ? "down" : "up", 16)}</div><div class="grow"><div class="row between"><span style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(t.name)}</span><span class="row" style="gap:6px">${t.verified ? `<span class="ok-badge" title="Integridad verificada (SHA-256)">${ic("shield", 14)}</span>` : ""}<span class="prog">${st}</span>${t.state === "run" ? `<button class="btn sm ghost" title="Cancelar" onclick="send({a:'cancel',tid:'${t.id}'})">${ic("x", 12)}</button>` : ""}</span></div>
    <div class="bar"><i style="width:${t.state === "ok" ? 100 : pct}%"></i></div><div class="prog">${t.dir === "in" ? "De" : "A"} ${esc(t.peer)} · ${fmtB(t.size)}${extra}
    ${t.dir === "in" && t.state === "ok" ? ` · <a href="#" onclick='send({a:"open_path",path:${JSON.stringify(t.path)}});return false'>Abrir</a> · <a href="#" onclick='send({a:"reveal",path:${JSON.stringify(t.path)}});return false'>Mostrar</a>` : ""}</div></div></div>`;
}
window.send = send;

// ===== Vistas =====
function vHome() {
  const ws_ = theme.widgets.filter(w => w.on);
  return `${updBanner()}<div class="row between"><div><h1>Hola${S.me.name ? ", " + esc(S.me.name) : ""}</h1><p class="sub">Todos tus equipos en un solo lugar.</p></div>
    <button class="btn ${editMode ? "pri" : ""}" onclick="toggleEdit()">${ic("brush", 16)}${editMode ? "Listo" : "Editar panel"}</button></div>
    <div class="grid ${editMode ? "edit-mode" : ""}" id="dash">${ws_.map(w => `<div class="card w${w.size}" data-w="${w.id}" draggable="${editMode}">
      <div class="wtools"><button class="btn sm" title="Tamaño" onclick="wSize('${w.id}')">${ic("resize", 14)}</button><button class="btn sm" title="Ocultar" onclick="wHide('${w.id}')">${ic("x", 14)}</button></div>
      ${W[w.id] ? W[w.id]() : ""}</div>`).join("")}</div>
    ${editMode ? `<p class="prog" style="margin-top:14px">Arrastra las tarjetas para reordenarlas. Activa widgets ocultos en Personalizar.</p>` : ""}`;
}
window.toggleEdit = () => { editMode = !editMode; render(); };
function updBanner() {
  const u = S.update; if (!u) return "";
  return `<div class="banner"><div>${ic("refresh", 18)}</div><div style="flex:1"><b>Syncro ${esc(u.v)} disponible</b><div class="prog">${esc(u.notes || "")}</div></div>
    <button class="btn pri" onclick="doUpdate(this)">Actualizar ahora</button></div>`;
}
window.doUpdate = b => { b.disabled = true; b.textContent = "Descargando…"; send({ a: "update_apply" }); };
window.wSize = id => { const w = theme.widgets.find(x => x.id === id); w.size = w.size % 3 + 1; saveTheme(); render(); };
window.wHide = id => { theme.widgets.find(x => x.id === id).on = false; saveTheme(); render(); };

function vDevices() {
  return `<h1>Equipos</h1><p class="sub">Estado, batería, almacenamiento y conexión de cada equipo vinculado.</p>
  <div class="grid">${S.devices.map(d => `<div class="card">${devRow(d)}
    <div class="prog mono" style="margin:8px 0">${(d.addrs || []).map(esc).join(" · ")}${d.ver ? " · Syncro " + esc(d.ver) : ""}</div>
    <div class="row wrap">${d.online ? `<button class="btn sm pri" onclick="startViewer('${d.id}')">${ic("screen", 14)}Ver y controlar</button>
      <button class="btn sm" onclick="pickFilesFor('${d.id}')">${ic("up", 14)}Enviar archivo</button>
      ${d.platform === "android" ? `<button class="btn sm" onclick="fnId='${d.id}';go('fn')">${ic("zap", 14)}Funciones</button>` : ""}
      ${d.caps && d.caps.cmds ? `<button class="btn sm" onclick="cmd('${d.id}','ring')">${ic("ring", 14)}Hacer sonar</button><button class="btn sm" onclick="cmd('${d.id}','lock')">${ic("lock", 14)}Bloquear</button>` : ""}` : ""}
      ${d.online && d.platform === "android" && S.apk && (d.appCode || 0) < S.apk.code ? `<button class="btn sm pri" onclick="send({a:'push_update',id:'${d.id}'});toast('Aviso de actualización enviado al teléfono')">${ic("down", 14)}Actualizar app a ${esc(S.apk.v)}</button>` : ""}
      <button class="btn sm" onclick="devPerms('${d.id}')">${ic("shield", 14)}Permisos</button><button class="btn sm" onclick="devStyleEdit('${d.id}')">${ic("brush", 14)}Estilo</button>
      <button class="btn sm bad" onclick="unpair('${d.id}')">Desvincular</button></div></div>`).join("") || `<div class="empty">Sin equipos vinculados.</div>`}</div>`;
}
window.unpair = id => { if (confirm("¿Desvincular este equipo? Tendrás que volver a vincularlo.")) send({ a: "unpair", id }); };

function vFiles() {
  return `<h1>Archivos</h1><p class="sub">Arrastra archivos o carpetas a cualquier parte de esta ventana. Viajan cifrados, sin nube. También puedes usar clic derecho → Enviar a → Syncro en el Explorador.</p>
  <div class="grid"><div class="card w2">${W.send()}</div><div class="card"><h2>${ic("down")}Recibidos</h2><p class="muted">Se guardan en<br><span class="mono">${esc(S.settings.downloads || "")}</span></p><button class="btn" onclick="send({a:'open_downloads'})">Abrir carpeta</button></div>
  <div class="card w3"><div class="row between"><h2>${ic("file")}Historial</h2><button class="btn sm ghost" onclick="send({a:'clear',what:'transfers'})">Limpiar</button></div><div class="list">${S.transfers.map(trRow).join("") || `<div class="empty">Sin transferencias.</div>`}</div></div></div>`;
}

function vClip() {
  return `<h1>Portapapeles compartido</h1><p class="sub">Lo que copias en un equipo aparece en los demás. Haz clic en un elemento para volver a copiarlo.</p>
  <div class="card" style="margin-bottom:16px"><div class="row"><textarea id="clipTxt" rows="2" placeholder="Escribe o pega texto para enviarlo"></textarea><button class="btn pri" onclick="clipSend()">Enviar a todos</button></div></div>
  <div class="card"><div class="row between"><h2>${ic("clip")}Historial</h2><button class="btn sm ghost" onclick="send({a:'clear',what:'clip'})">Limpiar</button></div>
  <div class="list">${S.clip.map((c, i) => `<div class="it" style="cursor:pointer" onclick="clipCopy(${i})"><div class="grow">${c.img ? `<img class="thumb" src="data:image/jpeg;base64,${c.thumb}" alt="Imagen"><div class="prog">Imagen ${c.w}×${c.h}</div>` : `<div class="clip-text">${esc(c.text)}</div>`}<div class="prog">${esc(c.from)} · ${ago(c.ts)}</div></div><span class="pill">Copiar</span></div>`).join("") || `<div class="empty">Vacío.</div>`}</div></div>`;
}
window.clipSend = () => { const t = $("#clipTxt").value; if (t) { send({ a: "clip", text: t }); $("#clipTxt").value = ""; toast("Enviado"); } };
window.clipCopy = i => { if (S.clip[i].img) return toast("Las imágenes ya se copiaron al llegar"); send({ a: "clip_copy", text: S.clip[i].text }); toast("Copiado en este PC"); };

function vCont() {
  return `<h1>Continuidad</h1><p class="sub">Empieza en un equipo y sigue en otro. Los videos de YouTube y Vimeo se abren en el minuto indicado; los documentos se envían y se abren solos.</p>
  <div class="grid"><div class="card w2"><h2>${ic("link")}Abrir un enlace en otro equipo</h2>
    <input type="url" id="ccUrl" placeholder="https://…"><div class="row" style="margin-top:10px">${devSelect("ccDev")}
    <input type="text" id="ccPos" placeholder="Minuto (mm:ss)" style="max-width:150px"><button class="btn pri" onclick="contSend('cc')">Continuar allí</button></div></div>
  <div class="card"><h2>${ic("file")}Documento</h2><p class="muted">Se envía y se abre al llegar en la app predeterminada.</p>${devSelect("cdDev")}<button class="btn" style="margin-top:10px" onclick="pickFilesFor(null,true)">Elegir documento</button></div>
  <div class="card w3"><div class="row between"><h2>${ic("cont")}Recibido de otros equipos</h2><button class="btn sm ghost" onclick="send({a:'clear',what:'handoffs'})">Limpiar</button></div><div class="list">
    ${S.handoffs.map(h => `<div class="it"><div class="grow"><div><b>${esc(h.title || h.url || "")}</b></div><div class="prog">${esc(h.from)} · ${ago(h.ts)}${h.pos ? " · " + fmtPos(h.pos) : ""}</div></div>${h.url ? `<a class="btn sm" href="#" onclick='reopen(${JSON.stringify(h.url)});return false'>Abrir</a>` : h.path ? `<a class="btn sm" href="#" onclick='send({a:"open_path",path:${JSON.stringify(h.path)}});return false'>Abrir</a>` : ""}</div>`).join("") || `<div class="empty">Aún no hay tareas recibidas.</div>`}</div></div></div>`;
}
const fmtPos = s => Math.floor(s / 60) + ":" + String(s % 60).padStart(2, "0");
const parsePos = v => { if (!v) return 0; const p = v.split(":").map(Number); return p.length > 1 ? p[0] * 60 + (p[1] || 0) : p[0] * 60; };
window.reopen = u => window.open(u, "_blank");
window.contSend = p => {
  const url = $("#" + p + "Url").value.trim(), id = $("#" + p + "Dev").value, pos = $("#" + p + "Pos") ? parsePos($("#" + p + "Pos").value) : 0;
  if (!/^https?:\/\//i.test(url)) return toast("Escribe un enlace válido (https://…)");
  send({ a: "open", id, url, title: "", pos }); toast("Abriendo en el otro equipo");
};

let NF = { dev: "", app: "" };
window.nfSet = (k, v) => { NF[k] = NF[k] === v ? "" : v; render(); };
function vNotifs() {
  const all = S.notifs, froms = [...new Set(all.map(n => n.from))], apps = [...new Set(all.map(n => n.app))].slice(0, 12);
  const list = all.filter(n => (!NF.dev || n.from === NF.dev) && (!NF.app || n.app === NF.app));
  const chip = (k, v, label) => `<button class="pill ${NF[k] === v ? "on" : ""}" style="cursor:pointer;border:0" onclick="nfSet('${k}','${esc(v).replace(/'/g, "&#39;")}')">${esc(label)}</button>`;
  const filters = froms.length > 1 || apps.length > 1 ? `<div class="row wrap" style="margin:0 0 12px;gap:6px">${froms.length > 1 ? froms.map(f => chip("dev", f, f)).join("") : ""}${apps.map(a => chip("app", a, a)).join("")}</div>` : "";
  return `<div class="row between"><div><h1>Notificaciones</h1><p class="sub">Las notificaciones de tus equipos Android, reunidas aquí.</p></div><button class="btn" onclick="send({a:'clear',what:'notifs'})">Limpiar todo</button></div>
  ${filters}<div class="card"><div class="list">${list.map(n => notifRow(n, true)).join("") || `<div class="empty">Sin notificaciones. Activa el acceso a notificaciones en la app Android.</div>`}</div></div>`;
}

function vKvm() {
  const k = S.kvm || {}, set = S.settings;
  return `<h1>Teclado y ratón compartidos</h1><p class="sub">Lleva el cursor al borde de la pantalla y pasará a tu teléfono o tablet. Escribe con el teclado del PC directamente allí.</p>
  <div class="grid"><div class="card w2"><h2>${ic("kb")}Configuración</h2>
    <div class="edit-row"><span>Equipo</span>${devSelect("kvmDev", true)}</div>
    <div class="edit-row"><span>Borde de salida</span><select id="kvmEdge">${["left", "right", "top", "bottom"].map(e => `<option value="${e}" ${set.kvmEdge === e ? "selected" : ""}>${{ left: "Izquierda", right: "Derecha", top: "Arriba", bottom: "Abajo" }[e]}</option>`).join("")}</select></div>
    <div class="row" style="margin-top:12px">${k.armed ? `<button class="btn" onclick="send({a:'kvm',on:false})">Desactivar</button><span class="pill on">${k.active ? "Controlando el equipo" : "Esperando en el borde"}</span>` : `<button class="btn pri" onclick="kvmOn()">Activar</button>`}</div></div>
  <div class="card"><h2>Cómo volver</h2><p class="muted">Cruza el borde opuesto en el teléfono o pulsa <b>Ctrl + Alt + Q</b>.</p><p class="muted">Requiere el servicio de accesibilidad de Syncro activo en Android.</p></div></div>`;
}
window.kvmOn = () => { const id = $("#kvmDev").value; if (!id || $("#kvmDev").disabled) return toast("Conecta un equipo Android"); send({ a: "settings", s: { ...S.settings, kvmEdge: $("#kvmEdge").value, theme } }); setTimeout(() => send({ a: "kvm", on: true, id }), 300); };

function vPair() {
  return `<h1>Vincular un equipo</h1><p class="sub">Escanea el código con la app Syncro en tu teléfono o tablet, o elige un equipo detectado en tu red.</p>
  <div class="grid"><div class="card"><h2>${ic("link")}Código QR</h2><div id="qrBox" class="row" style="justify-content:center;padding:10px">${qrData && Date.now() - qrData.at < 600000 ? qrHtml(qrData) : `<button class="btn pri" onclick="send({a:'pair_qr'})">Mostrar código</button>`}</div>
    <p class="prog">El código caduca en 10 minutos y solo sirve una vez.</p></div>
  <div class="card"><h2>${ic("shield")}Modo privado</h2><p class="muted">Por defecto nadie en tu Wi‑Fi (familia, vecinos) puede ver este PC ni pedir vincularse. Para vincular <b>sin QR</b> abre una ventana de 3 minutos.</p>
    ${S.pairOpen > 0 ? `<p><b>Ventana abierta</b> · quedan ${Math.floor(S.pairOpen / 60)}:${String(S.pairOpen % 60).padStart(2, "0")}</p><button class="btn" onclick="send({a:'pair_open',on:false})">Cerrar ahora</button>` : `<button class="btn pri" onclick="send({a:'pair_open',on:true})">Permitir vincular (3 min)</button>`}</div>
  <div class="card"><h2>${ic("net")}Detectados en la red</h2>${S.discovered.map(d => `<div class="dev"><div class="ic">${ic("phone", 18)}</div><div style="flex:1"><div class="nm">${esc(d.name)}</div><div class="meta mono">${esc(d.addr)}</div></div><button class="btn sm pri" onclick="pairAddr('${d.addr}')">Vincular</button></div>`).join("") || `<div class="empty">${S.pairOpen > 0 || S.showOnLAN ? "Buscando… Abre Syncro en el otro equipo, conéctalo a la misma Wi‑Fi y pulsa «Permitir vincular» en él." : "Modo privado: abre la ventana de vinculación arriba para detectar equipos."}</div>`}</div>
  <div class="card"><h2>Por dirección IP</h2><p class="muted">Útil con Tailscale (IP 100.x.x.x) cuando no estás en la misma red.</p><div class="row"><input type="text" id="pairIp" placeholder="100.101.102.103"><button class="btn" onclick="pairAddr($('#pairIp').value)">Conectar</button></div></div></div>`;
}
window.pairAddr = a => { if (!a) return; send({ a: "pair_addr", addr: a.trim() }); toast("Conectando…"); };
let qrData = null;
const qrHtml = m => `<div class="qr"><img src="data:image/png;base64,${m.png}" alt="Código QR"></div>`;
function renderQR(m) { qrData = { ...m, at: Date.now() }; const b = $("#qrBox"); if (b) b.innerHTML = qrHtml(m); }

function showPrompts() {
  const p = (S.prompts || [])[0];
  if (!p) { if ($("#modal .box[data-prompt]")) closeModal(); return; }
  if ($(`#modal .box[data-prompt="${p.id}"]`)) return;
  modal(`<h2>Solicitud de vinculación</h2><p><b>${esc(p.name)}</b> (${esc(p.platform)}) quiere vincularse.</p><p class="muted">Acepta solo si el mismo código aparece en ese equipo.</p><div class="code">${esc(p.code)}</div>
    <div class="row" style="justify-content:flex-end"><button class="btn" onclick="answer('${p.id}',false)">Rechazar</button><button class="btn pri" onclick="answer('${p.id}',true)">Aceptar</button></div>`);
  $("#modal .box").dataset.prompt = p.id;
}
window.answer = (id, ok) => { send({ a: "prompt", id, ok }); closeModal(); };

function vSettings() {
  const s = S.settings;
  const sw = (k, label, desc) => `<div class="set-row"><div><div>${label}</div><div class="prog">${desc}</div></div><label class="switch"><input type="checkbox" ${s[k] ? "checked" : ""} onchange="setOpt('${k}',this.checked)"><span></span></label></div>`;
  return `<h1>Ajustes</h1><p class="sub">Seguridad, inicio y comportamiento.</p>
  <div class="grid"><div class="card w2">
    <div class="set-row"><div><div>Nombre de este PC</div></div><input type="text" id="nm" value="${esc(s.name)}" style="max-width:240px" onchange="setOpt('name',this.value)"></div>
    ${sw("clipSync", "Portapapeles compartido", "Envía y recibe lo que copias automáticamente.")}
    ${sw("notifToasts", "Mostrar notificaciones de Android", "Avisos de Windows con las notificaciones del teléfono.")}
    ${sw("allowControl", "Permitir control remoto de este PC", "Los equipos vinculados pueden ver la pantalla y usar ratón y teclado.")}
    ${sw("autostart", "Iniciar con Windows", "Syncro queda siempre activo en la bandeja.")}
    <div class="set-row"><div><div>Ejecutar como administrador</div><div class="prog">${S.elevated ? "Activo: puedes controlar también ventanas de administrador." : "Necesario para controlar ventanas de administrador (Administrador de tareas, instaladores) desde el teléfono."}</div></div>${S.elevated ? `<span class="pill on">Activo</span>` : `<button class="btn sm" onclick="send({a:'elevate'})">Reiniciar como admin</button>`}</div>
    <div class="set-row"><div><div>Carpeta de recibidos</div><div class="prog mono">${esc(s.downloads)}</div></div><button class="btn sm" onclick="send({a:'open_downloads'})">Abrir</button></div></div>
  <div class="card"><h2>${ic("alert")}Registro de diagnóstico</h2><p class="muted">Descarga versión, equipos y últimos eventos para depurar. No incluye claves ni contenido.</p><div class="row" style="margin-top:8px"><button class="btn sm" onclick="exportLog()">Exportar registro</button></div></div>
  <div class="card"><h2>${ic("refresh")}Actualizaciones</h2><p class="muted">Versión instalada: <b>${esc(S.version || "")}</b></p>
    ${S.update ? `<p><b style="color:var(--accent)">Nueva versión ${esc(S.update.v)}</b><br><span class="prog">${esc(S.update.notes || "")}</span></p><button class="btn pri" onclick="doUpdate(this)">Actualizar ahora</button>`
      : `<button class="btn" onclick="send({a:'update_check'})">Buscar actualizaciones</button>`}
    ${S.apk ? `<p class="prog" style="margin-top:10px">${ic("phone", 14)} App de Android ${esc(S.apk.v)} incluida: tus teléfonos y tablets la instalan desde Syncro → Ajustes → Actualizaciones, sin internet.</p>` : ""}
    <p class="prog" style="margin-top:10px">Las actualizaciones llegan cifradas y firmadas. Syncro comprueba la firma antes de instalar.</p></div>
  <div class="card"><h2>${ic("bolt")}Seguridad</h2><p class="muted">Cifrado TLS de extremo a extremo con certificados propios. Solo los equipos vinculados (huella fijada) pueden conectarse.</p>
    <p class="prog mono" style="word-break:break-all">Huella: ${esc((S.me.fp || "").match(/.{1,4}/g)?.join(" ") || "")}</p></div></div>`;
}
window.setOpt = (k, v) => send({ a: "settings", s: { ...S.settings, [k]: v, theme } });

// ===== Personalizar (editor tipo Canva) =====
function vStyle() {
  const v = themeVals();
  return `<h1>Personalizar</h1><p class="sub">Elige un tema, ajusta cada color y organiza tus widgets. Los cambios se ven al instante.</p>
  <div class="grid"><div class="card w3"><h2>Temas</h2>
    <div class="row" style="margin-bottom:12px"><button class="btn ${theme.preset === "auto" ? "pri" : ""}" onclick="setPreset('auto')">Automático (según Windows)</button><span class="prog">Cambia entre Aurora y Grafito con el modo oscuro del sistema.</span></div>
    <div class="theme-grid">${Object.entries(PRESETS).map(([k, p]) => `<div class="theme ${theme.preset === k ? "on" : ""}" onclick="setPreset('${k}')">
    <div class="pv" style="background:${p.bg};border:1px solid ${p.line}"><i style="background:${p.surface};width:80%"></i><i style="background:${p.accent};width:50%"></i><i style="background:${p.accent2};width:65%"></i></div>
    <div style="padding:6px 4px">${p.name}</div></div>`).join("")}</div></div>
  <div class="card w2"><div class="row between"><h2>${ic("brush")}Colores</h2><button class="btn sm ghost" onclick="resetColors()">Restablecer</button></div>
    ${COLOR_KEYS.map(([k, l]) => `<div class="edit-row"><span>${l}</span><div class="row"><input type="color" value="${v[k]}" oninput="setColor('${k}',this.value)"><span class="mono prog">${v[k]}</span></div></div>`).join("")}</div>
  <div class="card"><h2>Forma y letra</h2>
    <div class="edit-row"><span>Esquinas</span><input type="range" min="0" max="28" step="1" value="${v.radius}" oninput="setT('radius',+this.value)"></div>
    <div class="edit-row"><span>Tipografía</span><select onchange="setT('font',this.value)">${[["sans", "Moderna"], ["rounded", "Redondeada"], ["serif", "Clásica"], ["mono", "Monoespaciada"]].map(([k, l]) => `<option value="${k}" ${v.font === k ? "selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="edit-row"><span>Fondo</span><select onchange="setT('bgStyle',this.value)">${[["solid", "Liso"], ["glow", "Aurora"], ["grid", "Cuadrícula"], ["dots", "Puntos"]].map(([k, l]) => `<option value="${k}" ${v.bgStyle === k ? "selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="edit-row"><span>Densidad</span><select onchange="setT('density',this.value)"><option value="comfy" ${theme.density !== "compact" ? "selected" : ""}>Cómoda</option><option value="compact" ${theme.density === "compact" ? "selected" : ""}>Compacta</option></select></div></div>
  <div class="card w3"><h2>Widgets del panel</h2><p class="prog">Arrastra para ordenar · elige tamaño · activa u oculta.</p><div class="wlist" id="wlist">
    ${theme.widgets.map(w => `<div class="w" draggable="true" data-w="${w.id}">${ic("grip", 16)}<span style="flex:1">${WIDGETS[w.id]}</span>
      <select onchange="setW('${w.id}','size',+this.value)" style="width:auto">${[1, 2, 3].map(n => `<option value="${n}" ${w.size === n ? "selected" : ""}>${["Pequeño", "Mediano", "Ancho"][n - 1]}</option>`).join("")}</select>
      <label class="switch"><input type="checkbox" ${w.on ? "checked" : ""} onchange="setW('${w.id}','on',this.checked)"><span></span></label></div>`).join("")}</div></div></div>`;
}
window.setPreset = k => { theme.preset = k; theme.colors = {}; theme.radius = null; theme.font = null; theme.bgStyle = null; saveTheme(); render(); };
window.setColor = (k, v) => { theme.colors[k] = v; saveTheme(); };
window.resetColors = () => { theme.colors = {}; saveTheme(); render(); };
window.setT = (k, v) => { theme[k] = v; saveTheme(); };
window.setW = (id, k, v) => { theme.widgets.find(w => w.id === id)[k] = v; saveTheme(); };

function dragSort(container, sel, onDone) {
  if (!container) return;
  let dragEl = null;
  container.querySelectorAll(sel).forEach(el => {
    el.addEventListener("dragstart", e => { if (!el.draggable || el.getAttribute("draggable") === "false") return; dragEl = el; el.classList.add("drag"); e.dataTransfer.setData("text/x-syncro-w", el.dataset.w); });
    el.addEventListener("dragend", () => { el.classList.remove("drag"); dragEl = null; onDone([...container.querySelectorAll(sel)].map(x => x.dataset.w)); });
    el.addEventListener("dragover", e => {
      if (!dragEl || dragEl === el) return; e.preventDefault(); e.stopPropagation();
      const r = el.getBoundingClientRect(), after = (e.clientY - r.top) > r.height / 2 || (e.clientX - r.left) > r.width / 2 && Math.abs(e.clientY - r.top - r.height / 2) < r.height / 3;
      container.insertBefore(dragEl, after ? el.nextSibling : el);
    });
  });
}
function reorder(ids) { theme.widgets.sort((a, b) => { const ia = ids.indexOf(a.id), ib = ids.indexOf(b.id); return (ia < 0 ? 99 : ia) - (ib < 0 ? 99 : ib); }); saveTheme(); }

// ===== Control remoto =====
function vRemote() {
  const ds = online();
  return `<h1>Control remoto</h1><p class="sub">Ve y controla la pantalla de tu teléfono o tablet desde el PC.</p>
  <div class="grid">${ds.filter(d => d.caps && d.caps.screen).map(d => `<div class="card">${devRow(d)}<button class="btn pri" style="margin-top:10px" onclick="startViewer('${d.id}')">${ic("eye", 16)}Ver y controlar</button></div>`).join("") || `<div class="empty">Conecta un equipo Android con Syncro abierto.</div>`}</div>`;
}
window.startViewer = id => {
  view = "remote"; viewer = { id, w: 0, h: 0, frames: 0 }; window.resetVideo && resetVideo();
  renderNav();
  const d = S.devices.find(x => x.id === id) || {};
  $("#main").innerHTML = `<div class="row between"><h1>${esc(d.name || "")}</h1><button class="btn" onclick="go('remote')">${ic("x", 16)}Cerrar</button></div>
  <p class="sub" id="vSide">Conectando… en Android acepta “Iniciar grabación/transmisión”.</p>
  <div class="tools"><button class="btn sm" onclick="gAct('back')">Atrás</button><button class="btn sm" onclick="gAct('home')">Inicio</button><button class="btn sm" onclick="gAct('recents')">Recientes</button>
    <button class="btn sm" onclick="gAct('notifications')">Notificaciones</button><button class="btn sm" onclick="gAct('lock')">Bloquear</button><button class="btn sm" onclick="cmd(viewer.id,'ring')">Hacer sonar</button>
    <span class="prog" style="margin-left:auto">Clic = tocar · arrastrar = deslizar · rueda = desplazar · escribe con el teclado</span></div>
  <div id="ctlBanner"></div>
  <div class="viewer" id="viewer" tabindex="0"><canvas id="cv" width="10" height="10"></canvas></div>`;
  send({ a: "view", id, on: true, maxW: 1080, codec: window.VideoDecoder ? "h264" : "jpeg" });
  bindViewer();
  showCtlErr(id);
};
function renderRemoteSide() { const el = $("#vSide"); if (el && viewer) el.textContent = viewer.frames ? `${viewer.w}×${viewer.h}` : "Conectando… en Android acepta “Iniciar transmisión”."; }
function stopViewer() { if (viewer) send({ a: "view", id: viewer.id, on: false }); viewer = null; }
window.gAct = a => viewer && send({ a: "in", id: viewer.id, k: "global", act: a });
let drawing = false;
function onFrame(buf) {
  if (new Uint8Array(buf, 0, 1)[0] === 0xFF) return onBin(new Uint8Array(buf));
  const u = new Uint8Array(buf), n = u[0], peer = new TextDecoder().decode(u.slice(1, 1 + n));
  if (!viewer || viewer.id !== peer || drawing) return;
  drawing = true;
  createImageBitmap(new Blob([u.slice(1 + n)], { type: "image/jpeg" })).then(bm => {
    const cv = $("#cv"); if (cv) { if (cv.width !== bm.width || cv.height !== bm.height) { cv.width = bm.width; cv.height = bm.height; } cv.getContext("2d").drawImage(bm, 0, 0); }
    if (!viewer.frames) { viewer.frames = 1; renderRemoteSide(); } viewer.frames++;
    bm.close(); drawing = false;
  }).catch(() => drawing = false);
}
function bindViewer() {
  const cv = $("#cv"), box = $("#viewer"); let down = null, wheelAcc = 0, wheelT = null, wheelPos = null;
  const pos = e => { const r = cv.getBoundingClientRect(); return { x: Math.min(1, Math.max(0, (e.clientX - r.left) / r.width)), y: Math.min(1, Math.max(0, (e.clientY - r.top) / r.height)) }; };
  const dot = (e) => { const r = box.getBoundingClientRect(); const d = document.createElement("div"); d.className = "tapdot"; d.style.left = (e.clientX - r.left) + "px"; d.style.top = (e.clientY - r.top) + "px"; box.append(d); setTimeout(() => d.remove(), 500); };
  cv.addEventListener("mousedown", e => {
    box.focus(); const p = pos(e); down = { ...p, t: Date.now(), b: e.button, pts: [[p.x, p.y]], last: Date.now(), drag: false, moved: false };
    // Mantener pulsado sin mover ≥ 450 ms activa el arrastre en vivo (mover iconos, seleccionar texto, dibujar).
    const d0 = down; if (e.button === 0) d0.timer = setTimeout(() => { if (down === d0 && !d0.moved && viewer) { d0.drag = true; box.classList.add("dragging"); send({ a: "in", id: viewer.id, k: "dstart", x: d0.x, y: d0.y }); } }, 450);
    dot(e); e.preventDefault();
  });
  window.addEventListener("mousemove", e => {
    if (!down) return; const now = Date.now(); if (now - down.last < (down.drag ? 30 : 16)) return; down.last = now;
    const p = pos(e);
    if (!down.moved && Math.hypot(p.x - down.x, p.y - down.y) > 0.01) { down.moved = true; clearTimeout(down.timer); }
    if (down.drag) { send({ a: "in", id: viewer.id, k: "dmove", x: +p.x.toFixed(4), y: +p.y.toFixed(4) }); return; }
    down.pts.push([+p.x.toFixed(4), +p.y.toFixed(4)]);
  });
  window.addEventListener("mouseup", e => {
    if (!down || !viewer) return; clearTimeout(down.timer);
    if (down.drag) { const p = pos(e); send({ a: "in", id: viewer.id, k: "dend", x: +p.x.toFixed(4), y: +p.y.toFixed(4) }); box.classList.remove("dragging"); down = null; return; }
    const p = pos(e), dt = Date.now() - down.t, moved = Math.hypot(p.x - down.x, p.y - down.y) > 0.01;
    if (down.b === 2) send({ a: "in", id: viewer.id, k: "global", act: "back" });
    else if (down.b === 1) send({ a: "in", id: viewer.id, k: "global", act: "home" });
    else if (!moved) send({ a: "in", id: viewer.id, k: dt > 500 ? "longpress" : "click", x: down.x, y: down.y });
    else { down.pts.push([p.x, p.y]); send({ a: "in", id: viewer.id, k: "swipe", pts: down.pts.slice(-120), ms: Math.max(80, Math.min(dt, 3000)) }); }
    down = null;
  });
  cv.addEventListener("contextmenu", e => e.preventDefault());
  // Rueda: se acumulan los “clics” y se envía un solo desplazamiento suave.
  cv.addEventListener("wheel", e => {
    e.preventDefault(); wheelAcc += Math.sign(e.deltaY); wheelPos = pos(e);
    if (wheelT) return;
    wheelT = setTimeout(() => { if (viewer && wheelAcc) send({ a: "in", id: viewer.id, k: "wheel", x: wheelPos.x, y: wheelPos.y, dy: Math.max(-4, Math.min(4, wheelAcc)) }); wheelAcc = 0; wheelT = null; }, 120);
  }, { passive: false });
  box.addEventListener("keydown", e => {
    if (!viewer) return; e.preventDefault();
    const special = ["Enter", "Backspace", "Tab", "Escape", "ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown", "Delete", "Home", "End"];
    if (special.includes(e.key)) send({ a: "in", id: viewer.id, k: "key", code: e.key, down: true, ctrl: e.ctrlKey });
    else if (e.ctrlKey && e.key.length === 1) send({ a: "in", id: viewer.id, k: "key", code: e.key.toLowerCase(), down: true, ctrl: true });
    else if (e.key.length === 1) send({ a: "in", id: viewer.id, k: "text", s: e.key });
  });
  box.addEventListener("paste", e => { const t = e.clipboardData.getData("text"); if (t && viewer) send({ a: "in", id: viewer.id, k: "text", s: t }); });
}

// ===== Arrastrar y soltar archivos =====
async function entriesToFiles(items) {
  const out = [];
  async function walk(entry, path) {
    if (entry.isFile) { const f = await new Promise((res, rej) => entry.file(res, rej)); out.push({ f, rel: path + f.name }); }
    else if (entry.isDirectory) {
      const r = entry.createReader(); let batch;
      do { batch = await new Promise((res, rej) => r.readEntries(res, rej)); for (const e of batch) await walk(e, path + entry.name + "/"); } while (batch.length);
    }
  }
  const entries = [...items].map(i => i.webkitGetAsEntry && i.webkitGetAsEntry()).filter(Boolean);
  for (const e of entries) await walk(e, "");
  return out;
}
async function uploadAll(devId, list, open = false) {
  if (!devId) return toast("Elige un equipo conectado");
  for (const { f, rel } of list) {
    const q = new URLSearchParams({ dev: devId, name: f.name, rel: rel.includes("/") ? rel : "", size: f.size, open: open ? "1" : "0" });
    try { const r = await fetch("/api/upload?" + q, { method: "POST", body: f }); if (!r.ok) toast("Error: " + await r.text()); }
    catch (e) { toast("Error al enviar " + f.name); }
  }
}
window.pickFilesFor = (id, open = false) => {
  const inp = document.createElement("input"); inp.type = "file"; inp.multiple = !open;
  inp.onchange = () => uploadAll(id || ($("#cdDev") && $("#cdDev").value), [...inp.files].map(f => ({ f, rel: f.name })), open);
  inp.click();
};
function pickTarget(paths) {
  const ds = online();
  modal(`<h2>Enviar ${paths.length} elemento(s)</h2><p class="muted">${paths.map(p => esc(p.split(/[\\/]/).pop())).join(", ")}</p>
    <div class="drop-targets">${ds.map(d => `<button class="btn" onclick='sendPaths("${d.id}",${JSON.stringify(paths).replace(/'/g, "&#39;")})'>${ic(devIcon(d))}${esc(d.name)}</button>`).join("") || `<div class="empty">No hay equipos conectados.</div>`}</div>
    <div class="row" style="justify-content:flex-end;margin-top:14px"><button class="btn" onclick="closeModal()">Cancelar</button></div>`);
}
window.sendPaths = (id, paths) => { send({ a: "send_paths", id, paths }); closeModal(); toast("Enviando…"); };

let dragDepth = 0;
function isFileDrag(e) { return [...(e.dataTransfer?.types || [])].includes("Files"); }
window.addEventListener("dragenter", e => {
  if (!isFileDrag(e)) return; dragDepth++;
  if ($("#qsDrop") && $("#qsDrop").contains(e.target)) return;
  const ds = online();
  $("#dropTargets").innerHTML = ds.map(d => `<div class="drop-target" data-dev="${d.id}">${ic(devIcon(d), 28)}<div>${esc(d.name)}</div></div>`).join("") || `<div class="empty">No hay equipos conectados.</div>`;
  $("#dropOverlay").classList.remove("hidden");
});
window.addEventListener("dragleave", e => { if (!isFileDrag(e)) return; dragDepth = Math.max(0, dragDepth - 1); if (!dragDepth) $("#dropOverlay").classList.add("hidden"); });
window.addEventListener("dragover", e => {
  if (!isFileDrag(e)) return; e.preventDefault();
  document.querySelectorAll(".drop-target").forEach(t => t.classList.toggle("over", t.contains(e.target)));
});
window.addEventListener("drop", async e => {
  if (!isFileDrag(e)) return; e.preventDefault(); dragDepth = 0;
  const t = e.target.closest && e.target.closest(".drop-target"), qs = $("#qsDrop") && $("#qsDrop").contains(e.target);
  $("#dropOverlay").classList.add("hidden");
  const dev = t ? t.dataset.dev : qs ? $("#qsDev").value : null;
  if (!dev) return;
  const list = await entriesToFiles(e.dataTransfer.items);
  toast(`Enviando ${list.length} archivo(s)…`);
  uploadAll(dev, list);
});

function after() {
  const qd = $("#qsDrop");
  if (qd) {
    qd.onclick = () => $("#qsFile").click();
    $("#qsFile").onchange = () => uploadAll($("#qsDev").value, [...$("#qsFile").files].map(f => ({ f, rel: f.name })));
    qd.ondragover = e => { e.preventDefault(); qd.classList.add("over"); };
    qd.ondragleave = () => qd.classList.remove("over");
  }
  if (editMode) dragSort($("#dash"), ".card", reorder);
  dragSort($("#wlist"), ".w", ids => { reorder(ids); });
}

applyTheme();
connect();

// ===== Funciones del teléfono/tablet =====
const PH = {
  "Energía": [["lock", "Bloquear", "lock"], ["power", "Menú de apagado", "power"], ["ring", "Hacer sonar", "ring"], ["ring_stop", "Dejar de sonar", "x"]],
  "Sonido": [["vol_down", "Vol −", "vold"], ["mute", "Silencio", "mute"], ["vol_up", "Vol +", "volu"], ["ringer", "Vibrar / sonar", "vib"], ["dnd", "No molestar", "moon"], ["volume_panel", "Panel de volumen", "gear"]],
  "Multimedia": [["prev", "Anterior", "left"], ["play", "Reproducir / pausa", "play"], ["next", "Siguiente", "right"]],
  "Sistema": [["torch", "Linterna", "flash"], ["screenshot", "Captura", "screen"], ["notifications", "Notificaciones", "bell"], ["quick", "Ajustes rápidos", "gear"],
    ["home", "Inicio", "home"], ["back", "Atrás", "left"], ["recents", "Recientes", "devices"], ["split", "Pantalla dividida", "resize"],
    ["wifi", "Wi‑Fi", "wifi"], ["bluetooth", "Bluetooth", "bt"], ["camera", "Cámara", "cam"], ["settings", "Ajustes", "gear"],
    ["brightness_down", "Brillo −", "sun"], ["brightness_up", "Brillo +", "sun"]],
};
I.volu = '<path d="M11 5L6 9H2v6h4l5 4z"/><path d="M15.5 8.5a5 5 0 0 1 0 7M19 5a10 10 0 0 1 0 14"/>';
I.vold = '<path d="M11 5L6 9H2v6h4l5 4z"/><path d="M15.5 8.5a5 5 0 0 1 0 7"/>';
I.mute = '<path d="M11 5L6 9H2v6h4l5 4z"/><path d="M22 9l-6 6M16 9l6 6"/>';
I.sun = '<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>';
I.flash = '<path d="M7 2h10v5l-3 4v11h-4V11L7 7z"/><path d="M12 14v2"/>';
I.wifi = '<path d="M5 12.5a10 10 0 0 1 14 0M8.5 16a5 5 0 0 1 7 0M2 9a15 15 0 0 1 20 0"/><circle cx="12" cy="19.5" r="1"/>';
I.bt = '<path d="M7 7l10 10-5 5V2l5 5L7 17"/>';
I.cam = '<path d="M3 7h4l2-3h6l2 3h4v13H3z"/><circle cx="12" cy="13" r="4"/>';
I.moon = '<path d="M21 12.8A9 9 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8z"/>';
I.vib = '<rect x="7" y="3" width="10" height="18" rx="2"/><path d="M3 8v8M21 8v8"/>';
I.power = '<path d="M12 2v10"/><path d="M18.4 6.6a9 9 0 1 1-12.8 0"/>';
I.left = '<path d="M15 18l-6-6 6-6"/>'; I.right = '<path d="M9 18l6-6-6-6"/>'; I.play = '<path d="M7 4v16l13-8z"/>'; I.pause = '<path d="M7 4h4v16H7zM13 4h4v16h-4z"/>';
// Estado legible de una función según el último estado recibido: [texto, activa] o null.
function cmdState(d, c) {
  const x = d && d.online !== false && d.status && d.status.sx;
  if (!x) return null;
  const has = k => x[k] !== undefined && x[k] !== null, oo = (k, y, n) => has(k) ? [x[k] ? y : n, !!x[k]] : null;
  switch (c) {
    case "torch": return oo("torch", "Encendida", "Apagada");
    case "mute": return oo("muted", "Silenciado", "Con sonido");
    case "vol_up": case "vol_down": return has("vol") ? [x.vol + " %", false] : null;
    case "ringer": return has("ring") ? [["Silencio", "Vibración", "Sonido"][x.ring] || "", x.ring !== 2] : null;
    case "dnd": return oo("dnd", "Activado", "Desactivado");
    case "wifi": return oo("wifi", "Encendido", "Apagado");
    case "bluetooth": return oo("bt", "Encendido", "Apagado");
    case "brightness_up": case "brightness_down": return has("bri") ? [x.bri + " %", false] : null;
    case "play": case "pause": case "play_only": return oo("play", "Reproduciendo", "En pausa");
    case "lock": return oo("locked", "Bloqueado", "Desbloqueado");
  }
  return null;
}
const stTag = (d, c) => { const s = cmdState(d, c); return s ? `<small class="${s[1] ? "on" : ""}">${esc(s[0])}</small>` : ""; };
function statePills(d) {
  const x = d && d.status && d.status.sx;
  if (!x) return "";
  const has = k => x[k] !== undefined && x[k] !== null, p = [];
  if (has("torch")) p.push([x.torch ? "Linterna encendida" : "Linterna apagada", x.torch]);
  if (has("muted") && x.muted) p.push(["Sonido silenciado", true]); else if (has("vol")) p.push(["Volumen " + x.vol + " %", false]);
  if (has("ring")) p.push([["Modo silencio", "Modo vibración", "Timbre activado"][x.ring] || "", x.ring !== 2]);
  if (has("bri")) p.push(["Brillo " + x.bri + " %", false]);
  if (has("dnd")) p.push([x.dnd ? "No molestar activado" : "No molestar apagado", x.dnd]);
  if (has("wifi")) p.push([x.wifi ? "Wi‑Fi encendido" : "Wi‑Fi apagado", x.wifi]);
  if (has("bt")) p.push([x.bt ? "Bluetooth encendido" : "Bluetooth apagado", x.bt]);
  if (has("screen")) p.push([x.screen ? "Pantalla encendida" : "Pantalla apagada", x.screen]);
  if (has("locked")) p.push([x.locked ? "Bloqueado" : "Desbloqueado", !x.locked]);
  if (has("play")) p.push([x.play ? "Reproduciendo" : "Sin reproducir", x.play]);
  return p.length ? `<div class="card" style="margin-bottom:var(--gap)"><h2>${ic("devices")}Estado de ${esc(d.name)}</h2><div class="row wrap" style="gap:6px">${p.map(([t, on]) => `<span class="spill"><i class="${on ? "on" : ""}"></i>${esc(t)}</span>`).join("")}</div></div>` : "";
}
function vFn() {
  const ds = online().filter(d => d.platform === "android");
  if (!ds.length) return `<h1>Funciones</h1><p class="sub">Controla tu teléfono o tablet desde aquí.</p><div class="card"><div class="empty">Conecta un equipo Android con Syncro abierto.</div></div>`;
  if (!ds.some(d => d.id === fnId)) fnId = ds[0].id;
  const d = ds.find(x => x.id === fnId), m = d.media;
  if (!remoteApps[fnId]) { remoteApps[fnId] = null; send({ a: "apps_req", id: fnId }); }
  const apps = remoteApps[fnId];
  const q = appQ.trim().toLowerCase();
  const fav = ["spotify", "youtube", "whatsapp", "chrome", "netflix", "instagram", "telegram", "maps", "cámara", "galería"];
  let list = apps || [];
  list = q ? list.filter(a => a.name.toLowerCase().includes(q)) : [...list.filter(a => fav.some(f => a.name.toLowerCase().includes(f))), ...list.filter(a => !fav.some(f => a.name.toLowerCase().includes(f)))].slice(0, 24);
  return `<div class="row between"><div><h1>Funciones</h1><p class="sub">Todo lo que puedes hacer en ${esc(d.name)} sin tocarlo.</p></div>
    <div class="row">${ds.length > 1 ? `<select onchange="fnId=this.value;render()" style="width:auto">${ds.map(x => `<option value="${x.id}" ${x.id === fnId ? "selected" : ""}>${esc(x.name)}</option>`).join("")}</select>` : ""}
    <button class="btn" onclick="startViewer('${d.id}')">${ic("screen", 16)}Ver pantalla</button></div></div>
  <div id="ctlBanner">${ctlBannerHtml(d.id)}</div>
  ${statePills(d)}<div class="grid">
    ${m && (m.title || m.playing) ? `<div class="card w2 np"><div class="np-art">${m.art ? `<img src="data:image/jpeg;base64,${m.art}" alt="">` : ic("bell", 28)}</div>
      <div style="flex:1;min-width:0"><div class="prog" style="color:var(--accent)">${m.playing ? "Reproduciendo en " : "En pausa · "}${esc(m.app)}</div>
      <div class="np-title">${esc(m.title || "Sin título")}</div><div class="muted">${esc(m.artist || "")}</div>
      <div class="row" style="margin-top:12px;gap:10px"><button class="btn" onclick="cmd('${d.id}','prev')">${ic("left", 18)}</button>
      <button class="btn pri np-play" onclick="cmd('${d.id}','play')">${ic(m.playing ? "pause" : "play", 20)}</button>
      <button class="btn" onclick="cmd('${d.id}','next')">${ic("right", 18)}</button>
      <button class="btn" onclick="cmd('${d.id}','vol_down')">Vol −</button><button class="btn" onclick="cmd('${d.id}','vol_up')">Vol +</button></div></div></div>` : ""}
    ${Object.entries(PH).map(([title, acts]) => `<div class="card ${title === "Sistema" ? "w2" : ""}"><h2>${title}</h2><div class="acts">${acts.map(([c, l, i]) =>
      `<button class="act" onclick="cmd('${d.id}','${c}')">${ic(i, 20)}<span>${l}</span>${stTag(d, c)}</button>`).join("")}</div></div>`).join("")}
    <div class="card w3"><div class="row between"><h2>${ic("devices")}Abrir aplicaciones</h2><button class="btn sm ghost" onclick="remoteApps[fnId]=undefined;render()">${ic("refresh", 14)}</button></div>
      <input type="text" id="appQ" placeholder="Buscar: Spotify, YouTube, WhatsApp…" value="${esc(appQ)}" oninput="appQ=this.value;renderApps()">
      <div class="apps" id="appsBox">${apps == null ? `<div class="empty">Cargando apps…</div>` : appsHtml(list, d.id)}</div></div>
  </div>`;
}
function appsHtml(list, id) {
  return list.map(a => `<button class="app" title="${esc(a.name)}" onclick='openApp(${JSON.stringify(id)},${JSON.stringify(a.id)})'>${a.icon ? `<img src="data:image/png;base64,${a.icon}" alt="">` : `<span class="app-ph">${esc(a.name[0] || "?")}</span>`}<span>${esc(a.name)}</span></button>`).join("") || `<div class="empty">Sin resultados.</div>`;
}
window.renderApps = () => {
  const apps = remoteApps[fnId] || [], q = appQ.trim().toLowerCase();
  const b = $("#appsBox"); if (b) b.innerHTML = appsHtml(q ? apps.filter(a => a.name.toLowerCase().includes(q)) : apps.slice(0, 24), fnId);
};
window.openApp = (id, pkg) => { send({ a: "cmd", id, c: "open_app", arg: pkg }); toast("Abriendo en el teléfono…"); };

// ===== Diagnóstico del control =====
function ctlMsg(d, reason) {
  return {
    accesibilidad: [`${esc(d.name)} no puede recibir toques ni comandos: falta activar “Accesibilidad de Syncro” en el teléfono.`, "Abrir ajustes en el teléfono", "open_access"],
    permiso: [`${esc(d.name)} tiene desactivado “Permitir control remoto” en Ajustes de Syncro.`],
    fondo: [`Si no se abrió en ${esc(d.name)}, Android lo bloqueó: permite a Syncro “Mostrar sobre otras apps” (en Xiaomi también “ventanas emergentes en segundo plano”).`, "Permitir en el teléfono", "fix_overlay"],
    brillo: [`Para cambiar el brillo, ${esc(d.name)} necesita el permiso “Modificar ajustes del sistema”.`, "Permitir en el teléfono", "fix_brightness"],
    notificaciones: [`${esc(d.name)} necesita “Acceso a notificaciones” para esa función.`, "Permitir en el teléfono", "fix_notif"],
    fotos_off: [`${esc(d.name)} tiene desactivado “Permitir fotos remotas”: actívalo en Ajustes → Privacidad de Syncro en el teléfono.`],
    linterna: [`La linterna de ${esc(d.name)} no está disponible (¿cámara en uso?).`],
  }[reason] || [`${esc(d.name)} no pudo ejecutar la acción (${esc(reason)}).`];
}
function ctlBannerHtml(id) {
  const d = S.devices.find(x => x.id === id); if (!d || !d.online) return "";
  const reason = ctlErr[id] || (d.platform === "android" && d.caps && d.caps.control === false ? "accesibilidad" : null);
  if (!reason) return "";
  const [msg, label, c] = ctlMsg(d, reason);
  return `<div class="warn">${ic("bolt", 18)}<span style="flex:1">${msg}</span>${label ? `<button class="btn sm pri" onclick="cmd('${id}','${c}');delete ctlErr['${id}'];showCtlErr('${id}')">${label}</button>` : ""}<button class="btn sm ghost" onclick="delete ctlErr['${id}'];showCtlErr('${id}')">${ic("x", 12)}</button></div>`;
}
function onCmdRes(m) {
  const d = S.devices.find(x => x.id === m.peer) || { name: "El equipo" };
  if (!m.reason) { toast("✓ Hecho en " + d.name); return; }
  ctlErr[m.peer] = m.reason.replace("aviso:", "");
  showCtlErr(m.peer);
  if (!$("#ctlBanner")) { const [msg] = ctlMsg(d, ctlErr[m.peer]); toast(msg.replace(/<[^>]+>/g, "")); }
}
window.showCtlErr = id => { const b = $("#ctlBanner"); if (b) b.innerHTML = ctlBannerHtml(id); };

// ===== Comandos: 30 botones básicos para el teléfono o tablet =====
const PHONE_CMDS = [
  ["Bloquear", "lock", "lock"], ["Menú apagado", "power", "power"], ["Hacer sonar", "ring", "ring"], ["Dejar de sonar", "ring_stop", "x"], ["Linterna", "torch", "flash"], ["Captura", "screenshot", "screen"],
  ["Vol −", "vol_down", "vold"], ["Silencio", "mute", "mute"], ["Vol +", "vol_up", "volu"], ["Anterior", "prev", "left"], ["Play / pausa", "play", "play"], ["Siguiente", "next", "right"],
  ["Vibrar / sonar", "ringer", "vib"], ["No molestar", "dnd", "moon"], ["Panel volumen", "volume_panel", "gear"], ["Inicio", "home", "home"], ["Atrás", "back", "left"], ["Recientes", "recents", "devices"],
  ["Notificaciones", "notifications", "bell"], ["Ajustes rápidos", "quick", "gear"], ["Pantalla dividida", "split", "resize"], ["Wi‑Fi", "wifi", "wifi"], ["Bluetooth", "bluetooth", "bt"], ["Cámara", "camera", "cam"],
  ["Spotify", "open_app_name", "play", "Spotify"], ["YouTube", "open_app_name", "screen", "YouTube"], ["WhatsApp", "open_app_name", "bell", "WhatsApp"], ["Brillo −", "brightness_down", "sun"], ["Brillo +", "brightness_up", "sun"], ["Ajustes", "settings", "gear"],
];
function vCmds() {
  const ds = online().filter(d => d.platform === "android");
  if (!ds.length) return `<h1>Comandos</h1><p class="sub">Botones rápidos para tu teléfono o tablet.</p><div class="card"><div class="empty">Conecta un equipo Android con Syncro abierto.</div></div>`;
  if (!ds.some(d => d.id === cmdId)) cmdId = ds[0].id;
  const d = ds.find(x => x.id === cmdId);
  return `<div class="row between"><div><h1>Comandos</h1><p class="sub">Un clic y se ejecuta en ${esc(d.name)}.</p></div>
    ${ds.length > 1 ? `<select onchange="cmdId=this.value;render()" style="width:auto">${ds.map(x => `<option value="${x.id}" ${x.id === cmdId ? "selected" : ""}>${esc(x.name)}</option>`).join("")}</select>` : ""}</div>
    <div id="ctlBanner">${ctlBannerHtml(d.id)}</div>
    ${statePills(d)}<div class="cmds">${PHONE_CMDS.map(([l, c, i, arg]) => `<button class="act" onclick='sendCmdArg(${JSON.stringify(d.id)},"${c}",${JSON.stringify(arg || "")})'>${ic(i, 22)}<span>${l}</span>${stTag(d, c)}</button>`).join("")}</div>
    <div class="row" style="margin-top:16px"><button class="btn" onclick="fnId='${d.id}';go('fn')">${ic("zap", 16)}Más funciones</button><button class="btn" onclick="startViewer('${d.id}')">${ic("screen", 16)}Ver pantalla</button></div>`;
}
window.sendCmdArg = (id, c, arg) => { send({ a: "cmd", id, c, arg }); toast("Enviado"); };
