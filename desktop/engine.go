package main

import (
	"bytes"
	"crypto/tls"
	"encoding/json"
	"fmt"
	"log"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"
)

type Peer struct {
	ID       string          `json:"id"`
	Name     string          `json:"name"`
	Platform string          `json:"platform"`
	Model    string          `json:"model"`
	FP       string          `json:"fp"`
	Addrs    []string        `json:"addrs"`
	Port     int             `json:"port"`
	LastSeen int64           `json:"lastSeen"`
	Status   Msg             `json:"status,omitempty"`
	Caps     Msg             `json:"caps,omitempty"`
	Ver      string          `json:"ver"`
	Media    Msg             `json:"-"`
	AppCode  int             `json:"-"`
	Macs     []string        `json:"macs,omitempty"`
	Perms    map[string]bool `json:"perms,omitempty"`
	Expires  int64           `json:"expires,omitempty"` // modo invitado: unix s en que se revoca solo
}

type Session struct {
	Peer       *Peer
	C          *Conn
	initiator  string
	streaming  atomic.Bool
	scrMaxW    int
	scrQ       int
	scrFPS     int
	recv       map[uint32]*recvFile
	rmu        sync.Mutex
	rtt        atomic.Int64
	scrDisp    int
	cancelled  sync.Map // xid de envíos cancelados por el receptor
	lastErr    atomic.Int64
	lastReason atomic.Value
	lastIn     atomic.Int64 // ms de la última orden de control recibida
	resume     sync.Map     // xid → chan int64 (respuesta file_resume)
}

type Discovered struct {
	ID   string `json:"id"`
	Name string `json:"name"`
	Plat string `json:"platform"`
	Addr string `json:"addr"`
	Seen int64  `json:"seen"`
}

type Settings struct {
	Name         string          `json:"name"`
	AllowControl bool            `json:"allowControl"`
	Autostart    bool            `json:"autostart"`
	ClipSync     bool            `json:"clipSync"`
	NotifToasts  bool            `json:"notifToasts"`
	KvmEdge      string          `json:"kvmEdge"`
	KvmPeer      string          `json:"kvmPeer"`
	Downloads    string          `json:"downloads"`
	Theme        json.RawMessage `json:"theme,omitempty"`

	AllowBrowse      bool              `json:"allowBrowse"`
	ShowOnLAN        bool              `json:"showOnLAN"` // visible para vincular en la red local (por defecto no)
	ConfirmSensitive bool              `json:"confirmSensitive"`
	Lang             string            `json:"lang"`
	FontScale        float64           `json:"fontScale"`
	Contrast         bool              `json:"contrast"`
	Hotkeys          []Hotkey          `json:"hotkeys"`
	Routines         []Routine         `json:"routines"`
	Triggers         []Trigger         `json:"triggers"`
	Buttons          []Button          `json:"buttons"`
	MutedApps        []string          `json:"mutedApps"`
	QuietFrom        string            `json:"quietFrom"`
	QuietTo          string            `json:"quietTo"`
	DevStyle         map[string]string `json:"devStyle"`
	WebRemote        bool              `json:"webRemote"`
	Speak            bool              `json:"speak"`
	SyncOn           bool              `json:"syncOn"`
	SyncDir          string            `json:"syncDir"`
}

type Engine struct {
	tvm      tvManager
	fsync    *folderSync
	syncSent map[string]string
	syncAt   map[string]int64
	id       *Identity
	dir      string
	mu       sync.Mutex
	peers    map[string]*Peer
	sessions map[string]*Session
	disc     map[string]*Discovered
	tokens   map[string]time.Time
	dialing  map[string]bool
	prompts  map[string]*pairPrompt
	set      Settings

	clipHist  []Msg
	notifs    []Msg
	handoffs  []Msg
	photoPrev  map[string][]byte // miniaturas de fotos que aún se están recibiendo
	photoPrevL []Msg
	photos    []Msg // fotos recibidas (las que pediste): se ven en Cámara y se pueden descargar
	transfers []Msg
	lastClip  string
	lastImg   string
	xid       atomic.Uint32
	pairUntil atomic.Int64
	update    *Manifest
	sending   sync.Map // tid → func() para cancelar envíos locales
	act       actStore
	rl        rlStore

	ui *UIHub
}

type pairPrompt struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	Plat   string `json:"platform"`
	Code   string `json:"code"`
	answer chan bool
}

func NewEngine(dir string) (*Engine, error) {
	id, err := loadOrCreateIdentity(dir)
	if err != nil {
		return nil, err
	}
	e := &Engine{id: id, dir: dir, peers: map[string]*Peer{}, sessions: map[string]*Session{},
		disc: map[string]*Discovered{}, tokens: map[string]time.Time{}, dialing: map[string]bool{}, prompts: map[string]*pairPrompt{}}
	host, _ := os.Hostname()
	e.set = Settings{Name: host, ClipSync: true, NotifToasts: true, AllowControl: true, KvmEdge: "right", Autostart: true, AllowBrowse: true, Lang: "es", FontScale: 1}
	if b, err := os.ReadFile(filepath.Join(dir, "peers.json")); err == nil {
		var ps []*Peer
		json.Unmarshal(b, &ps)
		for _, p := range ps {
			p.Status = nil
			e.peers[p.ID] = p
		}
	}
	if b, err := os.ReadFile(filepath.Join(dir, "settings.json")); err == nil {
		json.Unmarshal(b, &e.set)
	}
	e.loadAct()
	go e.guestSweeper()
	e.loadPhotos()
	e.syncAt = map[string]int64{}
	e.syncStart()
	go e.syncLoop()
	e.loadRL()
	if t := os.Getenv("SYNCRO_TEST_TOKEN"); t != "" {
		e.tokens[t] = time.Now().Add(time.Hour)
	}
	if d := os.Getenv("SYNCRO_DOWNLOADS"); d != "" {
		e.set.Downloads = d
	}
	if e.set.Downloads == "" {
		e.set.Downloads = defaultDownloads()
	}
	return e, nil
}

