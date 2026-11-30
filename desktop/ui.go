package main

import (
	"embed"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io/fs"
	"net"
	"net/http"
	"os"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/gorilla/websocket"
	qrcode "github.com/skip2/go-qrcode"
)

//go:embed web
var webFS embed.FS

const UIPort = 47801

type UIHub struct {
	e       *Engine
	token   string
	mu      sync.Mutex
	clients map[*wsClient]bool
	pending bool
	cam     camHub
}

type wsClient struct {
	c  *websocket.Conn
	mu sync.Mutex
}

func (w *wsClient) write(t int, b []byte) error {
	w.mu.Lock()
	defer w.mu.Unlock()
	w.c.SetWriteDeadline(time.Now().Add(5 * time.Second))
	return w.c.WriteMessage(t, b)
}

func NewUIHub(e *Engine) *UIHub {
	tok := randomToken()
	if t := os.Getenv("SYNCRO_UI_TOKEN"); t != "" {
		tok = t // solo para pruebas de la interfaz
	}
	return &UIHub{e: e, token: tok, clients: map[*wsClient]bool{}}
}

func (h *UIHub) URL() string { return fmt.Sprintf("http://127.0.0.1:%d/?k=%s", UIPort, h.token) }

func (h *UIHub) each(f func(*wsClient)) {
	h.mu.Lock()
	cs := make([]*wsClient, 0, len(h.clients))
	for c := range h.clients {
		cs = append(cs, c)
	}
	h.mu.Unlock()
	for _, c := range cs {
		f(c)
	}
}

func (h *UIHub) Event(m Msg) {
	if h == nil {
		return
	}
	b, _ := json.Marshal(m)
	h.each(func(c *wsClient) { c.write(websocket.TextMessage, b) })
}

func (h *UIHub) Push() {
	if h == nil {
		return
	}
	h.Event(h.e.State())
}

func (h *UIHub) PushThrottled() {
	if h == nil {
		return
	}
	h.mu.Lock()
	if h.pending {
		h.mu.Unlock()
		return
	}
	h.pending = true
	h.mu.Unlock()
	time.AfterFunc(300*time.Millisecond, func() {
		h.mu.Lock()
		h.pending = false
		h.mu.Unlock()
		h.Push()
	})
}

func (h *UIHub) SendFrame(peer string, jpg []byte) {
	if h == nil {
		return
	}
	buf := make([]byte, 0, len(jpg)+1+len(peer))
	buf = append(buf, byte(len(peer)))
	buf = append(buf, peer...)
	buf = append(buf, jpg...)
	h.each(func(c *wsClient) { c.write(websocket.BinaryMessage, buf) })
}

// SendBin reenvía vídeo H.264 o cámara: [0xFF][tipo][len][equipo][carga].
func (h *UIHub) SendBin(kind byte, peer string, payload []byte) {
	if h == nil {
		return
	}
	buf := make([]byte, 0, len(payload)+3+len(peer))
	buf = append(buf, 0xFF, kind, byte(len(peer)))
	buf = append(buf, peer...)
	buf = append(buf, payload...)
	if kind == FrameCam {
		h.camSet(peer, payload)
	}
	h.each(func(c *wsClient) { c.write(websocket.BinaryMessage, buf) })
}

func (h *UIHub) authed(r *http.Request) bool {
	if r.URL.Query().Get("k") == h.token {
		return true
	}
	ck, err := r.Cookie("sk")
	return err == nil && ck.Value == h.token
}

