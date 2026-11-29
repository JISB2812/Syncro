//go:build windows

package main

import (
	"context"
	"encoding/json"
	"os"
	"path/filepath"
	"sort"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	pEnumWindows              = user32.NewProc("EnumWindows")
	pGetWindowTextW           = user32.NewProc("GetWindowTextW")
	pGetWindowTextLengthW     = user32.NewProc("GetWindowTextLengthW")
	pIsWindowVisible          = user32.NewProc("IsWindowVisible")
	pGetWindow                = user32.NewProc("GetWindow")
	pGetWindowLongW           = user32.NewProc("GetWindowLongW")
	pGetWindowThreadProcessId = user32.NewProc("GetWindowThreadProcessId")
	pSetForegroundWindow      = user32.NewProc("SetForegroundWindow")
	pShowWindow               = user32.NewProc("ShowWindow")
	pIsIconic                 = user32.NewProc("IsIconic")
	pDwmGetWindowAttribute    = windows.NewLazySystemDLL("dwmapi.dll").NewProc("DwmGetWindowAttribute")
	pSHEmptyRecycleBinW       = windows.NewLazySystemDLL("shell32.dll").NewProc("SHEmptyRecycleBinW")
)

// ---------- apps instaladas (menú Inicio, incluye apps de la Store como Spotify) ----------

var (
	appsMu    sync.Mutex
	appsCache []Msg
	appsAt    time.Time
)

func listApps() []Msg {
	appsMu.Lock()
	defer appsMu.Unlock()
	if appsCache != nil && time.Since(appsAt) < 10*time.Minute {
		return appsCache
	}
	ctx, cancel := context.WithTimeout(context.Background(), 20*time.Second)
	defer cancel()
	c := hiddenCmdCtx(ctx, "powershell.exe", "-NoProfile", "-NonInteractive", "-Command",
		"[Console]::OutputEncoding=[Text.Encoding]::UTF8; Get-StartApps | Select-Object Name,AppID | ConvertTo-Json -Compress")
	out, err := c.Output()
	var list []Msg
	if err == nil {
		var raw []struct{ Name, AppID string }
		if json.Unmarshal(out, &raw) != nil {
			var one struct{ Name, AppID string }
			if json.Unmarshal(out, &one) == nil {
				raw = append(raw, one)
			}
		}
		seen := map[string]bool{}
		for _, a := range raw {
			n := strings.TrimSpace(a.Name)
			if n == "" || seen[n] || skipApp(n) {
				continue
			}
			seen[n] = true
			list = append(list, Msg{"id": a.AppID, "name": n})
		}
	}
	if len(list) == 0 {
		list = scanStartMenu()
	}
	sort.Slice(list, func(i, j int) bool { return strings.ToLower(list[i].S("name")) < strings.ToLower(list[j].S("name")) })
	appsCache, appsAt = list, time.Now()
	return list
}

func skipApp(n string) bool {
	l := strings.ToLower(n)
	for _, k := range []string{"uninstall", "desinstalar", "readme", "léame", "help", "ayuda", "documentation", "release notes"} {
		if strings.Contains(l, k) {
			return true
		}
	}
	return false
}

func scanStartMenu() []Msg {
	var out []Msg
	for _, root := range []string{os.Getenv("ProgramData") + `\Microsoft\Windows\Start Menu\Programs`, os.Getenv("APPDATA") + `\Microsoft\Windows\Start Menu\Programs`} {
		filepath.Walk(root, func(p string, info os.FileInfo, err error) error {
			if err == nil && !info.IsDir() && strings.EqualFold(filepath.Ext(p), ".lnk") {
				n := strings.TrimSuffix(info.Name(), filepath.Ext(p))
				if !skipApp(n) {
					out = append(out, Msg{"id": "lnk:" + p, "name": n})
				}
			}
			return nil
		})
	}
	return out
}

