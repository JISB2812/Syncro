//go:build windows

package main

import (
	"encoding/csv"
	"fmt"
	"os"
	"os/exec"
	"runtime"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	pMessageBoxTimeoutW = user32.NewProc("MessageBoxTimeoutW")
	pRegisterHotKey     = user32.NewProc("RegisterHotKey")
	pUnregisterHotKey   = user32.NewProc("UnregisterHotKey")
	pGetSystemTimes     = kernel32.NewProc("GetSystemTimes")
	pGetTickCount64     = kernel32.NewProc("GetTickCount64")
	pGetLogicalDrives   = kernel32.NewProc("GetLogicalDrives")
)

// confirmBox pregunta Sí/No en este PC (15 s; sin respuesta = No).
func confirmBox(title, text string) bool {
	t, _ := windows.UTF16PtrFromString(title)
	x, _ := windows.UTF16PtrFromString(text)
	// MB_YESNO | MB_ICONQUESTION | MB_SETFOREGROUND | MB_TOPMOST
	r, _, _ := pMessageBoxTimeoutW.Call(0, uintptr(unsafe.Pointer(x)), uintptr(unsafe.Pointer(t)), 0x4|0x20|0x10000|0x40000, 0, 15000)
	return r == 6
}

func psRun(script string) (string, error) {
	out, err := hiddenCmd("powershell.exe", "-NoProfile", "-NonInteractive", "-Command", script).Output()
	return strings.TrimSpace(string(out)), err
}

// trashPath envía a la Papelera de reciclaje (se puede recuperar).
func trashPath(p string) error {
	st, err := os.Stat(p)
	if err != nil {
		return err
	}
	fn := "DeleteFile"
	if st.IsDir() {
		fn = "DeleteDirectory"
	}
	_, err = psRun(`Add-Type -AssemblyName Microsoft.VisualBasic; [Microsoft.VisualBasic.FileIO.FileSystem]::` + fn + `(` + psQuote(p) + `,'OnlyErrorDialogs','SendToRecycleBin')`)
	return err
}