func (h *UIHub) Serve() error {
	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", UIPort))
	if err != nil {
		return err
	}
	sub, _ := fs.Sub(webFS, "web")
	static := http.FileServer(http.FS(sub))
	up := websocket.Upgrader{CheckOrigin: func(r *http.Request) bool {
		o := r.Header.Get("Origin")
		return o == "" || o == fmt.Sprintf("http://127.0.0.1:%d", UIPort)
	}}
	mux := http.NewServeMux()
	mux.HandleFunc("/", func(w http.ResponseWriter, r *http.Request) {
		if !h.authed(r) {
			http.Error(w, "Abre Syncro desde el ícono de la bandeja.", 403)
			return
		}
		if r.URL.Query().Get("k") == h.token {
			http.SetCookie(w, &http.Cookie{Name: "sk", Value: h.token, Path: "/", HttpOnly: true, SameSite: http.SameSiteStrictMode})
		}
		w.Header().Set("Cache-Control", "no-store")
		static.ServeHTTP(w, r)
	})
	mux.HandleFunc("/ws", func(w http.ResponseWriter, r *http.Request) {
		if !h.authed(r) {
			http.Error(w, "no", 403)
			return
		}
		c, err := up.Upgrade(w, r, nil)
		if err != nil {
			return
		}
		c.SetReadLimit(4 << 20)
		wc := &wsClient{c: c}
		h.mu.Lock()
		h.clients[wc] = true
		h.mu.Unlock()
		b, _ := json.Marshal(h.e.State())
		wc.write(websocket.TextMessage, b)
		for {
			_, data, err := c.ReadMessage()
			if err != nil {
				break
			}
			var m Msg
			if json.Unmarshal(data, &m) == nil {
				go h.command(wc, m)
			}
		}
		h.mu.Lock()
		delete(h.clients, wc)
		h.mu.Unlock()
		c.Close()
	})
	mux.HandleFunc("/cam.mjpg", func(w http.ResponseWriter, r *http.Request) {
		if !h.authed(r) {
			http.Error(w, "no", 403)
			return
		}
		h.serveCam(w, r)
	})
	// Subida de un archivo (cuerpo crudo, streaming) para enviarlo a un equipo.
	mux.HandleFunc("/api/upload", func(w http.ResponseWriter, r *http.Request) {
		if !h.authed(r) || r.Method != http.MethodPost {
			http.Error(w, "no", 403)
			return
		}
		q := r.URL.Query()
		size, _ := strconv.ParseInt(q.Get("size"), 10, 64)
		err := h.e.SendStream(q.Get("dev"), q.Get("name"), q.Get("rel"), size, r.Body, q.Get("open") == "1")
		if err != nil {
			http.Error(w, err.Error(), 500)
			return
		}
		w.Write([]byte("ok"))
	})
	// Foto recibida: vista previa (inline) o descarga (?dl=1). Solo sirve fotos de la lista, por nombre.
	mux.HandleFunc("/api/photo", func(w http.ResponseWriter, r *http.Request) {
		if !h.authed(r) {
			http.Error(w, "no", 403)
			return
		}
		if r.URL.Query().Get("p") == "1" { // miniatura de una foto que aún llega
			if b := h.e.prevBytes(r.URL.Query().Get("f")); b != nil {
				w.Header().Set("Content-Type", "image/jpeg")
				w.Header().Set("Cache-Control", "private, max-age=300")
				w.Write(b)
				return
			}
			http.NotFound(w, r)
			return
		}
		p := h.e.photoPath(r.URL.Query().Get("f"))
		if p == "" {
			http.NotFound(w, r)
			return
		}
		if r.URL.Query().Get("dl") == "1" {
			w.Header().Set("Content-Disposition", `attachment; filename="`+strings.ReplaceAll(filepath.Base(p), `"`, "")+`"`)
		}
		w.Header().Set("Cache-Control", "private, max-age=60")
		http.ServeFile(w, r, p)
	})
	// Usado por una segunda instancia (menú "Enviar a" del Explorador).
	mux.HandleFunc("/api/local", func(w http.ResponseWriter, r *http.Request) {
		if !h.authed(r) || r.Method != http.MethodPost {
			http.Error(w, "no", 403)
			return
		}
		var req struct {
			Paths []string `json:"paths"`
			Open  bool     `json:"open"`
		}
		json.NewDecoder(r.Body).Decode(&req)
		if len(req.Paths) > 0 {
			h.Event(Msg{"ev": "pick_target", "paths": req.Paths})
		}
		openUI(h.e)
		w.Write([]byte("ok"))
	})
	go http.Serve(ln, mux)
	return nil
}

func (h *UIHub) reply(c *wsClient, m Msg) {
	b, _ := json.Marshal(m)
	c.write(websocket.TextMessage, b)
}

