package main

import (
	"crypto/sha256"
	"encoding/binary"
	"encoding/hex"
	"fmt"
	"hash"
	"io"
	"net/url"
	"os"
	"path/filepath"
	"strings"
	"sync/atomic"
	"time"
)

const chunkSize = 256 << 10

type recvFile struct {
	xid   uint32
	name  string
	srel  string // ruta en la carpeta sincronizada ("" si es un archivo normal)
	smt   int64
	path  string
	size  int64
	got   int64
	f     *os.File
	open  bool
	quiet bool // foto pedida por el propio usuario: sin notificación del sistema
	tid   string
	start time.Time
	h     hash.Hash
	peer  string
	off   int64  // bytes que ya tenía el receptor al reanudar
	part  string // archivo parcial si la transferencia es reanudable
	dir   string
}

func urlq(s string) string { return url.QueryEscape(s) }

func sanitizeRel(rel string) string {
	rel = strings.ReplaceAll(rel, "\\", "/")
	parts := []string{}
	for _, p := range strings.Split(rel, "/") {
		p = strings.TrimSpace(p)
		if p == "" || p == "." || p == ".." {
			continue
		}
		p = strings.Map(func(r rune) rune {
			if strings.ContainsRune(`<>:"|?*`, r) || r < 32 {
				return '_'
			}
			return r
		}, p)
		parts = append(parts, p)
	}
	return filepath.Join(parts...)
}

func uniquePath(p string) string {
	if _, err := os.Stat(p); err != nil {
		return p
	}
	ext := filepath.Ext(p)
	base := strings.TrimSuffix(p, ext)
	for i := 1; ; i++ {
		c := fmt.Sprintf("%s (%d)%s", base, i, ext)
		if _, err := os.Stat(c); err != nil {
			return c
		}
	}
}

func (e *Engine) setTransfer(tid string, upd Msg) {
	e.mu.Lock()
	found := false
	for _, t := range e.transfers {
		if t.S("id") == tid {
			for k, v := range upd {
				t[k] = v
			}
			found = true
			break
		}
	}
	if !found {
		upd["id"] = tid
		e.transfers = append([]Msg{upd}, e.transfers...)
		if len(e.transfers) > 40 {
			e.transfers = e.transfers[:40]
		}
	}
	e.mu.Unlock()
	e.ui.PushThrottled()
}

func (e *Engine) onOffer(s *Session, m Msg) {
	xid := uint32(m.I("xid"))
	name := sanitizeRel(m.S("name"))
	if name == "" {
		name = "archivo"
	}
	rel := sanitizeRel(m.S("rel"))
	// rel = ruta relativa incluyendo el nombre (p. ej. "Carpeta/sub/a.txt")
	dir := e.set.Downloads
	if rel != "" {
		dir = filepath.Join(e.set.Downloads, filepath.Dir(rel))
	}
	srel := ""
	if m.B("sync") { // archivo de la carpeta sincronizada: llega a un temporal y luego se coloca en su ruta
		e.mu.Lock()
		fsy := e.fsync
		e.mu.Unlock()
		if fsy == nil {
			s.C.Send(Msg{"t": "file_cancel", "xid": m.I("xid"), "by": "recv", "why": "La carpeta sincronizada está desactivada en el PC"})
			return
		}
		srel, dir = sanitizeRel(m.S("srel")), fsy.TmpDir()
		name = fmt.Sprintf("in-%d-%s", m.I("xid"), filepath.Base(name))
	}
	os.MkdirAll(dir, 0755)
	size := m.I("size")
	r := &recvFile{xid: xid, name: filepath.Base(name), size: size, open: m.B("open"), quiet: m.B("quiet"), start: time.Now(), h: sha256.New(), peer: s.Peer.ID, dir: dir, srel: srel, smt: m.I("mtime")}
	fid := sanitizeRel(m.S("fid"))
	var off int64
	if fid != "" && size > 0 {
		// Transferencia reanudable: el parcial se guarda aparte hasta que llega completo.
		pd := filepath.Join(e.set.Downloads, ".partial")
		os.MkdirAll(pd, 0755)
		r.part = filepath.Join(pd, s.Peer.ID[:min(8, len(s.Peer.ID))]+"-"+fid+".part")
		if st, err := os.Stat(r.part); err == nil && st.Size() > 0 && st.Size() < size {
			if f, err := os.OpenFile(r.part, os.O_RDWR, 0644); err == nil {
				if n, err := io.Copy(r.h, f); err == nil && n == st.Size() {
					off = n
					r.f = f // el cursor ya está al final tras la lectura
				} else {
					f.Close()
					r.h = sha256.New()
				}
			}
		}
		if r.f == nil {
			f, err := os.Create(r.part)
			if err != nil {
				s.C.Send(Msg{"t": "file_cancel", "xid": xid, "by": "recv", "why": "El PC no pudo crear el archivo (¿disco lleno o sin permiso?)"})
				return
			}
			r.f = f
		}
		r.path = filepath.Join(dir, r.name)
		r.got, r.off = off, off
		s.C.Send(Msg{"t": "file_resume", "xid": xid, "off": off})
		r.tid = fmt.Sprintf("r%s-%s", s.Peer.ID, fid)
	} else {
		p := uniquePath(filepath.Join(dir, r.name))
		f, err := os.Create(p)
		if err != nil {
			s.C.Send(Msg{"t": "file_cancel", "xid": xid, "by": "recv", "why": "El PC no pudo crear el archivo (¿disco lleno o sin permiso?)"})
			return
		}
		r.f, r.path, r.name = f, p, filepath.Base(p)
		r.tid = fmt.Sprintf("r%s-%d", s.Peer.ID, xid)
	}
	s.rmu.Lock()
	s.recv[xid] = r
	s.rmu.Unlock()
	e.setTransfer(r.tid, Msg{"dir": "in", "name": r.name, "peer": s.Peer.Name, "size": r.size, "done": off, "state": "run", "path": r.path, "ts": time.Now().Unix()})
}

