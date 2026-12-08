package main

import (
	"fmt"
	"os"
	"path/filepath"
	"runtime/debug"
	"sync"
	"time"
)

// Registro de fallos: cada goroutine de conexión/handler se lanza con safeGo, que recupera un
// panic en vez de dejar que tumbe el proceso entero (antes, un panic en cualquiera de ellas mataba
// el agente completo, cortando todas las conexiones activas sin ningún rastro de por qué).
const crashLogMaxBytes = 80_000

var crashMu sync.Mutex

func crashLogPath() string { return filepath.Join(configDir(), "crash.log") }

func logCrash(msg string) {
	crashMu.Lock()
	defer crashMu.Unlock()
	line := fmt.Sprintf("[%s] %s\n", time.Now().Format("2006-01-02 15:04:05"), msg)
	f := crashLogPath()
	prev, _ := os.ReadFile(f)
	merged := append(prev, []byte(line)...)
	if len(merged) > crashLogMaxBytes {
		merged = merged[len(merged)-crashLogMaxBytes:]
	}
	os.WriteFile(f, merged, 0600)
}

func readCrashLog() string {
	b, err := os.ReadFile(crashLogPath())
	if err != nil {
		return ""
	}
	return string(b)
}

func clearCrashLog() { os.Remove(crashLogPath()) }

// safeGo lanza f en una goroutine nueva, igual que "go f()", pero un panic dentro se registra en
// crash.log en vez de cerrar todo el proceso (y con él, todas las conexiones de los demás equipos).
func safeGo(name string, f func()) {
	go func() {
		defer func() {
			if r := recover(); r != nil {
				logCrash(fmt.Sprintf("panic en %s: %v\n%s", name, r, debug.Stack()))
			}
		}()
		f()
	}()
}
