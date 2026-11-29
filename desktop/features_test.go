package main

import (
	"net/url"
	"os"
	"path/filepath"
	"testing"
	"time"
)

func TestBackupRoundtrip(t *testing.T) {
	dir := t.TempDir()
	os.WriteFile(filepath.Join(dir, "id"), []byte("abc123"), 0600)
	os.WriteFile(filepath.Join(dir, "peers.json"), []byte(`[{"id":"x"}]`), 0600)
	e := &Engine{dir: dir, set: Settings{Name: "pc"}}
	b, err := e.ExportBackup("clave-secreta")
	if err != nil {
		t.Fatal(err)
	}
	if _, err := openBackup(b, "otra"); err == nil {
		t.Fatal("debería fallar con otra contraseña")
	}
	os.Remove(filepath.Join(dir, "id"))
	if err := e.ImportBackup(b, "clave-secreta"); err != nil {
		t.Fatal(err)
	}
	if got, _ := os.ReadFile(filepath.Join(dir, "id")); string(got) != "abc123" {
		t.Fatalf("id restaurado = %q", got)
	}
	b[len(b)-1] ^= 1
	if _, err := openBackup(b, "clave-secreta"); err == nil {
		t.Fatal("un respaldo alterado no debe abrirse")
	}
}

func TestPreview(t *testing.T) {
	u, _ := url.Parse("https://ejemplo.com/a/b")
	p := parsePreview(`<html><head><title> Hola  mundo </title><meta property="og:title" content="Título &amp; más"><meta property='og:image' content='/img/x.png'><meta name="description" content="Resumen"></head></html>`, u)
	if p.Title != "Título & más" || p.Img != "https://ejemplo.com/img/x.png" || p.Desc != "Resumen" {
		t.Fatalf("%+v", p)
	}
	p = parsePreview(`<title>Solo título</title>`, u)
	if p.Title != "Solo título" {
		t.Fatalf("%+v", p)
	}
}

func TestQuietHours(t *testing.T) {
	cases := []struct {
		now, from, to string
		want          bool
	}{{"23:30", "22:00", "07:00", true}, {"06:59", "22:00", "07:00", true}, {"12:00", "22:00", "07:00", false},
		{"10:00", "09:00", "11:00", true}, {"12:00", "09:00", "11:00", false}, {"12:00", "", "", false}}
	for _, c := range cases {
		if got := inQuiet(c.now, c.from, c.to); got != c.want {
			t.Errorf("%v → %v", c, got)
		}
	}
}

func TestFsList(t *testing.T) {
	dir := t.TempDir()
	os.Mkdir(filepath.Join(dir, "Zeta"), 0755)
	os.WriteFile(filepath.Join(dir, "a.txt"), []byte("hola"), 0644)
	d, err := fsList(dir)
	if err != nil {
		t.Fatal(err)
	}
	l := d.(Msg)["list"].([]fsEntry)
	if len(l) != 2 || !l[0].D || l[1].N != "a.txt" || l[1].S != 4 {
		t.Fatalf("%+v", l)
	}
}

func TestPermsDefaultAllowed(t *testing.T) {
	e := &Engine{}
	p := &Peer{ID: "p1"}
	if !e.allowed(p, "control") {
		t.Fatal("por defecto todo permitido")
	}
	p.Perms = map[string]bool{"control": false}
	if e.allowed(p, "control") || !e.allowed(p, "files") {
		t.Fatal("permiso por equipo")
	}
}

func TestGuestExpiryAndPerms(t *testing.T) {
	e := &Engine{dir: t.TempDir(), peers: map[string]*Peer{"g": {ID: "g"}}}
	e.SetGuest("g", 2)
	p := e.peers["g"]
	if p.Expires <= time.Now().Unix() || e.allowed(p, "control") || e.allowed(p, "browse") || !e.allowed(p, "files") || !e.allowed(p, "clip") {
		t.Fatalf("invitado mal configurado: %+v", p)
	}
	e.SetGuest("g", 0)
	if p.Expires != 0 || !e.allowed(p, "control") {
		t.Fatal("quitar invitado debe restaurar permisos")
	}
}
