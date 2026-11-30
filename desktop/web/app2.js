"use strict";
// ===== Syncro 2.0 — vistas nuevas (se cargan después de app.js) =====
const V2 = (window.V2 = {});
Object.assign(I, {
  folder: '<path d="M3 6a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
  image: '<rect x="3" y="4" width="18" height="16" rx="2"/><circle cx="9" cy="10" r="2"/><path d="M21 16l-5-5-9 9"/>',
  heart: '<path d="M20.8 5.6a5 5 0 0 0-7.1 0L12 7.3l-1.7-1.7a5 5 0 0 0-7.1 7.1L12 21.5l8.8-8.8a5 5 0 0 0 0-7.1z"/>',
  list: '<path d="M8 6h13M8 12h13M8 18h13M3 6h.01M3 12h.01M3 18h.01"/>',
  search: '<circle cx="11" cy="11" r="7"/><path d="M21 21l-4.3-4.3"/>',
  alert: '<path d="M12 3l10 18H2z"/><path d="M12 10v5M12 18h.01"/>',
  trash: '<path d="M4 7h16M9 7V4h6v3M6 7l1 14h10l1-14"/>',
  edit: '<path d="M12 20h9"/><path d="M16.5 3.5a2.1 2.1 0 0 1 3 3L7 19l-4 1 1-4z"/>',
  chip: '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
  play2: '<path d="M7 4v16l13-8z"/>',
  book: '<path d="M4 4h10a4 4 0 0 1 4 4v12H8a4 4 0 0 1-4-4z"/><path d="M18 8h2v12"/>',
  clock: '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>',
  wrench: '<path d="M14.7 6.3a4 4 0 0 0-5 5L3 18l3 3 6.7-6.7a4 4 0 0 0 5-5l-2.4 2.4-2.6-.6-.6-2.6z"/>',
});
VIEWS.splice(VIEWS.findIndex(v => v[0] === "pair"), 0,
  ["fs", "Explorador", "folder"], ["gallery", "Galería", "image"], ["health", "Salud del PC", "chip"], ["routines", "Rutinas", "bolt"],
  ["later", "Leer después", "book"], ["cam", "Cámara", "cam"], ["security", "Seguridad", "shield"], ["activity", "Actividad", "shield"], ["diag", "Diagnóstico", "wrench"], ["tv", "Televisor", "screen"], ["sync", "Carpeta sincronizada", "folder"]);

const COLORS = ["#22D3EE", "#A78BFA", "#F472B6", "#FBBF24", "#34D399", "#F87171", "#60A5FA", "#FB923C"];
const ICONS = ["💻", "📱", "📟", "🖥️", "🎮", "🏠", "💼", "🎧"];
window.devStyleOf = id => {
  const v = (S.settings.devStyle || {})[id]; if (!v) return null;
  const [c, i] = v.split("|"); return { color: c || COLORS[0], icon: i || "" };
};
window.devStyleEdit = id => {
  const cur = devStyleOf(id) || { color: COLORS[0], icon: "" };
  modal(`<h2>Estilo del equipo</h2><p class="muted">Color e ícono para reconocerlo de un vistazo.</p>
    <div class="row wrap" id="stCol">${COLORS.map(c => `<button class="btn" data-c="${c}" style="background:${c};width:34px;height:34px;padding:0;${c === cur.color ? "outline:3px solid var(--text)" : ""}"></button>`).join("")}</div>
    <div class="row wrap" id="stIco" style="margin-top:12px">${ICONS.map(c => `<button class="btn" data-i="${c}" style="font-size:20px;${c === cur.icon ? "border-color:var(--accent)" : ""}">${c}</button>`).join("")}<button class="btn" data-i="">Ninguno</button></div>
    <div class="row" style="justify-content:flex-end;margin-top:16px"><button class="btn" onclick="closeModal()">Cancelar</button><button class="btn pri" id="stOk">Guardar</button></div>`);
  let c = cur.color, i = cur.icon;
  $("#stCol").onclick = e => { const b = e.target.closest("[data-c]"); if (b) { c = b.dataset.c; [...$("#stCol").children].forEach(x => x.style.outline = x === b ? "3px solid var(--text)" : ""); } };
  $("#stIco").onclick = e => { const b = e.target.closest("[data-i]"); if (b) { i = b.dataset.i; [...$("#stIco").children].forEach(x => x.style.borderColor = x === b ? "var(--accent)" : ""); } };
  $("#stOk").onclick = () => { setOpt("devStyle", { ...(S.settings.devStyle || {}), [id]: c + "|" + i }); closeModal(); };
};

// ===== RPC =====
const rpcWait = {};
window.rpc = (peer, op, args = {}) => new Promise((res, rej) => {
  const rid = Math.random().toString(36).slice(2);
  rpcWait[rid] = { res, rej, t: setTimeout(() => { delete rpcWait[rid]; rej(new Error("Sin respuesta del equipo")); }, 25000) };
  send({ a: "rpc", id: peer, rid, op, args });
});
window.onRpcRes = m => {
  const w = rpcWait[m.id]; if (!w) return; clearTimeout(w.t); delete rpcWait[m.id];
  if (m.ok) w.res(m.d); else w.rej(new Error(m.err === "permiso" ? "Ese equipo no te da permiso para eso." : m.err === "rechazado" ? "El usuario rechazó la acción." : m.err || "Error"));
};
const rpcDevs = () => online().filter(d => d.caps && d.caps.rpc);
const sel = (id, list, cur, extra = "") => `<select id="${id}" ${extra}>${list.map(d => `<option value="${d.id}" ${d.id === cur ? "selected" : ""}>${esc(d.name)}</option>`).join("")}</select>`;
const fmtT = ts => new Date(ts * 1000).toLocaleString();
const joinPath = (base, n) => base.endsWith("/") || base.endsWith("\\") ? base + n : base + (base.includes("\\") ? "\\" : "/") + n;
const parentPath = p => { const s = p.replace(/[\\/]+$/, ""); const i = Math.max(s.lastIndexOf("/"), s.lastIndexOf("\\")); if (i <= 0) return /^[A-Za-z]:/.test(s) ? s.slice(0, 2) + "\\" : "/"; const r = s.slice(0, i); return /^[A-Za-z]:$/.test(r) ? r + "\\" : r; };

// ===== Explorador remoto =====
const FS = { dev: null, path: "", roots: [], list: [], err: "", busy: false };
V2.fs = () => {
  const ds = rpcDevs();
  if (!ds.length) return `<h1>Explorador</h1><p class="sub">Navega las carpetas de otro equipo.</p><div class="card"><div class="empty">Conecta un equipo con Syncro ${esc(S.version || "2")}.</div></div>`;
  if (!ds.some(d => d.id === FS.dev)) { FS.dev = ds[0].id; FS.path = ""; FS.list = []; fsRoots(); }
  const crumbs = FS.path ? FS.path.split(/[\\/]/).filter(Boolean) : [];
  return `<div class="row between"><div><h1>Explorador</h1><p class="sub">Abre, descarga, renombra o borra archivos del otro equipo.</p></div>${sel("fsDev", ds, FS.dev, 'onchange="FS.dev=this.value;FS.path=\'\';FS.list=[];fsRoots();render()"')}</div>
  <div class="card"><div class="row wrap" style="margin-bottom:10px"><button class="btn sm" onclick="fsGo('')">${ic("home", 14)}Inicio</button>
    ${FS.path ? `<button class="btn sm" onclick="fsGo(parentPath(FS.path))">${ic("up", 14)}Subir</button><button class="btn sm" onclick="fsMk()">${ic("folder", 14)}Nueva carpeta</button>` : ""}
    <span class="prog mono" style="flex:1;overflow:hidden;text-overflow:ellipsis">${esc(FS.path)}</span><button class="btn sm ghost" onclick="fsGo(FS.path)">${ic("refresh", 14)}</button></div>
    ${FS.err ? `<div class="warn">${ic("alert", 16)}<span>${esc(FS.err)}</span></div>` : ""}
    <div class="list">${FS.busy ? `<div class="empty">Cargando…</div>` : !FS.path ? FS.roots.map(r => `<div class="it" style="cursor:pointer" onclick='fsGo(${JSON.stringify(r.p)})'><div style="color:var(--accent)">${ic("folder", 16)}</div><div class="grow">${esc(r.n)}</div></div>`).join("") || `<div class="empty">Sin carpetas.</div>`
      : FS.list.map((f, i) => `<div class="it"><div style="color:var(--accent);cursor:${f.d ? "pointer" : "default"}" ${f.d ? `onclick="fsGo(joinPath(FS.path,FS.list[${i}].n))"` : ""}>${ic(f.d ? "folder" : "file", 16)}</div>
        <div class="grow" style="cursor:${f.d ? "pointer" : "default"}" ${f.d ? `onclick="fsGo(joinPath(FS.path,FS.list[${i}].n))"` : ""}><div>${esc(f.n)}</div><div class="prog">${f.d ? "Carpeta" : fmtB(f.s)} · ${fmtT(f.m)}</div></div>
        <button class="btn sm" title="Descargar a este PC" onclick="fsGet(${i})">${ic("down", 14)}</button><button class="btn sm" title="Renombrar" onclick="fsRen(${i})">${ic("edit", 14)}</button><button class="btn sm bad" title="Borrar" onclick="fsDel(${i})">${ic("trash", 14)}</button></div>`).join("") || `<div class="empty">Carpeta vacía.</div>`}</div></div>`;
};
window.FS = FS; window.joinPath = joinPath; window.parentPath = parentPath;
async function fsRoots() { try { FS.roots = (await rpc(FS.dev, "fs_roots")).roots || []; FS.err = ""; } catch (e) { FS.err = e.message; } render(); }
window.fsGo = async p => {
  FS.path = p; FS.err = ""; if (!p) { FS.list = []; return render(); }
  FS.busy = true; render();
  try { const d = await rpc(FS.dev, "fs_list", { path: p }); FS.list = d.list || []; } catch (e) { FS.err = e.message; FS.list = []; }
  FS.busy = false; render();
};
window.fsGet = async i => { try { await rpc(FS.dev, "fs_get", { path: joinPath(FS.path, FS.list[i].n) }); toast("Descargando " + FS.list[i].n + "…"); } catch (e) { toast(e.message); } };
window.fsDel = async i => { if (!confirm("¿Borrar «" + FS.list[i].n + "» en el otro equipo?")) return; try { await rpc(FS.dev, "fs_del", { path: joinPath(FS.path, FS.list[i].n) }); fsGo(FS.path); } catch (e) { toast(e.message); } };
window.fsRen = async i => { const n = prompt("Nuevo nombre", FS.list[i].n); if (!n || n === FS.list[i].n) return; try { await rpc(FS.dev, "fs_ren", { path: joinPath(FS.path, FS.list[i].n), name: n }); fsGo(FS.path); } catch (e) { toast(e.message); } };
window.fsMk = async () => { const n = prompt("Nombre de la carpeta"); if (!n) return; try { await rpc(FS.dev, "fs_mkdir", { path: joinPath(FS.path, n) }); fsGo(FS.path); } catch (e) { toast(e.message); } };

