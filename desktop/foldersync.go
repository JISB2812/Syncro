package main

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io/fs"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"sync"
	"time"
)

// Carpeta sincronizada PC ↔ teléfonos.
//
// Cada equipo publica un índice (archivo, tamaño, fecha de modificación) y las bajas recientes.
// Al recibir el índice del otro se piden los archivos que faltan o son más nuevos; gana el más reciente
// y la versión reemplazada o borrada se guarda en «.syncro/anteriores» (30 días). Mismo algoritmo en Android (Sync.kt).

const (
	syncTol      = 2                // segundos de tolerancia entre fechas
	syncTombTTL  = 30 * 24 * 3600   // las bajas se recuerdan 30 días
	syncMaxFiles = 5000             // límite de archivos por carpeta
	syncPendTTL  = 10 * 60          // un pedido sin respuesta se reintenta a los 10 min
	syncMeta     = ".syncro"        // carpeta interna (estado, temporales, versiones anteriores)
	syncInterval = 15 * time.Second // cada cuánto se revisa la carpeta
	syncResend   = 2 * 60           // reenvío del índice aunque no cambie
)

type syncEntry struct {
	N string `json:"n"`
	S int64  `json:"s,omitempty"`
	M int64  `json:"m"`
}

type syncIdx struct {
	Files []syncEntry `json:"files"`
	Dels  []syncEntry `json:"dels"`
}

type folderSync struct {
	mu    sync.Mutex
	dir   string
	known map[string]bool
	tomb  map[string]int64
	pend  map[string]int64
	cur   map[string]syncEntry
	log   []Msg
	last  int64
	err   string
}

func newFolderSync(dir string) (*folderSync, error) {
	if dir == "" {
		return nil, errors.New("sin carpeta")
	}
	if err := os.MkdirAll(filepath.Join(dir, syncMeta, "tmp"), 0755); err != nil {
		return nil, err
	}
	f := &folderSync{dir: dir, known: map[string]bool{}, tomb: map[string]int64{}, pend: map[string]int64{}}
	var st struct {
		Known []string         `json:"known"`
		Tomb  map[string]int64 `json:"tomb"`
	}
	if b, err := os.ReadFile(f.statePath()); err == nil && json.Unmarshal(b, &st) == nil {
		for _, k := range st.Known {
			f.known[k] = true
		}
		if st.Tomb != nil {
			f.tomb = st.Tomb
		}
	}
	// temporales de una sesión anterior interrumpida
	os.RemoveAll(filepath.Join(dir, syncMeta, "tmp"))
	os.MkdirAll(filepath.Join(dir, syncMeta, "tmp"), 0755)
	return f, nil
}

func (f *folderSync) statePath() string { return filepath.Join(f.dir, syncMeta, "estado.json") }
func (f *folderSync) TmpDir() string    { return filepath.Join(f.dir, syncMeta, "tmp") }

func (f *folderSync) save() {
	ks := make([]string, 0, len(f.known))
	for k := range f.known {
		ks = append(ks, k)
	}
	sort.Strings(ks)
	b, _ := json.Marshal(Msg{"known": ks, "tomb": f.tomb})
	os.WriteFile(f.statePath(), b, 0644)
}

func syncHidden(rel string) bool {
	for _, p := range strings.Split(rel, "/") {
		if strings.HasPrefix(p, ".") || strings.HasPrefix(p, "~$") || strings.EqualFold(p, "desktop.ini") || strings.EqualFold(p, "thumbs.db") {
			return true
		}
	}
	return false
}

func (f *folderSync) scan() map[string]syncEntry {
	out := map[string]syncEntry{}
	filepath.WalkDir(f.dir, func(p string, d fs.DirEntry, err error) error {
		if err != nil || len(out) >= syncMaxFiles {
			return nil
		}
		rel, _ := filepath.Rel(f.dir, p)
		rel = filepath.ToSlash(rel)
		if rel == "." {
			return nil
		}
		if syncHidden(rel) {
			if d.IsDir() {
				return filepath.SkipDir
			}
			return nil
		}
		if d.IsDir() {
			return nil
		}
		if info, err := d.Info(); err == nil && info.Mode().IsRegular() {
			out[rel] = syncEntry{N: rel, S: info.Size(), M: info.ModTime().Unix()}
		}
		return nil
	})
	return out
}

func (f *folderSync) note(kind, name string) {
	f.log = append([]Msg{{"k": kind, "n": name, "ts": time.Now().Unix()}}, f.log...)
	if len(f.log) > 30 {
		f.log = f.log[:30]
	}
}

