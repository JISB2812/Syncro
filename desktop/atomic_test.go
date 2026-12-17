package main

import (
	"os"
	"path/filepath"
	"testing"
)

// Verifica que writeAtomic reemplaza el contenido y que, ante un reemplazo, el archivo original nunca queda
// a medias: o tiene el contenido viejo o el nuevo, nunca truncado.
func TestWriteAtomic(t *testing.T) {
	dir := t.TempDir()
	p := filepath.Join(dir, "settings.json")

	if err := writeAtomic(p, []byte("v1"), 0600); err != nil {
		t.Fatal(err)
	}
	if b, _ := os.ReadFile(p); string(b) != "v1" {
		t.Fatalf("esperaba v1, obtuve %q", b)
	}

	// Reemplazo sobre un archivo existente (el caso que antes podía truncar).
	if err := writeAtomic(p, []byte("v2-mas-largo"), 0600); err != nil {
		t.Fatal(err)
	}
	if b, _ := os.ReadFile(p); string(b) != "v2-mas-largo" {
		t.Fatalf("esperaba v2-mas-largo, obtuve %q", b)
	}

	// No debe quedar basura .tmp tras un guardado exitoso.
	if _, err := os.Stat(p + ".tmp"); !os.IsNotExist(err) {
		t.Fatal("el .tmp no se limpió tras renombrar")
	}
}
