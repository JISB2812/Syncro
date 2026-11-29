// Herramienta de publicación: genera m.bin (manifiesto firmado), a.bin (APK) y w.bin (EXE) cifrados.
// Uso: go run ./cmd/release -keys ../keys -apk Syncro.apk -exe Syncro.exe -v 1.1.0 -code 3 -notes "..." -out dist
package main

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/ed25519"
	"crypto/rand"
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"flag"
	"log"
	"os"
	"os/exec"
	"path/filepath"
	"time"
)

type asset struct {
	SHA  string `json:"sha256"`
	Size int64  `json:"size"`
}

func seal(key []byte, name string, data []byte) []byte {
	blk, _ := aes.NewCipher(key)
	g, _ := cipher.NewGCM(blk)
	nonce := make([]byte, 12)
	rand.Read(nonce)
	return append(nonce, g.Seal(nil, nonce, data, []byte(name))...)
}

func main() {
	keys := flag.String("keys", "../keys", "carpeta de claves")
	apk := flag.String("apk", "", "APK")
	exe := flag.String("exe", "", "EXE")
	v := flag.String("v", "", "versión")
	code := flag.Int("code", 0, "código de versión")
	notes := flag.String("notes", "", "novedades")
	out := flag.String("out", "dist", "salida")
	pub := flag.String("publish", "", "owner/repo de GitHub donde crear la Release (requiere la CLI gh con sesión iniciada)")
	flag.Parse()
	key, err := os.ReadFile(filepath.Join(*keys, "aes.key"))
	if err != nil {
		log.Fatal(err)
	}
	seed, err := os.ReadFile(filepath.Join(*keys, "ed25519.key"))
	if err != nil {
		log.Fatal(err)
	}
	priv := ed25519.NewKeyFromSeed(seed)
	os.MkdirAll(*out, 0755)
	man := map[string]any{"v": *v, "code": *code, "notes": *notes, "date": time.Now().Format("2006-01-02")}
	for _, a := range []struct{ path, name, key string }{{*apk, "a", "apk"}, {*exe, "w", "exe"}} {
		if a.path == "" {
			continue
		}
		data, err := os.ReadFile(a.path)
		if err != nil {
			log.Fatal(err)
		}
		h := sha256.Sum256(data)
		man[a.key] = asset{hex.EncodeToString(h[:]), int64(len(data))}
		os.WriteFile(filepath.Join(*out, a.name+".bin"), seal(key, a.name, data), 0644)
	}
	js, _ := json.Marshal(man)
	sig := ed25519.Sign(priv, js)
	os.WriteFile(filepath.Join(*out, "m.bin"), seal(key, "m", append(sig, js...)), 0644)
	log.Printf("listo: %s", js)
	if *pub != "" {
		args := []string{"release", "create", "v" + *v, "--repo", *pub, "--title", "Syncro " + *v, "--notes", *notes}
		for _, n := range []string{"m.bin", "a.bin", "w.bin"} {
			if _, err := os.Stat(filepath.Join(*out, n)); err == nil {
				args = append(args, filepath.Join(*out, n))
			}
		}
		cmd := exec.Command("gh", args...)
		cmd.Stdout, cmd.Stderr = os.Stdout, os.Stderr
		if err := cmd.Run(); err != nil {
			log.Fatalf("no se pudo publicar (¿existe el repo %s y está gh autenticado?): %v", *pub, err)
		}
		log.Printf("publicado en https://github.com/%s/releases/tag/v%s", *pub, *v)
	}
}
