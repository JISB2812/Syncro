package main

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
)

// ---------- permisos por equipo ----------

// Capacidades que se pueden conceder o quitar a cada equipo vinculado.
var permNames = []string{"control", "files", "clip", "notif", "browse", "health"}

func (e *Engine) allowed(p *Peer, cap string) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	if v, ok := p.Perms[cap]; ok {
		return v
	}
	return true
}

func (e *Engine) SetPerm(id, cap string, on bool) {
	e.mu.Lock()
	if p := e.peers[id]; p != nil {
		if p.Perms == nil {
			p.Perms = map[string]bool{}
		}
		p.Perms[cap] = on
	}
	e.mu.Unlock()
	e.savePeers()
	e.ui.Push()
}

var sensitiveCmds = map[string]bool{"shutdown": true, "restart": true, "hibernate": true, "logoff": true, "sleep": true, "empty_bin": true}

// confirmSensitive pide confirmación en este equipo antes de una acción delicada.
func (e *Engine) confirmSensitive(s *Session, what string) bool {
	if !e.set.ConfirmSensitive {
		return true
	}
	return confirmBox("Syncro", fmt.Sprintf("%s pide: %s\n\n¿Permitir?", s.Peer.Name, what))
}

// ---------- registro de actividad y botón de pánico ----------

type actStore struct {
	mu   sync.Mutex
	list []Msg
}

func (e *Engine) logAct(peer, kind, detail string) {
	m := Msg{"ts": time.Now().Unix(), "peer": peer, "kind": kind, "detail": detail}
	e.act.mu.Lock()
	e.act.list = append([]Msg{m}, e.act.list...)
	if len(e.act.list) > 300 {
		e.act.list = e.act.list[:300]
	}
	b, _ := json.Marshal(e.act.list)
	e.act.mu.Unlock()
	os.WriteFile(filepath.Join(e.dir, "activity.json"), b, 0600)
	e.ui.PushThrottled()
}

func (e *Engine) loadAct() {
	if b, err := os.ReadFile(filepath.Join(e.dir, "activity.json")); err == nil {
		json.Unmarshal(b, &e.act.list)
	}
}

func (e *Engine) actList() []Msg {
	e.act.mu.Lock()
	defer e.act.mu.Unlock()
	if e.act.list == nil {
		return []Msg{}
	}
	return append([]Msg(nil), e.act.list...)
}

// controllers: nombres de los equipos que ahora mismo controlan este PC.
func (e *Engine) controllers() []string {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.controllersLocked()
}

func (e *Engine) controllersLocked() []string {
	out := []string{}
	now := time.Now().UnixMilli()
	for _, s := range e.sessions {
		if s.streaming.Load() || now-s.lastIn.Load() < 4000 {
			out = append(out, s.Peer.Name)
		}
	}
	sort.Strings(out)
	return out
}

// Panic corta todo control remoto de inmediato y lo desactiva hasta que lo vuelvas a activar.
func (e *Engine) Panic() {
	e.mu.Lock()
	e.set.AllowControl = false
	for _, s := range e.sessions {
		s.streaming.Store(false)
		s.C.Send(Msg{"t": "scr_denied"})
		s.C.Send(Msg{"t": "scr_stop"})
	}
	e.mu.Unlock()
	kvmStop()
	e.saveSettings()
	e.logAct("", "panic", "Control remoto desactivado con el botón de pánico")
	showToast("Syncro", "Control remoto desactivado. Actívalo de nuevo en Ajustes.")
	e.ui.Push()
}

// ---------- RPC entre equipos ----------

func (e *Engine) onRpc(s *Session, m Msg) {
	id, op := m.S("id"), m.S("op")
	a, _ := m["a"].(map[string]any)
	go func() {
		d, err := e.doRpc(s, op, Msg(a))
		res := Msg{"t": "rpc_res", "id": id, "op": op, "ok": err == nil}
		if err != nil {
			res["err"] = err.Error()
		} else {
			res["d"] = d
		}
		s.C.Send(res)
	}()
}