func (e *Engine) savePeers() {
	e.mu.Lock()
	ps := make([]*Peer, 0, len(e.peers))
	for _, p := range e.peers {
		cp := *p
		cp.Status = nil
		ps = append(ps, &cp)
	}
	e.mu.Unlock()
	b, _ := json.MarshalIndent(ps, "", " ")
	writeAtomic(filepath.Join(e.dir, "peers.json"), b, 0600)
}

func (e *Engine) saveSettings() {
	e.mu.Lock()
	b, _ := json.MarshalIndent(e.set, "", " ")
	e.mu.Unlock()
	writeAtomic(filepath.Join(e.dir, "settings.json"), b, 0600)
}

func localAddrs() []string {
	var out []string
	ifs, _ := net.Interfaces()
	for _, i := range ifs {
		if i.Flags&net.FlagUp == 0 || i.Flags&net.FlagLoopback != 0 {
			continue
		}
		as, _ := i.Addrs()
		for _, a := range as {
			if ipn, ok := a.(*net.IPNet); ok {
				if ip4 := ipn.IP.To4(); ip4 != nil && !ip4.IsLinkLocalUnicast() {
					out = append(out, ip4.String())
				}
			}
		}
	}
	// Tailscale (100.64.0.0/10) al final: LAN primero.
	sort.SliceStable(out, func(i, j int) bool { return !isTailscale(out[i]) && isTailscale(out[j]) })
	return out
}

func isTailscale(ip string) bool {
	p := net.ParseIP(ip).To4()
	return p != nil && p[0] == 100 && p[1] >= 64 && p[1] <= 127
}

func (e *Engine) hello() Msg {
	return Msg{"t": "hello", "id": e.id.ID, "name": e.set.Name, "platform": "windows", "model": "PC", "ver": ProtoVer,
		"addrs": localAddrs(), "port": Port, "app": AppVersion, "macs": localMACs(),
		"caps": Msg{"screen": true, "control": e.set.AllowControl, "kvmHost": true, "clip": true, "files": true, "sync": true, "tvrelay": true,
			"clipImg": true, "cmds": true, "displays": numDisplays(), "rpc": true, "resume": true, "rl": true, "cam": true, "h264": false}}
}

// ---------- red ----------

func (e *Engine) Listen() error {
	ln, err := tls.Listen("tcp", fmt.Sprintf(":%d", Port), e.id.serverTLS())
	if err != nil {
		return err
	}
	safeGo("acceptLoop", func() {
		for {
			c, err := ln.Accept()
			if err != nil {
				time.Sleep(time.Second)
				continue
			}
			safeGo("acceptLoop.conn", func() {
				cc, err := newConn(c.(*tls.Conn), false)
				if err != nil {
					return
				}
				e.serve(cc, nil)
			})
		}
	})
	return nil
}

func (e *Engine) dial(addr string) (*Conn, error) {
	if _, _, err := net.SplitHostPort(addr); err != nil {
		addr = net.JoinHostPort(addr, strconv.Itoa(Port))
	}
	d := &net.Dialer{Timeout: 4 * time.Second}
	c, err := tls.DialWithDialer(d, "tcp", addr, e.id.clientTLS())
	if err != nil {
		return nil, err
	}
	return newConn(c, true)
}

// Bucle de reconexión: mantiene viva la conexión con cada equipo vinculado (LAN → Tailscale).
func (e *Engine) DialLoop() {
	for {
		e.mu.Lock()
		var todo []*Peer
		for id, p := range e.peers {
			if _, ok := e.sessions[id]; !ok && !e.dialing[id] {
				e.dialing[id] = true
				todo = append(todo, p)
			}
		}
		e.mu.Unlock()
		for _, p := range todo {
			safeGo("DialLoop.dial", func() {
				defer func() { e.mu.Lock(); delete(e.dialing, p.ID); e.mu.Unlock() }()
				for _, a := range e.candidateAddrs(p) {
					c, err := e.dial(a)
					if err != nil {
						continue
					}
					if c.PeerFP != p.FP {
						c.Close()
						continue
					}
					e.serve(c, nil)
					return
				}
			})
		}
		time.Sleep(6 * time.Second)
	}
}

// Bucle de mejora de ruta: si ya hay sesión pero quedó establecida por Tailscale (a veces más
// lenta, por relé DERP) y hay un candidato de LAN disponible, intenta pasar a la LAN. No corta
// nada a mano: register() reemplaza la sesión vieja sola, y los envíos en curso se reanudan
// solos sobre la nueva conexión (misma lógica que ya usa una reconexión normal).
func (e *Engine) UpgradeLoop() {
	last := map[string]time.Time{}
	for {
		time.Sleep(20 * time.Second)
		e.mu.Lock()
		var todo []*Peer
		for id, p := range e.peers {
			s, ok := e.sessions[id]
			if !ok || e.dialing[id] || !isTailscale(s.C.RemoteIP()) || time.Since(last[id]) < 45*time.Second {
				continue
			}
			todo = append(todo, p)
		}
		e.mu.Unlock()
		for _, p := range todo {
			last[p.ID] = time.Now()
			e.mu.Lock()
			e.dialing[p.ID] = true
			e.mu.Unlock()
			safeGo("UpgradeLoop.dial", func() {
				defer func() { e.mu.Lock(); delete(e.dialing, p.ID); e.mu.Unlock() }()
				for _, a := range e.candidateAddrs(p) {
					if h, _, err := net.SplitHostPort(a); err == nil && isTailscale(h) {
						continue // solo candidatos de LAN: a Tailscale ya estamos conectados
					}
					c, err := e.dial(a)
					if err != nil {
						continue
					}
					if c.PeerFP != p.FP {
						c.Close()
						continue
					}
					e.serve(c, nil)
					return
				}
			})
		}
	}
}

