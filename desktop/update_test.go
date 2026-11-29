package main

import (
	"bytes"
	"image/png"
	"net/http"
	"net/http/httptest"
	"os"
	"testing"
)

func TestUpdateRoundTrip(t *testing.T) {
	dist := "/tmp/sxdist"
	if _, err := os.Stat(dist + "/m.bin"); err != nil {
		t.Skip("sin paquete")
	}
	srv := httptest.NewServer(http.FileServer(http.Dir(dist)))
	defer srv.Close()
	old := UpdateBase
	UpdateBase = "http://127.0.0.1" + srv.URL[len("http://127.0.0.1"):] + "/"
	defer func() { UpdateBase = old }()
	m, err := CheckUpdate()
	if err != nil {
		t.Fatal(err)
	}
	if m.V != "9.9.9" || !versionNewer(m.Code) {
		t.Fatalf("manifiesto: %+v", m)
	}
	exe, err := DownloadVerified("w.bin", m.Exe)
	if err != nil {
		t.Fatal(err)
	}
	want, _ := os.ReadFile(dist + "/fake.exe")
	if !bytes.Equal(exe, want) {
		t.Fatal("exe distinto")
	}
	// Recurso cruzado (APK con nombre de EXE) debe fallar por AAD.
	if _, err := DownloadVerified("a.bin", m.Exe); err == nil {
		t.Fatal("debió fallar")
	}
	bad, _ := os.ReadFile(dist + "/m.bin")
	bad[len(bad)-5] ^= 1
	if _, err := parseManifest(bad); err == nil {
		t.Fatal("manifiesto alterado aceptado")
	}
}

func TestDIBRoundTrip(t *testing.T) {
	// 2x2 BGRA de abajo hacia arriba
	raw := make([]byte, 40+16)
	raw[0] = 40
	raw[4] = 2
	raw[8] = 2
	raw[12] = 1
	raw[14] = 32
	copy(raw[40:], []byte{0, 0, 255, 255, 0, 255, 0, 255, 255, 0, 0, 255, 255, 255, 255, 255})
	p := dibToPNG(raw)
	img, err := png.Decode(bytes.NewReader(p))
	if err != nil {
		t.Fatal(err)
	}
	// Fila inferior del DIB = fila 1 de la imagen: primer píxel rojo (B=0,G=0,R=255).
	if r, g, b, _ := img.At(0, 1).RGBA(); r>>8 != 255 || g != 0 || b != 0 {
		t.Fatalf("color inesperado %v", img.At(0, 1))
	}
}
