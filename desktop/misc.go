package main

import (
	"fmt"
	"mime/multipart"
	"net"
	"net/http"
	"net/textproto"
	"os"
	"os/exec"
	"runtime"
	"strings"
	"sync"
	"time"
)

func goos() string   { return runtime.GOOS }
func goarch() string { return runtime.GOARCH }

func portListening(port int) (bool, string) {
	c, err := net.DialTimeout("tcp", fmt.Sprintf("127.0.0.1:%d", port), 1500*time.Millisecond)
	if err != nil {
		return false, "No responde en el puerto " + fmt.Sprint(port) + ": otro programa lo ocupa o Syncro no pudo abrirlo."
	}
	c.Close()
	return true, ""
}

// Filtros de notificaciones reenviadas desde otros equipos.
func (e *Engine) notifMuted(app string) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	for _, a := range e.set.MutedApps {
		if strings.EqualFold(a, app) {
			return true
		}
	}
	return false
}

func (e *Engine) inQuietHours() bool {
	e.mu.Lock()
	f, t := e.set.QuietFrom, e.set.QuietTo
	e.mu.Unlock()
	return inQuiet(time.Now().Format("15:04"), f, t)
}

func inQuiet(now, from, to string) bool {
	if from == "" || to == "" || from == to {
		return false
	}
	if from < to {
		return now >= from && now < to
	}
	return now >= from || now < to // cruza la medianoche
}

// ---------- cámara del teléfono como webcam (flujo MJPEG para OBS u otros) ----------

type camHub struct {
	mu     sync.Mutex
	last   map[string][]byte
	seq    map[string]int
	cond   *sync.Cond
	inited bool
}

func (h *UIHub) camInit() {
	h.cam.mu.Lock()
	if !h.cam.inited {
		h.cam.last, h.cam.seq, h.cam.cond, h.cam.inited = map[string][]byte{}, map[string]int{}, sync.NewCond(&h.cam.mu), true
	}
	h.cam.mu.Unlock()
}

func (h *UIHub) camSet(peer string, jpg []byte) {
	h.camInit()
	h.cam.mu.Lock()
	h.cam.last[peer] = append([]byte(nil), jpg...)
	h.cam.seq[peer]++
	h.cam.mu.Unlock()
	h.cam.cond.Broadcast()
}

// serveCam: multipart/x-mixed-replace. Se usa como "Fuente de navegador" o "Fuente multimedia" en OBS.
func (h *UIHub) serveCam(w http.ResponseWriter, r *http.Request) {
	h.camInit()
	peer := r.URL.Query().Get("dev")
	mw := multipart.NewWriter(w)
	w.Header().Set("Content-Type", "multipart/x-mixed-replace; boundary="+mw.Boundary())
	w.Header().Set("Cache-Control", "no-store")
	done := r.Context().Done()
	go func() { <-done; h.cam.cond.Broadcast() }()
	seen := -1
	for {
		h.cam.mu.Lock()
		for h.cam.seq[peer] == seen {
			select {
			case <-done:
				h.cam.mu.Unlock()
				return
			default:
			}
			h.cam.cond.Wait()
		}
		seen = h.cam.seq[peer]
		frame := h.cam.last[peer]
		h.cam.mu.Unlock()
		select {
		case <-done:
			return
		default:
		}
		pw, err := mw.CreatePart(textproto.MIMEHeader{"Content-Type": {"image/jpeg"}, "Content-Length": {fmt.Sprint(len(frame))}})
		if err != nil {
			return
		}
		if _, err := pw.Write(frame); err != nil {
			return
		}
		if f, ok := w.(http.Flusher); ok {
			f.Flush()
		}
	}
}

func restartSelf() {
	exe, err := os.Executable()
	if err != nil {
		return
	}
	cmd := exec.Command(exe, "--updated", "--hidden")
	cmd.Start()
	os.Exit(0)
}