func (e *Engine) candidateAddrs(p *Peer) []string {
	e.mu.Lock()
	defer e.mu.Unlock()
	port := p.Port
	if port <= 0 {
		port = Port
	}
	var out []string
	if d, ok := e.disc[p.ID]; ok {
		out = append(out, d.Addr)
	}
	for _, a := range p.Addrs {
		if !isTailscale(a) {
			out = append(out, a)
		}
	}
	for _, a := range p.Addrs {
		if isTailscale(a) {
			out = append(out, a)
		}
	}
	seen := map[string]bool{}
	res := []string{}
	for _, a := range out {
		if !seen[a] {
			seen[a] = true
			res = append(res, net.JoinHostPort(a, strconv.Itoa(port)))
		}
	}
	return res
}

// serve: maneja una conexión (entrante o saliente). pairWith != nil → iniciar vinculación.
func (e *Engine) serve(c *Conn, pairReq Msg) {
	defer c.Close()
	if !c.Outgoing && !e.knownFP(c.PeerFP) && !e.pairingOpen() && !e.hasLiveToken() {
		// Modo privado: un equipo desconocido no recibe ni el nombre de este PC.
		e.logBlocked(c.raw.RemoteAddr().String())
		c.Send(Msg{"t": "pair_deny", "why": "private"})
		return
	}
	c.Send(e.hello())
	typ, b, err := c.ReadFrame()
	if err != nil || typ != FrameJSON {
		return
	}
	var h Msg
	if json.Unmarshal(b, &h) != nil {
		return
	}
	if h.S("t") == "pair_deny" && h.S("why") == "private" {
		e.ui.Event(Msg{"ev": "toast", "text": "Ese equipo está en modo privado: en él pulsa «Permitir vincular» o usa el código QR."})
		return
	}
	if h.S("t") != "hello" {
		return
	}
	pid := h.S("id")
	e.mu.Lock()
	p, known := e.peers[pid]
	trusted := known && p.FP == c.PeerFP
	e.mu.Unlock()

	if !trusted {
		if pairReq != nil {
			c.Send(pairReq)
		}
		if !e.pairPhase(c, h, pairReq != nil) {
			return
		}
		e.mu.Lock()
		p = e.peers[pid]
		e.mu.Unlock()
	}
	e.updatePeerFromHello(p, h, c)
	s := &Session{Peer: p, C: c, recv: map[uint32]*recvFile{}}
	if c.Outgoing {
		s.initiator = e.id.ID
	} else {
		s.initiator = pid
	}
	if !e.register(s) {
		return
	}
	defer e.unregister(s)
	c.Send(Msg{"t": "status", "s": systemStatus()})
	safeGo("keepalive", func() { e.keepalive(s) })
	e.mu.Lock()
	if e.syncSent != nil {
		delete(e.syncSent, p.ID)
	}
	e.mu.Unlock()
	safeGo("syncRound", func() { e.syncRound(false) })
	if p.Platform == "android" {
		safeGo("offerApk", func() { e.offerApk(s, true) }) // avisa si tiene una app más nueva para ese equipo
	}
	e.ui.Push()
	for {
		typ, b, err := c.ReadFrame()
		if err != nil {
			return
		}
		switch typ {
		case FrameJSON:
			var m Msg
			if json.Unmarshal(b, &m) == nil {
				e.handle(s, m)
			}
		case FrameChunk:
			e.onChunk(s, b)
		case FrameScreen:
			e.ui.SendFrame(s.Peer.ID, b)
		case FrameVideo, FrameCam:
			e.ui.SendBin(typ, s.Peer.ID, b)
		}
	}
}

func (e *Engine) updatePeerFromHello(p *Peer, h Msg, c *Conn) {
	e.mu.Lock()
	p.Name = h.S("name")
	p.Platform = h.S("platform")
	p.Model = h.S("model")
	if v := h.S("app"); v != "" {
		p.Ver = v
	}
	if c := int(h.I("appCode")); c > 0 {
		p.AppCode = c
	}
	if arr, ok := h["macs"].([]any); ok {
		p.Macs = nil
		for _, a := range arr {
			if s, ok := a.(string); ok {
				p.Macs = append(p.Macs, s)
			}
		}
	}
	if pt := int(h.I("port")); pt > 0 {
		p.Port = pt
	}
	if caps, ok := h["caps"].(map[string]any); ok {
		p.Caps = caps
	}
	addrs := []string{}
	if ip := c.RemoteIP(); ip != "" {
		addrs = append(addrs, ip)
	}
	if arr, ok := h["addrs"].([]any); ok {
		for _, a := range arr {
			if s, ok := a.(string); ok && s != c.RemoteIP() {
				addrs = append(addrs, s)
			}
		}
	}
	// Conservar direcciones Tailscale antiguas si ahora no vienen.
	for _, old := range p.Addrs {
		if isTailscale(old) && !contains(addrs, old) {
			addrs = append(addrs, old)
		}
	}
	p.Addrs = addrs
	p.LastSeen = time.Now().Unix()
	e.mu.Unlock()
	e.savePeers()
}

func contains(a []string, s string) bool {
	for _, x := range a {
		if x == s {
			return true
		}
	}
	return false
}

func (e *Engine) register(s *Session) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	if old, ok := e.sessions[s.Peer.ID]; ok {
		// Regla determinista: gana la conexión iniciada por el ID menor.
		select {
		case <-old.C.Done():
		default:
			if old.initiator != s.initiator {
				if old.initiator < s.initiator {
					return false
				}
			}
			old.C.Close()
		}
	}
	e.sessions[s.Peer.ID] = s
	return true
}