func (e *Engine) doRpc(s *Session, op string, a Msg) (any, error) {
	need := map[string]string{"fs_roots": "browse", "fs_list": "browse", "fs_get": "browse", "fs_del": "browse", "fs_ren": "browse", "fs_mkdir": "browse",
		"health": "health", "proc_kill": "control", "diag": "health"}[op]
	if need != "" && (!e.allowed(s.Peer, need) || (need == "control" && !e.set.AllowControl) || (need == "browse" && !e.set.AllowBrowse)) {
		e.logAct(s.Peer.Name, "denegado", op)
		return nil, fmt.Errorf("permiso")
	}
	switch op {
	case "fs_roots":
		return fsRoots(), nil
	case "fs_list":
		e.logAct(s.Peer.Name, "explorar", a.S("path"))
		return fsList(a.S("path"))
	case "fs_get":
		p := a.S("path")
		e.logAct(s.Peer.Name, "descarga", p)
		go e.SendPath(s.Peer.ID, p, false)
		return Msg{"name": filepath.Base(p)}, nil
	case "fs_del":
		if !e.confirmSensitive(s, "borrar "+a.S("path")) {
			return nil, fmt.Errorf("rechazado")
		}
		e.logAct(s.Peer.Name, "borrar", a.S("path"))
		return nil, trashPath(a.S("path"))
	case "fs_ren":
		p := a.S("path")
		nn := filepath.Base(a.S("name"))
		if nn == "" || nn == "." || strings.ContainsAny(nn, `<>:"|?*`) {
			return nil, fmt.Errorf("nombre inválido")
		}
		e.logAct(s.Peer.Name, "renombrar", p+" → "+nn)
		return nil, os.Rename(p, filepath.Join(filepath.Dir(p), nn))
	case "fs_mkdir":
		e.logAct(s.Peer.Name, "carpeta", a.S("path"))
		return nil, os.MkdirAll(a.S("path"), 0755)
	case "health":
		return healthInfo(), nil
	case "proc_kill":
		if !e.confirmSensitive(s, fmt.Sprintf("cerrar el proceso %d", a.I("pid"))) {
			return nil, fmt.Errorf("rechazado")
		}
		e.logAct(s.Peer.Name, "cerrar proceso", fmt.Sprint(a.I("pid")))
		return nil, killProc(int(a.I("pid")))
	case "diag":
		return e.diagnose(), nil
	case "tv_list", "tv_run":
		// Relé de TV: un equipo fuera de casa (por Tailscale) controla las TV de la casa a través de este PC.
		if !e.allowed(s.Peer, "control") {
			e.logAct(s.Peer.Name, "denegado", op)
			return nil, fmt.Errorf("permiso")
		}
		if op == "tv_list" {
			return e.TVList(), nil
		}
		id, kind, arg := a.S("tv"), a.S("kind"), a.S("arg")
		if kind != "key" && kind != "long_start" && kind != "long_end" {
			e.logAct(s.Peer.Name, "TV", kind+" "+arg)
		}
		if kind == "wake" {
			return nil, e.TVWake(id)
		}
		return nil, e.TVSend(id, kind, arg)
	}
	return nil, fmt.Errorf("operación desconocida")
}

type fsEntry struct {
	N string `json:"n"`
	D bool   `json:"d"`
	S int64  `json:"s"`
	M int64  `json:"m"`
}

func fsList(path string) (any, error) {
	if path == "" {
		return nil, fmt.Errorf("ruta vacía")
	}
	ents, err := os.ReadDir(path)
	if err != nil {
		return nil, err
	}
	out := make([]fsEntry, 0, len(ents))
	for _, en := range ents {
		fi, err := en.Info()
		if err != nil {
			continue
		}
		out = append(out, fsEntry{en.Name(), en.IsDir(), fi.Size(), fi.ModTime().Unix()})
		if len(out) >= 3000 {
			break
		}
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].D != out[j].D {
			return out[i].D
		}
		return strings.ToLower(out[i].N) < strings.ToLower(out[j].N)
	})
	return Msg{"path": path, "list": out}, nil
}

func fsRoots() any {
	h, _ := os.UserHomeDir()
	roots := []Msg{}
	for _, n := range []string{"Desktop", "Documents", "Downloads", "Pictures", "Videos", "Music"} {
		p := filepath.Join(h, n)
		if st, err := os.Stat(p); err == nil && st.IsDir() {
			roots = append(roots, Msg{"n": n, "p": p})
		}
	}
	for _, d := range drives() {
		roots = append(roots, Msg{"n": d, "p": d})
	}
	return Msg{"roots": roots}
}

// ---------- diagnóstico ----------