func (e *Engine) onChunk(s *Session, b []byte) {
	if len(b) < 4 {
		return
	}
	xid := binary.BigEndian.Uint32(b)
	s.rmu.Lock()
	r := s.recv[xid]
	s.rmu.Unlock()
	if r == nil {
		return
	}
	// Crítico #4 de la auditoría externa: antes se ignoraba el error de Write (n, _ := r.f.Write(...)) y la
	// transferencia seguía recibiendo trozos hasta fallar recién en la verificación de hash final —
	// pudiendo quedar minutos escribiendo en un disco ya lleno o con error de E/S. Ahora se corta de inmediato.
	n, err := r.f.Write(b[4:])
	if err != nil {
		s.rmu.Lock()
		delete(s.recv, xid)
		s.rmu.Unlock()
		r.f.Close()
		if r.part != "" {
			os.Remove(r.part)
		} else {
			os.Remove(r.path)
		}
		s.C.Send(Msg{"t": "file_cancel", "xid": xid, "by": "recv", "why": "Error al escribir en disco (¿se llenó o se desconectó?)"})
		e.setTransfer(r.tid, Msg{"state": "error"})
		return
	}
	r.h.Write(b[4 : n+4])
	r.got += int64(n)
	e.setTransfer(r.tid, Msg{"done": r.got, "speed": speed(r.got-r.off, r.start)})
}

func (e *Engine) onFileDone(s *Session, m Msg) {
	xid := uint32(m.I("xid"))
	s.rmu.Lock()
	r := s.recv[xid]
	delete(s.recv, xid)
	s.rmu.Unlock()
	if r == nil {
		return
	}
	r.f.Close()
	st := "ok"
	if r.size > 0 && r.got != r.size {
		st = "error"
	}
	// Integridad: el emisor envía el SHA-256 del archivo completo.
	verified := false
	if want := m.S("sha256"); want != "" {
		if hex.EncodeToString(r.h.Sum(nil)) != want {
			st = "error"
		} else {
			verified = true
		}
	}
	if r.part != "" {
		if st == "ok" {
			final := uniquePath(filepath.Join(r.dir, r.name))
			if os.Rename(r.part, final) != nil {
				st = "error"
			} else {
				r.path, r.name = final, filepath.Base(final)
			}
		}
		if st == "error" {
			os.Remove(r.part)
		}
	} else if st == "error" {
		os.Remove(r.path)
	}
	if r.srel != "" {
		e.mu.Lock()
		fsy := e.fsync
		e.mu.Unlock()
		if st == "ok" && fsy != nil {
			if fsy.Place(r.path, r.srel, r.smt) != nil {
				st = "error"
			}
		} else {
			os.Remove(r.path)
		}
		e.setTransfer(r.tid, Msg{"state": st, "done": r.got, "verified": verified, "name": "⟳ " + r.srel, "path": ""})
		e.ui.PushThrottled()
		return
	}
	e.setTransfer(r.tid, Msg{"state": st, "done": r.got, "verified": verified, "path": r.path, "name": r.name})
	e.ui.Push()
	if st == "ok" {
		if r.open {
			openFile(r.path)
			e.addHist(&e.handoffs, Msg{"from": s.Peer.Name, "ts": time.Now().Unix(), "title": r.name, "kind": "file", "path": r.path}, 40)
		} else if r.quiet {
			// Foto que pediste tú: sin notificación del sistema; queda en la galería de Cámara para verla o descargarla.
			e.dropPrev(r.name)
			e.addHist(&e.photos, Msg{"name": r.name, "path": r.path, "from": s.Peer.Name, "ts": time.Now().Unix()}, 12)
			e.savePhotos()
			e.ui.Event(Msg{"ev": "toast", "text": "Foto recibida: " + r.name})
		} else {
			showToast("Archivo recibido de "+s.Peer.Name, r.name)
		}
	}
}