// ===== Galería del teléfono =====
const GAL = { dev: null, items: [], busy: false, err: "", sel: null };
V2.gallery = () => {
  const ds = rpcDevs().filter(d => d.platform === "android");
  if (!ds.length) return `<h1>Galería</h1><p class="sub">Fotos y videos recientes del teléfono.</p><div class="card"><div class="empty">Conecta un equipo Android con Syncro 2.</div></div>`;
  if (!ds.some(d => d.id === GAL.dev)) { GAL.dev = ds[0].id; GAL.items = []; galLoad(); }
  return `<div class="row between"><div><h1>Galería</h1><p class="sub">Toca una foto para pasarla al PC o abrirla.</p></div><div class="row">${sel("galDev", ds, GAL.dev, 'onchange="GAL.dev=this.value;galLoad()"')}<button class="btn" onclick="galLoad()">${ic("refresh", 16)}</button></div></div>
  ${GAL.err ? `<div class="warn">${ic("alert", 16)}<span>${esc(GAL.err)}</span></div>` : ""}
  ${GAL.busy ? `<div class="empty">Cargando…</div>` : `<div class="gal">${GAL.items.map((g, i) => `<div class="gi" onclick="galSel(${i})"><img src="data:image/jpeg;base64,${g.th}" alt="">${g.v ? `<span class="gv">▶</span>` : ""}</div>`).join("") || `<div class="empty">Sin fotos o falta el permiso de fotos en el teléfono.</div>`}</div>`}`;
};
window.GAL = GAL;
window.galLoad = async () => { GAL.busy = true; GAL.err = ""; render(); try { GAL.items = (await rpc(GAL.dev, "gallery", { n: 60 })).items || []; } catch (e) { GAL.err = e.message; GAL.items = []; } GAL.busy = false; render(); };
window.galSel = i => {
  const g = GAL.items[i];
  modal(`<h2>${esc(g.n)}</h2><img src="data:image/jpeg;base64,${g.th}" style="width:100%;border-radius:12px"><p class="prog">${fmtT(g.ts)} · ${fmtB(g.s)}</p>
    <div class="row" style="justify-content:flex-end"><button class="btn" onclick="closeModal()">Cerrar</button><button class="btn" onclick="galGet(${i},false)">Guardar en el PC</button><button class="btn pri" onclick="galGet(${i},true)">Guardar y abrir</button></div>`);
};
window.galGet = async (i, open) => { closeModal(); try { await rpc(GAL.dev, "gallery_get", { id: GAL.items[i].id, open }); toast("Recibiendo " + GAL.items[i].n + "…"); } catch (e) { toast(e.message); } };

// ===== Salud del PC =====
const HL = { dev: "local", d: null, err: "", t: null };
V2.health = () => {
  const ds = [{ id: "local", name: "Este PC" }, ...rpcDevs().filter(d => d.platform === "windows")];
  const h = HL.d;
  const bar = (v, col) => `<div class="bar"><i style="width:${Math.min(100, v)}%;${col ? "background:" + col : ""}"></i></div>`;
  return `<div class="row between"><div><h1>Salud del PC</h1><p class="sub">Uso en vivo. Se actualiza cada pocos segundos.</p></div>${sel("hlDev", ds, HL.dev, 'onchange="HL.dev=this.value;HL.d=null;hlLoad()"')}</div>
  ${HL.err ? `<div class="warn">${ic("alert", 16)}<span>${esc(HL.err)}</span></div>` : ""}
  ${!h ? `<div class="empty">Midiendo…</div>` : `<div class="grid">
    <div class="card"><h2>${ic("chip")}Procesador</h2><div class="stat">${h.cpu >= 0 ? h.cpu : "–"}%</div>${bar(h.cpu, h.cpu > 85 ? "var(--bad)" : "")}</div>
    <div class="card"><h2>${ic("devices")}Memoria</h2><div class="stat">${h.ram}%</div>${bar(h.ram, h.ram > 90 ? "var(--bad)" : "")}<div class="prog">${fmtB(h.ramTotal - h.ramFree)} de ${fmtB(h.ramTotal)}</div></div>
    <div class="card"><h2>${ic("bolt")}Temperatura</h2><div class="stat">${h.temp > 0 ? h.temp + " °C" : "–"}</div><div class="prog">${h.temp > 0 ? "" : "Este equipo no la expone."} Encendido hace ${Math.floor(h.uptime / 3600)} h ${Math.floor(h.uptime % 3600 / 60)} min</div></div>
    <div class="card w2"><h2>${ic("file")}Discos</h2>${(h.disks || []).map(d => `<div class="row between"><span>${esc(d.n)}</span><span class="prog">${fmtB(d.free)} libres de ${fmtB(d.total)}</span></div>${bar((1 - d.free / d.total) * 100)}`).join("")}</div>
    <div class="card w3"><h2>${ic("list")}Procesos que más memoria usan</h2><div class="list">${(h.procs || []).map(p => `<div class="it"><div class="grow"><b>${esc(p.n)}</b> <span class="prog">PID ${p.pid} · ${fmtB(p.mem)}</span></div><button class="btn sm bad" onclick="hlKill(${p.pid},'${esc(p.n)}')">Cerrar</button></div>`).join("")}</div></div></div>`}`;
};
window.HL = HL;
window.hlLoad = async () => {
  if (view !== "health") return;
  try { HL.d = await rpc(HL.dev, "health"); HL.err = ""; } catch (e) { HL.err = e.message; }
  if (view === "health") { render(); HL.t = setTimeout(hlLoad, 4000); }
};
window.hlKill = async (pid, n) => { if (!confirm("¿Cerrar el proceso " + n + "?")) return; try { await rpc(HL.dev, "proc_kill", { pid }); toast("Proceso cerrado"); } catch (e) { toast(e.message); } };

// ===== Rutinas, disparadores, atajos y botones =====
const PC_CMDS = [["lock", "Bloquear"], ["sleep", "Suspender"], ["hibernate", "Hibernar"], ["monitor_off", "Apagar pantalla"], ["shutdown", "Apagar"], ["restart", "Reiniciar"], ["logoff", "Cerrar sesión"],
  ["vol_up", "Vol +"], ["vol_down", "Vol −"], ["mute", "Silencio"], ["play", "Play / pausa"], ["next", "Siguiente"], ["prev", "Anterior"], ["show_desktop", "Mostrar escritorio"], ["snip", "Recortes"],
  ["brightness_up", "Brillo +"], ["brightness_down", "Brillo −"], ["empty_bin", "Vaciar papelera"], ["open_app_name", "Abrir app (nombre)"], ["keys", "Atajo de teclado (ej. ctrl+shift+m)"], ["open_url", "Abrir enlace"]];
const PH_CMDS = [...PHONE_CMDS.filter(c => c[1] !== "open_app_name").map(c => [c[1], c[0]]), ["open_app_name", "Abrir app (nombre)"], ["open_url", "Abrir enlace"]];
const cmdsFor = dev => { if (String(dev || "").startsWith("tv:")) return TV_CMDS; const d = S.devices.find(x => x.id === dev); return !dev || dev === "local" || (d && d.platform === "windows") ? PC_CMDS : PH_CMDS; };
const uid = () => Math.random().toString(36).slice(2, 10);
const stepDevs = () => [{ id: "local", name: "Este PC" }, ...S.devices.map(d => ({ id: d.id, name: d.name })), ...(S.tvs || []).filter(t => t.paired).map(t => ({ id: "tv:" + t.id, name: "📺 " + t.name }))];
const TV_CMDS = [["wake", "Encender (por red)"], ["power", "Encender / apagar"], ["sleep", "Apagar (reposo)"], ["home", "Inicio"], ["back", "Atrás"], ["vol_up", "Vol +"], ["vol_down", "Vol −"], ["mute", "Silencio"],
  ["play_pause", "Play / pausa"], ["ch_up", "Canal +"], ["ch_down", "Canal −"], ["hdmi1", "HDMI 1"], ["hdmi2", "HDMI 2"], ["hdmi3", "HDMI 3"], ["launch", "Abrir app por enlace (URL)"], ["text", "Escribir texto"]];
const devName = id => id === "local" || !id ? "Este PC" : (S.devices.find(d => d.id === id) || { name: "Equipo" }).name;
const TRIG = { time: "A una hora", peer_online: "Cuando un equipo se conecte", peer_offline: "Cuando un equipo se desconecte", peer_battery: "Cuando la batería de un equipo baje de…", ac_on: "Al conectar el cargador de este PC", ac_off: "Al desconectar el cargador de este PC", wifi_on: "Al conectarme a una red Wi‑Fi", wifi_off: "Al salir de una red Wi‑Fi", startup: "Al iniciar Syncro" };