func (e *Engine) unregister(s *Session) {
	e.mu.Lock()
	if cur, ok := e.sessions[s.Peer.ID]; ok && cur == s {
		delete(e.sessions, s.Peer.ID)
		if e.set.KvmPeer == s.Peer.ID {
			go kvmLeave(-1)
		}
	}
	e.mu.Unlock()
	s.streaming.Store(false)
	e.pauseTransfers(s)
	e.ui.Push()
}

func (e *Engine) keepalive(s *Session) {
	t := time.NewTicker(15 * time.Second)
	st := time.NewTicker(30 * time.Second)
	defer t.Stop()
	defer st.Stop()
	for {
		select {
		case <-s.C.Done():
			return
		case <-t.C:
			s.C.Send(Msg{"t": "ping", "ts": time.Now().UnixMilli()})
		case <-st.C:
			s.C.Send(Msg{"t": "status", "s": systemStatus()})
		}
	}
}

func (e *Engine) session(id string) *Session {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.sessions[id]
}

func (e *Engine) broadcast(m Msg, except string) {
	e.mu.Lock()
	ss := make([]*Session, 0)
	for id, s := range e.sessions {
		if id != except {
			ss = append(ss, s)
		}
	}
	e.mu.Unlock()
	for _, s := range ss {
		s.C.Send(m)
	}
}

// ---------- vinculación ----------

func (e *Engine) NewPairToken() string {
	t := randomToken()
	e.mu.Lock()
	e.tokens[t] = time.Now().Add(10 * time.Minute)
	e.mu.Unlock()
	return t
}

func (e *Engine) PairURI(token string) string {
	addrs := strings.Join(localAddrs(), ",")
	return fmt.Sprintf("syncro://pair?id=%s&n=%s&fp=%s&a=%s&p=%d&t=%s&pl=windows", e.id.ID, urlq(e.set.Name), e.id.FP, addrs, Port, token)
}

// pairPhase: espera/gestiona pair_req, pair_ok, pair_deny en conexión no confiable.
func (e *Engine) pairPhase(c *Conn, h Msg, initiator bool) bool {
	c.raw.SetReadDeadline(time.Now().Add(90 * time.Second))
	defer c.raw.SetReadDeadline(time.Time{})
	for {
		typ, b, err := c.ReadFrame()
		if err != nil || typ != FrameJSON {
			return false
		}
		var m Msg
		if json.Unmarshal(b, &m) != nil {
			return false
		}
		switch m.S("t") {
		case "pair_req":
			ok := false
			if m.S("token") == "" && !e.pairingOpen() {
				// Modo privado: nadie puede pedir vincularse por código si no abriste la ventana de vinculación.
				e.logAct("", "vinculación bloqueada", h.S("name")+" · "+c.raw.RemoteAddr().String())
				c.Send(Msg{"t": "pair_deny", "why": "private"})
				return false
			}
			if tok := m.S("token"); tok != "" {
				e.mu.Lock()
				exp, has := e.tokens[tok]
				if has && time.Now().Before(exp) {
					ok = true
					delete(e.tokens, tok)
				}
				e.mu.Unlock()
			} else if m.B("sas") {
				ok = e.askUser(h, sasCode(e.id.FP, c.PeerFP))
			}
			if !ok {
				c.Send(Msg{"t": "pair_deny"})
				return false
			}
			e.addPeer(h, c.PeerFP)
			c.Send(Msg{"t": "pair_ok"})
			showToast("Syncro", "Vinculado con "+h.S("name"))
			return true
		case "pair_ok":
			if !initiator {
				return false
			}
			e.addPeer(h, c.PeerFP)
			return true
		case "pair_deny":
			txt := "Vinculación rechazada"
			if m.S("why") == "private" {
				txt = "Ese equipo está en modo privado: en él pulsa «Permitir vincular» o usa el código QR."
			}
			e.ui.Event(Msg{"ev": "toast", "text": txt})
			return false
		}
	}
}

func (e *Engine) addPeer(h Msg, fp string) {
	e.mu.Lock()
	e.peers[h.S("id")] = &Peer{ID: h.S("id"), Name: h.S("name"), Platform: h.S("platform"), FP: fp}
	e.mu.Unlock()
	e.savePeers()
}

func (e *Engine) askUser(h Msg, code string) bool {
	pr := &pairPrompt{ID: h.S("id"), Name: h.S("name"), Plat: h.S("platform"), Code: code, answer: make(chan bool, 1)}
	e.mu.Lock()
	e.prompts[pr.ID] = pr
	e.mu.Unlock()
	defer func() { e.mu.Lock(); delete(e.prompts, pr.ID); e.mu.Unlock(); e.ui.Push() }()
	e.ui.Push()
	openUI(e)
	showToast("Syncro: solicitud de vinculación", h.S("name")+" · código "+code)
	select {
	case a := <-pr.answer:
		return a
	case <-time.After(80 * time.Second):
		return false
	}
}

func (e *Engine) AnswerPrompt(id string, ok bool) {
	e.mu.Lock()
	pr := e.prompts[id]
	e.mu.Unlock()
	if pr != nil {
		pr.answer <- ok
	}
}

// PairWithAddr: el PC inicia vinculación por código (SAS) con un equipo detectado o una IP.
func (e *Engine) PairWithAddr(addr string) (string, error) {
	c, err := e.dial(addr)
	if err != nil {
		return "", err
	}
	code := sasCode(e.id.FP, c.PeerFP)
	safeGo("pairServe", func() { e.serve(c, Msg{"t": "pair_req", "sas": true}) })
	return code, nil
}

func (e *Engine) Unpair(id string) {
	if s := e.session(id); s != nil {
		s.C.Send(Msg{"t": "unpair"})
		s.C.Close()
	}
	e.mu.Lock()
	delete(e.peers, id)
	e.mu.Unlock()
	e.savePeers()
	e.ui.Push()
}

// ---------- mensajes ----------

