package main

import (
	"bytes"
	"crypto/aes"
	"crypto/cipher"
	"crypto/pbkdf2"
	"crypto/rand"
	"crypto/sha256"
	"encoding/base64"
	"encoding/json"
	"errors"
	"fmt"
	"html"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"sort"
	"strings"
	"sync"
	"time"
)

// ---------- rutinas, disparadores, atajos y botones ----------

type Step struct {
	Dev  string `json:"dev"` // id del equipo, "" o "local"
	C    string `json:"c"`
	Arg  string `json:"arg"`
	Wait int    `json:"wait"` // ms de espera tras el paso
}

type Routine struct {
	ID    string `json:"id"`
	Name  string `json:"name"`
	Icon  string `json:"icon"`
	Steps []Step `json:"steps"`
}

type Trigger struct {
	ID      string `json:"id"`
	On      string `json:"on"` // time, peer_online, peer_offline, peer_battery, ac_on, ac_off, wifi_on, wifi_off, startup
	Arg     string `json:"arg"`
	N       int    `json:"n"`
	Routine string `json:"routine"`
	Enabled bool   `json:"enabled"`
}

type Hotkey struct {
	Combo   string `json:"combo"`
	Routine string `json:"routine"`
	Step
}

type Button struct {
	ID    string `json:"id"`
	Label string `json:"label"`
	Icon  string `json:"icon"`
	Color string `json:"color"`
	Kind  string `json:"kind"` // keys, app, url, cmd, routine
	Dev   string `json:"dev"`
	Arg   string `json:"arg"`
}

// runStep ejecuta una acción en este equipo o en otro.
func (e *Engine) runStep(st Step) {
	switch {
	case st.Dev == "" || st.Dev == "local":
		e.runLocal(st.C, st.Arg)
	case strings.HasPrefix(st.Dev, "tv:"):
		if err := e.TVRun(strings.TrimPrefix(st.Dev, "tv:"), st.C, st.Arg); err != nil {
			e.ui.Event(Msg{"ev": "toast", "text": "TV: " + err.Error()})
		}
	case st.C == "open_url":
		e.SendOpen(st.Dev, st.Arg, "", 0)
	default:
		e.SendCmd(st.Dev, st.C, st.Arg)
	}
	if st.Wait > 0 {
		time.Sleep(time.Duration(st.Wait) * time.Millisecond)
	}
}

func (e *Engine) runLocal(c, arg string) {
	e.onCmd(&Session{Peer: &Peer{ID: "local", Name: "Este PC"}}, c, arg)
}

func (e *Engine) RunRoutine(id string) {
	e.mu.Lock()
	var r *Routine
	for i := range e.set.Routines {
		if e.set.Routines[i].ID == id {
			c := e.set.Routines[i]
			r = &c
		}
	}
	e.mu.Unlock()
	if r == nil {
		return
	}
	e.logAct("", "rutina", r.Name)
	for _, st := range r.Steps {
		e.runStep(st)
	}
}

func (e *Engine) RunButton(b Button) {
	switch b.Kind {
	case "routine":
		go e.RunRoutine(b.Arg)
	case "keys":
		e.runStep(Step{Dev: b.Dev, C: "keys", Arg: b.Arg})
	case "app":
		e.runStep(Step{Dev: b.Dev, C: "open_app_name", Arg: b.Arg})
	case "url":
		e.runStep(Step{Dev: b.Dev, C: "open_url", Arg: b.Arg})
	default:
		e.runStep(Step{Dev: b.Dev, C: b.Arg})
	}
}

// RunHotkey es lo que se llama al pulsar un atajo global.
func (e *Engine) RunHotkey(h Hotkey) {
	if h.Routine != "" {
		go e.RunRoutine(h.Routine)
		return
	}
	go e.runStep(h.Step)
}

// AutomationLoop evalúa los disparadores cada pocos segundos.
func (e *Engine) AutomationLoop() {
	prevOnline := map[string]bool{}
	prevBat := map[string]int{}
	prevAC, prevSSID := -1, "\x00"
	firstTick := true
	var lastMin string
	for range time.Tick(5 * time.Second) {
		e.mu.Lock()
		trs := append([]Trigger(nil), e.set.Triggers...)
		onl := map[string]bool{}
		bat := map[string]int{}
		for id, s := range e.sessions {
			onl[id] = true
			if s.Peer.Status != nil {
				bat[id] = int(s.Peer.Status.F("bat"))
			}
		}
		e.mu.Unlock()
		st := systemStatus()
		ac := 0
		if st.B("chg") {
			ac = 1
		}
		ssid := currentSSID()
		now := time.Now().Format("15:04")
		fire := func(t Trigger) {
			if t.Enabled && t.Routine != "" {
				go e.RunRoutine(t.Routine)
			}
		}
		for _, t := range trs {
			switch t.On {
			case "startup":
				if firstTick {
					fire(t)
				}
			case "time":
				if now != lastMin && now == t.Arg {
					fire(t)
				}
			case "peer_online":
				if onl[t.Arg] && !prevOnline[t.Arg] && !firstTick {
					fire(t)
				}
			case "peer_offline":
				if !onl[t.Arg] && prevOnline[t.Arg] {
					fire(t)
				}
			case "peer_battery":
				if b, ok := bat[t.Arg]; ok && b >= 0 && b <= t.N {
					if pb, had := prevBat[t.Arg]; had && pb > t.N {
						fire(t)
					}
				}
			case "ac_on":
				if ac == 1 && prevAC == 0 {
					fire(t)
				}
			case "ac_off":
				if ac == 0 && prevAC == 1 {
					fire(t)
				}
			case "wifi_on":
				if ssid == t.Arg && prevSSID != t.Arg && prevSSID != "\x00" {
					fire(t)
				}
			case "wifi_off":
				if ssid != t.Arg && prevSSID == t.Arg {
					fire(t)
				}
			}
		}
		lastMin = now
		prevOnline, prevBat, prevAC, prevSSID, firstTick = onl, bat, ac, ssid, false
	}
}