V2.routines = () => {
  const s = S.settings, rs = s.routines || [], ts = s.triggers || [], hk = s.hotkeys || [], bt = s.buttons || [];
  return `<h1>Rutinas</h1><p class="sub">Encadena acciones y lánzalas con un botón, un atajo de teclado o automáticamente.</p>
  <div class="grid">
  <div class="card w2"><div class="row between"><h2>${ic("bolt")}Mis rutinas</h2><button class="btn sm pri" onclick="rtEdit()">Nueva</button></div>
    ${rs.map(r => `<div class="row between" style="padding:8px 0;border-bottom:1px solid var(--line)"><div><b>${esc(r.icon || "⚡")} ${esc(r.name)}</b><div class="prog">${r.steps.map(st => esc(devName(st.dev)) + ": " + esc(st.c)).join(" → ")}</div></div>
      <div class="row"><button class="btn sm pri" onclick="send({a:'routine_run',id:'${r.id}'});toast('Ejecutando «${esc(r.name)}»')">${ic("play2", 14)}</button><button class="btn sm" onclick="rtEdit('${r.id}')">${ic("edit", 14)}</button><button class="btn sm bad" onclick="rtDel('${r.id}')">${ic("trash", 14)}</button></div></div>`).join("") || `<div class="empty">Ejemplo: «Modo trabajo» = silenciar el teléfono + abrir Teams en el PC.</div>`}</div>
  <div class="card"><div class="row between"><h2>${ic("clock")}Disparadores</h2><button class="btn sm pri" onclick="trEdit()" ${rs.length ? "" : "disabled"}>Nuevo</button></div>
    ${ts.map(t => `<div class="row between" style="padding:8px 0;border-bottom:1px solid var(--line)"><div><div>${esc(TRIG[t.on] || t.on)} ${t.on === "time" || t.on.startsWith("wifi") ? "<b>" + esc(t.arg) + "</b>" : t.on.startsWith("peer") ? "<b>" + esc(devName(t.arg)) + "</b>" : ""}${t.on === "peer_battery" ? " " + t.n + "%" : ""}</div><div class="prog">→ ${esc((rs.find(r => r.id === t.routine) || { name: "(rutina borrada)" }).name)}</div></div>
      <div class="row"><label class="switch"><input type="checkbox" ${t.enabled ? "checked" : ""} onchange="trToggle('${t.id}',this.checked)"><span></span></label><button class="btn sm bad" onclick="trDel('${t.id}')">${ic("trash", 14)}</button></div></div>`).join("") || `<div class="empty">Sin disparadores.</div>`}</div>
  <div class="card"><div class="row between"><h2>${ic("kb")}Atajos globales</h2><button class="btn sm pri" onclick="hkEdit()" ${rs.length ? "" : "disabled"}>Nuevo</button></div>
    ${hk.map((h, i) => `<div class="row between" style="padding:8px 0;border-bottom:1px solid var(--line)"><div><b class="mono">${esc(h.combo)}</b><div class="prog">→ ${esc((rs.find(r => r.id === h.routine) || { name: "(rutina borrada)" }).name)}</div></div><button class="btn sm bad" onclick="hkDel(${i})">${ic("trash", 14)}</button></div>`).join("") || `<div class="empty">Ej.: Ctrl+Alt+P para pausar la música del teléfono.</div>`}</div>
  <div class="card w3"><div class="row between"><h2>${ic("zap")}Botones personalizados</h2><button class="btn sm pri" onclick="btEdit()">Nuevo botón</button></div>
    ${bt.length ? "" : `<div class="empty">Crea tus propios botones: un atajo de teclado, abrir una app o un enlace, un comando o una rutina.</div>`}<div class="cmds">${bt.map((b, i) => `<div style="position:relative"><button class="act" style="width:100%;border-color:${b.color || "var(--line)"}" onclick="btRun(${i})"><span style="font-size:24px">${esc(b.icon || "⭐")}</span><span>${esc(b.label)}</span></button>
      <button class="btn sm ghost" style="position:absolute;top:2px;right:2px;padding:2px 6px" onclick="btEdit(${i})">${ic("edit", 12)}</button></div>`).join("")}</div></div></div>`;
};
const saveList = (k, v) => setOpt(k, v);
window.rtDel = id => { if (confirm("¿Borrar la rutina?")) saveList("routines", S.settings.routines.filter(r => r.id !== id)); };
window.trDel = id => saveList("triggers", S.settings.triggers.filter(t => t.id !== id));
window.trToggle = (id, on) => saveList("triggers", S.settings.triggers.map(t => t.id === id ? { ...t, enabled: on } : t));
window.hkDel = i => saveList("hotkeys", S.settings.hotkeys.filter((_, j) => j !== i));
window.btRun = i => { send({ a: "button_run", b: S.settings.buttons[i] }); toast("Enviado"); };
let RT = null;
window.rtEdit = id => {
  RT = JSON.parse(JSON.stringify((S.settings.routines || []).find(r => r.id === id) || { id: uid(), name: "", icon: "⚡", steps: [{ dev: "local", c: "lock", arg: "", wait: 0 }] }));
  rtDraw();
};
function rtDraw() {
  const needArg = c => ["open_app_name", "keys", "open_url"].includes(c);
  modal(`<h2>Rutina</h2><div class="row"><input type="text" id="rtIc" value="${esc(RT.icon)}" style="width:60px;text-align:center"><input type="text" id="rtNm" placeholder="Nombre (ej. Modo trabajo)" value="${esc(RT.name)}"></div>
  <div style="margin-top:12px;max-height:46vh;overflow:auto">${RT.steps.map((st, i) => `<div class="card" style="padding:10px;margin-bottom:8px"><div class="row wrap">
    <select onchange="RT.steps[${i}].dev=this.value;RT.steps[${i}].c=cmdsFor(this.value)[0][0];rtDraw()">${stepDevs().map(d => `<option value="${d.id}" ${d.id === (st.dev || "local") ? "selected" : ""}>${esc(d.name)}</option>`).join("")}</select>
    <select onchange="RT.steps[${i}].c=this.value;rtDraw()">${cmdsFor(st.dev).map(([c, l]) => `<option value="${c}" ${c === st.c ? "selected" : ""}>${l}</option>`).join("")}</select>
    ${needArg(st.c) ? `<input type="text" placeholder="Valor" value="${esc(st.arg)}" oninput="RT.steps[${i}].arg=this.value">` : ""}
    <input type="number" min="0" step="100" style="width:90px" title="Espera después (ms)" value="${st.wait || 0}" oninput="RT.steps[${i}].wait=+this.value||0"><button class="btn sm bad" onclick="RT.steps.splice(${i},1);rtDraw()">${ic("x", 12)}</button></div></div>`).join("")}</div>
  <div class="row" style="margin-top:8px"><button class="btn sm" onclick="RT.steps.push({dev:'local',c:'lock',arg:'',wait:0});rtDraw()">+ Paso</button><span style="flex:1"></span><button class="btn" onclick="closeModal()">Cancelar</button><button class="btn pri" onclick="rtSave()">Guardar</button></div>`);
  $("#rtNm").oninput = e => RT.name = e.target.value; $("#rtIc").oninput = e => RT.icon = e.target.value;
}
window.rtSave = () => {
  if (!RT.name.trim()) return toast("Ponle un nombre");
  const l = S.settings.routines || []; const i = l.findIndex(r => r.id === RT.id);
  saveList("routines", i >= 0 ? l.map(r => r.id === RT.id ? RT : r) : [...l, RT]); closeModal();
};
window.trEdit = () => {
  const rs = S.settings.routines || [];
  modal(`<h2>Disparador</h2><div class="edit-row"><span>Cuándo</span><select id="tgOn">${Object.entries(TRIG).map(([k, v]) => `<option value="${k}">${v}</option>`).join("")}</select></div>
    <div class="edit-row"><span>Detalle</span><span id="tgArg"></span></div><div class="edit-row"><span>Ejecutar</span><select id="tgRt">${rs.map(r => `<option value="${r.id}">${esc(r.name)}</option>`).join("")}</select></div>
    <div class="row" style="justify-content:flex-end;margin-top:14px"><button class="btn" onclick="closeModal()">Cancelar</button><button class="btn pri" id="tgOk">Guardar</button></div>`);
  const draw = () => {
    const on = $("#tgOn").value, devs = `<select id="tgA">${S.devices.map(d => `<option value="${d.id}">${esc(d.name)}</option>`).join("")}</select>`;
    $("#tgArg").innerHTML = on === "time" ? `<input type="text" id="tgA" placeholder="HH:MM (ej. 08:30)">` : on.startsWith("peer_") ? devs + (on === "peer_battery" ? `<input type="number" id="tgN" value="20" min="1" max="99" style="width:80px"> %` : "") : on.startsWith("wifi") ? `<input type="text" id="tgA" placeholder="Nombre de la red (SSID)">` : `<span class="muted">—</span>`;
  };
  $("#tgOn").onchange = draw; draw();
  $("#tgOk").onclick = () => {
    const on = $("#tgOn").value, arg = $("#tgA") ? $("#tgA").value : "";
    if (on === "time" && !/^\d\d:\d\d$/.test(arg)) return toast("Hora en formato HH:MM");
    saveList("triggers", [...(S.settings.triggers || []), { id: uid(), on, arg, n: +($("#tgN") || { value: 0 }).value, routine: $("#tgRt").value, enabled: true }]); closeModal();
  };
};
window.hkEdit = () => {
  const rs = S.settings.routines || [];
  modal(`<h2>Atajo global</h2><p class="muted">Funciona en cualquier programa. Usa Ctrl, Alt, Shift o Win más una tecla.</p><div class="edit-row"><span>Combinación</span><input type="text" id="hkC" placeholder="ctrl+alt+p"></div>
    <div class="edit-row"><span>Ejecutar</span><select id="hkR">${rs.map(r => `<option value="${r.id}">${esc(r.name)}</option>`).join("")}</select></div>
    <div class="row" style="justify-content:flex-end;margin-top:14px"><button class="btn" onclick="closeModal()">Cancelar</button><button class="btn pri" id="hkOk">Guardar</button></div>`);
  $("#hkOk").onclick = () => { const c = $("#hkC").value.trim().toLowerCase(); if (!/(ctrl|alt|shift|win)\+/.test(c)) return toast("Incluye Ctrl, Alt, Shift o Win"); saveList("hotkeys", [...(S.settings.hotkeys || []), { combo: c, routine: $("#hkR").value }]); closeModal(); };
};
window.btEdit = i => {
  const b = i == null ? { id: uid(), label: "", icon: "⭐", color: COLORS[0], kind: "cmd", dev: "local", arg: "lock" } : { ...S.settings.buttons[i] };
  const rs = S.settings.routines || [];
  modal(`<h2>Botón personalizado</h2><div class="row"><input type="text" id="bIc" value="${esc(b.icon)}" style="width:60px;text-align:center"><input type="text" id="bLb" placeholder="Etiqueta" value="${esc(b.label)}"></div>
    <div class="edit-row" style="margin-top:10px"><span>Color</span><input type="color" id="bCo" value="${b.color}"></div>
    <div class="edit-row"><span>Tipo</span><select id="bKd">${[["cmd", "Comando"], ["keys", "Atajo de teclado"], ["app", "Abrir app"], ["url", "Abrir enlace"], ["routine", "Rutina"]].map(([k, l]) => `<option value="${k}" ${k === b.kind ? "selected" : ""}>${l}</option>`).join("")}</select></div>
    <div class="edit-row" id="bDvR"><span>En</span><select id="bDv">${stepDevs().map(d => `<option value="${d.id}" ${d.id === b.dev ? "selected" : ""}>${esc(d.name)}</option>`).join("")}</select></div>
    <div class="edit-row"><span>Qué</span><span id="bAr" style="display:block"></span></div>
    <div class="row" style="justify-content:flex-end;margin-top:14px">${i != null ? `<button class="btn bad" id="bDel">Borrar</button>` : ""}<span style="flex:1"></span><button class="btn" onclick="closeModal()">Cancelar</button><button class="btn pri" id="bOk">Guardar</button></div>`);
  const draw = () => {
    const k = $("#bKd").value; $("#bDvR").style.display = k === "routine" ? "none" : "";
    $("#bAr").innerHTML = k === "cmd" ? `<select id="bA">${cmdsFor($("#bDv").value).filter(c => !["open_app_name", "keys", "open_url", "launch", "text"].includes(c[0])).map(([c, l]) => `<option value="${c}" ${c === b.arg ? "selected" : ""}>${l}</option>`).join("")}</select>`
      : k === "routine" ? `<select id="bA">${rs.map(r => `<option value="${r.id}" ${r.id === b.arg ? "selected" : ""}>${esc(r.name)}</option>`).join("")}</select>`
        : `<input type="text" id="bA" value="${esc(["keys", "app", "url"].includes(b.kind) && k === b.kind ? b.arg : "")}" placeholder="${k === "keys" ? "ctrl+shift+m" : k === "app" ? "Spotify" : "https://…"}">`;
  };
  $("#bKd").onchange = draw; $("#bDv").onchange = draw; draw();
  $("#bOk").onclick = () => {
    const nb = { ...b, label: $("#bLb").value.trim() || "Botón", icon: $("#bIc").value || "⭐", color: $("#bCo").value, kind: $("#bKd").value, dev: $("#bDv").value, arg: $("#bA").value };
    const l = S.settings.buttons || []; saveList("buttons", i == null ? [...l, nb] : l.map((x, j) => j === i ? nb : x)); closeModal();
  };
  if ($("#bDel")) $("#bDel").onclick = () => { saveList("buttons", S.settings.buttons.filter((_, j) => j !== i)); closeModal(); };
};

