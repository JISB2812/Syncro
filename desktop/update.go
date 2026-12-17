package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/ed25519"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"os"
	"strconv"
	"strings"
	"time"
)

const (
	AppVersion = "2.26.2"
	AppCode = 44
)

// Repositorio público que solo contiene paquetes cifrados y firmados.
var UpdateBase = "https://github.com/JISB2812/sx-dist/releases/latest/download/"

type Asset struct {
	SHA  string `json:"sha256"`
	Size int64  `json:"size"`
}

type Manifest struct {
	V     string `json:"v"`
	Code  int    `json:"code"`
	Notes string `json:"notes"`
	Date  string `json:"date"`
	Apk   Asset  `json:"apk"`
	Exe   Asset  `json:"exe"`
}

// Formato de cada .bin: nonce(12) || AES-256-GCM(datos), AAD = nombre del recurso.
//
// Rol real de este AES (auditoría externa #6): la clave vive en el propio binario público, así que este
// cifrado NO protege contra nadie que decompile Syncro — su función es solo ofuscar el contenido del
// paquete frente a una lectura casual del repo de distribución (sx-dist) y evitar que un CDN/caché
// intermedio sirva binarios "en claro" fácilmente identificables. La protección de integridad real contra
// manipulación viene de la firma Ed25519 verificada en update.go antes de instalar, no de este AES.
func openBox(name string, data []byte) ([]byte, error) {
	if len(data) < 12+16 {
		return nil, errors.New("paquete corrupto")
	}
	blk, _ := aes.NewCipher(updateKey())
	g, _ := cipher.NewGCM(blk)
	return g.Open(nil, data[:12], data[12:], []byte(name))
}

func fetchAsset(name string, limit int64) ([]byte, error) {
	if !strings.HasPrefix(UpdateBase, "https://") && !strings.HasPrefix(UpdateBase, "http://127.0.0.1") {
		return nil, errors.New("origen no permitido")
	}
	c := &http.Client{Timeout: 5 * time.Minute}
	r, err := c.Get(UpdateBase + name)
	if err != nil {
		return nil, err
	}
	defer r.Body.Close()
	if r.StatusCode != 200 {
		return nil, fmt.Errorf("servidor respondió %d", r.StatusCode)
	}
	return io.ReadAll(io.LimitReader(r.Body, limit))
}

// parseManifest descifra y verifica la firma Ed25519: plano = firma(64) || json.
func parseManifest(box []byte) (*Manifest, error) {
	plain, err := openBox("m", box)
	if err != nil {
		return nil, errors.New("no se pudo descifrar el manifiesto")
	}
	if len(plain) < 65 || !ed25519.Verify(updatePub(), plain[64:], plain[:64]) {
		return nil, errors.New("firma inválida")
	}
	var m Manifest
	if err := json.Unmarshal(plain[64:], &m); err != nil {
		return nil, err
	}
	return &m, nil
}

func CheckUpdate() (*Manifest, error) {
	b, err := fetchAsset("m.bin", 1<<20)
	if err != nil {
		return nil, err
	}
	return parseManifest(b)
}

// DownloadVerified descarga, descifra y comprueba el SHA-256 firmado.
func DownloadVerified(name string, a Asset) ([]byte, error) {
	b, err := fetchAsset(name, 200<<20)
	if err != nil {
		return nil, err
	}
	plain, err := openBox(strings.TrimSuffix(name, ".bin"), b)
	if err != nil {
		return nil, errors.New("no se pudo descifrar la actualización")
	}
	h := sha256.Sum256(plain)
	if hex.EncodeToString(h[:]) != a.SHA || int64(len(plain)) != a.Size {
		return nil, errors.New("la actualización no coincide con la firma")
	}
	return plain, nil
}

func versionNewer(code int) bool { return code > AppCode }

func (e *Engine) UpdateLoop() {
	time.Sleep(15 * time.Second)
	for {
		e.checkUpdateNow(false)
		time.Sleep(6 * time.Hour)
	}
}

func (e *Engine) checkUpdateNow(manual bool) {
	m, err := CheckUpdate()
	e.mu.Lock()
	if err == nil && versionNewer(m.Code) {
		first := e.update == nil
		e.update = m
		e.mu.Unlock()
		if first {
			showToast("Syncro "+m.V+" disponible", "Ábrelo para actualizar con un clic.")
		}
	} else {
		e.mu.Unlock()
		if manual {
			if err != nil && strings.Contains(err.Error(), "404") {
				e.ui.Event(Msg{"ev": "toast", "text": "El servidor de actualizaciones de Syncro aún no está publicado (404). Actualiza copiando el nuevo Syncro.exe."})
			} else if err != nil {
				e.ui.Event(Msg{"ev": "toast", "text": "No se pudo comprobar: " + err.Error()})
			} else {
				e.ui.Event(Msg{"ev": "toast", "text": "Ya tienes la última versión (" + AppVersion + ")"})
			}
		}
	}
	e.ui.Push()
}

func (e *Engine) ApplyUpdate() error {
	e.mu.Lock()
	m := e.update
	e.mu.Unlock()
	if m == nil {
		return errors.New("no hay actualización")
	}
	e.ui.Event(Msg{"ev": "toast", "text": "Descargando Syncro " + m.V + "…"})
	data, err := DownloadVerified("w.bin", m.Exe)
	if err != nil {
		return err
	}
	return replaceAndRestart(data)
}

func cleanupOldBinary() {
	// .old se conserva: es la versión a la que se puede volver. Solo se limpia lo que sobra.
	if exe, err := os.Executable(); err == nil {
		os.Remove(exe + ".bad")
		os.Remove(exe + ".new")
	}
}

func atoiDef(s string, d int) int {
	if n, err := strconv.Atoi(s); err == nil {
		return n
	}
	return d
}