// directAddr añade las direcciones típicas de Wi‑Fi Direct / punto de acceso del teléfono.
func (e *Engine) directAddr() {
	e.mu.Lock()
	for _, p := range e.peers {
		if p.Platform != "android" {
			continue
		}
		for _, a := range []string{"192.168.49.1", "192.168.43.1", "172.20.10.1"} {
			if !contains(p.Addrs, a) {
				p.Addrs = append(p.Addrs, a)
			}
		}
	}
	e.mu.Unlock()
	e.savePeers()
}

// ---------- modo privado: ventana de vinculación ----------

func (e *Engine) pairingOpen() bool { return time.Now().Unix() < e.pairUntil.Load() }

func (e *Engine) pairingLeft() int {
	if d := e.pairUntil.Load() - time.Now().Unix(); d > 0 {
		return int(d)
	}
	return 0
}

// OpenPairing permite durante `sec` segundos que otros equipos pidan vincularse y te vean en la red.
func (e *Engine) OpenPairing(sec int) {
	e.pairUntil.Store(time.Now().Add(time.Duration(sec) * time.Second).Unix())
	e.logAct("", "ventana de vinculación abierta", fmt.Sprintf("%d s", sec))
	e.ui.Push()
	time.AfterFunc(time.Duration(sec)*time.Second+time.Second, func() { e.ui.Push() })
}

func (e *Engine) ClosePairing() { e.pairUntil.Store(0); e.ui.Push() }

// visibleOnLAN: se anuncia por mDNS solo si el usuario lo permite o hay una ventana abierta.
func (e *Engine) visibleOnLAN() bool { return e.set.ShowOnLAN || e.pairingOpen() }

func (e *Engine) knownFP(fp string) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	for _, p := range e.peers {
		if p.FP == fp {
			return true
		}
	}
	return false
}

func (e *Engine) hasLiveToken() bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	for _, t := range e.tokens {
		if time.Now().Before(t) {
			return true
		}
	}
	return false
}

var blockedSeen sync.Map

// logBlocked registra un intento bloqueado como máximo una vez por minuto y por dirección.
func (e *Engine) logBlocked(addr string) {
	host := addr
	if h, _, err := net.SplitHostPort(addr); err == nil {
		host = h
	}
	if t, ok := blockedSeen.Load(host); ok && time.Since(t.(time.Time)) < time.Minute {
		return
	}
	blockedSeen.Store(host, time.Now())
	e.logAct("", "conexión bloqueada", host+" no está vinculado")
}

// ---------- portapapeles: anti-bucle ----------
// Con 3 o más equipos el reenvío (hub) hacía rebotar el mismo texto para siempre.
// Cada mensaje lleva un id (cid) y cada equipo ignora los que ya vio; sin cid (versiones antiguas) se compara el contenido.

var (
	clipSeenMu sync.Mutex
	clipSeen   = map[string]time.Time{}
)

// clipDup devuelve true si la clave ya se vio dentro de la ventana; si no, la registra.
func clipDup(key string, window time.Duration) bool {
	clipSeenMu.Lock()
	defer clipSeenMu.Unlock()
	now := time.Now()
	if t, ok := clipSeen[key]; ok && now.Sub(t) < window {
		return true
	}
	clipSeen[key] = now
	if len(clipSeen) > 300 {
		for k, t := range clipSeen {
			if now.Sub(t) > 2*time.Minute {
				delete(clipSeen, k)
			}
		}
	}
	return false
}

// clipKey: id del mensaje si existe, si no el hash del contenido (ventana corta).
func clipKey(m Msg, kind, content string) (string, time.Duration) {
	if cid := m.S("cid"); cid != "" {
		return "c:" + cid, 10 * time.Minute
	}
	return kind + ":" + hashHex([]byte(content)), 8 * time.Second
}

func newCid() string { return fmt.Sprintf("%x", time.Now().UnixNano()^int64(os.Getpid())<<20)[:12] }