func openApp(id string) {
	if id == "" {
		return
	}
	if strings.HasPrefix(id, "lnk:") {
		shellOpen(strings.TrimPrefix(id, "lnk:"))
		return
	}
	// Las apps de Get-StartApps se abren con su AppID (sirve para Win32 y Store).
	hiddenCmd("explorer.exe", `shell:AppsFolder\`+id).Start()
}

func hiddenCmdCtx(ctx context.Context, name string, args ...string) *execCmd {
	c := execCommandContext(ctx, name, args...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: createNoWindow}
	return c
}

// ---------- ventanas abiertas ----------

func winText(h uintptr) string {
	n, _, _ := pGetWindowTextLengthW.Call(h)
	if n == 0 {
		return ""
	}
	buf := make([]uint16, n+1)
	pGetWindowTextW.Call(h, uintptr(unsafe.Pointer(&buf[0])), n+1)
	return windows.UTF16ToString(buf)
}

func procName(h uintptr) string {
	var pid uint32
	pGetWindowThreadProcessId.Call(h, uintptr(unsafe.Pointer(&pid)))
	ph, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
	if err != nil {
		return ""
	}
	defer windows.CloseHandle(ph)
	buf := make([]uint16, 1024)
	n := uint32(len(buf))
	if windows.QueryFullProcessImageName(ph, 0, &buf[0], &n) != nil {
		return ""
	}
	return filepath.Base(windows.UTF16ToString(buf[:n]))
}

var (
	winMu   sync.Mutex
	winList []Msg
	// NewCallback tiene un límite de callbacks por proceso: se crea una sola vez.
	enumCB = windows.NewCallback(func(h, _ uintptr) uintptr {
		if v, _, _ := pIsWindowVisible.Call(h); v == 0 {
			return 1
		}
		if owner, _, _ := pGetWindow.Call(h, 4); owner != 0 { // GW_OWNER
			return 1
		}
		ex, _, _ := pGetWindowLongW.Call(h, uintptr(0xFFFFFFEC)) // GWL_EXSTYLE (-20)
		if ex&0x80 != 0 {                                        // WS_EX_TOOLWINDOW
			return 1
		}
		var cloaked uint32
		pDwmGetWindowAttribute.Call(h, 14, uintptr(unsafe.Pointer(&cloaked)), 4) // DWMWA_CLOAKED
		if cloaked != 0 {
			return 1
		}
		t := winText(h)
		if t == "" || t == "Program Manager" {
			return 1
		}
		winList = append(winList, Msg{"id": strconv.FormatUint(uint64(h), 10), "title": t, "app": procName(h)})
		return 1
	})
)

func listWindows() []Msg {
	winMu.Lock()
	defer winMu.Unlock()
	winList = nil
	pEnumWindows.Call(enumCB, 0)
	out := winList
	winList = nil
	if out == nil {
		out = []Msg{}
	}
	return out
}

func focusWindow(id string) {
	h, err := strconv.ParseUint(id, 10, 64)
	if err != nil {
		return
	}
	if ic, _, _ := pIsIconic.Call(uintptr(h)); ic != 0 {
		pShowWindow.Call(uintptr(h), 9) // SW_RESTORE
	}
	// Windows solo deja traer ventanas al frente tras una pulsación: simulamos Alt.
	sendKey(0x12, false)
	sendKey(0x12, true)
	pSetForegroundWindow.Call(uintptr(h))
}

func closeWindow(id string) {
	if h, err := strconv.ParseUint(id, 10, 64); err == nil {
		pPostMessageW.Call(uintptr(h), 0x0010, 0, 0) // WM_CLOSE
	}
}

// ---------- más funciones del sistema ----------

func extraCommand(c string) bool {
	combo := func(keys ...uint16) {
		for _, k := range keys {
			sendKey(k, false)
		}
		for i := len(keys) - 1; i >= 0; i-- {
			sendKey(keys[i], true)
		}
	}
	switch c {
	case "hibernate":
		go func() { time.Sleep(time.Second); pSetSuspendState.Call(1, 0, 0) }()
	case "logoff":
		hiddenCmd("shutdown.exe", "/l").Start()
	case "show_desktop":
		combo(0x5B, 'D')
	case "task_view":
		combo(0x5B, 0x09)
	case "close_active":
		combo(0x12, 0x73) // Alt+F4
	case "switch_app":
		combo(0x12, 0x09) // Alt+Tab
	case "snip":
		combo(0x5B, 0x10, 'S') // Win+Shift+S
	case "task_manager":
		hiddenCmd("taskmgr.exe").Start()
	case "explorer":
		hiddenCmd("explorer.exe").Start()
	case "settings":
		shellOpen("ms-settings:")
	case "empty_bin":
		pSHEmptyRecycleBinW.Call(0, 0, 0x7) // sin confirmación, sin progreso, sin sonido
	case "brightness_up", "brightness_down":
		d := "+10"
		if c == "brightness_down" {
			d = "-10"
		}
		ps := `$m=Get-CimInstance -Namespace root/WMI -ClassName WmiMonitorBrightness -ErrorAction SilentlyContinue | Select -First 1; if($m){$v=[Math]::Max(0,[Math]::Min(100,$m.CurrentBrightness` + d + `)); Get-CimInstance -Namespace root/WMI -ClassName WmiMonitorBrightnessMethods | Invoke-CimMethod -MethodName WmiSetBrightness -Arguments @{Timeout=1;Brightness=$v} | Out-Null}`
		go hiddenCmd("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", ps).Run()
	default:
		return false
	}
	return true
}

// ---------- diagnóstico del control remoto ----------

var pGetForegroundWindow = user32.NewProc("GetForegroundWindow")

func tokenElevated(proc windows.Handle) bool {
	var tok windows.Token
	if windows.OpenProcessToken(proc, windows.TOKEN_QUERY, &tok) != nil {
		return false
	}
	defer tok.Close()
	return tok.IsElevated()
}

func isElevated() bool { return tokenElevated(windows.CurrentProcess()) }

// inputBlockedReason detecta cuándo Windows descarta la entrada simulada:
// ventanas de administrador (UIPI) o el escritorio seguro (UAC / pantalla de bloqueo).
func inputBlockedReason() string {
	fg, _, _ := pGetForegroundWindow.Call()
	if fg == 0 {
		return "seguro"
	}
	if isElevated() {
		return ""
	}
	var pid uint32
	pGetWindowThreadProcessId.Call(fg, uintptr(unsafe.Pointer(&pid)))
	ph, err := windows.OpenProcess(windows.PROCESS_QUERY_LIMITED_INFORMATION, false, pid)
	if err != nil {
		return "admin" // sin acceso al proceso: casi siempre es uno elevado
	}
	defer windows.CloseHandle(ph)
	if tokenElevated(ph) {
		return "admin"
	}
	return ""
}

// restartElevated reabre Syncro como administrador para poder controlar cualquier ventana.
func restartElevated() error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	verb, _ := windows.UTF16PtrFromString("runas")
	file, _ := windows.UTF16PtrFromString(exe)
	args, _ := windows.UTF16PtrFromString("--updated --hidden")
	if err := windows.ShellExecute(0, verb, file, args, nil, 1); err != nil {
		return err
	}
	kvmStop()
	go func() { time.Sleep(300 * time.Millisecond); os.Exit(0) }()
	return nil
}