// ---------- Leer después ----------

type RLItem struct {
	ID    string `json:"id"`
	URL   string `json:"url"`
	Title string `json:"title"`
	Desc  string `json:"desc"`
	Img   string `json:"img"`
	Pos   int64  `json:"pos"` // segundos o porcentaje de lectura
	TS    int64  `json:"ts"`
	Done  bool   `json:"done"`
	Del   bool   `json:"del"`
	From  string `json:"from"`
}

type rlStore struct {
	mu    sync.Mutex
	items map[string]RLItem
}

func (e *Engine) loadRL() {
	e.rl.items = map[string]RLItem{}
	var l []RLItem
	if b, err := os.ReadFile(filepath.Join(e.dir, "readlater.json")); err == nil && json.Unmarshal(b, &l) == nil {
		for _, it := range l {
			e.rl.items[it.ID] = it
		}
	}
}

func (e *Engine) rlList(withDeleted bool) []RLItem {
	e.rl.mu.Lock()
	defer e.rl.mu.Unlock()
	out := []RLItem{}
	for _, it := range e.rl.items {
		if it.Del && !withDeleted {
			continue
		}
		out = append(out, it)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].TS > out[j].TS })
	return out
}

func (e *Engine) rlSave() {
	b, _ := json.Marshal(e.rlList(true))
	os.WriteFile(filepath.Join(e.dir, "readlater.json"), b, 0600)
}

// rlMerge incorpora elementos (gana el más reciente). Devuelve si hubo cambios.
func (e *Engine) rlMerge(in []RLItem) bool {
	changed := false
	e.rl.mu.Lock()
	for _, it := range in {
		if it.ID == "" {
			continue
		}
		if cur, ok := e.rl.items[it.ID]; !ok || it.TS > cur.TS {
			e.rl.items[it.ID] = it
			changed = true
		}
	}
	e.rl.mu.Unlock()
	if changed {
		e.rlSave()
		e.ui.Push()
	}
	return changed
}

func (e *Engine) rlBroadcast(items []RLItem, except string) {
	e.broadcast(Msg{"t": "rl", "items": items}, except)
}

// RLAdd guarda un enlace (con vista previa) y lo sincroniza.
func (e *Engine) RLAdd(u, title string, pos int64) RLItem {
	it := RLItem{ID: randomToken()[:12], URL: u, Title: title, Pos: pos, TS: time.Now().Unix(), From: e.set.Name}
	e.rlMerge([]RLItem{it})
	e.rlBroadcast([]RLItem{it}, "")
	go func() {
		p := fetchPreview(u)
		if p.Title != "" || p.Img != "" {
			if it.Title == "" {
				it.Title = p.Title
			}
			it.Desc, it.Img, it.TS = p.Desc, p.Img, time.Now().Unix()
			e.rlMerge([]RLItem{it})
			e.rlBroadcast([]RLItem{it}, "")
		}
	}()
	return it
}

func (e *Engine) RLUpdate(id string, f func(*RLItem)) {
	e.rl.mu.Lock()
	it, ok := e.rl.items[id]
	e.rl.mu.Unlock()
	if !ok {
		return
	}
	f(&it)
	it.TS = time.Now().Unix()
	e.rlMerge([]RLItem{it})
	e.rlBroadcast([]RLItem{it}, "")
}

// ---------- vista previa de enlaces ----------

type Preview struct {
	Title string `json:"title"`
	Desc  string `json:"desc"`
	Img   string `json:"img"`
}

var (
	reTitle = regexp.MustCompile(`(?is)<title[^>]*>(.*?)</title>`)
	reMeta  = regexp.MustCompile(`(?is)<meta\s+[^>]*>`)
	reAttr  = regexp.MustCompile(`(?is)(\w[\w:-]*)\s*=\s*("([^"]*)"|'([^']*)')`)
)

