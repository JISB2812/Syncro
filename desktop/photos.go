package main

import (
	"encoding/json"
	"os"
	"path/filepath"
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
func (e *Engine) savePhotos() {
	e.mu.Lock()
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
