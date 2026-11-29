package main

import (
	"os"
	"path/filepath"
	"testing"
	"time"
)

// transfer simula el envío de un archivo de a hacia b (lo que hacen sync_get + file_offer).
func syncCopy(t *testing.T, a, b *folderSync, n string) {
	p, ent, ok := a.Path(n)
	if !ok {
		t.Fatalf("a no tiene %s", n)
	}
	data, _ := os.ReadFile(p)
	tmp := filepath.Join(b.TmpDir(), "in-x")
	os.WriteFile(tmp, data, 0644)
	if err := b.Place(tmp, n, ent.M); err != nil {
		t.Fatal(err)
	}
}

func syncRoundTrip(t *testing.T, a, b *folderSync, now int64) {
	for _, n := range b.Plan(a.Tick(now), now) {
		syncCopy(t, a, b, n)
	}
	for _, n := range a.Plan(b.Tick(now), now) {
		syncCopy(t, b, a, n)
	}
}

func TestFolderSync(t *testing.T) {
	da, db := t.TempDir(), t.TempDir()
	a, _ := newFolderSync(da)
	b, _ := newFolderSync(db)
	now := time.Now().Unix()
	os.MkdirAll(filepath.Join(da, "sub"), 0755)
	os.WriteFile(filepath.Join(da, "sub", "a.txt"), []byte("hola"), 0644)
	os.WriteFile(filepath.Join(da, ".oculto"), []byte("x"), 0644)
	syncRoundTrip(t, a, b, now)
	if got, _ := os.ReadFile(filepath.Join(db, "sub", "a.txt")); string(got) != "hola" {
		t.Fatal("a.txt debe llegar a b")
	}
	if _, err := os.Stat(filepath.Join(db, ".oculto")); err == nil {
		t.Fatal("los archivos ocultos no se sincronizan")
	}
	// fecha conservada → la segunda vuelta no pide nada
	if w := b.Plan(a.Tick(now), now+700); len(w) != 0 {
		t.Fatalf("no debe volver a pedir: %v", w)
	}
	// cambio en b (más nuevo) → llega a a; la versión vieja queda en anteriores
	later := time.Unix(now+60, 0)
	os.WriteFile(filepath.Join(db, "sub", "a.txt"), []byte("chao"), 0644)
	os.Chtimes(filepath.Join(db, "sub", "a.txt"), later, later)
	syncRoundTrip(t, a, b, now+60)
	if got, _ := os.ReadFile(filepath.Join(da, "sub", "a.txt")); string(got) != "chao" {
		t.Fatal("gana la versión más reciente")
	}
	if m, _ := filepath.Glob(filepath.Join(da, syncMeta, "anteriores", "sub", "a (*).txt")); len(m) != 1 {
		t.Fatalf("la versión reemplazada debe guardarse: %v", m)
	}
	// borrado en a → se borra en b (a anteriores) y no vuelve
	os.Remove(filepath.Join(da, "sub", "a.txt"))
	syncRoundTrip(t, a, b, now+120)
	if _, err := os.Stat(filepath.Join(db, "sub", "a.txt")); err == nil {
		t.Fatal("el borrado debe propagarse")
	}
	syncRoundTrip(t, a, b, now+180)
	if _, err := os.Stat(filepath.Join(da, "sub", "a.txt")); err == nil {
		t.Fatal("un archivo borrado no debe reaparecer")
	}
	// rutas maliciosas se ignoran
	if w := b.Plan(syncIdx{Files: []syncEntry{{N: "../fuera.txt", S: 1, M: now}, {N: ".syncro/estado.json", S: 1, M: now}}}, now+200); len(w) != 0 {
		t.Fatalf("rutas fuera de la carpeta no se piden: %v", w)
	}
	// el estado sobrevive a reinicios
	b2, _ := newFolderSync(db)
	if b2.tomb["sub/a.txt"] == 0 {
		t.Fatal("las bajas deben persistir")
	}
}
