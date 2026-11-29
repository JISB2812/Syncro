//go:build !windows

package main

import (
	"errors"
	"log"
	"os"
	"os/exec"
)

// Stubs para pruebas en Linux (el producto final es Windows).
func platInit(e *Engine) {}
func fatal(msg string)   { log.Println(msg); os.Exit(1) }
func captureScreen(disp, maxW, q int) ([]byte, int, int, error) {
	return nil, 0, 0, errors.New("no soportado")
}
func numDisplays() int                    { return 1 }
func setInputDisplay(i int)               {}
func clipboardSetImage(b []byte)          { testImg = b }
func pcCommand(c string)                  { log.Println("cmd:", c); testCmds = append(testCmds, c) }
func replaceAndRestart(data []byte) error { return errors.New("no soportado") }

var (
	testImg  []byte
	testCmds []string
)

func injectInput(m Msg)                                  {}
func clipboardWatch(cb func(string), cbImg func([]byte)) { select {} }

var testClip string

func clipboardSet(s string)            { testClip = s }
func systemStatus() Msg                { return Msg{"bat": -1, "chg": true, "net": "lan"} }
func brightnessLevel(force bool) int   { return -1 }
func tailscaleState() Msg              { return Msg{"installed": false} }
func showToast(title, text string)     { log.Println("toast:", title, text) }
func openURL(u string)                 { log.Println("open:", u) }
func openFile(p string)                { log.Println("openfile:", p) }
func setAutostart(on bool)             {}
func installSendTo()                   {}
func openUI(e *Engine)                 {}
func runTray(e *Engine)                { select {} }
func kvmArm(string, func(Msg), func()) {}
func kvmStop()                         {}
func kvmLeave(y float64)               {}
func kvmActive() Msg                   { return nil }

func listApps() []Msg       { return []Msg{{"id": "Spotify", "name": "Spotify"}} }
func openApp(id string)     { testCmds = append(testCmds, "open:"+id) }
func listWindows() []Msg    { return []Msg{{"id": "1", "title": "Prueba", "app": "test.exe"}} }
func focusWindow(id string) { testCmds = append(testCmds, "focus:"+id) }
func closeWindow(id string) { testCmds = append(testCmds, "close:"+id) }

func inputBlockedReason() string { return "" }
func restartElevated() error     { return errors.New("no soportado") }
func isElevated() bool           { return false }

var testConfirm = true

func confirmBox(title, text string) bool { return testConfirm }
func trashPath(p string) error           { return os.RemoveAll(p) }
func drives() []string                   { return []string{"/"} }
func healthInfo() Msg {
	return Msg{"cpu": 7, "ram": 40, "ramTotal": 8 << 30, "ramFree": 4 << 30, "disks": []Msg{{"n": "/", "free": 10 << 30, "total": 100 << 30}},
		"uptime": 1234, "temp": -1, "procs": []Msg{{"n": "syncro", "pid": 1, "mem": 1 << 20}}}
}
func killProc(pid int) error                 { testCmds = append(testCmds, "kill"); return nil }
func firewallOK() (bool, bool)               { return false, false }
func addFirewallRule() error                 { return errors.New("no soportado") }
func currentSSID() string                    { return "" }
func connectWifi(ssid, pass string) error    { return errors.New("no soportado") }
func hotkeysSet(h []Hotkey, cb func(Hotkey)) { testHotkeys = h }

var testHotkeys []Hotkey

func hiddenCmd(name string, args ...string) *exec.Cmd { return exec.Command(name, args...) }
func readMasterVolume() (int, bool, bool)             { return 0, false, false }
func shellOpen(target string)                         { testCmds = append(testCmds, "shell:"+target) }
