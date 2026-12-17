package main

import (
	"encoding/base64"
	"encoding/json"
	"os"
	"path/filepath"
	"time"
)

// photoPath devuelve la ruta de una foto recibida por su nombre ("" si no está en la lista o ya no existe).
func (e *Engine) photoPath(name string) string {
	e.mu.Lock()
	defer e.mu.Unlock()
	for _, p := range e.photos {
		if p.S("name") == name {
			if _, err := os.Stat(p.S("path")); err == nil {
				return p.S("path")
			}
		}
	}
	return ""
}

// photoAction: a = photo_open (abrir con el visor), photo_folder (mostrar la carpeta) o photo_del (borrar el archivo y quitarlo de la lista).
func (e *Engine) photoAction(a, name string) {
	p := e.photoPath(name)
	switch a {
	case "photo_open":
		if p != "" {
			openFile(p)
		}
	case "photo_folder":
		if p != "" {
			openFile(filepath.Dir(p))
		}
	case "photo_del":
		e.mu.Lock()
		keep := e.photos[:0:0]
		for _, x := range e.photos {
			if x.S("name") != name {
				keep = append(keep, x)
			}
		}
		e.photos = keep
		e.mu.Unlock()
		e.savePhotos()
		if p != "" {
			os.Remove(p)
		}
		e.ui.Push()
	}
}

// La lista de fotos recibidas se guarda en photos.json: sobrevive a reinicios de Syncro (y entra en el respaldo).
// Antes de guardar se poda cualquier entrada cuyo archivo ya no exista (borrado a mano fuera de la app), para
// que el .json no crezca sin límite entre reinicios.
func (e *Engine) savePhotos() {
	e.mu.Lock()
	keep := e.photos[:0:0]
	for _, p := range e.photos {
		if _, err := os.Stat(p.S("path")); err == nil {
			keep = append(keep, p)
		}
	}
	e.photos = keep
	b, _ := json.Marshal(e.photos)
	e.mu.Unlock()
	os.WriteFile(filepath.Join(e.dir, "photos.json"), b, 0600)
}

func (e *Engine) loadPhotos() {
	var l []Msg
	if b, err := os.ReadFile(filepath.Join(e.dir, "photos.json")); err == nil && json.Unmarshal(b, &l) == nil {
		keep := []Msg{}
		for _, p := range l {
			if _, err := os.Stat(p.S("path")); err == nil {
				keep = append(keep, p)
			}
		}
		e.mu.Lock()
		e.photos = keep
		e.mu.Unlock()
	}
}

// onPhotoPrev guarda la miniatura que el teléfono manda en cuanto dispara, para mostrarla mientras llega la foto completa.
func (e *Engine) onPhotoPrev(s *Session, m Msg) {
	name := filepath.Base(m.S("name"))
	b, err := base64.StdEncoding.DecodeString(m.S("b64"))
	if name == "" || name == "." || err != nil || len(b) == 0 || len(b) > 600<<10 {
		return
	}
	now := time.Now().Unix()
	e.mu.Lock()
	if e.photoPrev == nil {
		e.photoPrev = map[string][]byte{}
	}
	keep := []Msg{}
	for _, p := range e.photoPrevL { // caducan a los 3 min por si la foto completa nunca llega
		if p.S("name") != name && now-p.I("ts") < 180 {
			keep = append(keep, p)
		} else if p.S("name") != name {
			delete(e.photoPrev, p.S("name"))
		}
	}
	keep = append(keep, Msg{"name": name, "from": s.Peer.Name, "ts": now, "i": m.I("i"), "n": m.I("n")})
	for len(keep) > 12 {
		delete(e.photoPrev, keep[0].S("name"))
		keep = keep[1:]
	}
	e.photoPrev[name] = b
	e.photoPrevL = keep
	e.mu.Unlock()
	e.ui.Push()
}

func (e *Engine) prevBytes(name string) []byte {
	e.mu.Lock()
	defer e.mu.Unlock()
	return e.photoPrev[filepath.Base(name)]
}

// dropPrev quita la miniatura cuando ya llegó la foto completa.
func (e *Engine) dropPrev(name string) {
	e.mu.Lock()
	delete(e.photoPrev, name)
	keep := []Msg{}
	for _, p := range e.photoPrevL {
		if p.S("name") != name {
			keep = append(keep, p)
		}
	}
	e.photoPrevL = keep
	e.mu.Unlock()
}