func (e *Engine) handle(s *Session, m Msg) {
	switch m.S("t") {
	case "ping":
		s.C.Send(Msg{"t": "pong", "ts": m["ts"]})
	case "pong":
		if ts := m.I("ts"); ts > 0 {
			s.rtt.Store(time.Now().UnixMilli() - ts)
			e.ui.PushThrottled()
		}
	case "photo_prev":
		e.onPhotoPrev(s, m)
	case "clip_img":
		if e.allowed(s.Peer, "clip") {
			e.onClipImage(s, m)
		}
	case "cmd":
		c := m.S("c")
		switch {
		case !e.set.AllowControl || !e.allowed(s.Peer, "control"):
			e.inputError(s, "permiso")
			e.logAct(s.Peer.Name, "denegado", c)
			s.C.Send(Msg{"t": "cmd_res", "c": c, "ok": false, "reason": "permiso"})
		case sensitiveCmds[c] && !e.confirmSensitive(s, "ejecutar «"+c+"» en este equipo"):
			e.logAct(s.Peer.Name, "rechazado", c)
			s.C.Send(Msg{"t": "cmd_res", "c": c, "ok": false, "reason": "rechazado"})
		default:
			if c != "keys" && c != "focus_win" && c != "close_win" {
				e.logAct(s.Peer.Name, "comando", c+" "+m.S("arg"))
			}
			e.onCmd(s, c, m.S("arg"))
			// el estado (volumen, silencio, brillo) cambia un instante después: se reenvía fresco a quien lo pidió
			safeGo("cmdFollowup", func() {
				time.Sleep(700 * time.Millisecond)
				if strings.HasPrefix(c, "brightness") {
					brightnessLevel(true)
				}
				s.C.Send(Msg{"t": "status", "s": systemStatus()})
			})
		}
	case "rpc":
		e.onRpc(s, m)
	case "rpc_res":
		e.ui.Event(Msg{"ev": "rpc_res", "peer": s.Peer.ID, "id": m.S("id"), "op": m.S("op"), "ok": m.B("ok"), "err": m.S("err"), "d": m["d"]})
	case "rl":
		var items []RLItem
		if b, err := json.Marshal(m["items"]); err == nil && json.Unmarshal(b, &items) == nil {
			if e.rlMerge(items) {
				e.rlBroadcast(items, s.Peer.ID)
			}
		}
	case "file_resume":
		if ch, ok := s.resume.Load(uint32(m.I("xid"))); ok {
			select {
			case ch.(chan int64) <- m.I("off"):
			default:
			}
		}
	case "cam":
		e.ui.Event(Msg{"ev": "cam", "peer": s.Peer.ID, "on": m.B("on")})
	case "cmd_res":
		e.ui.Event(Msg{"ev": "cmd_res", "peer": s.Peer.ID, "c": m.S("c"), "ok": m.B("ok"), "reason": m.S("reason")})
	case "upd_req":
		safeGo("offerApk", func() { e.offerApk(s, false) })
	case "upd_get":
		safeGo("sendApk", func() { e.sendApk(s) })
	case "apps_req":
		if e.set.AllowControl && e.allowed(s.Peer, "control") {
			safeGo("apps_req", func() { s.C.Send(Msg{"t": "apps", "list": listApps()}) })
		}
	case "wins_req":
		if e.set.AllowControl && e.allowed(s.Peer, "control") {
			safeGo("wins_req", func() { s.C.Send(Msg{"t": "wins", "list": listWindows()}) })
		}
	case "apps":
		e.ui.Event(Msg{"ev": "apps", "peer": s.Peer.ID, "list": m["list"]})
	case "media":
		e.mu.Lock()
		s.Peer.Media = m
		e.mu.Unlock()
		e.ui.PushThrottled()
	case "hello":
		e.updatePeerFromHello(s.Peer, m, s.C)
		e.ui.Push()
	case "status":
		if st, ok := m["s"].(map[string]any); ok {
			e.batteryAlert(s.Peer, s.Peer.Status, st)
			e.mu.Lock()
			s.Peer.Status = st
			e.mu.Unlock()
			e.ui.Push()
		}
	case "clip":
		txt := m.S("text")
		if txt == "" || !e.allowed(s.Peer, "clip") {
			return
		}
		if k, w := clipKey(m, "t", txt); clipDup(k, w) {
			return // ya lo recibimos (por otro equipo): no copiar ni reenviar otra vez
		}
		clipDup("t:"+hashHex([]byte(txt)), 15*time.Second) // el eco local de este texto se ignora
		if m.S("cid") == "" {
			m["cid"] = newCid()
		}
		e.mu.Lock()
		e.lastClip = txt
		e.mu.Unlock()
		if e.set.ClipSync {
			clipboardSet(txt)
		}
		e.addHist(&e.clipHist, Msg{"text": txt, "from": s.Peer.Name, "ts": time.Now().Unix()}, 40)
		// Reenviar a los demás equipos (hub).
		e.broadcast(m, s.Peer.ID)
	case "notif":
		if !e.allowed(s.Peer, "notif") || e.notifMuted(m.S("app")) {
			return
		}
		m["from"] = s.Peer.Name
		m["fromId"] = s.Peer.ID
		e.addHist(&e.notifs, m, 100)
		if e.set.NotifToasts && !e.inQuietHours() {
			showToast(m.S("app")+" · "+s.Peer.Name, strings.TrimSpace(m.S("title")+"\n"+m.S("text")))
		}
	case "notif_rm":
		e.mu.Lock()
		out := e.notifs[:0]
		for _, n := range e.notifs {
			if !(n.S("key") == m.S("key") && n.S("fromId") == s.Peer.ID) {
				out = append(out, n)
			}
		}
		e.notifs = out
		e.mu.Unlock()
		e.ui.Push()
	case "sync_idx", "sync_get":
		if !e.allowed(s.Peer, "files") {
			return
		}
		if m.S("t") == "sync_idx" {
			e.onSyncIdx(s, m)
		} else {
			e.onSyncGet(s, m)
		}
	case "file_offer":
		if !e.allowed(s.Peer, "files") {
			s.C.Send(Msg{"t": "file_cancel", "xid": m.I("xid"), "by": "recv", "why": "El PC no te permite enviar archivos (permiso «archivos» desactivado)"})
			e.logAct(s.Peer.Name, "denegado", "archivo "+m.S("name"))
			return
		}
		e.onOffer(s, m)
	case "file_done":
		e.onFileDone(s, m)
	case "file_cancel":
		if m.S("by") == "recv" {
			s.cancelled.Store(uint32(m.I("xid")), true)
			if w := m.S("why"); w != "" {
				e.ui.Event(Msg{"ev": "toast", "text": "Envío rechazado: " + w})
			}
		} else {
			e.onFileCancel(s, m)
		}
	case "open":
		e.onOpen(s, m)
	case "scr_start":
		if !e.allowed(s.Peer, "control") {
			s.C.Send(Msg{"t": "scr_denied"})
			e.logAct(s.Peer.Name, "denegado", "ver pantalla")
			return
		}
		if !s.streaming.Load() {
			e.logAct(s.Peer.Name, "ver pantalla", "")
		}
		e.startStreaming(s, m)
	case "scr_stop":
		s.streaming.Store(false)
	case "scr_info":
		m["peer"] = s.Peer.ID
		e.ui.Event(Msg{"ev": "scr_info", "peer": s.Peer.ID, "w": m["w"], "h": m["h"]})
	case "in":
		if !e.set.AllowControl || !e.allowed(s.Peer, "control") {
			e.inputError(s, "permiso")
		} else {
			if now := time.Now().UnixMilli(); now-s.lastIn.Swap(now) > 30000 {
				e.logAct(s.Peer.Name, "control", "teclado y ratón")
			}
			injectInput(m)
			if r := inputBlockedReason(); r != "" {
				e.inputError(s, r)
			}
		}
	case "in_err":
		e.ui.Event(Msg{"ev": "in_err", "peer": s.Peer.ID, "reason": m.S("reason")})
	case "kvm_exit":
		kvmLeave(m.F("y"))
		e.ui.Push()
	case "unpair":
		e.mu.Lock()
		delete(e.peers, s.Peer.ID)
		e.mu.Unlock()
		e.savePeers()
		s.C.Close()
	}
}