func (e *Engine) onFileCancel(s *Session, m Msg) {
	xid := uint32(m.I("xid"))
	s.rmu.Lock()
	r := s.recv[xid]
	delete(s.recv, xid)
	s.rmu.Unlock()
	if r != nil {
		r.f.Close()
		os.Remove(firstNonEmpty(r.part, r.path))
		e.setTransfer(r.tid, Msg{"state": "cancel"})
	}
}

// pauseTransfers: si la conexión se cae, los parciales se conservan para reanudar.
func (e *Engine) pauseTransfers(s *Session) {
	s.rmu.Lock()
	defer s.rmu.Unlock()
	for x, r := range s.recv {
		r.f.Close()
		if r.part == "" {
			os.Remove(r.path)
			e.setTransfer(r.tid, Msg{"state": "error"})
		} else {
			e.setTransfer(r.tid, Msg{"state": "pausa"})
		}
		delete(s.recv, x)
	}
}

var errCancelled = fmt.Errorf("cancelado")

// SendStream envía un archivo a un equipo en bloques. open=true → abrirlo al llegar (continuidad).
func (e *Engine) SendStream(peerID, name, rel string, size int64, r io.Reader, open bool) error {
	return e.sendStreamX(peerID, name, rel, size, r, open, nil)
}

func (e *Engine) sendStreamX(peerID, name, rel string, size int64, r io.Reader, open bool, extra Msg) error {
	s := e.session(peerID)
	if s == nil {
		return fmt.Errorf("equipo desconectado")
	}
	xid := e.xid.Add(1)
	fid, _ := extra["fid"].(string)
	tid := fmt.Sprintf("s%s-%d", peerID, xid)
	if fid != "" {
		tid = fmt.Sprintf("s%s-%s", peerID, fid)
	}
	stop := &atomic.Bool{}
	e.sending.Store(tid, stop)
	defer e.sending.Delete(tid)
	start := time.Now()
	hs := sha256.New()
	e.setTransfer(tid, Msg{"dir": "out", "name": name, "peer": s.Peer.Name, "size": size, "done": 0, "state": "run", "ts": time.Now().Unix()})
	offer := Msg{"t": "file_offer", "xid": xid, "name": name, "rel": rel, "size": size, "open": open}
	for k, v := range extra {
		offer[k] = v
	}
	var resume chan int64
	if fid != "" {
		resume = make(chan int64, 1)
		s.resume.Store(xid, resume)
		defer s.resume.Delete(xid)
	}
	if err := s.C.Send(offer); err != nil {
		return err
	}
	var sent int64
	if resume != nil {
		select {
		case off := <-resume:
			if off > 0 && off < size {
				// El receptor ya tiene los primeros bytes: se leen (para el hash) pero no se reenvían.
				if n, err := io.CopyN(hs, r, off); err != nil || n != off {
					s.C.Send(Msg{"t": "file_cancel", "xid": xid})
					return fmt.Errorf("no se pudo reanudar")
				}
				sent = off
				e.setTransfer(tid, Msg{"done": sent})
			}
		case <-time.After(2500 * time.Millisecond): // receptor antiguo: sin reanudación
		case <-s.C.Done():
			return fmt.Errorf("equipo desconectado")
		}
	}
	buf := make([]byte, chunkSize)
	base := sent
	for {
		n, err := io.ReadFull(r, buf)
		if _, c := s.cancelled.Load(xid); c || stop.Load() {
			if stop.Load() {
				s.C.Send(Msg{"t": "file_cancel", "xid": xid})
			}
			e.setTransfer(tid, Msg{"state": "cancel"})
			return errCancelled
		}
		if n > 0 {
			if e2 := s.C.SendChunk(xid, buf[:n]); e2 != nil {
				e.setTransfer(tid, Msg{"state": "pausa"})
				return e2
			}
			hs.Write(buf[:n])
			sent += int64(n)
			e.setTransfer(tid, Msg{"done": sent, "speed": speed(sent-base, start)})
		}
		if err == io.EOF || err == io.ErrUnexpectedEOF {
			break
		}
		if err != nil {
			s.C.Send(Msg{"t": "file_cancel", "xid": xid})
			e.setTransfer(tid, Msg{"state": "error"})
			return err
		}
	}
	s.C.Send(Msg{"t": "file_done", "xid": xid, "size": sent, "sha256": hex.EncodeToString(hs.Sum(nil))})
	e.setTransfer(tid, Msg{"state": "ok", "done": sent})
	return nil
}