func drives() []string {
	r, _, _ := pGetLogicalDrives.Call()
	var out []string
	for i := 0; i < 26; i++ {
		if r&(1<<uint(i)) != 0 {
			out = append(out, string(rune('A'+i))+`:\`)
		}
	}
	return out
}

type fileTime struct{ Lo, Hi uint32 }

func (f fileTime) u() uint64 { return uint64(f.Hi)<<32 | uint64(f.Lo) }

var (
	cpuMu                 sync.Mutex
	cpuPrevIdle, cpuPrevT uint64
	tempAt                time.Time
	tempVal               = -1
)

func cpuPercent() int {
	var idle, kern, user fileTime
	if r, _, _ := pGetSystemTimes.Call(uintptr(unsafe.Pointer(&idle)), uintptr(unsafe.Pointer(&kern)), uintptr(unsafe.Pointer(&user))); r == 0 {
		return -1
	}
	cpuMu.Lock()
	defer cpuMu.Unlock()
	i, t := idle.u(), kern.u()+user.u() // kernel incluye el tiempo inactivo
	di, dt := i-cpuPrevIdle, t-cpuPrevT
	cpuPrevIdle, cpuPrevT = i, t
	if dt == 0 {
		return 0
	}
	return int((dt - di) * 100 / dt)
}

func healthInfo() Msg {
	cpuPercent() // primera muestra
	time.Sleep(400 * time.Millisecond)
	h := Msg{"cpu": cpuPercent()}
	ms := memStatus{Length: uint32(unsafe.Sizeof(memStatus{}))}
	if r, _, _ := pGlobalMemoryStatusEx.Call(uintptr(unsafe.Pointer(&ms))); r != 0 {
		h["ram"] = int(ms.Load)
		h["ramTotal"] = ms.Total
		h["ramFree"] = ms.Avail
	}
	ds := []Msg{}
	for _, d := range drives() {
		var free, total, tf uint64
		p, _ := windows.UTF16PtrFromString(d)
		if windows.GetDiskFreeSpaceEx(p, &free, &total, &tf) == nil && total > 0 {
			ds = append(ds, Msg{"n": d, "free": free, "total": total})
		}
	}
	h["disks"] = ds
	if tk, _, _ := pGetTickCount64.Call(); tk > 0 {
		h["uptime"] = int64(tk / 1000)
	}
	if time.Since(tempAt) > 30*time.Second {
		tempAt, tempVal = time.Now(), -1
		if out, err := psRun(`$t=Get-CimInstance -Namespace root/wmi -ClassName MSAcpi_ThermalZoneTemperature -ErrorAction SilentlyContinue | Select -First 1; if($t){[int](($t.CurrentTemperature/10)-273.15)}`); err == nil {
			if v, err := strconv.Atoi(out); err == nil && v > 0 && v < 150 {
				tempVal = v
			}
		}
	}
	h["temp"] = tempVal
	h["procs"] = topProcs(15)
	return h
}

func topProcs(n int) []Msg {
	out, err := hiddenCmd("tasklist.exe", "/fo", "csv", "/nh").Output()
	if err != nil {
		return []Msg{}
	}
	rows, _ := csv.NewReader(strings.NewReader(string(out))).ReadAll()
	type pr struct {
		n   string
		pid int
		mem int64
	}
	var ps []pr
	for _, r := range rows {
		if len(r) < 5 {
			continue
		}
		pid, _ := strconv.Atoi(r[1])
		ks := strings.NewReplacer(".", "", ",", "", " K", "", " ", "", " ", "").Replace(r[4])
		kb, _ := strconv.ParseInt(strings.TrimSuffix(ks, "K"), 10, 64)
		ps = append(ps, pr{r[0], pid, kb * 1024})
	}
	sort.Slice(ps, func(i, j int) bool { return ps[i].mem > ps[j].mem })
	res := []Msg{}
	for i := 0; i < len(ps) && i < n; i++ {
		res = append(res, Msg{"n": ps[i].n, "pid": ps[i].pid, "mem": ps[i].mem})
	}
	return res
}

func killProc(pid int) error {
	if pid <= 4 || pid == os.Getpid() {
		return fmt.Errorf("proceso protegido")
	}
	return hiddenCmd("taskkill.exe", "/PID", strconv.Itoa(pid), "/F").Run()
}

// ---------- red y firewall ----------

func firewallOK() (ok, known bool) {
	out, err := hiddenCmd("netsh.exe", "advfirewall", "firewall", "show", "rule", "name=Syncro").CombinedOutput()
	if err != nil {
		return false, true
	}
	return strings.Contains(string(out), "Syncro"), true
}

// addFirewallRule abre el aviso de administrador (UAC) para crear la regla.
func addFirewallRule() error {
	verb, _ := windows.UTF16PtrFromString("runas")
	file, _ := windows.UTF16PtrFromString("netsh.exe")
	exe, _ := os.Executable()
	args, _ := windows.UTF16PtrFromString(fmt.Sprintf(`advfirewall firewall add rule name=Syncro dir=in action=allow protocol=TCP localport=47800 program="%s" profile=any`, exe))
	return windows.ShellExecute(0, verb, file, args, nil, 0)
}

func currentSSID() string {
	out, err := hiddenCmd("netsh.exe", "wlan", "show", "interfaces").Output()
	if err != nil {
		return ""
	}
	for _, ln := range strings.Split(string(out), "\n") {
		t := strings.TrimSpace(ln)
		if strings.HasPrefix(t, "SSID") && !strings.HasPrefix(t, "SSID BSSID") {
			if i := strings.Index(t, ":"); i > 0 {
				return strings.TrimSpace(t[i+1:])
			}
		}
	}
	return ""
}

// connectWifi une el PC a una red (p. ej. el punto de acceso o Wi‑Fi Direct del teléfono).
func connectWifi(ssid, pass string) error {
	xml := fmt.Sprintf(`<?xml version="1.0"?><WLANProfile xmlns="http://www.microsoft.com/networking/WLAN/profile/v1"><name>%[1]s</name><SSIDConfig><SSID><name>%[1]s</name></SSID></SSIDConfig><connectionType>ESS</connectionType><connectionMode>manual</connectionMode><MSM><security><authEncryption><authentication>WPA2PSK</authentication><encryption>AES</encryption><useOneX>false</useOneX></authEncryption><sharedKey><keyType>passPhrase</keyType><protected>false</protected><keyMaterial>%[2]s</keyMaterial></sharedKey></security></MSM></WLANProfile>`, xmlEsc(ssid), xmlEsc(pass))
	f, err := os.CreateTemp("", "syncro-wifi-*.xml")
	if err != nil {
		return err
	}
	defer os.Remove(f.Name())
	f.WriteString(xml)
	f.Close()
	if out, err := hiddenCmd("netsh.exe", "wlan", "add", "profile", "filename="+f.Name()).CombinedOutput(); err != nil {
		return fmt.Errorf("%s", strings.TrimSpace(string(out)))
	}
	if out, err := hiddenCmd("netsh.exe", "wlan", "connect", "name="+ssid).CombinedOutput(); err != nil {
		return fmt.Errorf("%s", strings.TrimSpace(string(out)))
	}
	return nil
}

func xmlEsc(s string) string {
	return strings.NewReplacer("&", "&amp;", "<", "&lt;", ">", "&gt;", `"`, "&quot;").Replace(s)
}

// ---------- atajos globales ----------

var (
	hkMu     sync.Mutex
	hkThread uint32
)

func parseCombo(c string) (mods uint32, vk uint16) {
	for _, p := range strings.Split(strings.ToLower(strings.ReplaceAll(c, " ", "")), "+") {
		switch p {
		case "ctrl", "control":
			mods |= 2
		case "alt":
			mods |= 1
		case "shift":
			mods |= 4
		case "win", "super":
			mods |= 8
		case "":
		default:
			vk = vkFor(p)
			if vk == 0 && len(p) >= 2 && p[0] == 'f' {
				if n, err := strconv.Atoi(p[1:]); err == nil && n >= 1 && n <= 12 {
					vk = uint16(0x6F + n)
				}
			}
			if vk == 0 {
				switch p {
				case "space":
					vk = 0x20
				case "enter":
					vk = 0x0D
				case "left":
					vk = 0x25
				case "up":
					vk = 0x26
				case "right":
					vk = 0x27
				case "down":
					vk = 0x28
				}
			}
		}
	}
	return
}

// hotkeysSet (re)registra los atajos globales en un hilo propio con su bucle de mensajes.
func hotkeysSet(hks []Hotkey, cb func(Hotkey)) {
	hkMu.Lock()
	old := hkThread
	hkThread = 0
	hkMu.Unlock()
	if old != 0 {
		pPostThreadMessageW.Call(uintptr(old), 0x0012, 0, 0) // WM_QUIT
	}
	if len(hks) == 0 {
		return
	}
	go func() {
		runtime.LockOSThread()
		defer runtime.UnlockOSThread()
		tid, _, _ := pGetCurrentThreadId.Call()
		ids := map[uintptr]Hotkey{}
		for i, h := range hks {
			mods, vk := parseCombo(h.Combo)
			if vk == 0 || mods == 0 {
				continue
			}
			id := uintptr(i + 1)
			if r, _, _ := pRegisterHotKey.Call(0, id, uintptr(mods|0x4000), uintptr(vk)); r != 0 {
				ids[id] = h
			}
		}
		hkMu.Lock()
		hkThread = uint32(tid)
		hkMu.Unlock()
		var msg [48]byte
		for {
			r, _, _ := pGetMessageW.Call(uintptr(unsafe.Pointer(&msg[0])), 0, 0, 0)
			if int32(r) <= 0 {
				break
			}
			if *(*uint32)(unsafe.Pointer(&msg[8])) == 0x0312 { // WM_HOTKEY
				if h, ok := ids[*(*uintptr)(unsafe.Pointer(&msg[16]))]; ok {
					go cb(h)
				}
			}
		}
		for id := range ids {
			pUnregisterHotKey.Call(0, id)
		}
	}()
}

var _ = exec.Command