type diagItem struct {
	K   string `json:"k"`
	Ok  bool   `json:"ok"`
	Msg string `json:"msg"`
	Fix string `json:"fix,omitempty"`
}

func (e *Engine) diagnose() Msg {
	items := []diagItem{}
	add := func(k string, ok bool, msg, fix string) { items = append(items, diagItem{k, ok, msg, fix}) }
	if ok, msg := portListening(Port); ok {
		add("Puerto 47800", true, "Syncro escucha conexiones.", "")
	} else {
		add("Puerto 47800", false, msg, "reiniciar")
	}
	if fw, known := firewallOK(); known {
		if fw {
			add("Firewall de Windows", true, "Hay una regla que permite a Syncro recibir conexiones.", "")
		} else {
			add("Firewall de Windows", false, "No hay regla para Syncro: otros equipos podrían no conectarse por la red local.", "firewall")
		}
	}
	ts := tailscaleState()
	switch {
	case ts == nil || !ts.B("installed"):
		add("Tailscale", false, "No está instalado: sin él no hay conexión fuera de casa.", "")
	case !ts.B("running"):
		add("Tailscale", false, "Está detenido o sin sesión iniciada.", "tailscale")
	default:
		add("Tailscale", true, "Activo ("+ts.S("ip")+").", "")
	}
	if r := inputBlockedReason(); r != "" {
		add("Control del PC", false, "Windows impide controlar la ventana activa ("+r+").", "elevar")
	} else {
		add("Control del PC", true, "Se puede simular teclado y ratón.", "")
	}
	e.mu.Lock()
	peers := make([]*Peer, 0, len(e.peers))
	for _, p := range e.peers {
		peers = append(peers, p)
	}
	for _, p := range peers {
		s := e.sessions[p.ID]
		switch {
		case s == nil && len(p.Addrs) == 0:
			add(p.Name, false, "Sin direcciones conocidas. Ábrelo en ese equipo para que se anuncie.", "")
		case s == nil:
			add(p.Name, false, "Desconectado (última vez hace "+ago(p.LastSeen)+"). Comprueba que Syncro esté abierto y en la misma red o en Tailscale.", "")
		default:
			rtt := s.rtt.Load()
			via := "red local"
			if isTailscale(s.C.RemoteIP()) {
				via = "Tailscale"
			}
			add(p.Name, rtt < 250, fmt.Sprintf("Conectado por %s · %d ms.", via, rtt), "")
		}
	}
	e.mu.Unlock()
	items = append(items, e.selfTest()...)
	return Msg{"items": items, "ver": AppVersion, "os": osName()}
}

func ago(ts int64) string {
	if ts == 0 {
		return "mucho tiempo"
	}
	d := time.Since(time.Unix(ts, 0))
	switch {
	case d < time.Hour:
		return fmt.Sprintf("%d min", int(d.Minutes()))
	case d < 48*time.Hour:
		return fmt.Sprintf("%d h", int(d.Hours()))
	}
	return fmt.Sprintf("%d d", int(d.Hours()/24))
}

func (e *Engine) actListLocked() []Msg   { return e.actList() }
func (e *Engine) rlListLocked() []RLItem { return e.rlList(false) }

// SetGuest convierte un equipo en invitado: solo archivos y portapapeles, y se revoca solo
// pasadas `hours` horas. hours<=0 lo devuelve a equipo normal (sin caducidad ni restricciones).
func (e *Engine) SetGuest(id string, hours int) {
	e.mu.Lock()
	if p := e.peers[id]; p != nil {
		if hours <= 0 {
			p.Expires, p.Perms = 0, nil
		} else {
			p.Expires = time.Now().Add(time.Duration(hours) * time.Hour).Unix()
			p.Perms = map[string]bool{"control": false, "browse": false, "health": false, "notif": false, "files": true, "clip": true}
		}
	}
	e.mu.Unlock()
	e.savePeers()
	e.ui.Push()
}

func (e *Engine) guestSweeper() {
	for range time.Tick(20 * time.Second) {
		now := time.Now().Unix()
		var gone []string
		e.mu.Lock()
		for id, p := range e.peers {
			if p.Expires > 0 && p.Expires <= now {
				gone = append(gone, id)
			}
		}
		e.mu.Unlock()
		for _, id := range gone {
			e.logAct(id, "invitado caducado", "Se revocó la vinculación temporal")
			e.Unpair(id)
		}
	}
}
