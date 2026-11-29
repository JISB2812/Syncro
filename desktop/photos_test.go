package main

import (
	"os"
	"path/filepath"
	"testing"
)

func TestPhotoGallery(t *testing.T) {
	d := t.TempDir()
	p := filepath.Join(d, "Foto1.jpg")
	os.WriteFile(p, []byte("jpg"), 0644)
	e := &Engine{photos: []Msg{{"name": "Foto1.jpg", "path": p}, {"name": "../x", "path": filepath.Join(d, "x")}}}
	if e.photoPath("Foto1.jpg") != p {
		t.Fatal("debe servir una foto de la lista")
	}
	if e.photoPath("otra.jpg") != "" || e.photoPath("../x") != "" || e.photoPath("") != "" {
		t.Fatal("no debe servir archivos fuera de la lista ni inexistentes")
	}
	e.photoAction("photo_del", "Foto1.jpg")
	if _, err := os.Stat(p); err == nil || len(e.photos) != 1 {
		t.Fatal("photo_del debe borrar el archivo y quitarlo de la lista")
	}
}