// ===== Leer después =====
V2.later = () => {
  const items = S.readlater || [], ds = online();
  return `<h1>Leer después</h1><p class="sub">Artículos y videos guardados desde cualquier equipo. Retómalos en otro, en el mismo punto.</p>
  <div class="card" style="margin-bottom:var(--gap)"><div class="row"><input type="url" id="rlUrl" placeholder="Pega un enlace…" onkeydown="if(event.key==='Enter')rlAdd()"><button class="btn pri" onclick="rlAdd()">Guardar</button></div></div>
  <div class="grid">${items.map(it => `<div class="card" style="${it.done ? "opacity:.6" : ""}">${it.img ? `<img src="${esc(it.img)}" alt="" referrerpolicy="no-referrer" style="width:100%;height:130px;object-fit:cover;border-radius:12px;margin-bottom:8px" onerror="this.remove()">` : ""}
    <b>${esc(it.title || it.url)}</b><div class="prog" style="margin:4px 0">${esc(it.desc || "")}</div><div class="prog mono" style="overflow:hidden;text-overflow:ellipsis;white-space:nowrap">${esc(it.url)}</div>
    <div class="prog">${esc(it.from || "")} · ${ago(it.ts)}${it.pos ? " · punto: " + it.pos : ""}</div>
    <div class="row wrap" style="margin-top:8px"><button class="btn sm pri" onclick='window.open(${JSON.stringify(it.url)})'>Abrir aquí</button>
      ${ds.length ? `<select id="rlD${it.id}" style="width:auto">${ds.map(d => `<option value="${d.id}">${esc(d.name)}</option>`).join("")}</select><button class="btn sm" onclick="rlTo('${it.id}')">Retomar allí</button>` : ""}
      <button class="btn sm" onclick="rlPos('${it.id}',${it.pos || 0})">Punto</button>
      <button class="btn sm" onclick="send({a:'rl_set',id:'${it.id}',done:${!it.done}})">${it.done ? "Pendiente" : "Leído"}</button><button class="btn sm bad" onclick="send({a:'rl_set',id:'${it.id}',del:true})">${ic("trash", 12)}</button></div></div>`).join("") || `<div class="empty">Nada guardado todavía.</div>`}</div>`;
};
window.rlAdd = () => { const u = $("#rlUrl").value.trim(); if (!/^https?:\/\//i.test(u)) return toast("Pega un enlace que empiece con http"); send({ a: "rl_add", url: u }); $("#rlUrl").value = ""; };
window.rlTo = id => { send({ a: "rl_open", id: $("#rlD" + id).value, item: id }); toast("Abriendo en el otro equipo…"); };
window.rlPos = (id, p) => { const v = prompt("Segundo del video o % de lectura donde quedaste", p); if (v != null) send({ a: "rl_set", id, pos: +v || 0 }); };

// ===== Cámara del teléfono como webcam =====
const CAM = { dev: null, on: false, frames: 0 };
V2.cam = () => {
  const ds = rpcDevs().filter(d => d.platform === "android");
  if (!ds.length) return `<h1>Cámara</h1><p class="sub">Usa la cámara del teléfono como webcam del PC.</p><div class="card"><div class="empty">Conecta un equipo Android con Syncro 2.</div></div>`;
  if (!ds.some(d => d.id === CAM.dev)) CAM.dev = ds[0].id;
  const url = `http://127.0.0.1:47801/cam.mjpg?dev=${encodeURIComponent(CAM.dev)}&k=${encodeURIComponent(S.uiToken || "")}`;
  return `<div class="row between"><div><h1>Cámara</h1><p class="sub">El teléfono envía su cámara al PC por la red local, sin nube.</p></div>${sel("camDev", ds, CAM.dev, 'onchange="CAM.dev=this.value;render()"')}</div>
  <div class="grid"><div class="card w2"><div class="viewer" style="min-height:300px"><canvas id="camCv" width="640" height="360"></canvas></div>
    <div class="row" style="margin-top:12px"><button class="btn pri" onclick="camSet(true)">Iniciar cámara</button><button class="btn" onclick="camSet(false)">Detener</button></div>
    <div class="row wrap" style="margin-top:8px;align-items:center"><span class="prog">Flash:</span>${[["off", "Apagado"], ["auto", "Auto"], ["on", "Encendido"]].map(([k, l]) => `<button class="btn sm${(CAM.flash || "off") === k ? " pri" : ""}" onclick="CAM.flash='${k}';render()">${l}</button>`).join("")}
      <span class="prog" style="margin-left:10px">Zoom:</span>${[1, 2, 3, 5].map(k => `<button class="btn sm${(CAM.zoom || 1) === k ? " pri" : ""}" onclick="CAM.zoom=${k};render()">${k}×</button>`).join("")}</div>
    <div class="row wrap" style="margin-top:8px;align-items:center"><span class="prog">Calidad:</span>${[["rapida", "Rápida"], ["alta", "Alta"], ["maxima", "Máxima"]].map(([k, l]) => `<button class="btn sm${(CAM.q || "alta") === k ? " pri" : ""}" onclick="CAM.q='${k}';render()">${l}</button>`).join("")}
      <button class="btn sm${CAM.hdr ? " pri" : ""}" style="margin-left:10px" onclick="CAM.hdr=!CAM.hdr;render()">HDR</button></div>
    <div class="row" style="margin-top:8px;align-items:center"><span class="prog">Fotos seguidas:</span>${[1, 3, 5, 10].map(k => `<button class="btn sm${(CAM.n || 1) === k ? " pri" : ""}" onclick="CAM.n=${k};render()">${k}</button>`).join("")}</div>
    <div class="row" style="margin-top:8px"><button class="btn" onclick="camPhoto('back')">${ic("cam", 14)} Foto trasera</button><button class="btn" onclick="camPhoto('front')">${ic("cam", 14)} Foto frontal</button></div>
    ${ds.length > 1 ? `<div class="row" style="margin-top:8px"><button class="btn sm" onclick="camPhoto('back',true)">Trasera en todos los teléfonos</button><button class="btn sm" onclick="camPhoto('front',true)">Frontal en todos</button></div>` : ""}
    <p class="prog">La foto se guarda en Descargas\Syncro\Fotos, sin notificaciones, y aparece abajo para verla o descargarla. En el teléfono debe estar activado «Permitir fotos remotas».</p></div>
  ${photoGallery()}
  <div class="card"><h2>${ic("cam")}Usarla en Meet, Zoom o Teams</h2><ol class="prog" style="padding-left:18px;line-height:1.7"><li>Instala <b>OBS Studio</b> (gratis).</li><li>Añade una fuente <b>Navegador</b> o <b>Fuente multimedia</b> con esta dirección.</li><li>Pulsa <b>Iniciar cámara virtual</b>.</li><li>En Meet/Zoom/Teams elige «OBS Virtual Camera».</li></ol>
    <input type="text" readonly value="${esc(url)}" onclick="this.select()"><p class="prog">Windows no permite crear una cámara virtual sin un controlador especial; OBS ya trae uno.</p></div></div>`;
};
window.CAM = CAM;
// Fotos recibidas: vista previa, descargar (copia con «Guardar como» del navegador), abrir, carpeta y borrar.
const photoUrl = (n, dl) => `/api/photo?f=${encodeURIComponent(n)}&k=${encodeURIComponent(S.uiToken || "")}${dl ? "&dl=1" : ""}`;
const photoGallery = () => {
  const L = S.photos || [], P = (S.photoPrev || []).slice().reverse();
  if (!L.length && !P.length) return "";
  const prevUrl = n => `/api/photo?p=1&f=${encodeURIComponent(n)}&k=${encodeURIComponent(S.uiToken || "")}`;
  const pend = P.map(p => `<div><img src="${prevUrl(p.name)}" alt="" style="width:100%;aspect-ratio:4/3;object-fit:cover;border-radius:10px;background:var(--card2,#222);opacity:.85"><div class="prog" style="margin:4px 0">${esc(p.from || "")} · ${p.n > 1 ? `${p.i + 1}/${p.n} · ` : ""}recibiendo la foto completa…</div></div>`).join("");
  return `<div class="card w2"><div class="row between"><h2>${ic("cam")}Fotos recibidas</h2>${L.length ? `<button class="btn sm" onclick="send({a:'photo_folder',name:'${esc(L[0].name)}'})">Abrir carpeta</button>` : ""}</div>
  <div style="display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:12px;margin-top:8px">${pend}${L.map(p => `<div>
    <a href="${photoUrl(p.name)}" target="_blank" rel="noopener"><img src="${photoUrl(p.name)}" alt="${esc(p.name)}" loading="lazy" style="width:100%;aspect-ratio:4/3;object-fit:cover;border-radius:10px;background:var(--card2,#222)"></a>
    <div class="prog" style="margin:4px 0">${esc(p.from || "")} · ${new Date(p.ts * 1000).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit" })}</div>
    <div class="row" style="gap:6px"><a class="btn sm pri" href="${photoUrl(p.name, true)}" download="${esc(p.name)}">Descargar</a><button class="btn sm" onclick="send({a:'photo_open',name:'${esc(p.name)}'})">Abrir</button><button class="btn sm bad" onclick="send({a:'photo_del',name:'${esc(p.name)}'})">${ic("trash", 12)}</button></div></div>`).join("")}</div></div>`;
};
window.camPhoto = (side, all, n) => {
  n = n || CAM.n || 1;
  const ids = all ? rpcDevs().filter(d => d.platform === "android").map(d => d.id) : [CAM.dev];
  const arg = [n, CAM.flash || "off", CAM.zoom || 1, CAM.q || "alta", CAM.hdr ? 1 : 0].join("|");
  ids.forEach(id => send({ a: "cmd", id, c: "photo_" + side, arg }));
  toast(ids.length > 1 ? `Pidiendo ${n > 1 ? n + " fotos" : "la foto"} a ${ids.length} teléfonos…` : n > 1 ? `Pidiendo ${n} fotos seguidas…` : "Pidiendo la foto…");
};
window.camSet = on => { send({ a: "cmd", id: CAM.dev, c: on ? "cam_start" : "cam_stop" }); CAM.on = on; toast(on ? "Pidiendo la cámara al teléfono…" : "Cámara detenida"); };

// ===== Actividad y pánico =====
V2.activity = () => {
  const L = S.activity || [], names = Object.fromEntries(S.devices.map(d => [d.id, d.name]));
  const nm = p => names[p] || p || "Este PC";
  return `<div class="row between"><div><h1>Actividad</h1><p class="sub">Quién controló qué y cuándo.</p></div><button class="btn bad" onclick="panic()">${ic("alert", 16)}Botón de pánico</button></div>
  <div class="card"><div class="list">${L.map(a => `<div class="it"><div class="grow"><b>${esc(a.kind)}</b> · ${esc(a.peer || "Este PC")} <span class="prog">${esc(a.detail || "")}</span></div><span class="prog">${fmtT(a.ts)}</span></div>`).join("") || `<div class="empty">Sin actividad registrada.</div>`}</div></div>`;
};
// ===== Seguridad =====
V2.security = () => {
  const day = Date.now() / 1000 - 86400, A = S.activity || [];
  const blocked = A.filter(a => a.ts >= day && /bloquead/i.test(a.kind));
  const priv = !S.showOnLAN && !(S.pairOpen > 0);
  return `<div class="row between"><div><h1>Seguridad</h1><p class="sub">Quién puede conectarse a este PC.</p></div><button class="btn bad" onclick="panic()">${ic("alert", 16)}Botón de pánico</button></div>
  <div class="grid"><div class="card w2"><h2>${ic("shield")}${priv ? "Modo privado activo" : S.pairOpen > 0 ? "Ventana de vinculación abierta" : "Visible en la red local"}</h2>
    <p class="prog">${priv ? "Los equipos desconocidos no pueden ver este PC ni pedir vincularse." : "Cualquiera en tu Wi‑Fi puede pedir vincularse. Ciérralo cuando termines."}</p>
    <div class="row wrap">${S.pairOpen > 0 ? `<button class="btn" onclick="send({a:'pair_open',on:false})">Cerrar ventana</button>` : `<button class="btn pri" onclick="send({a:'pair_open',on:true})">Permitir vincular (3 min)</button>`}</div></div>
  <div class="card w2"><h2>${ic("devices")}Equipos vinculados (${S.devices.length})</h2>${S.devices.map(d => { const off = PERMS.filter(([k]) => (d.perms || {})[k] === false).map(p => p[1]);
    return `<div class="row between" style="padding:8px 0;border-bottom:1px solid var(--line)"><div><b>${esc(d.name)}</b> <span class="prog">${d.online ? "En línea" : "Visto " + ago(d.lastSeen)} · ${esc(d.platform)}</span><div class="prog">${off.length ? "Sin: " + esc(off.join(", ")) : "Todos los permisos concedidos"}</div></div>
    <div class="row">${d.expires ? `<button class="btn sm" onclick="send({a:'guest',id:'${d.id}',hours:0})" title="Quitar caducidad">Invitado · ${Math.max(1, Math.round((d.expires - Date.now() / 1000) / 60))} min ✕</button>` : `<button class="btn sm" onclick="guestAsk('${d.id}')">Invitado…</button>`}<button class="btn sm" onclick="devPerms('${d.id}')">Permisos</button><button class="btn sm bad" onclick="unpair('${d.id}')">Revocar</button></div></div>`; }).join("") || `<div class="empty">Ningún equipo vinculado.</div>`}</div>
  <div class="card w2"><h2>${ic("alert")}Intentos bloqueados (24 h): ${blocked.length}</h2><div class="list">${blocked.slice(0, 10).map(a => `<div class="it"><div class="grow"><b>${esc(a.kind)}</b> <span class="prog">${esc(a.detail || "")}</span></div><span class="prog">${fmtT(a.ts)}</span></div>`).join("") || `<div class="empty">Nadie intentó conectarse sin estar vinculado.</div>`}</div></div></div>`;
};
window.guestAsk = id => { const h = parseInt(prompt("Modo invitado: solo archivos y portapapeles, sin control. ¿Cuántas horas hasta que se revoque solo? (1–168)", "2")); if (h > 0) send({ a: "guest", id, hours: Math.min(168, h) }); };
window.panic = () => { if (confirm("Se cortará todo control remoto de inmediato y quedará desactivado hasta que lo actives en Ajustes. ¿Continuar?")) send({ a: "panic" }); };

// ===== Diagnóstico y respaldo =====
let DG = null;
V2.diag = () => `<div class="row between"><div><h1>Diagnóstico</h1><p class="sub">Prueba conexión y funciones (volumen, brillo, descargas, TV, carpeta sincronizada). Envía el informe si algo falla.</p></div><div class="row"><button class="btn pri" onclick="dgRun()">${ic("refresh", 16)}Probar todo</button>${DG ? `<button class="btn" onclick="dgReport()">Descargar informe</button>` : ""}</div></div>
  <div class="grid"><div class="card w2"><h2>${ic("wrench")}Resultados</h2>${DG ? DG.items.map(i => `<div class="row" style="padding:8px 0;border-bottom:1px solid var(--line);align-items:flex-start"><span style="color:var(--${i.ok ? "ok" : "bad"});font-size:18px">${i.ok ? "●" : "▲"}</span><div class="grow" style="flex:1"><b>${esc(i.k)}</b><div class="prog">${esc(i.msg)}</div></div>
    ${i.fix ? `<button class="btn sm pri" onclick="send({a:'fix',what:'${i.fix}'})">${{ firewall: "Permitir en el firewall", elevar: "Reiniciar como admin", tailscale: "Abrir Tailscale", reiniciar: "Reiniciar" }[i.fix] || "Arreglar"}</button>` : ""}</div>`).join("") : `<div class="empty">Pulsa «Probar todo».</div>`}</div>
  <div class="card"><h2>${ic("shield")}Respaldo de configuración</h2><p class="prog">Guarda vinculaciones, ajustes, temas, botones y rutinas en un archivo protegido con contraseña, para pasarlos a otro PC.</p>
    <div class="row wrap"><button class="btn" onclick="bkExport()">Exportar…</button><button class="btn" onclick="bkImport()">Importar…</button></div><input type="file" id="bkFile" class="hidden"></div></div>`;
window.dgRun = () => { toast("Probando… (hasta ~10 s si hay TV)"); send({ a: "diag" }); };
window.dgReport = () => {
  const t = [`Syncro ${DG.ver} · ${DG.os} · ${new Date().toLocaleString()}`, "", ...DG.items.map(i => `${i.ok ? "✔" : "✘"} ${i.k}: ${i.msg}`)].join("\n");
  const a = document.createElement("a"); a.href = URL.createObjectURL(new Blob([t], { type: "text/plain" })); a.download = "Syncro-informe-PC.txt"; a.click();
};
window.onDiag = d => { DG = d; if (view === "diag") render(); };
window.bkExport = () => { const p = prompt("Elige una contraseña para el respaldo (mín. 4 caracteres)"); if (p) send({ a: "backup_export", pass: p }); };
window.onBackup = b64 => { const bin = atob(b64), u = new Uint8Array(bin.length); for (let i = 0; i < bin.length; i++) u[i] = bin.charCodeAt(i); const a = document.createElement("a"); a.href = URL.createObjectURL(new Blob([u])); a.download = "Syncro-" + new Date().toISOString().slice(0, 10) + ".syncrobak"; a.click(); toast("Respaldo guardado"); };
window.bkImport = () => {
  const f = $("#bkFile"); f.onchange = () => {
    const file = f.files[0]; if (!file) return; const p = prompt("Contraseña del respaldo"); if (!p) return;
    if (!confirm("Esto reemplaza la identidad y las vinculaciones de este PC y reinicia Syncro. ¿Continuar?")) return;
    const r = new FileReader(); r.onload = () => { const u = new Uint8Array(r.result); let s = ""; for (let i = 0; i < u.length; i += 0x8000) s += String.fromCharCode.apply(null, u.subarray(i, i + 0x8000)); send({ a: "backup_import", data: btoa(s), pass: p }); }; r.readAsArrayBuffer(file); f.value = "";
  }; f.click();
};

// ===== Permisos por equipo =====
const PERMS = [["control", "Ver y controlar este PC", "Pantalla, ratón, teclado y comandos."], ["files", "Enviar archivos", "Recibir archivos de ese equipo."], ["clip", "Portapapeles", "Compartir lo que copias."], ["notif", "Notificaciones", "Mostrar sus notificaciones."], ["browse", "Explorar mis carpetas", "Ver, descargar y borrar archivos."], ["health", "Ver la salud del PC", "CPU, memoria, procesos y diagnóstico."]];
window.devPerms = id => {
  const d = S.devices.find(x => x.id === id) || {}, p = d.perms || {};
  modal(`<h2>Permisos de ${esc(d.name)}</h2><p class="muted">Qué puede hacer ese equipo en este PC.</p>${PERMS.map(([k, l, ds]) => `<div class="set-row"><div><div>${l}</div><div class="prog">${ds}</div></div><label class="switch"><input type="checkbox" ${p[k] === false ? "" : "checked"} onchange="send({a:'perm',id:'${id}',cap:'${k}',on:this.checked})"><span></span></label></div>`).join("")}
    <div class="row" style="justify-content:flex-end;margin-top:12px"><button class="btn pri" onclick="closeModal()">Listo</button></div>`);
};

// ===== Extras de Ajustes, banner de control y panel lateral =====
function settingsExtra() {
  const s = S.settings, sw = (k, l, d) => `<div class="set-row"><div><div>${l}</div><div class="prog">${d}</div></div><label class="switch"><input type="checkbox" ${s[k] ? "checked" : ""} onchange="setOpt('${k}',this.checked)"><span></span></label></div>`;
  return `<div class="grid" style="margin-top:var(--gap)"><div class="card w2"><h2>${ic("shield")}Privacidad y seguridad</h2>
    ${sw("showOnLAN", "Visible en la red local", "Si lo apagas (recomendado), solo se anuncia cuando abres la ventana «Permitir vincular». Tus equipos ya vinculados siguen conectándose.")}
    ${sw("allowBrowse", "Permitir explorar mis carpetas", "Otros equipos vinculados pueden ver y descargar archivos (según sus permisos).")}
    ${sw("confirmSensitive", "Confirmar acciones delicadas", "Pregunta aquí antes de apagar, reiniciar, borrar archivos o cerrar procesos pedidos desde otro equipo.")}
    <div class="set-row"><div><div>Silenciar notificaciones</div><div class="prog">De ${esc(s.quietFrom || "—")} a ${esc(s.quietTo || "—")}. Sigue llegando al historial.</div></div><div class="row"><input type="text" style="width:70px" placeholder="22:00" value="${esc(s.quietFrom || "")}" onchange="setOpt('quietFrom',this.value)"><input type="text" style="width:70px" placeholder="07:00" value="${esc(s.quietTo || "")}" onchange="setOpt('quietTo',this.value)"></div></div>
    <div class="set-row"><div><div>Apps silenciadas</div><div class="prog">Notificaciones del teléfono que no se muestran aquí (separadas por coma).</div></div><input type="text" style="max-width:240px" value="${esc((s.mutedApps || []).join(", "))}" onchange="setOpt('mutedApps',this.value.split(',').map(x=>x.trim()).filter(Boolean))"></div></div>
  <div class="card"><h2>${ic("eye")}Accesibilidad e idioma</h2>
    <div class="edit-row"><span>Tamaño de texto</span><input type="range" min="0.9" max="1.6" step="0.1" value="${s.fontScale || 1}" onchange="setOpt('fontScale',+this.value)"></div>
    ${sw("contrast", "Alto contraste", "Texto y bordes más marcados.")}${sw("speak", "Leer avisos en voz alta", "Los mensajes breves se dicen en voz alta.")}
    <div class="edit-row"><span>Idioma</span><select onchange="setOpt('lang',this.value)">${[["es", "Español"], ["en", "English"], ["pt", "Português"]].map(([k, l]) => `<option value="${k}" ${(s.lang || "es") === k ? "selected" : ""}>${l}</option>`).join("")}</select></div></div>
  ${S.prevVersion ? `<div class="card"><h2>${ic("refresh")}Versión anterior</h2><p class="prog">Si la actualización te da problemas, vuelve a la ${esc(S.prevVersion)}.</p><button class="btn" onclick="if(confirm('¿Volver a la versión anterior?'))send({a:'rollback'})">Volver a la versión anterior</button></div>` : ""}</div>`;
}
window.afterRender = () => {
  if (view === "settings" && !$("#extraSet")) { const d = document.createElement("div"); d.id = "extraSet"; d.innerHTML = settingsExtra(); $("#main").append(d); }
  if (view === "cmds" && !$("#extraBt") && (S.settings.buttons || []).length) { const d = document.createElement("div"); d.id = "extraBt"; d.innerHTML = `<h2 style="margin-top:20px">Mis botones</h2><div class="cmds">${S.settings.buttons.map((b, i) => `<button class="act" style="border-color:${b.color}" onclick="btRun(${i})"><span style="font-size:22px">${esc(b.icon)}</span><span>${esc(b.label)}</span></button>`).join("")}</div>`; $("#main").append(d); }
  if (view === "health" && !HL.t) hlLoad(); if (view !== "health" && HL.t) { clearTimeout(HL.t); HL.t = null; }
  renderDock(); i18nApply();
};
window.onState = () => {
  const s = S.settings, r = document.documentElement;
  document.body.style.zoom = s.fontScale && s.fontScale !== 1 ? s.fontScale : "";
  document.body.classList.toggle("hc", !!s.contrast);
  const c = (S.controlling || []);
  let b = $("#ctlLive");
  if (c.length) { if (!b) { b = document.createElement("div"); b.id = "ctlLive"; document.body.append(b); } b.innerHTML = `${ic("eye", 16)}<span>${esc(c.join(", "))} está controlando este PC</span><button class="btn sm bad" onclick="panic()">Pánico</button>`; } else if (b) b.remove();
};
window.speakToast = t => { if (S.settings && S.settings.speak && window.speechSynthesis) { const u = new SpeechSynthesisUtterance(t); u.lang = ({ en: "en-US", pt: "pt-BR" })[S.settings.lang] || "es-ES"; speechSynthesis.speak(u); } };

// Panel lateral fijo en pantallas anchas (equipos, reproductor y botones rápidos).
function renderDock() {
  let d = $("#dock"); if (!d) { d = document.createElement("aside"); d.id = "dock"; $("#app").append(d); }
  const ds = S.devices, np = online().find(x => x.media && (x.media.title || x.media.playing));
  const bt = (S.settings.buttons || []).slice(0, 6);
  d.innerHTML = `<h2>${ic("devices")}Equipos</h2>${ds.map(x => `<div class="row between" style="padding:6px 0"><span><span class="dot ${x.online ? "on" : ""}"></span>${esc(((devStyleOf(x.id) || {}).icon || "") + " " + x.name)}</span>${x.online ? `<span class="row" style="gap:4px"><button class="btn sm" title="Bloquear" onclick="cmd('${x.id}','lock')">${ic("lock", 12)}</button><button class="btn sm" title="Hacer sonar" onclick="cmd('${x.id}','ring')">${ic("ring", 12)}</button></span>` : ""}</div>`).join("") || `<div class="prog">Sin equipos.</div>`}
  ${np ? `<h2 style="margin-top:16px">${ic("play2")}Reproduciendo</h2><div class="prog">${esc(np.media.app)} · ${esc(np.name)}</div><div><b>${esc(np.media.title || "")}</b></div><div class="row" style="margin-top:8px"><button class="btn sm" onclick="cmd('${np.id}','prev')">${ic("left", 14)}</button><button class="btn sm pri" onclick="cmd('${np.id}','play')">${ic(np.media.playing ? "pause" : "play", 14)}</button><button class="btn sm" onclick="cmd('${np.id}','next')">${ic("right", 14)}</button></div>` : ""}
  ${bt.length ? `<h2 style="margin-top:16px">${ic("zap")}Rápidos</h2><div class="acts" style="grid-template-columns:repeat(3,1fr)">${bt.map((b, i) => `<button class="act" style="height:64px;font-size:11px" onclick="btRun(${i})"><span style="font-size:18px">${esc(b.icon)}</span><span>${esc(b.label)}</span></button>`).join("")}</div>` : ""}
  <button class="btn sm ghost" style="margin-top:16px" onclick="openSearch()">${ic("search", 14)}Buscar (Ctrl+K)</button>`;
}

// ===== Búsqueda global (Ctrl+K) =====
window.openSearch = () => {
  modal(`<input type="text" id="gq" placeholder="Busca equipos, comandos, apps, archivos, notificaciones, portapapeles…" autofocus><div id="gr" class="list" style="max-height:55vh;overflow:auto;margin-top:10px"></div>`);
  const run = () => {
    const q = $("#gq").value.trim().toLowerCase(), out = []; if (!q) { $("#gr").innerHTML = ""; return; }
    const has = t => String(t || "").toLowerCase().includes(q);
    VIEWS.forEach(([id, l]) => has(l) && out.push(["Pantalla", l, `go('${id}')`]));
    S.devices.forEach(d => has(d.name) && out.push(["Equipo", d.name + (d.online ? "" : " (desconectado)"), `closeModal();go('devices')`]));
    PHONE_CMDS.forEach(c => has(c[0]) && online().filter(d => d.platform === "android").forEach(d => out.push(["Comando", c[0] + " → " + d.name, `sendCmdArg('${d.id}','${c[1]}',${JSON.stringify(c[3] || "")});closeModal()`])));
    PC_CMDS.forEach(c => has(c[1]) && !["open_app_name", "keys", "open_url"].includes(c[0]) && out.push(["Este PC", c[1], `send({a:'local_cmd',c:'${c[0]}'});toast('Enviado');closeModal()`]));
    Object.entries(remoteApps || {}).forEach(([id, l]) => (l || []).forEach(a => has(a.name) && out.push(["App", a.name + " en " + devName(id), `openApp('${id}',${JSON.stringify(a.id)});closeModal()`])));
    S.transfers.forEach(t => has(t.name) && out.push(["Archivo", t.name, t.path ? `send({a:'reveal',path:${JSON.stringify(t.path)}});closeModal()` : "closeModal()"]));
    S.notifs.forEach(n => (has(n.title) || has(n.text) || has(n.app)) && out.push(["Notificación", (n.title || n.app) + ": " + (n.text || ""), `closeModal();go('notifs')`]));
    S.clip.forEach(c => has(c.text) && out.push(["Portapapeles", c.text.slice(0, 80), `send({a:'clip_copy',text:${JSON.stringify(c.text)}});toast('Copiado');closeModal()`]));
    (S.readlater || []).forEach(r => (has(r.title) || has(r.url)) && out.push(["Leer después", r.title || r.url, `closeModal();go('later')`]));
    (S.settings.routines || []).forEach(r => has(r.name) && out.push(["Rutina", r.name, `send({a:'routine_run',id:'${r.id}'});closeModal()`]));
    (S.settings.buttons || []).forEach((b, i) => has(b.label) && out.push(["Botón", b.label, `btRun(${i});closeModal()`]));
    $("#gr").innerHTML = out.slice(0, 40).map(([k, t, a]) => `<div class="it" style="cursor:pointer" onclick="${esc(a)}"><span class="pill">${k}</span><div class="grow">${esc(t)}</div></div>`).join("") || `<div class="empty">Sin resultados.</div>`;
  };
  $("#gq").oninput = run; $("#gq").focus();
  online().filter(d => d.platform === "android").forEach(d => { if (remoteApps[d.id] === undefined) { remoteApps[d.id] = null; send({ a: "apps_req", id: d.id }); } });
};
addEventListener("keydown", e => {
  if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === "k") { e.preventDefault(); openSearch(); return; }
  const t = e.target, typing = t && (t.tagName === "INPUT" || t.tagName === "TEXTAREA" || t.tagName === "SELECT" || t.isContentEditable);
  if (typing || e.ctrlKey || e.metaKey) return;
  if (e.key === "/") { e.preventDefault(); openSearch(); return; }
  // Alt+1…9: ir a la sección n-ésima del menú; Alt+0: Ajustes
  if (e.altKey && /^[0-9]$/.test(e.key)) {
    const ids = [...document.querySelectorAll("#nav [data-v]")].map(n => n.dataset.v);
    const v = e.key === "0" ? "settings" : ids[+e.key - 1];
    if (v) { e.preventDefault(); go(v); }
  }
});
window.exportLog = () => {
  const names = Object.fromEntries(S.devices.map(d => [d.id, d.name]));
  const lines = [`Syncro ${S.version || ""} · ${navigator.userAgent}`, `Generado: ${new Date().toISOString()}`, "", "== Equipos ==",
    ...S.devices.map(d => `${d.name} · ${d.platform} · ${d.online ? "en línea " + (d.rtt ?? "") + " ms " + (d.via || "") : "sin conexión"}`), "", "== Últimos eventos ==",
    ...(S.activity || []).slice(0, 200).map(a => `${new Date(a.ts * 1000).toISOString()} · ${names[a.peer] || a.peer || "Este PC"} · ${a.kind} · ${a.detail || ""}`)];
  const a = document.createElement("a");
  a.href = URL.createObjectURL(new Blob([lines.join("\n")], { type: "text/plain" }));
  a.download = "syncro-registro.txt"; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 2000);
};

// ===== Vídeo H.264 (pantalla del teléfono) y cámara =====
let vdec = null, vgot = false, camBusy = false;
window.resetVideo = () => { try { vdec && vdec.close(); } catch (e) { } vdec = null; vgot = false; };
window.onBin = u => {
  const kind = u[1], n = u[2], peer = new TextDecoder().decode(u.subarray(3, 3 + n)), body = u.subarray(3 + n);
  if (kind === 5) { // cámara (JPEG)
    if (camBusy || !$("#camCv")) return; camBusy = true;
    createImageBitmap(new Blob([body], { type: "image/jpeg" })).then(bm => { const cv = $("#camCv"); if (cv) { if (cv.width !== bm.width) { cv.width = bm.width; cv.height = bm.height; } cv.getContext("2d").drawImage(bm, 0, 0); } bm.close(); camBusy = false; }).catch(() => camBusy = false);
    return;
  }
  if (kind !== 4 || !viewer || viewer.id !== peer || !window.VideoDecoder) return;
  const key = body[0] === 1, nal = body.subarray(1);
  try {
    if (!vdec) {
      vdec = new VideoDecoder({
        output: f => { const cv = $("#cv"); if (cv) { if (cv.width !== f.displayWidth || cv.height !== f.displayHeight) { cv.width = f.displayWidth; cv.height = f.displayHeight; } cv.getContext("2d").drawImage(f, 0, 0); if (!viewer.frames) { viewer.w = f.displayWidth; viewer.h = f.displayHeight; viewer.frames = 1; renderRemoteSide(); } } f.close(); },
        error: () => { vdec = null; vgot = false; if (viewer) send({ a: "view", id: viewer.id, on: true, maxW: 1080, codec: "jpeg" }); },
      });
      vdec.configure({ codec: "avc1.42002A", optimizeForLatency: true });
    }
    if (!vgot && !key) return; vgot = true;
    vdec.decode(new EncodedVideoChunk({ type: key ? "key" : "delta", timestamp: Math.round(performance.now() * 1000), data: nal }));
  } catch (e) { vdec = null; vgot = false; }
};


// ===== Televisor (Android TV / Google TV, protocolo oficial de control remoto) =====
const TVUI = { found: null, scanning: false, pairing: {}, code: {}, txt: {}, name: "", host: "", sel: "", tried: {}, mac: {} };
const TV_APPS = { "com.google.android.youtube.tv": "YouTube", "com.netflix.ninja": "Netflix", "com.disney.disneyplus": "Disney+", "com.amazon.amazonvideo.livingroom": "Prime Video",
  "com.spotify.tv.android": "Spotify", "com.google.android.tvlauncher": "Pantalla de inicio", "com.android.tv.settings": "Ajustes", "com.hbo.hbonow": "Max", "com.wbd.stream": "Max" };
const tvAppName = p => p ? (TV_APPS[p] || p.split(".").slice(-2).join(".")) : "";
const TV_LAUNCH = [["YouTube", "https://www.youtube.com"], ["Netflix", "https://www.netflix.com/title"], ["Disney+", "https://www.disneyplus.com"], ["Prime Video", "https://app.primevideo.com"], ["Max", "https://play.max.com"], ["Spotify", "https://open.spotify.com"]];
const tvKeyBtn = (id, k, label, cls = "") => `<button class="btn ${cls}" onclick="tvKey('${id}','${k}')">${label}</button>`;
V2.tv = () => {
  const tvs = S.tvs || [];
  if (!tvs.some(t => t.id === TVUI.sel)) TVUI.sel = (tvs.find(t => t.paired) || tvs[0] || {}).id || "";
  tvs.filter(t => t.paired && !t.online && !(Date.now() - (TVUI.tried[t.id] || 0) < 30000)).forEach(t => { TVUI.tried[t.id] = Date.now(); send({ a: "tv_send", id: t.id, k: "connect" }); });
  const add = `<div class="card w2"><h2>${ic("screen")}Añadir televisor</h2>
    <p class="prog">Funciona con Android TV y Google TV (TCL, Sony, Philips, Xiaomi…). No hay que instalar nada en la TV: enciéndela, conéctala a la misma red y emparéjala una vez con el código que muestra la pantalla.</p>
    <div class="row wrap" style="margin:8px 0"><button class="btn" onclick="tvScan()">${TVUI.scanning ? "Buscando…" : "Buscar en la red"}</button></div>
    ${(TVUI.found || []).map(f => `<div class="row between" style="padding:6px 0"><span>${esc(f.name)} <span class="prog">${esc(f.host)}</span></span><button class="btn sm pri" onclick="tvAdd('${esc(f.name).replace(/'/g, "&#39;")}','${esc(f.host)}')">Añadir</button></div>`).join("") || (TVUI.found ? `<div class="prog">No se encontró ninguna TV. Escribe su IP (en la TV: Ajustes → Red).</div>` : "")}
    <div class="row wrap" style="margin-top:8px"><input type="text" id="tvName" placeholder="Nombre (ej. TV living)" value="${esc(TVUI.name)}" oninput="TVUI.name=this.value" style="max-width:200px"><input type="text" id="tvHost" placeholder="IP de la TV, ej. 192.168.1.50" value="${esc(TVUI.host)}" oninput="TVUI.host=this.value" style="max-width:240px"><button class="btn pri" onclick="tvAdd(TVUI.name,TVUI.host)">Añadir</button></div></div>`;
  const cards = tvs.map(t => {
    const st = t.st || {}, id = t.id;
    const head = `<div class="row between"><h2>${ic("screen")}${esc(t.name)} <span class="prog">${esc(t.host)}${st.model ? " · " + esc(st.model) : ""}</span></h2><button class="btn sm bad" onclick="tvDel('${id}')">Quitar</button></div>`;
    if (!t.paired) {
      const ph = TVUI.pairing[id];
      return `<div class="card w2">${head}${ph === "code"
        ? `<p class="prog">Mira la pantalla de la TV: aparece un código de 6 caracteres (números y letras A–F). Escríbelo aquí.</p><div class="row"><input type="text" id="tvCode${id}" maxlength="6" placeholder="Código" value="${esc(TVUI.code[id] || "")}" oninput="TVUI.code['${id}']=this.value" style="max-width:140px;text-transform:uppercase"><button class="btn pri" onclick="tvCode('${id}')">Confirmar</button><button class="btn" onclick="tvPair('${id}')">Pedir otro código</button></div>`
        : `<p class="prog">Aún no está emparejada. Enciende la TV y pulsa Emparejar.</p><button class="btn pri" onclick="tvPair('${id}')">${ph === "starting" ? "Conectando…" : "Emparejar"}</button>`}</div>`;
    }
    const pills = [];
    if (t.online) {
      pills.push([st.on ? "TV encendida" : "TV apagada / en espera", st.on]);
      if (st.hasVol) pills.push([st.muted ? "Sonido silenciado" : `Volumen ${st.vol}${st.volMax ? " / " + st.volMax : ""}`, st.muted]);
      if (st.app) pills.push(["En: " + tvAppName(st.app), true]);
    } else pills.push(["Sin conexión (¿TV apagada o en otra red?)", false]);
    const ph = pills.map(([x, on]) => `<span class="spill"><i class="${on ? "on" : ""}"></i>${esc(x)}</span>`).join("");
    return `<div class="card w2">${head}<div class="row wrap" style="gap:6px;margin-bottom:10px">${ph}</div>
      <div class="row wrap" style="gap:8px">${tvKeyBtn(id, "power", "⏻ Encender/apagar", "bad")}${tvKeyBtn(id, "home", "Inicio")}${tvKeyBtn(id, "back", "Atrás")}${tvKeyBtn(id, "menu", "Menú")}${tvKeyBtn(id, "settings", "Ajustes")}${tvKeyBtn(id, "tv_input", "Entrada")}</div>
      <div style="display:grid;grid-template-columns:repeat(3,64px);gap:8px;margin:14px 0;justify-content:center">
        <span></span>${tvKeyBtn(id, "up", "▲")}<span></span>${tvKeyBtn(id, "left", "◀")}${tvKeyBtn(id, "ok", "OK", "pri")}${tvKeyBtn(id, "right", "▶")}<span></span>${tvKeyBtn(id, "down", "▼")}<span></span></div>
      <div class="row wrap" style="gap:8px">${tvKeyBtn(id, "vol_down", "Vol −")}${tvKeyBtn(id, "mute", "Silencio")}${tvKeyBtn(id, "vol_up", "Vol +")}${tvKeyBtn(id, "ch_down", "Canal −")}${tvKeyBtn(id, "ch_up", "Canal +")}
        ${tvKeyBtn(id, "prev", "⏮")}${tvKeyBtn(id, "rewind", "⏪")}${tvKeyBtn(id, "play_pause", "⏯")}${tvKeyBtn(id, "ffwd", "⏩")}${tvKeyBtn(id, "next", "⏭")}</div>
      <div class="row wrap" style="gap:8px;margin-top:10px">${["hdmi1", "hdmi2", "hdmi3", "hdmi4"].map((k, i) => tvKeyBtn(id, k, "HDMI " + (i + 1))).join("")}</div>
      <div class="row" style="margin-top:12px"><input type="text" id="tvTxt${id}" placeholder="Escribir en la TV (búsquedas, contraseñas…)" value="${esc(TVUI.txt[id] || "")}" oninput="TVUI.txt['${id}']=this.value" onkeydown="if(event.key==='Enter')tvText('${id}')"><button class="btn" onclick="tvText('${id}')">Enviar</button></div>
      <div class="row wrap" style="gap:8px;margin-top:10px">${TV_LAUNCH.map(([n, l]) => `<button class="btn sm" onclick="tvLaunch('${id}','${l}')">${n}</button>`).join("")}</div>
      <div class="row" style="margin-top:10px"><input type="text" id="tvMac${id}" placeholder="MAC para encender por red (se detecta sola)" value="${esc(TVUI.mac[id] ?? (t.mac || ""))}" oninput="TVUI.mac['${id}']=this.value" style="max-width:300px"><button class="btn" onclick="send({a:'tv_mac',id:'${id}',mac:TVUI.mac['${id}'] ?? ''});delete TVUI.mac['${id}']">Guardar MAC</button>${t.mac ? `<button class="btn pri" onclick="send({a:'tv_wake',id:'${id}'})">Encender por red</button>` : ""}</div>
      <p class="prog" style="margin-top:8px">Atajos con esta pantalla abierta: flechas, Enter = OK, Esc = Atrás, + / − = volumen, M = silencio.</p></div>`;
  }).join("");
  return `<div class="row between"><div><h1>Televisor</h1><p class="sub">Controla tu Android TV desde aquí, sin instalar nada en la TV.</p></div></div><div class="grid">${cards}${add}</div>`;
};
window.tvKey = (id, k) => send({ a: "tv_send", id, k: "key", arg: k });
window.tvText = id => { const v = (TVUI.txt[id] || "").trim(); if (v) { send({ a: "tv_send", id, k: "text", arg: v }); TVUI.txt[id] = ""; const el = $("#tvTxt" + id); if (el) el.value = ""; } };
window.tvLaunch = (id, l) => send({ a: "tv_send", id, k: "launch", arg: l });
window.tvScan = () => { TVUI.scanning = true; TVUI.found = null; render(); send({ a: "tv_scan" }); };
window.tvAdd = (name, host) => send({ a: "tv_add", name, host });
window.tvDel = id => { if (confirm("¿Quitar esta TV? Tendrás que emparejarla de nuevo.")) send({ a: "tv_del", id }); };
window.tvPair = id => { TVUI.pairing[id] = "starting"; render(); send({ a: "tv_pair", id }); };
window.tvCode = id => send({ a: "tv_code", id, code: (TVUI.code[id] || "").trim() });
window.onTvFound = m => { TVUI.scanning = false; TVUI.found = m.list || []; if (view === "tv") render(); };
window.onTvRes = m => {
  if (m.op === "pair") { TVUI.pairing[m.id] = m.ok ? "code" : null; if (!m.ok) toast(m.err); render(); }
  else if (m.op === "code") { TVUI.pairing[m.id] = null; TVUI.code[m.id] = ""; toast(m.ok ? "TV emparejada" : m.err); render(); }
  else if (m.op === "mac") toast(m.ok ? "MAC guardada" : m.err);
  else if (m.op === "wake") { if (!m.ok) toast(m.err); }
  else if (m.op === "add") { if (m.ok) { TVUI.name = TVUI.host = ""; toast("TV añadida"); } else toast(m.err); render(); }
  else if (!m.ok) { delete TVUI.tried[m.id]; toast(m.err); }
};
addEventListener("keydown", e => {
  if (view !== "tv" || e.ctrlKey || e.metaKey || e.altKey) return;
  const t = e.target; if (t && (t.tagName === "INPUT" || t.tagName === "TEXTAREA" || t.tagName === "SELECT")) return;
  const tv = (S.tvs || []).find(x => x.id === TVUI.sel && x.paired); if (!tv) return;
  const k = { ArrowUp: "up", ArrowDown: "down", ArrowLeft: "left", ArrowRight: "right", Enter: "ok", Escape: "back", "+": "vol_up", "=": "vol_up", "-": "vol_down", m: "mute", M: "mute" }[e.key];
  if (k) { e.preventDefault(); tvKey(tv.id, k); }
});

// ===== Carpeta sincronizada =====
V2.sync = () => {
  const y = S.sync || {}, on = !!y.on;
  const when = t => t ? new Date(t * 1000).toLocaleString([], { day: "2-digit", month: "2-digit", hour: "2-digit", minute: "2-digit" }) : "—";
  const phones = S.devices.filter(d => d.caps && d.caps.sync);
  return `<div class="row between"><div><h1>Carpeta sincronizada</h1><p class="sub">Lo que pongas en esta carpeta aparece en tus teléfonos y tablets, y al revés.</p></div>
    <label class="row" style="gap:8px"><span>${on ? "Activada" : "Desactivada"}</span><input type="checkbox" ${on ? "checked" : ""} onchange="send({a:'sync_set',on:this.checked,dir:''})"></label></div>
  <div class="grid"><div class="card w2"><h2>${ic("folder")}Carpeta</h2>
    <div class="row"><input type="text" id="syDir" value="${esc(y.dir || "")}" style="flex:1"><button class="btn" onclick="send({a:'sync_set',on:true,dir:$('#syDir').value})">Usar esta</button><button class="btn pri" onclick="send({a:'sync_open'})">Abrir carpeta</button></div>
    <p class="prog" style="margin-top:8px">${on ? `${y.files || 0} archivos · última recepción: ${when(y.last)}${y.pending ? ` · ${y.pending} en camino` : ""}` : "Actívala para empezar."}${y.err ? ` · <span style="color:var(--bad)">${esc(y.err)}</span>` : ""}</p>
    <p class="prog">Gana la versión más reciente. Lo reemplazado o borrado se guarda 30 días en la subcarpeta oculta <span class="mono">.syncro\\anteriores</span>. Se revisa cada 15 s.</p>
    ${on ? `<button class="btn sm" onclick="send({a:'sync_now'});toast('Sincronizando…')">Sincronizar ahora</button>` : ""}</div>
  <div class="card"><h2>${ic("phone")}Equipos</h2>${phones.map(d => `<div class="row between" style="padding:4px 0"><span>${esc(d.name)}</span><span class="prog">${d.online ? "conectado" : "sin conexión"}</span></div>`).join("") || `<div class="empty">Ningún equipo con Syncro 2.7 o superior. Actívala también en el teléfono: Más → Carpeta sincronizada.</div>`}</div>
  <div class="card w2"><h2>${ic("refresh")}Actividad</h2>${(y.log || []).map(l => `<div class="row between" style="padding:4px 0;border-bottom:1px solid var(--line)"><span class="mono">${esc(l.n)}</span><span class="prog">${esc(l.k)} · ${when(l.ts)}</span></div>`).join("") || `<div class="empty">Sin movimientos todavía.</div>`}</div></div>`;
};