func (h *UIHub) command(c *wsClient, m Msg) {
	e := h.e
	switch m.S("a") {
	case "pair_qr":
		tok := e.NewPairToken()
		uri := e.PairURI(tok)
		png, _ := qrcode.Encode(uri, qrcode.Medium, 512)
		h.reply(c, Msg{"ev": "qr", "uri": uri, "png": base64.StdEncoding.EncodeToString(png)})
	case "pair_addr":
		code, err := e.PairWithAddr(m.S("addr"))
		if err != nil {
			h.reply(c, Msg{"ev": "toast", "text": "No se pudo conectar: " + err.Error()})
			return
		}
		h.reply(c, Msg{"ev": "pair_code", "code": code})
	case "prompt":
		e.AnswerPrompt(m.S("id"), m.B("ok"))
	case "sync_set":
		go e.SetSync(m.B("on"), m.S("dir"))
	case "sync_open":
		if d := e.SyncStatus().S("dir"); d != "" {
			os.MkdirAll(d, 0755)
			openFile(d)
		}
	case "sync_now":
		go e.syncRound(true)
	case "push_update":
		// Ofrece al teléfono la app incluida junto a Syncro.exe (aparece como aviso con «Actualizar» en el teléfono).
		if s := e.session(m.S("id")); s != nil {
			go e.offerApk(s, false)
		}
	case "unpair":
		e.Unpair(m.S("id"))
	case "clip":
		if id := m.S("id"); id != "" {
			e.SendClipTo(id, m.S("text"))
		} else {
			cid := newCid()
			clipDup("c:"+cid, 10*time.Minute)
			e.broadcast(Msg{"t": "clip", "text": m.S("text"), "cid": cid}, "")
		}
	case "clip_copy":
		e.mu.Lock()
		e.lastClip = m.S("text")
		e.mu.Unlock()
		clipboardSet(m.S("text"))
	case "open":
		if err := e.SendOpen(m.S("id"), m.S("url"), m.S("title"), m.I("pos")); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": err.Error()})
		}
	case "view":
		if m.B("on") {
			if err := e.ViewStart(m.S("id"), int(m.I("maxW")), m.S("codec")); err != nil {
				h.reply(c, Msg{"ev": "toast", "text": err.Error()})
			}
		} else {
			e.ViewStop(m.S("id"))
		}
	case "in":
		id := m.S("id")
		delete(m, "a")
		delete(m, "id")
		e.SendInput(id, m)
	case "settings":
		raw, _ := json.Marshal(m["s"])
		e.UpdateSettings(raw)
	case "kvm":
		if m.B("on") {
			e.StartKVM(m.S("id"))
		} else {
			kvmStop()
		}
		h.Push()
	case "send_paths":
		paths, _ := m["paths"].([]any)
		for _, p := range paths {
			if s, ok := p.(string); ok {
				if err := e.SendPath(m.S("id"), s, m.B("open")); err != nil {
					h.reply(c, Msg{"ev": "toast", "text": err.Error()})
				}
			}
		}
	case "open_path":
		openFile(m.S("path"))
	case "open_downloads":
		os.MkdirAll(e.set.Downloads, 0755)
		openFile(e.set.Downloads)
	case "reveal":
		openFile(filepath.Dir(m.S("path")))
	case "clear":
		e.mu.Lock()
		switch m.S("what") {
		case "notifs":
			e.notifs = nil
		case "clip":
			e.clipHist = nil
		case "transfers":
			e.transfers = nil
		case "handoffs":
			e.handoffs = nil
		}
		e.mu.Unlock()
		h.Push()
	case "state":
		h.reply(c, e.State())
	case "cancel":
		e.CancelTransfer(m.S("tid"))
	case "cmd":
		if err := e.SendCmd(m.S("id"), m.S("c"), m.S("arg")); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": err.Error()})
		}
	case "notif_act":
		if s := e.session(m.S("id")); s != nil {
			s.C.Send(Msg{"t": "notif_act", "key": m.S("key"), "i": m.I("i"), "text": m.S("text")})
		}
	case "notif_dismiss":
		if s := e.session(m.S("id")); s != nil {
			s.C.Send(Msg{"t": "notif_dismiss", "key": m.S("key")})
		}
		e.mu.Lock()
		out := e.notifs[:0]
		for _, n := range e.notifs {
			if !(n.S("key") == m.S("key") && n.S("fromId") == m.S("id")) {
				out = append(out, n)
			}
		}
		e.notifs = out
		e.mu.Unlock()
		h.Push()
	case "apps_req":
		e.SendRaw(m.S("id"), Msg{"t": "apps_req"})
	case "elevate":
		if err := restartElevated(); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": "No se pudo: " + err.Error()})
		}
	case "rpc":
		rid := m.S("rid")
		a, _ := m["args"].(map[string]any)
		if m.S("id") == "local" {
			go func() {
				d, err := e.doRpc(&Session{Peer: &Peer{ID: "local", Name: "Este PC"}}, m.S("op"), Msg(a))
				res := Msg{"ev": "rpc_res", "peer": "local", "id": rid, "op": m.S("op"), "ok": err == nil, "d": d}
				if err != nil {
					res["err"] = err.Error()
				}
				h.reply(c, res)
			}()
			return
		}
		if err := e.SendRaw(m.S("id"), Msg{"t": "rpc", "id": rid, "op": m.S("op"), "a": a}); err != nil {
			h.reply(c, Msg{"ev": "rpc_res", "peer": m.S("id"), "id": rid, "op": m.S("op"), "ok": false, "err": err.Error()})
		}
	case "local_cmd":
		go e.runLocal(m.S("c"), m.S("arg"))
	case "perm":
		e.SetPerm(m.S("id"), m.S("cap"), m.B("on"))
	case "tv_add", "tv_del", "tv_scan", "tv_pair", "tv_code", "tv_send", "tv_mac", "tv_wake":
		go e.uiTV(h, m)
	case "photo_del", "photo_open", "photo_folder":
		e.photoAction(m.S("a"), m.S("name"))
	case "guest":
		e.SetGuest(m.S("id"), int(m.F("hours")))
	case "panic":
		e.Panic()
	case "pair_open":
		if m.B("on") {
			e.OpenPairing(180)
		} else {
			e.ClosePairing()
		}
	case "routine_run":
		go e.RunRoutine(m.S("id"))
	case "button_run":
		var b Button
		raw, _ := json.Marshal(m["b"])
		if json.Unmarshal(raw, &b) == nil {
			go e.RunButton(b)
		}
	case "rl_add":
		e.RLAdd(m.S("url"), m.S("title"), m.I("pos"))
	case "rl_set":
		pos, done, del := m.I("pos"), m.B("done"), m.B("del")
		e.RLUpdate(m.S("id"), func(it *RLItem) {
			if _, ok := m["pos"]; ok {
				it.Pos = pos
			}
			if _, ok := m["done"]; ok {
				it.Done = done
			}
			if _, ok := m["del"]; ok {
				it.Del = del
			}
		})
	case "rl_open":
		// Retoma en otro equipo en el punto donde quedaste.
		e.mu.Lock()
		it, ok := e.rl.items[m.S("item")]
		e.mu.Unlock()
		if ok {
			if err := e.SendOpen(m.S("id"), it.URL, it.Title, it.Pos); err != nil {
				h.reply(c, Msg{"ev": "toast", "text": err.Error()})
			}
		}
	case "diag":
		h.reply(c, Msg{"ev": "diag", "d": e.diagnose()})
	case "fix":
		switch m.S("what") {
		case "firewall":
			if err := addFirewallRule(); err != nil {
				h.reply(c, Msg{"ev": "toast", "text": err.Error()})
			}
		case "elevar":
			restartElevated()
		case "tailscale":
			openURL("tailscale://")
		}
	case "backup_export":
		b, err := e.ExportBackup(m.S("pass"))
		if err != nil {
			h.reply(c, Msg{"ev": "toast", "text": err.Error()})
			return
		}
		h.reply(c, Msg{"ev": "backup", "data": base64.StdEncoding.EncodeToString(b)})
	case "backup_import":
		raw, _ := base64.StdEncoding.DecodeString(m.S("data"))
		if err := e.ImportBackup(raw, m.S("pass")); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": err.Error()})
			return
		}
		h.reply(c, Msg{"ev": "toast", "text": "Respaldo restaurado. Reiniciando Syncro…"})
		go func() { time.Sleep(1200 * time.Millisecond); restartSelf() }()
	case "wifi_connect":
		if err := connectWifi(m.S("ssid"), m.S("pass")); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": "Wi‑Fi: " + err.Error()})
		} else {
			h.reply(c, Msg{"ev": "toast", "text": "Conectado a " + m.S("ssid")})
			go e.directAddr()
		}
	case "rollback":
		if err := rollbackNow(); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": err.Error()})
		}
	case "update_check":
		go e.checkUpdateNow(true)
	case "update_apply":
		if err := e.ApplyUpdate(); err != nil {
			h.reply(c, Msg{"ev": "toast", "text": "No se pudo actualizar: " + err.Error()})
		}
	}
}

