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
	// savePhotos también poda cualquier otra entrada cuyo archivo ya no exista (DB#18): "../x" nunca
	// se creó en disco, así que queda fuera junto con "Foto1.jpg".
	if _, err := os.Stat(p); err == nil || len(e.photos) != 0 {
		t.Fatal("photo_del debe borrar el archivo pedido y podar las entradas sin archivo en disco")
	}
}

func TestPhotoPreview(t *testing.T) {
	e := &Engine{ui: nil}
	s := &Session{Peer: &Peer{Name: "Tel"}}
	b64 := "/9j/4AAQSkZJRg==" // bytes JPEG mínimos
	e.photoPrev = map[string][]byte{}
	e.mu.Lock()
	e.photoPrev["a.jpg"] = []byte{1}
	e.mu.Unlock()
	if e.prevBytes("../a.jpg") == nil {
		t.Fatal("la miniatura se busca por nombre base")
	}
	e.photoPrevL = []Msg{{"name": "a.jpg", "ts": int64(1)}}
	e.dropPrev("a.jpg")
	if e.prevBytes("a.jpg") != nil || len(e.photoPrevL) != 0 {
		t.Fatal("dropPrev debe quitar la miniatura al llegar la foto completa")
	}
	_ = s
	_ = b64
}