func (e *Engine) addHist(list *[]Msg, m Msg, max int) {
	e.mu.Lock()
	*list = append([]Msg{m}, *list...)
	if len(*list) > max {
		*list = (*list)[:max]
	}
	e.mu.Unlock()
	e.ui.Push()
}

// writeAtomic escribe en un temporal del mismo directorio y lo renombra encima. Si el proceso muere a mitad
// del guardado, el archivo original queda intacto en vez de truncarse (Base de Datos #1 del plan de 360).
// En Windows os.Rename usa MoveFileEx con MOVEFILE_REPLACE_EXISTING, así que el reemplazo es atómico.
func writeAtomic(path string, data []byte, perm os.FileMode) error {
	tmp := path + ".tmp"
	if err := os.WriteFile(tmp, data, perm); err != nil {
		return err
	}
	if err := os.Rename(tmp, path); err != nil {
		os.Remove(tmp)
		return os.WriteFile(path, data, perm) // respaldo: comportamiento previo si el FS no renombra sobre existente
	}
	return nil
}

func (e *Engine) onOpen(s *Session, m Msg) {
	h := Msg{"from": s.Peer.Name, "ts": time.Now().Unix(), "url": m.S("url"), "title": m.S("title"), "pos": m["pos"], "kind": m.S("kind")}
	e.addHist(&e.handoffs, h, 40)
	if u := m.S("url"); u != "" {
		openURL(withPosition(u, m.I("pos")))
		showToast("Continuar desde "+s.Peer.Name, firstNonEmpty(m.S("title"), u))
	}
}

// Añade la posición (segundos) a URLs de video conocidas.
func withPosition(u string, pos int64) string {
	if pos <= 0 {
		return u
	}
	if strings.Contains(u, "youtube.com/") || strings.Contains(u, "youtu.be/") || strings.Contains(u, "vimeo.com/") {
		sep := "?"
		if strings.Contains(u, "?") {
			sep = "&"
		}
		if strings.Contains(u, "vimeo.com/") {
			return fmt.Sprintf("%s#t=%ds", u, pos)
		}
		return fmt.Sprintf("%s%st=%d", u, sep, pos)
	}
	return u
}

func firstNonEmpty(a ...string) string {
	for _, s := range a {
		if s != "" {
			return s
		}
	}
	return ""
}

// Portapapeles local cambiado → enviar a todos.
func (e *Engine) OnLocalClip(txt string) {
	e.mu.Lock()
	if !e.set.ClipSync || txt == "" || txt == e.lastClip {
		e.mu.Unlock()
		return
	}
	e.lastClip = txt
	e.mu.Unlock()
	if clipDup("t:"+hashHex([]byte(txt)), 15*time.Second) {
		return // acaba de llegar de otro equipo (eco del portapapeles)
	}
	cid := newCid()
	clipDup("c:"+cid, 10*time.Minute)
	e.addHist(&e.clipHist, Msg{"text": txt, "from": e.set.Name, "ts": time.Now().Unix()}, 40)
	e.broadcast(Msg{"t": "clip", "text": txt, "cid": cid}, "")
}

func (e *Engine) SendClipTo(id, txt string) {
	if s := e.session(id); s != nil {
		s.C.Send(Msg{"t": "clip", "text": txt})
	}
}