// Tick revisa la carpeta: detecta bajas locales y devuelve el índice a publicar.
func (f *folderSync) Tick(now int64) syncIdx {
	f.mu.Lock()
	defer f.mu.Unlock()
	cur := f.scan()
	changed := false
	for k := range f.known {
		if _, ok := cur[k]; !ok {
			f.tomb[k] = now
			delete(f.known, k)
			f.note("borrado aquí", k)
			changed = true
		}
	}
	for k := range cur {
		if !f.known[k] {
			f.known[k] = true
			delete(f.tomb, k)
			changed = true
		}
	}
	for k, t := range f.tomb {
		if now-t > syncTombTTL {
			delete(f.tomb, k)
			changed = true
		}
	}
	if changed {
		f.save()
	}
	f.cur = cur
	return f.indexLocked()
}

func (f *folderSync) indexLocked() syncIdx {
	idx := syncIdx{Files: []syncEntry{}, Dels: []syncEntry{}}
	for _, e := range f.cur {
		idx.Files = append(idx.Files, e)
	}
	for k, t := range f.tomb {
		idx.Dels = append(idx.Dels, syncEntry{N: k, M: t})
	}
	sort.Slice(idx.Files, func(i, j int) bool { return idx.Files[i].N < idx.Files[j].N })
	sort.Slice(idx.Dels, func(i, j int) bool { return idx.Dels[i].N < idx.Dels[j].N })
	return idx
}

func idxHash(i syncIdx) string {
	b, _ := json.Marshal(i)
	h := sha256.Sum256(b)
	return hex.EncodeToString(h[:8])
}

// Plan compara el índice remoto con el local: aplica las bajas remotas y devuelve los archivos a pedir.
func (f *folderSync) Plan(r syncIdx, now int64) []string {
	f.mu.Lock()
	defer f.mu.Unlock()
	if f.cur == nil {
		f.cur = f.scan()
	}
	want := []string{}
	for _, d := range r.Dels {
		n := sanitizeRel(d.N)
		if n == "" || syncHidden(n) {
			continue
		}
		if l, ok := f.cur[n]; ok && l.M <= d.M+syncTol {
			f.archive(n)
			delete(f.cur, n)
			delete(f.known, n)
			f.tomb[n] = d.M
			f.note("borrado en el otro equipo", n)
		}
	}
	for _, e := range r.Files {
		n := sanitizeRel(e.N)
		if n == "" || n != e.N || syncHidden(n) {
			continue
		}
		l, ok := f.cur[n]
		switch {
		case !ok && f.tomb[n] >= e.M: // lo borraste aquí después de esa versión: el otro lo borrará
			continue
		case ok && (e.M <= l.M+syncTol || (e.M <= l.M+syncTol*5 && e.S == l.S)):
			continue // igual o más viejo
		}
		if t := f.pend[n]; t > 0 && now-t < syncPendTTL {
			continue
		}
		f.pend[n] = now
		want = append(want, n)
	}
	f.save()
	return want
}

// archive mueve la versión local a .syncro/anteriores (con fecha) en vez de borrarla.
func (f *folderSync) archive(rel string) {
	src := filepath.Join(f.dir, filepath.FromSlash(rel))
	ext := filepath.Ext(rel)
	dst := filepath.Join(f.dir, syncMeta, "anteriores", filepath.FromSlash(strings.TrimSuffix(rel, ext)+" ("+time.Now().Format("2006-01-02 150405")+")"+ext))
	os.MkdirAll(filepath.Dir(dst), 0755)
	if os.Rename(src, dst) != nil {
		os.Remove(src)
	}
}

// Place coloca un archivo recibido en su ruta (la versión anterior pasa a «anteriores») y le pone la fecha original.
func (f *folderSync) Place(tmp, rel string, m int64) error {
	f.mu.Lock()
	defer f.mu.Unlock()
	delete(f.pend, rel)
	rel = sanitizeRel(rel)
	if rel == "" || syncHidden(rel) {
		os.Remove(tmp)
		return errors.New("ruta no válida")
	}
	dst := filepath.Join(f.dir, filepath.FromSlash(rel))
	if _, err := os.Stat(dst); err == nil {
		f.archive(rel)
	}
	os.MkdirAll(filepath.Dir(dst), 0755)
	if err := os.Rename(tmp, dst); err != nil {
		os.Remove(tmp)
		f.err = err.Error()
		return err
	}
	t := time.Unix(m, 0)
	os.Chtimes(dst, t, t)
	if st, err := os.Stat(dst); err == nil {
		if f.cur == nil {
			f.cur = map[string]syncEntry{}
		}
		f.cur[rel] = syncEntry{N: rel, S: st.Size(), M: m}
	}
	f.known[rel] = true
	delete(f.tomb, rel)
	f.last = time.Now().Unix()
	f.err = ""
	f.note("recibido", rel)
	f.save()
	return nil
}

