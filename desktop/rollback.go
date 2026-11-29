package main

import (
	"encoding/json"
	"errors"
	"os"
	"os/exec"
	"path/filepath"
	"time"
)

// Tras una actualización se conserva la versión anterior (exe.old). Si la nueva no logra
// mantenerse en marcha, el siguiente arranque vuelve solo a la anterior.

type bootState struct {
	Pending bool   `json:"pending"`
	Tries   int    `json:"tries"`
	PrevVer string `json:"prevVer"`
}

func bootPath() string { return filepath.Join(configDir(), "boot.json") }

func readBoot() (b bootState) {
	if d, err := os.ReadFile(bootPath()); err == nil {
		json.Unmarshal(d, &b)
	}
	return
}

func writeBoot(b bootState) {
	d, _ := json.Marshal(b)
	os.WriteFile(bootPath(), d, 0600)
}

func markPendingUpdate() { writeBoot(bootState{Pending: true, Tries: 0, PrevVer: AppVersion}) }

// bootGuard se llama al arrancar. Devuelve true si va a revertir (el proceso termina).
func bootGuard() bool {
	b := readBoot()
	if !b.Pending {
		return false
	}
	b.Tries++
	writeBoot(b)
	exe, _ := os.Executable()
	if b.Tries >= 3 {
		if _, err := os.Stat(exe + ".old"); err == nil {
			b.Pending, b.Tries = false, 0
			writeBoot(b)
			if rollbackNow() == nil {
				return true
			}
		}
	}
	// Si aguanta 45 s sin caerse, la actualización se da por buena.
	time.AfterFunc(45*time.Second, func() {
		b := readBoot()
		b.Pending, b.Tries = false, 0
		writeBoot(b)
	})
	return false
}

func prevVersion() string {
	exe, err := os.Executable()
	if err != nil {
		return ""
	}
	if _, err := os.Stat(exe + ".old"); err != nil {
		return ""
	}
	if v := readBoot().PrevVer; v != "" {
		return v
	}
	return "anterior"
}

// rollbackNow intercambia el ejecutable por la versión anterior y la inicia.
func rollbackNow() error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	if _, err := os.Stat(exe + ".old"); err != nil {
		return errors.New("no hay una versión anterior guardada")
	}
	os.Remove(exe + ".bad")
	if err := os.Rename(exe, exe+".bad"); err != nil {
		return err
	}
	if err := os.Rename(exe+".old", exe); err != nil {
		os.Rename(exe+".bad", exe)
		return err
	}
	if err := exec.Command(exe, "--hidden", "--updated").Start(); err != nil {
		return err
	}
	kvmStop()
	go func() { time.Sleep(300 * time.Millisecond); os.Exit(0) }()
	return nil
}