func fetchPreview(raw string) Preview {
	var p Preview
	u, err := url.Parse(raw)
	if err != nil || (u.Scheme != "http" && u.Scheme != "https") {
		return p
	}
	cl := &http.Client{Timeout: 6 * time.Second}
	req, _ := http.NewRequest("GET", raw, nil)
	req.Header.Set("User-Agent", "Mozilla/5.0 (compatible; Syncro/2)")
	resp, err := cl.Do(req)
	if err != nil {
		return p
	}
	defer resp.Body.Close()
	body, _ := io.ReadAll(io.LimitReader(resp.Body, 400<<10))
	return parsePreview(string(body), u)
}

func parsePreview(doc string, base *url.URL) Preview {
	var p Preview
	meta := map[string]string{}
	for _, tag := range reMeta.FindAllString(doc, 80) {
		attrs := map[string]string{}
		for _, m := range reAttr.FindAllStringSubmatch(tag, -1) {
			v := m[3]
			if v == "" {
				v = m[4]
			}
			attrs[strings.ToLower(m[1])] = v
		}
		k := attrs["property"]
		if k == "" {
			k = attrs["name"]
		}
		if k != "" && attrs["content"] != "" {
			meta[strings.ToLower(k)] = html.UnescapeString(attrs["content"])
		}
	}
	p.Title = meta["og:title"]
	if p.Title == "" {
		if m := reTitle.FindStringSubmatch(doc); m != nil {
			p.Title = html.UnescapeString(strings.Join(strings.Fields(m[1]), " "))
		}
	}
	p.Desc = meta["og:description"]
	if p.Desc == "" {
		p.Desc = meta["description"]
	}
	if len(p.Desc) > 240 {
		p.Desc = p.Desc[:240] + "…"
	}
	if img := meta["og:image"]; img != "" {
		if iu, err := base.Parse(img); err == nil {
			p.Img = iu.String()
		}
	}
	return p
}

// ---------- respaldo y restauración de configuración ----------

var backupFiles = []string{"id", "cert.pem", "key.pem", "peers.json", "settings.json", "readlater.json", "tvs.json", "tv_cert.pem", "tv_key.pem", "photos.json"}

const backupMagic = "SYBK1"

func (e *Engine) ExportBackup(password string) ([]byte, error) {
	if len(password) < 4 {
		return nil, errors.New("la contraseña es muy corta")
	}
	files := map[string]string{}
	for _, n := range backupFiles {
		if b, err := os.ReadFile(filepath.Join(e.dir, n)); err == nil {
			files[n] = base64.StdEncoding.EncodeToString(b)
		}
	}
	plain, _ := json.Marshal(map[string]any{"v": 1, "from": e.set.Name, "ts": time.Now().Unix(), "files": files})
	return sealBackup(plain, password)
}

func sealBackup(plain []byte, password string) ([]byte, error) {
	salt := make([]byte, 16)
	nonce := make([]byte, 12)
	rand.Read(salt)
	rand.Read(nonce)
	key, err := pbkdf2.Key(sha256.New, password, salt, 200000, 32)
	if err != nil {
		return nil, err
	}
	blk, _ := aes.NewCipher(key)
	g, _ := cipher.NewGCM(blk)
	out := append([]byte(backupMagic), salt...)
	out = append(out, nonce...)
	return g.Seal(out, nonce, plain, []byte(backupMagic)), nil
}

func openBackup(data []byte, password string) ([]byte, error) {
	if len(data) < len(backupMagic)+28+16 || string(data[:5]) != backupMagic {
		return nil, errors.New("no es un respaldo de Syncro")
	}
	salt, nonce, ct := data[5:21], data[21:33], data[33:]
	key, err := pbkdf2.Key(sha256.New, password, salt, 200000, 32)
	if err != nil {
		return nil, err
	}
	blk, _ := aes.NewCipher(key)
	g, _ := cipher.NewGCM(blk)
	plain, err := g.Open(nil, nonce, ct, []byte(backupMagic))
	if err != nil {
		return nil, errors.New("contraseña incorrecta o archivo dañado")
	}
	return plain, nil
}

// ImportBackup reemplaza identidad, vinculaciones y ajustes. Hay que reiniciar Syncro después.
func (e *Engine) ImportBackup(data []byte, password string) error {
	plain, err := openBackup(data, password)
	if err != nil {
		return err
	}
	var doc struct {
		Files map[string]string `json:"files"`
	}
	if json.Unmarshal(plain, &doc) != nil || len(doc.Files) == 0 {
		return errors.New("respaldo vacío")
	}
	for _, n := range backupFiles {
		b64, ok := doc.Files[n]
		if !ok {
			continue
		}
		b, err := base64.StdEncoding.DecodeString(b64)
		if err != nil {
			return err
		}
		if err := os.WriteFile(filepath.Join(e.dir, n), bytes.TrimSpace(b), 0600); err != nil {
			return err
		}
	}
	return nil
}

func osName() string { return fmt.Sprintf("%s/%s", goos(), goarch()) }