func (e *Engine) SendOpen(id, url, title string, pos int64) error {
	s := e.session(id)
	if s == nil {
		return fmt.Errorf("equipo desconectado")
	}
	return s.C.Send(Msg{"t": "open", "kind": "url", "url": url, "title": title, "pos": pos})
}

// ---------- pantalla ----------

func (e *Engine) startStreaming(s *Session, m Msg) {
	if !e.set.AllowControl {
		s.C.Send(Msg{"t": "scr_denied"})
		return
	}
	s.scrMaxW = int(m.I("maxW"))
	if s.scrMaxW <= 0 {
		s.scrMaxW = 1280
	}
	s.scrQ = int(m.I("q"))
	if s.scrQ <= 0 || s.scrQ > 95 {
		s.scrQ = 60
	}
	s.scrFPS = int(m.I("fps"))
	if s.scrFPS <= 0 || s.scrFPS > 30 {
		s.scrFPS = 12
	}
	s.scrDisp = int(m.I("display"))
	if s.scrDisp < 0 || s.scrDisp >= numDisplays() {
		s.scrDisp = 0
	}
	setInputDisplay(s.scrDisp)
	if s.streaming.Swap(true) {
		// Ya transmitiendo: solo cambió el monitor o la calidad.
		s.C.Send(Msg{"t": "scr_info", "w": 0, "h": 0, "display": s.scrDisp, "displays": numDisplays()})
		return
	}
	safeGo("screenShare", func() {
		var lastSum uint64
		sentDisp := -1
		q := s.scrQ
		for s.streaming.Load() {
			t0 := time.Now()
			disp := s.scrDisp
			jpg, w, h, err := captureScreen(disp, s.scrMaxW, q)
			if err != nil {
				log.Println("captura:", err)
				time.Sleep(time.Second)
				continue
			}
			if sentDisp != disp {
				s.C.Send(Msg{"t": "scr_info", "w": w, "h": h, "display": disp, "displays": numDisplays()})
				sentDisp = disp
			}
			sum := quickHash(jpg)
			if sum != lastSum {
				ts := time.Now()
				if s.C.SendScreen(jpg) != nil {
					return
				}
				lastSum = sum
				// Calidad adaptativa según lo que tarda la red en aceptar el fotograma.
				frame := time.Second / time.Duration(s.scrFPS)
				if d := time.Since(ts); d > frame && q > 30 {
					q -= 6
				} else if d < frame/3 && q < s.scrQ {
					q += 2
				}
			}
			wait := time.Second/time.Duration(s.scrFPS) - time.Since(t0)
			if wait > 0 {
				time.Sleep(wait)
			}
		}
	})
}

func quickHash(b []byte) uint64 {
	var h uint64 = 1469598103934665603
	step := len(b)/4096 + 1
	for i := 0; i < len(b); i += step {
		h ^= uint64(b[i])
		h *= 1099511628211
	}
	return h ^ uint64(len(b))
}

func (e *Engine) ViewStart(id string, maxW int, codec string) error {
	s := e.session(id)
	if s == nil {
		return fmt.Errorf("equipo desconectado")
	}
	e.mu.Lock()
	h264 := s.Peer.Caps.B("h264")
	e.mu.Unlock()
	if !h264 {
		codec = "jpeg"
	}
	return s.C.Send(Msg{"t": "scr_start", "maxW": maxW, "q": 60, "fps": 15, "codec": codec})
}

func (e *Engine) ViewStop(id string) {
	if s := e.session(id); s != nil {
		s.C.Send(Msg{"t": "scr_stop"})
	}
}

func (e *Engine) SendInput(id string, m Msg) {
	if s := e.session(id); s != nil {
		m["t"] = "in"
		s.C.Send(m)
	}
}

// ---------- estado para la UI ----------

func (e *Engine) State() Msg {
	// systemStatus (COM/WMI en Windows) y localAddrs pueden tardar: se calculan SIN e.mu para no bloquear conexiones.
	meStatus, meAddrs := systemStatus(), localAddrs()
	e.mu.Lock()
	defer e.mu.Unlock()
	devs := []Msg{}
	for _, p := range e.peers {
		_, online := e.sessions[p.ID]
		d := Msg{"id": p.ID, "name": p.Name, "platform": p.Platform, "model": p.Model, "online": online,
			"status": p.Status, "addrs": p.Addrs, "lastSeen": p.LastSeen, "caps": p.Caps, "ver": p.Ver, "media": p.Media, "perms": p.Perms, "expires": p.Expires, "appCode": p.AppCode}
		if s := e.sessions[p.ID]; s != nil {
			d["rtt"] = s.rtt.Load()
			d["via"] = "lan"
			if isTailscale(s.C.RemoteIP()) {
				d["via"] = "tailscale"
			}
		}
		devs = append(devs, d)
	}
	sort.Slice(devs, func(i, j int) bool { return devs[i].S("name") < devs[j].S("name") })
	disc := []Msg{}
	for _, d := range e.disc {
		if _, paired := e.peers[d.ID]; !paired && time.Now().Unix()-d.Seen < 120 {
			disc = append(disc, Msg{"id": d.ID, "name": d.Name, "platform": d.Plat, "addr": d.Addr})
		}
	}
	prompts := []*pairPrompt{}
	for _, p := range e.prompts {
		prompts = append(prompts, p)
	}
	return Msg{"ev": "state", "me": Msg{"id": e.id.ID, "name": e.set.Name, "fp": e.id.FP, "addrs": meAddrs, "status": meStatus},
		"devices": devs, "discovered": disc, "prompts": prompts, "settings": e.set,
		"clip": nz(e.clipHist), "notifs": nz(e.notifs), "handoffs": nz(e.handoffs), "photos": nz(e.photos), "photoPrev": nz(e.photoPrevL), "sync": e.syncStatusLocked(), "transfers": nz(e.transfers),
		"tailscale": tailscaleState(), "kvm": kvmActive(), "uiToken": e.ui.token, "controlling": e.controllersLocked(), "pairOpen": e.pairingLeft(), "showOnLAN": e.set.ShowOnLAN, "activity": e.actListLocked(), "readlater": e.rlListLocked(), "version": AppVersion, "prevVersion": prevVersion(), "update": e.update, "elevated": isElevated(), "apk": apkState(), "tvs": e.TVList()}
}

