package main

import (
	"bytes"
	"encoding/json"
	"fmt"
	"log"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"time"
)

func configDir() string {
	base, err := os.UserConfigDir()
	if err != nil {
		base = "."
	}
	d := filepath.Join(base, "Syncro")
	os.MkdirAll(d, 0700)
	return d
}

func defaultDownloads() string {
	h, _ := os.UserHomeDir()
	return filepath.Join(h, "Downloads", "Syncro")
}

// Si ya hay una instancia, le pasa los argumentos y termina.
func forwardToRunning(dir string, paths []string) bool {
	b, err := os.ReadFile(filepath.Join(dir, "ui.lock"))
	if err != nil {
		return false
	}
	url := strings.TrimSpace(string(b))
	body, _ := json.Marshal(map[string]any{"paths": paths})
	i := strings.Index(url, "?k=")
	if i < 0 {
		return false
	}
	api := fmt.Sprintf("http://127.0.0.1:%d/api/local?k=%s", UIPort, url[i+3:])
	c := &http.Client{Timeout: 3 * time.Second}
	r, err := c.Post(api, "application/json", bytes.NewReader(body))
	if err != nil {
		return false
	}
	r.Body.Close()
	return r.StatusCode == 200
}

func main() {
	dir := configDir()
	lf, _ := os.OpenFile(filepath.Join(dir, "syncro.log"), os.O_CREATE|os.O_WRONLY|os.O_TRUNC, 0600)
	if lf != nil {
		log.SetOutput(lf)
	}
	var paths []string
	hidden, updated := false, false
	for _, a := range os.Args[1:] {
		switch a {
		case "--hidden":
			hidden = true
		case "--updated":
			updated = true
		case "--send":
		default:
			paths = append(paths, a)
		}
	}
	if !updated && forwardToRunning(dir, paths) {
		return
	}
	if updated && bootGuard() {
		return
	}
	e, err := NewEngine(dir)
	if err != nil {
		fatal("No se pudo crear la identidad: " + err.Error())
	}
	hub := NewUIHub(e)
	e.ui = hub
	// Tras actualizar, la versión anterior tarda un instante en liberar los puertos.
	var serr error
	for i := 0; i < 40; i++ {
		if serr = hub.Serve(); serr == nil || !updated {
			break
		}
		time.Sleep(250 * time.Millisecond)
	}
	if serr != nil {
		fatal("Syncro ya está en ejecución o el puerto 47801 está ocupado.")
	}
	os.WriteFile(filepath.Join(dir, "ui.lock"), []byte(hub.URL()), 0600)
	platInit(e)
	var lerr error
	for i := 0; i < 40; i++ {
		if lerr = e.Listen(); lerr == nil || !updated {
			break
		}
		time.Sleep(250 * time.Millisecond)
	}
	if err := lerr; err != nil {
		fatal("No se pudo abrir el puerto 47800: " + err.Error())
	}
	safeGo("DialLoop", e.DialLoop)
	safeGo("UpgradeLoop", e.UpgradeLoop)
	e.Discovery()
	safeGo("clipboardWatch", func() { clipboardWatch(e.OnLocalClip, e.OnLocalClipImage) })
	cleanupOldBinary()
	safeGo("UpdateLoop", e.UpdateLoop)
	safeGo("AutomationLoop", e.AutomationLoop)
	e.applyHotkeys()
	e.CleanPartials()
	safeGo("pushThrottled", func() {
		for range time.Tick(20 * time.Second) {
			hub.PushThrottled()
		}
	})
	setAutostart(e.set.Autostart)
	installSendTo()
	if updated {
		showToast("Syncro actualizado", "Ahora tienes la versión "+AppVersion+".")
	} else if !hidden {
		openUI(e)
	}
	if len(paths) > 0 {
		time.AfterFunc(2*time.Second, func() { hub.Event(Msg{"ev": "pick_target", "paths": paths}) })
	}
	runTray(e)
}