// uiTV atiende las acciones de televisores; responde con un evento tv_res (ok/err) o tv_found.
func (e *Engine) uiTV(h *UIHub, m Msg) {
	id := m.S("id")
	res := func(op string, err error, extra Msg) {
		r := Msg{"ev": "tv_res", "op": op, "id": id, "ok": err == nil}
		if err != nil {
			r["err"] = err.Error()
		}
		for k, v := range extra {
			r[k] = v
		}
		e.ui.Event(r)
	}
	switch m.S("a") {
	case "tv_add":
		res("add", e.TVAdd(m.S("name"), m.S("host")), nil)
	case "tv_del":
		e.TVRemove(id)
	case "tv_scan":
		e.ui.Event(Msg{"ev": "tv_found", "list": nz(e.TVScan())})
	case "tv_pair":
		res("pair", e.TVPairStart(id), nil)
	case "tv_code":
		res("code", e.TVPairFinish(id, m.S("code")), nil)
	case "tv_mac":
		res("mac", e.TVSetMac(id, m.S("mac")), nil)
	case "tv_wake":
		res("wake", e.TVWake(id), nil)
	case "tv_send":
		if err := e.TVSend(id, m.S("k"), m.S("arg")); err != nil {
			res("send", err, nil)
		}
	}
}