func (e *Engine) UpdateSettings(raw json.RawMessage) {
	e.mu.Lock()
	json.Unmarshal(raw, &e.set)
	auto := e.set.Autostart
	e.mu.Unlock()
	setAutostart(auto)
	e.saveSettings()
	e.applyHotkeys()
	e.broadcast(e.hello(), "") // los pares ignoran hello tardío salvo para refrescar nombre
	e.ui.Push()
}

func nz(l []Msg) []Msg {
	if l == nil {
		return []Msg{}
	}
	return l
}

// Alertas de batería de otros equipos.
func (e *Engine) batteryAlert(p *Peer, prev, cur Msg) {
	b, chg := int(cur.F("bat")), cur.B("chg")
	if b < 0 {
		return
	}
	pb := -1
	if prev != nil {
		pb = int(prev.F("bat"))
	}
	switch {
	case !chg && b <= 15 && (pb < 0 || pb > 15):
		showToast("Batería baja en "+p.Name, fmt.Sprintf("Queda %d%%. Conéctalo al cargador.", b))
	case chg && b >= 100 && pb >= 0 && pb < 100:
		showToast(p.Name+" está cargado", "La batería llegó al 100%.")
	}
}

func (e *Engine) SendCmd(id, c, arg string) error {
	s := e.session(id)
	if s == nil {
		return fmt.Errorf("equipo desconectado")
	}
	return s.C.Send(Msg{"t": "cmd", "c": c, "arg": arg})
}

func (e *Engine) SendRaw(id string, m Msg) error {
	s := e.session(id)
	if s == nil {
		return fmt.Errorf("equipo desconectado")
	}
	return s.C.Send(m)
}

// onCmd: funciones del PC pedidas desde otro equipo. Siempre responde con cmd_res.
func (e *Engine) onCmd(s *Session, c, arg string) {
	res := func(reason string) { s.C.Send(Msg{"t": "cmd_res", "c": c, "ok": reason == "", "reason": reason}) }
	if c != "open_app_name" {
		defer func() {
			if r := inputBlockedReason(); r != "" && (c == "keys" || c == "close_active" || c == "switch_app") {
				res(r)
			} else {
				res("")
			}
		}()
	}
	switch c {
	case "screenshot":
		// Captura a resolución completa y se envía como archivo que se abre al llegar.
		safeGo("screenshot", func() {
			jpg, _, _, err := captureScreen(0, 0, 90)
			if err != nil {
				return
			}
			name := "Captura PC " + time.Now().Format("2006-01-02 15.04.05") + ".jpg"
			e.SendStream(s.Peer.ID, name, "", int64(len(jpg)), bytes.NewReader(jpg), true)
		})
	case "open_app":
		openApp(arg)
	case "open_app_name":
		safeGo("open_app_name", func() {
			q := strings.ToLower(arg)
			for _, a := range listApps() {
				if strings.Contains(strings.ToLower(a.S("name")), q) {
					openApp(a.S("id"))
					res("")
					return
				}
			}
			e.inputError(s, "app:"+arg)
			res("app:" + arg)
		})
	case "ms_settings": // página de Configuración de Windows (solo letras y guiones)
		if ok, _ := regexp.MatchString(`^[a-z0-9-]{1,40}$`, arg); ok {
			shellOpen("ms-settings:" + arg)
		}
	case "keys":
		keys := []any{}
		for _, k := range strings.Split(arg, "+") {
			keys = append(keys, k)
		}
		injectInput(Msg{"k": "combo", "keys": keys})
	case "focus_win":
		focusWindow(arg)
		safeGo("focus_win", func() { time.Sleep(400 * time.Millisecond); s.C.Send(Msg{"t": "wins", "list": listWindows()}) })
	case "close_win":
		closeWindow(arg)
		safeGo("close_win", func() { time.Sleep(700 * time.Millisecond); s.C.Send(Msg{"t": "wins", "list": listWindows()}) })
	default:
		pcCommand(c)
	}
}

func localMACs() []string {
	var out []string
	ifs, _ := net.Interfaces()
	for _, i := range ifs {
		if i.Flags&net.FlagUp == 0 || i.Flags&net.FlagLoopback != 0 || len(i.HardwareAddr) != 6 {
			continue
		}
		as, _ := i.Addrs()
		has4 := false
		for _, a := range as {
			if ipn, ok := a.(*net.IPNet); ok && ipn.IP.To4() != nil && !isTailscale(ipn.IP.String()) && !ipn.IP.IsLinkLocalUnicast() {
				has4 = true
			}
		}
		if has4 {
			out = append(out, i.HardwareAddr.String())
		}
	}
	return out
}

// inputError avisa al que controla por qué no se puede obedecer (máx. cada 3 s).
func (e *Engine) inputError(s *Session, reason string) {
	now := time.Now().UnixMilli()
	if prev, _ := s.lastReason.Load().(string); prev == reason && now-s.lastErr.Load() < 3000 {
		return
	}
	s.lastErr.Store(now)
	s.lastReason.Store(reason)
	s.C.Send(Msg{"t": "in_err", "reason": reason})
}

func apkState() Msg {
	if a := localApk(); a != nil {
		return Msg{"v": a.V, "code": a.Code}
	}
	return nil
}

func (e *Engine) applyHotkeys() {
	e.mu.Lock()
	hk := append([]Hotkey(nil), e.set.Hotkeys...)
	e.mu.Unlock()
	hotkeysSet(hk, e.RunHotkey)
}