// sendFileResumable reintenta tras una caída: el receptor continúa desde donde quedó.
func (e *Engine) sendFileResumable(peerID, path, rel string, st os.FileInfo, open bool) error {
	sum := sha256.Sum256([]byte(fmt.Sprintf("%s|%s|%d|%d", path, peerID, st.Size(), st.ModTime().UnixNano())))
	fid := hex.EncodeToString(sum[:])[:24]
	var err error
	for attempt := 0; attempt < 6; attempt++ {
		f, oerr := os.Open(path)
		if oerr != nil {
			return oerr
		}
		err = e.sendStreamX(peerID, st.Name(), rel, st.Size(), f, open, Msg{"fid": fid})
		f.Close()
		if err == nil || err == errCancelled {
			return err
		}
		if !e.waitSession(peerID, 2*time.Minute) {
			return err
		}
		time.Sleep(time.Second)
	}
	return err
}

func (e *Engine) waitSession(peerID string, d time.Duration) bool {
	end := time.Now().Add(d)
	for time.Now().Before(end) {
		if e.session(peerID) != nil {
			return true
		}
		time.Sleep(time.Second)
	}
	return false
}

func (e *Engine) SendPath(peerID, path string, open bool) error {
	st, err := os.Stat(path)
	if err != nil {
		return err
	}
	if !st.IsDir() {
		return e.sendFileResumable(peerID, path, "", st, open)
	}
	root := filepath.Dir(path)
	return filepath.Walk(path, func(p string, info os.FileInfo, err error) error {
		if err != nil || info.IsDir() {
			return nil
		}
		rel, _ := filepath.Rel(root, p)
		return e.sendFileResumable(peerID, p, filepath.ToSlash(rel), info, false)
	})
}

func speed(done int64, start time.Time) int64 {
	d := time.Since(start).Seconds()
	if d < 0.2 {
		return 0
	}
	return int64(float64(done) / d)
}

// CancelTransfer cancela un envío propio o una recepción en curso.
func (e *Engine) CancelTransfer(tid string) {
	if v, ok := e.sending.Load(tid); ok {
		v.(*atomic.Bool).Store(true)
		return
	}
	e.mu.Lock()
	sessions := make([]*Session, 0, len(e.sessions))
	for _, s := range e.sessions {
		sessions = append(sessions, s)
	}
	e.mu.Unlock()
	for _, s := range sessions {
		s.rmu.Lock()
		for x, r := range s.recv {
			if r.tid == tid {
				delete(s.recv, x)
				r.f.Close()
				os.Remove(firstNonEmpty(r.part, r.path))
				s.C.Send(Msg{"t": "file_cancel", "xid": x, "by": "recv"})
				e.setTransfer(tid, Msg{"state": "cancel"})
			}
		}
		s.rmu.Unlock()
	}
}

// CleanPartials borra parciales abandonados hace más de una semana.
func (e *Engine) CleanPartials() {
	pd := filepath.Join(e.set.Downloads, ".partial")
	ents, _ := os.ReadDir(pd)
	for _, en := range ents {
		if fi, err := en.Info(); err == nil && time.Since(fi.ModTime()) > 7*24*time.Hour {
			os.Remove(filepath.Join(pd, en.Name()))
		}
	}
}