// Path devuelve la ruta local de un archivo sincronizado para enviarlo.
func (f *folderSync) Path(rel string) (string, syncEntry, bool) {
	rel = sanitizeRel(rel)
	if rel == "" || syncHidden(rel) {
		return "", syncEntry{}, false
	}
	p := filepath.Join(f.dir, filepath.FromSlash(rel))
	st, err := os.Stat(p)
	if err != nil || !st.Mode().IsRegular() {
		return "", syncEntry{}, false
	}
	return p, syncEntry{N: rel, S: st.Size(), M: st.ModTime().Unix()}, true
}

func (f *folderSync) Status() Msg {
	f.mu.Lock()
	defer f.mu.Unlock()
	return Msg{"dir": f.dir, "files": len(f.cur), "last": f.last, "err": f.err, "log": append([]Msg{}, f.log...), "pending": len(f.pend)}
}

// ===== Integración con el motor =====

func defaultSyncDir() string {
	h, _ := os.UserHomeDir()
	return filepath.Join(h, "Syncro Sincronizada")
}

func (e *Engine) syncStart() {
	e.mu.Lock()
	on, dir := e.set.SyncOn, e.set.SyncDir
	e.mu.Unlock()
	var fsy *folderSync
	if on {
		if dir == "" {
			dir = defaultSyncDir()
		}
		var err error
		if fsy, err = newFolderSync(dir); err != nil {
			e.logAct("", "sincronizar", "no se pudo usar la carpeta: "+err.Error())
		}
	}
	e.mu.Lock()
	e.fsync = fsy
	e.syncSent = map[string]string{}
	e.mu.Unlock()
}

func (e *Engine) SetSync(on bool, dir string) {
	e.mu.Lock()
	e.set.SyncOn = on
	if dir = strings.TrimSpace(dir); dir != "" {
		e.set.SyncDir = dir
	}
	e.mu.Unlock()
	e.saveSettings()
	e.syncStart()
	go e.syncRound(true)
	e.ui.Push()
}

func (e *Engine) SyncStatus() Msg {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.syncStatusLocked()
}

// syncStatusLocked: llamar con e.mu tomado (lo usa State()).
func (e *Engine) syncStatusLocked() Msg {
	fsy, on, dir := e.fsync, e.set.SyncOn, e.set.SyncDir
	if dir == "" {
		dir = defaultSyncDir()
	}
	if fsy == nil {
		return Msg{"on": on, "dir": dir, "files": 0, "log": []Msg{}}
	}
	st := fsy.Status()
	st["on"] = on
	return st
}

func (e *Engine) syncLoop() {
	t := time.NewTicker(syncInterval)
	defer t.Stop()
	for range t.C {
		e.syncRound(false)
	}
}

// syncRound revisa la carpeta y envía el índice a los equipos conectados que lo admiten (si cambió o cada 2 min).
func (e *Engine) syncRound(force bool) {
	e.mu.Lock()
	fsy := e.fsync
	e.mu.Unlock()
	if fsy == nil {
		return
	}
	now := time.Now().Unix()
	idx := fsy.Tick(now)
	h := idxHash(idx)
	e.mu.Lock()
	targets := []*Session{}
	for id, s := range e.sessions {
		if !s.Peer.Caps.B("sync") {
			continue
		}
		if v, ok := s.Peer.Perms["files"]; ok && !v {
			continue
		}
		key := id + "|" + h
		if force || e.syncSent[id] != key || now-e.syncAt[id] > syncResend {
			e.syncSent[id], e.syncAt[id] = key, now
			targets = append(targets, s)
		}
	}
	e.mu.Unlock()
	for _, s := range targets {
		s.C.Send(Msg{"t": "sync_idx", "files": idx.Files, "dels": idx.Dels})
	}
	e.ui.PushThrottled()
}

func (e *Engine) onSyncIdx(s *Session, m Msg) {
	e.mu.Lock()
	fsy := e.fsync
	e.mu.Unlock()
	if fsy == nil {
		return
	}
	var r syncIdx
	b, _ := json.Marshal(m)
	if json.Unmarshal(b, &r) != nil {
		return
	}
	for _, n := range fsy.Plan(r, time.Now().Unix()) {
		s.C.Send(Msg{"t": "sync_get", "n": n})
	}
	e.ui.PushThrottled()
}

func (e *Engine) onSyncGet(s *Session, m Msg) {
	e.mu.Lock()
	fsy := e.fsync
	e.mu.Unlock()
	if fsy == nil {
		return
	}
	p, ent, ok := fsy.Path(m.S("n"))
	if !ok {
		return
	}
	go func() {
		f, err := os.Open(p)
		if err != nil {
			return
		}
		defer f.Close()
		e.sendStreamX(s.Peer.ID, filepath.Base(p), "", ent.S, f, false, Msg{"sync": true, "srel": ent.N, "mtime": ent.M, "quiet": true})
	}()
}
