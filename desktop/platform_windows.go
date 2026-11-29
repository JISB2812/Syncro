//go:build windows

package main

import (
	"bytes"
	"context"
	_ "embed"
	"encoding/base64"
	"encoding/json"
	"image"
	"image/color"
	"image/jpeg"
	"os"
	"os/exec"
	"path/filepath"
	"runtime"
	"strings"
	"sync"
	"syscall"
	"time"
	"unicode/utf16"
	"unsafe"

	"fyne.io/systray"
	"github.com/kbinani/screenshot"
	"golang.org/x/image/draw"
	"golang.org/x/sys/windows"
	"golang.org/x/sys/windows/registry"
)

//go:embed icon.ico
var iconICO []byte

var (
	user32   = windows.NewLazySystemDLL("user32.dll")
	kernel32 = windows.NewLazySystemDLL("kernel32.dll")

	pSendInput            = user32.NewProc("SendInput")
	pGetCursorPos         = user32.NewProc("GetCursorPos")
	pSetCursorPos         = user32.NewProc("SetCursorPos")
	pGetSystemMetrics     = user32.NewProc("GetSystemMetrics")
	pMessageBoxW          = user32.NewProc("MessageBoxW")
	pSetWindowsHookExW    = user32.NewProc("SetWindowsHookExW")
	pUnhookWindowsHookEx  = user32.NewProc("UnhookWindowsHookEx")
	pCallNextHookEx       = user32.NewProc("CallNextHookEx")
	pGetMessageW          = user32.NewProc("GetMessageW")
	pPostThreadMessageW   = user32.NewProc("PostThreadMessageW")
	pToUnicodeEx          = user32.NewProc("ToUnicodeEx")
	pGetKeyboardLayout    = user32.NewProc("GetKeyboardLayout")
	pGetKeyState          = user32.NewProc("GetKeyState")
	pSetDpiAwarenessCtx   = user32.NewProc("SetProcessDpiAwarenessContext")
	pGetSystemPowerStatus = kernel32.NewProc("GetSystemPowerStatus")
	pGlobalMemoryStatusEx = kernel32.NewProc("GlobalMemoryStatusEx")
	pGetCurrentThreadId   = kernel32.NewProc("GetCurrentThreadId")
)

const createNoWindow = 0x08000000

func hiddenCmd(name string, args ...string) *exec.Cmd {
	c := exec.Command(name, args...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: createNoWindow}
	return c
}

func platInit(e *Engine) {
	pSetDpiAwarenessCtx.Call(^uintptr(3)) // DPI_AWARENESS_CONTEXT_PER_MONITOR_AWARE_V2 (-4)
}

func fatal(msg string) {
	t, _ := windows.UTF16PtrFromString(msg)
	c, _ := windows.UTF16PtrFromString("Syncro")
	pMessageBoxW.Call(0, uintptr(unsafe.Pointer(t)), uintptr(unsafe.Pointer(c)), 0x10)
	os.Exit(1)
}

// ---------- pantalla ----------

type point struct{ X, Y int32 }

func numDisplays() int {
	n := screenshot.NumActiveDisplays()
	if n < 1 {
		return 1
	}
	return n
}

var (
	inMu     sync.Mutex
	inBounds image.Rectangle
)

// El control remoto actúa sobre el monitor que se está viendo.
func setInputDisplay(i int) {
	inMu.Lock()
	inBounds = screenshot.GetDisplayBounds(i)
	inMu.Unlock()
}

func captureScreen(disp, maxW, q int) ([]byte, int, int, error) {
	if disp >= numDisplays() {
		disp = 0
	}
	b := screenshot.GetDisplayBounds(disp)
	img, err := screenshot.CaptureRect(b)
	if err != nil {
		return nil, 0, 0, err
	}
	// Dibujar el cursor (BitBlt no lo incluye).
	var p point
	pGetCursorPos.Call(uintptr(unsafe.Pointer(&p)))
	cx, cy := int(p.X)-b.Min.X, int(p.Y)-b.Min.Y
	drawCursor(img, cx, cy)
	var out image.Image = img
	w, h := b.Dx(), b.Dy()
	if maxW > 0 && w > maxW {
		nh := h * maxW / w
		dst := image.NewRGBA(image.Rect(0, 0, maxW, nh))
		draw.ApproxBiLinear.Scale(dst, dst.Bounds(), img, img.Bounds(), draw.Src, nil)
		out = dst
	}
	var buf bytes.Buffer
	if err := jpeg.Encode(&buf, out, &jpeg.Options{Quality: q}); err != nil {
		return nil, 0, 0, err
	}
	return buf.Bytes(), w, h, nil
}

func drawCursor(img *image.RGBA, x, y int) {
	// Flecha simple: borde negro, relleno blanco.
	for dy := 0; dy < 18; dy++ {
		for dx := 0; dx <= dy/2+1 && dx < 12; dx++ {
			c := color.RGBA{255, 255, 255, 255}
			if dx == 0 || dx == dy/2+1 || dy == 17 {
				c = color.RGBA{0, 0, 0, 255}
			}
			px, py := x+dx, y+dy
			if image.Pt(px, py).In(img.Bounds()) {
				img.SetRGBA(px, py, c)
			}
		}
	}
}

// ---------- entrada ----------

type mouseInput struct {
	dx, dy    int32
	mouseData uint32
	flags     uint32
	time      uint32
	extra     uintptr
}
type mInput struct {
	typ uint32
	_   uint32
	mi  mouseInput
}
type keybdInput struct {
	vk, scan uint16
	flags    uint32
	time     uint32
	extra    uintptr
	_        [8]byte
}
type kInput struct {
	typ uint32
	_   uint32
	ki  keybdInput
}

const (
	mMove     = 0x0001
	mLDown    = 0x0002
	mLUp      = 0x0004
	mRDown    = 0x0008
	mRUp      = 0x0010
	mMDown    = 0x0020
	mMUp      = 0x0040
	mWheel    = 0x0800
	mHWheel   = 0x1000
	mAbsolute = 0x8000
	kUp       = 0x0002
	kUnicode  = 0x0004
	kExtended = 0x0001
)

func sendMouse(flags uint32, dx, dy int32, data uint32) {
	in := mInput{typ: 0, mi: mouseInput{dx: dx, dy: dy, mouseData: data, flags: flags}}
	pSendInput.Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in))
}

func sendKey(vk uint16, up bool) {
	var f uint32
	if up {
		f |= kUp
	}
	switch vk {
	case 0x21, 0x22, 0x23, 0x24, 0x25, 0x26, 0x27, 0x28, 0x2D, 0x2E, 0x5B:
		f |= kExtended
	}
	in := kInput{typ: 1, ki: keybdInput{vk: vk, flags: f}}
	pSendInput.Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in))
}

func sendUnicode(s string) {
	for _, u := range utf16.Encode([]rune(s)) {
		for _, up := range []bool{false, true} {
			f := uint32(kUnicode)
			if up {
				f |= kUp
			}
			in := kInput{typ: 1, ki: keybdInput{scan: u, flags: f}}
			pSendInput.Call(1, uintptr(unsafe.Pointer(&in)), unsafe.Sizeof(in))
		}
	}
}

var keyVK = map[string]uint16{
	"Enter": 0x0D, "Backspace": 0x08, "Tab": 0x09, "Escape": 0x1B, "Space": 0x20, " ": 0x20,
	"ArrowLeft": 0x25, "ArrowUp": 0x26, "ArrowRight": 0x27, "ArrowDown": 0x28,
	"Delete": 0x2E, "Home": 0x24, "End": 0x23, "PageUp": 0x21, "PageDown": 0x22, "Insert": 0x2D,
	"Control": 0x11, "Alt": 0x12, "Shift": 0x10, "Meta": 0x5B, "CapsLock": 0x14, "PrintScreen": 0x2C,
	"F1": 0x70, "F2": 0x71, "F3": 0x72, "F4": 0x73, "F5": 0x74, "F6": 0x75, "F7": 0x76, "F8": 0x77,
	"F9": 0x78, "F10": 0x79, "F11": 0x7A, "F12": 0x7B,
	"Plus": 0xBB, "Minus": 0xBD, "Period": 0xBE, "Comma": 0xBC,
	"VolumeUp": 0xAF, "VolumeDown": 0xAE, "VolumeMute": 0xAD, "MediaPlayPause": 0xB3, "MediaNext": 0xB0, "MediaPrev": 0xB1,
}

func vkFor(code string) uint16 {
	if v, ok := keyVK[code]; ok {
		return v
	}
	if len(code) == 1 {
		c := strings.ToUpper(code)[0]
		if (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9') {
			return uint16(c)
		}
	}
	return 0
}

const mVirtual = 0x4000

// Coordenadas normalizadas del monitor activo → escritorio virtual (multi-monitor).
func absXY(x, y float64) (int32, int32) {
	inMu.Lock()
	b := inBounds
	inMu.Unlock()
	if b.Empty() {
		b = screenshot.GetDisplayBounds(0)
	}
	vx, vy, vw, vh := virtualScreen()
	px := float64(b.Min.X) + clamp01(x)*float64(b.Dx()-1)
	py := float64(b.Min.Y) + clamp01(y)*float64(b.Dy()-1)
	return int32((px - float64(vx)) * 65535 / float64(max(vw-1, 1))), int32((py - float64(vy)) * 65535 / float64(max(vh-1, 1)))
}

func clamp01(v float64) float64 {
	if v < 0 {
		return 0
	}
	if v > 1 {
		return 1
	}
	return v
}

func btnFlags(b int64) (uint32, uint32) {
	switch b {
	case 1:
		return mRDown, mRUp
	case 2:
		return mMDown, mMUp
	}
	return mLDown, mLUp
}

func injectInput(m Msg) {
	switch m.S("k") {
	case "move":
		x, y := absXY(m.F("x"), m.F("y"))
		sendMouse(mMove|mAbsolute|mVirtual, x, y, 0)
	case "rel":
		sendMouse(mMove, int32(m.F("dx")), int32(m.F("dy")), 0)
	case "down", "up", "click":
		if _, ok := m["x"]; ok {
			x, y := absXY(m.F("x"), m.F("y"))
			sendMouse(mMove|mAbsolute|mVirtual, x, y, 0)
		}
		d, u := btnFlags(m.I("b"))
		switch m.S("k") {
		case "down":
			sendMouse(d, 0, 0, 0)
		case "up":
			sendMouse(u, 0, 0, 0)
		default:
			n := m.I("n")
			if n < 1 {
				n = 1
			}
			for i := int64(0); i < n; i++ {
				sendMouse(d, 0, 0, 0)
				sendMouse(u, 0, 0, 0)
			}
		}
	case "wheel":
		if dy := m.F("dy"); dy != 0 {
			sendMouse(mWheel, 0, 0, uint32(int32(-dy*120)))
		}
		if dx := m.F("dx"); dx != 0 {
			sendMouse(mHWheel, 0, 0, uint32(int32(dx*120)))
		}
	case "text":
		sendUnicode(m.S("s"))
	case "key":
		vk := vkFor(m.S("code"))
		if vk == 0 {
			if ch := m.S("ch"); ch != "" && m.B("down") {
				sendUnicode(ch)
			}
			return
		}
		sendKey(vk, !m.B("down"))
	case "combo":
		keys, _ := m["keys"].([]any)
		var vks []uint16
		for _, k := range keys {
			if s, ok := k.(string); ok {
				if v := vkFor(s); v != 0 {
					vks = append(vks, v)
				}
			}
		}
		for _, v := range vks {
			sendKey(v, false)
		}
		for i := len(vks) - 1; i >= 0; i-- {
			sendKey(vks[i], true)
		}
	}
}

// ---------- portapapeles ----------

var (
	pOpenClipboard    = user32.NewProc("OpenClipboard")
	pCloseClipboard   = user32.NewProc("CloseClipboard")
	pEmptyClipboard   = user32.NewProc("EmptyClipboard")
	pGetClipboardData = user32.NewProc("GetClipboardData")
	pSetClipboardData = user32.NewProc("SetClipboardData")
	pClipSeq          = user32.NewProc("GetClipboardSequenceNumber")
	pGlobalAlloc      = kernel32.NewProc("GlobalAlloc")
	pGlobalLock       = kernel32.NewProc("GlobalLock")
	pGlobalUnlock     = kernel32.NewProc("GlobalUnlock")
	pGlobalFree       = kernel32.NewProc("GlobalFree")
	pLstrlenW         = kernel32.NewProc("lstrlenW")
	clipMu            sync.Mutex
	ignoreSeq         uintptr
)

func openClip() bool {
	for i := 0; i < 10; i++ {
		if r, _, _ := pOpenClipboard.Call(0); r != 0 {
			return true
		}
		time.Sleep(30 * time.Millisecond)
	}
	return false
}

func clipboardGet() (string, bool) {
	clipMu.Lock()
	defer clipMu.Unlock()
	if !openClip() {
		return "", false
	}
	defer pCloseClipboard.Call()
	h, _, _ := pGetClipboardData.Call(13) // CF_UNICODETEXT
	if h == 0 {
		return "", false
	}
	p, _, _ := pGlobalLock.Call(h)
	if p == 0 {
		return "", false
	}
	defer pGlobalUnlock.Call(h)
	n, _, _ := pLstrlenW.Call(p)
	u := unsafe.Slice((*uint16)(unsafe.Pointer(p)), int(n))
	return string(utf16.Decode(u)), true
}

func clipboardSet(s string) {
	clipMu.Lock()
	defer clipMu.Unlock()
	u := utf16.Encode([]rune(strings.ReplaceAll(strings.ReplaceAll(s, "\r\n", "\n"), "\n", "\r\n")))
	u = append(u, 0)
	h, _, _ := pGlobalAlloc.Call(0x0002, uintptr(len(u)*2)) // GMEM_MOVEABLE
	if h == 0 {
		return
	}
	p, _, _ := pGlobalLock.Call(h)
	copy(unsafe.Slice((*uint16)(unsafe.Pointer(p)), len(u)), u)
	pGlobalUnlock.Call(h)
	if !openClip() {
		pGlobalFree.Call(h)
		return
	}
	pEmptyClipboard.Call()
	if r, _, _ := pSetClipboardData.Call(13, h); r == 0 {
		pGlobalFree.Call(h)
	}
	pCloseClipboard.Call()
	ignoreSeq, _, _ = pClipSeq.Call()
}

var (
	pIsFmtAvail      = user32.NewProc("IsClipboardFormatAvailable")
	pLockWorkStation = user32.NewProc("LockWorkStation")
	pPostMessageW    = user32.NewProc("PostMessageW")
	pGlobalSize      = kernel32.NewProc("GlobalSize")
	pPlaySoundW      = windows.NewLazySystemDLL("winmm.dll").NewProc("PlaySoundW")
	pSetSuspendState = windows.NewLazySystemDLL("powrprof.dll").NewProc("SetSuspendState")
)

// Lee CF_DIB (24/32 bpp) y lo convierte a PNG.
func clipboardGetImage() []byte {
	clipMu.Lock()
	defer clipMu.Unlock()
	if r, _, _ := pIsFmtAvail.Call(8); r == 0 || !openClip() {
		return nil
	}
	defer pCloseClipboard.Call()
	h, _, _ := pGetClipboardData.Call(8)
	if h == 0 {
		return nil
	}
	p, _, _ := pGlobalLock.Call(h)
	if p == 0 {
		return nil
	}
	defer pGlobalUnlock.Call(h)
	sz, _, _ := pGlobalSize.Call(h)
	raw := unsafe.Slice((*byte)(unsafe.Pointer(p)), int(sz))
	return dibToPNG(raw)
}

// Escribe una imagen (PNG/JPEG) como CF_DIB de 32 bpp.
func clipboardSetImage(data []byte) {
	img, _, err := image.Decode(bytes.NewReader(data))
	if err != nil {
		return
	}
	b := img.Bounds()
	w, hh := b.Dx(), b.Dy()
	size := 40 + w*hh*4
	hg, _, _ := pGlobalAlloc.Call(0x0002, uintptr(size))
	if hg == 0 {
		return
	}
	p, _, _ := pGlobalLock.Call(hg)
	buf := unsafe.Slice((*byte)(unsafe.Pointer(p)), size)
	put := func(o int, v uint32) {
		buf[o], buf[o+1], buf[o+2], buf[o+3] = byte(v), byte(v>>8), byte(v>>16), byte(v>>24)
	}
	put(0, 40)
	put(4, uint32(w))
	put(8, uint32(hh))
	buf[12], buf[13] = 1, 0
	buf[14], buf[15] = 32, 0
	put(16, 0)
	put(20, uint32(w*hh*4))
	for y := 0; y < hh; y++ {
		row := 40 + (hh-1-y)*w*4
		for x := 0; x < w; x++ {
			c := color.NRGBAModel.Convert(img.At(b.Min.X+x, b.Min.Y+y)).(color.NRGBA)
			i := row + x*4
			buf[i], buf[i+1], buf[i+2], buf[i+3] = c.B, c.G, c.R, c.A
		}
	}
	pGlobalUnlock.Call(hg)
	clipMu.Lock()
	defer clipMu.Unlock()
	if !openClip() {
		pGlobalFree.Call(hg)
		return
	}
	pEmptyClipboard.Call()
	if r, _, _ := pSetClipboardData.Call(8, hg); r == 0 {
		pGlobalFree.Call(hg)
	}
	pCloseClipboard.Call()
	ignoreSeq, _, _ = pClipSeq.Call()
}

func clipboardWatch(cb func(string), cbImg func([]byte)) {
	last, _, _ := pClipSeq.Call()
	for {
		time.Sleep(400 * time.Millisecond)
		seq, _, _ := pClipSeq.Call()
		if seq == last {
			continue
		}
		last = seq
		clipMu.Lock()
		ign := ignoreSeq
		clipMu.Unlock()
		if seq == ign {
			continue
		}
		if r, _, _ := pIsFmtAvail.Call(13); r != 0 {
			if t, ok := clipboardGet(); ok && t != "" {
				cb(strings.ReplaceAll(t, "\r\n", "\n"))
			}
		} else if png := clipboardGetImage(); png != nil {
			cbImg(png)
		}
	}
}

// ---------- acciones remotas del PC ----------

var ringStop chan struct{}
var ringMu sync.Mutex

func pcCommand(c string) {
	if extraCommand(c) {
		return
	}
	switch c {
	case "lock":
		pLockWorkStation.Call()
	case "sleep":
		go func() { time.Sleep(time.Second); pSetSuspendState.Call(0, 0, 0) }()
	case "shutdown":
		hiddenCmd("shutdown.exe", "/s", "/t", "10", "/c", "Syncro: apagado solicitado desde otro equipo").Start()
	case "restart":
		hiddenCmd("shutdown.exe", "/r", "/t", "10", "/c", "Syncro: reinicio solicitado desde otro equipo").Start()
	case "cancel_shutdown":
		hiddenCmd("shutdown.exe", "/a").Start()
	case "monitor_off":
		pPostMessageW.Call(0xFFFF, 0x0112, 0xF170, 2) // WM_SYSCOMMAND, SC_MONITORPOWER
	case "vol_up", "vol_down", "mute", "play", "next", "prev":
		vk := map[string]uint16{"vol_up": 0xAF, "vol_down": 0xAE, "mute": 0xAD, "play": 0xB3, "next": 0xB0, "prev": 0xB1}[c]
		sendKey(vk, false)
		sendKey(vk, true)
	case "ring":
		ringMu.Lock()
		if ringStop != nil {
			ringMu.Unlock()
			return
		}
		ringStop = make(chan struct{})
		stop := ringStop
		ringMu.Unlock()
		showToast("Syncro: te están buscando", "Este PC está sonando desde otro equipo.")
		go func() {
			snd, _ := windows.UTF16PtrFromString("SystemHand")
			for i := 0; i < 15; i++ {
				select {
				case <-stop:
					return
				default:
				}
				pPlaySoundW.Call(uintptr(unsafe.Pointer(snd)), 0, 0x00010000) // SND_ALIAS (síncrono)
				time.Sleep(400 * time.Millisecond)
			}
			ringMu.Lock()
			ringStop = nil
			ringMu.Unlock()
		}()
	case "ring_stop":
		ringMu.Lock()
		if ringStop != nil {
			close(ringStop)
			ringStop = nil
		}
		ringMu.Unlock()
	}
}

// ---------- autoactualización ----------

func replaceAndRestart(data []byte) error {
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	tmp := exe + ".new"
	if err := os.WriteFile(tmp, data, 0755); err != nil {
		return err
	}
	os.Remove(exe + ".old")
	if err := os.Rename(exe, exe+".old"); err != nil {
		return err
	}
	if err := os.Rename(tmp, exe); err != nil {
		os.Rename(exe+".old", exe)
		return err
	}
	markPendingUpdate()
	if err := exec.Command(exe, "--hidden", "--updated").Start(); err != nil {
		return err
	}
	kvmStop()
	go func() { time.Sleep(300 * time.Millisecond); os.Exit(0) }()
	return nil
}

// ---------- estado del sistema ----------

type powerStatus struct {
	ACLine, Flag, Percent, Saver byte
	Life, FullLife               uint32
}

type memStatus struct {
	Length, Load                        uint32
	Total, Avail, TotPage, AvPage, TotV uint64
	AvV, AvExt                          uint64
}

func systemStatus() Msg {
	st := Msg{"bat": -1, "chg": true, "net": "lan"}
	var ps powerStatus
	if r, _, _ := pGetSystemPowerStatus.Call(uintptr(unsafe.Pointer(&ps))); r != 0 {
		if ps.Flag != 128 && ps.Percent != 255 {
			st["bat"] = int(ps.Percent)
			st["chg"] = ps.ACLine == 1
		}
	}
	var free, total, tfree uint64
	root, _ := windows.UTF16PtrFromString(os.Getenv("SystemDrive") + `\`)
	if windows.GetDiskFreeSpaceEx(root, &free, &total, &tfree) == nil {
		st["stFree"] = free
		st["stTotal"] = total
	}
	ms := memStatus{Length: uint32(unsafe.Sizeof(memStatus{}))}
	if r, _, _ := pGlobalMemoryStatusEx.Call(uintptr(unsafe.Pointer(&ms))); r != 0 {
		st["ram"] = int(ms.Load)
	}
	for _, a := range localAddrs() {
		if isTailscale(a) {
			st["ts"] = a
		}
	}
	sx := Msg{}
	if v, m, ok := readMasterVolume(); ok {
		sx["vol"], sx["muted"] = v, m
	}
	if b := brightnessLevel(false); b >= 0 {
		sx["bri"] = b
	}
	st["sx"] = sx
	return st
}

var (
	tsMu    sync.Mutex
	tsCache Msg
	tsAt    time.Time
)

func tailscaleExe() string {
	for _, p := range []string{os.Getenv("ProgramFiles") + `\Tailscale\tailscale.exe`, os.Getenv("ProgramFiles(x86)") + `\Tailscale\tailscale.exe`} {
		if _, err := os.Stat(p); err == nil {
			return p
		}
	}
	if p, err := exec.LookPath("tailscale.exe"); err == nil {
		return p
	}
	return ""
}

func tailscaleState() Msg {
	tsMu.Lock()
	defer tsMu.Unlock()
	if tsCache != nil && time.Since(tsAt) < 30*time.Second {
		return tsCache
	}
	tsAt = time.Now()
	exe := tailscaleExe()
	res := Msg{"installed": exe != ""}
	if exe != "" {
		ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
		defer cancel()
		c := exec.CommandContext(ctx, exe, "status", "--json")
		c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true, CreationFlags: createNoWindow}
		if out, err := c.Output(); err == nil {
			var s struct {
				BackendState string
				Self         struct {
					DNSName      string
					TailscaleIPs []string
				}
				Peer map[string]struct {
					HostName string
					Online   bool
				}
			}
			if json.Unmarshal(out, &s) == nil {
				res["state"] = s.BackendState
				res["running"] = s.BackendState == "Running"
				res["name"] = strings.TrimSuffix(s.Self.DNSName, ".")
				if len(s.Self.TailscaleIPs) > 0 {
					res["ip"] = s.Self.TailscaleIPs[0]
				}
				on := 0
				for _, p := range s.Peer {
					if p.Online {
						on++
					}
				}
				res["peersOnline"] = on
			}
		}
	}
	tsCache = res
	return res
}

// ---------- notificaciones del sistema ----------

var (
	toastMu   sync.Mutex
	lastToast time.Time
)

func psQuote(s string) string { return "'" + strings.ReplaceAll(s, "'", "''") + "'" }

func showToast(title, text string) {
	toastMu.Lock()
	if time.Since(lastToast) < 1200*time.Millisecond {
		toastMu.Unlock()
		return
	}
	lastToast = time.Now()
	toastMu.Unlock()
	if len(text) > 240 {
		text = text[:240] + "…"
	}
	script := `[Windows.UI.Notifications.ToastNotificationManager, Windows.UI.Notifications, ContentType = WindowsRuntime] > $null
$t = [Windows.UI.Notifications.ToastNotificationManager]::GetTemplateContent([Windows.UI.Notifications.ToastTemplateType]::ToastText02)
$x = $t.GetElementsByTagName('text')
$x.Item(0).AppendChild($t.CreateTextNode(` + psQuote(title) + `)) > $null
$x.Item(1).AppendChild($t.CreateTextNode(` + psQuote(text) + `)) > $null
[Windows.UI.Notifications.ToastNotificationManager]::CreateToastNotifier('{1AC14E77-02E7-4E5D-B744-2EB1AE5198B7}\WindowsPowerShell\v1.0\powershell.exe').Show([Windows.UI.Notifications.ToastNotification]::new($t))`
	go hiddenCmd("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encodePS(script)).Run()
}

func encodePS(s string) string {
	u := utf16.Encode([]rune(s))
	b := make([]byte, len(u)*2)
	for i, v := range u {
		b[i*2] = byte(v)
		b[i*2+1] = byte(v >> 8)
	}
	return base64.StdEncoding.EncodeToString(b)
}

// ---------- abrir ----------

func shellOpen(target string) {
	verb, _ := windows.UTF16PtrFromString("open")
	t, _ := windows.UTF16PtrFromString(target)
	windows.ShellExecute(0, verb, t, nil, nil, 1)
}

func openURL(u string) {
	l := strings.ToLower(u)
	if strings.HasPrefix(l, "http://") || strings.HasPrefix(l, "https://") || strings.HasPrefix(l, "mailto:") {
		shellOpen(u)
	}
}

func openFile(p string) { shellOpen(p) }

func edgePath() string {
	for _, p := range []string{os.Getenv("ProgramFiles(x86)") + `\Microsoft\Edge\Application\msedge.exe`, os.Getenv("ProgramFiles") + `\Microsoft\Edge\Application\msedge.exe`} {
		if _, err := os.Stat(p); err == nil {
			return p
		}
	}
	return ""
}

func launchUI(e *Engine) {
	url := e.ui.URL()
	if edge := edgePath(); edge != "" {
		prof := filepath.Join(configDir(), "ui-profile")
		c := exec.Command(edge, "--app="+url, "--user-data-dir="+prof, "--window-size=1180,780", "--no-first-run", "--disable-features=Translate")
		if c.Start() == nil {
			return
		}
	}
	shellOpen(url)
}

func openUI(e *Engine) {
	e.ui.mu.Lock()
	n := len(e.ui.clients)
	e.ui.mu.Unlock()
	if n == 0 {
		launchUI(e)
	}
}

// ---------- inicio automático y accesos directos ----------

func setAutostart(on bool) {
	k, _, err := registry.CreateKey(registry.CURRENT_USER, `Software\Microsoft\Windows\CurrentVersion\Run`, registry.SET_VALUE)
	if err != nil {
		return
	}
	defer k.Close()
	if on {
		exe, _ := os.Executable()
		k.SetStringValue("Syncro", `"`+exe+`" --hidden`)
	} else {
		k.DeleteValue("Syncro")
	}
}

func installSendTo() {
	exe, _ := os.Executable()
	app := os.Getenv("APPDATA")
	targets := []struct{ lnk, args string }{
		{filepath.Join(app, `Microsoft\Windows\SendTo\Syncro.lnk`), "--send"},
		{filepath.Join(app, `Microsoft\Windows\Start Menu\Programs\Syncro.lnk`), ""},
	}
	ico := filepath.Join(configDir(), "syncro.ico")
	os.WriteFile(ico, iconICO, 0644)
	var sb strings.Builder
	sb.WriteString("$w = New-Object -ComObject WScript.Shell\n")
	need := false
	for _, t := range targets {
		if _, err := os.Stat(t.lnk); err == nil {
			continue
		}
		need = true
		sb.WriteString("$s = $w.CreateShortcut(" + psQuote(t.lnk) + "); $s.TargetPath = " + psQuote(exe) +
			"; $s.Arguments = " + psQuote(t.args) + "; $s.IconLocation = " + psQuote(ico) + "; $s.Save()\n")
	}
	if need {
		go hiddenCmd("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", encodePS(sb.String())).Run()
	}
}

// ---------- bandeja ----------

func runTray(e *Engine) {
	systray.Run(func() {
		systray.SetIcon(iconICO)
		systray.SetTitle("Syncro")
		systray.SetTooltip("Syncro — tus equipos conectados")
		mOpen := systray.AddMenuItem("Abrir Syncro", "")
		mPair := systray.AddMenuItem("Vincular dispositivo…", "")
		systray.AddSeparator()
		mKvm := systray.AddMenuItemCheckbox("Compartir teclado y ratón", "Pasa al equipo Android por el borde configurado", kvmActive() != nil)
		mClip := systray.AddMenuItemCheckbox("Portapapeles compartido", "", e.set.ClipSync)
		mAuto := systray.AddMenuItemCheckbox("Iniciar con Windows", "", e.set.Autostart)
		systray.AddSeparator()
		mDl := systray.AddMenuItem("Abrir carpeta de recibidos", "")
		mQuit := systray.AddMenuItem("Salir", "")
		systray.SetOnTapped(func() { launchUI(e) })
		go func() {
			for {
				select {
				case <-mOpen.ClickedCh:
					launchUI(e)
				case <-mPair.ClickedCh:
					launchUI(e)
					time.AfterFunc(1500*time.Millisecond, func() { e.ui.Event(Msg{"ev": "goto", "view": "pair"}) })
				case <-mKvm.ClickedCh:
					if mKvm.Checked() {
						kvmStop()
						mKvm.Uncheck()
					} else {
						peer := e.set.KvmPeer
						if peer == "" || e.session(peer) == nil {
							e.mu.Lock()
							peer = ""
							for id, s := range e.sessions {
								if s.Peer.Platform == "android" {
									peer = id
									break
								}
							}
							e.mu.Unlock()
						}
						if peer == "" {
							showToast("Syncro", "No hay un equipo Android conectado")
							continue
						}
						e.StartKVM(peer)
						mKvm.Check()
					}
					e.ui.Push()
				case <-mClip.ClickedCh:
					e.mu.Lock()
					e.set.ClipSync = !e.set.ClipSync
					on := e.set.ClipSync
					e.mu.Unlock()
					if on {
						mClip.Check()
					} else {
						mClip.Uncheck()
					}
					e.saveSettings()
					e.ui.Push()
				case <-mAuto.ClickedCh:
					e.mu.Lock()
					e.set.Autostart = !e.set.Autostart
					on := e.set.Autostart
					e.mu.Unlock()
					setAutostart(on)
					if on {
						mAuto.Check()
					} else {
						mAuto.Uncheck()
					}
					e.saveSettings()
				case <-mDl.ClickedCh:
					os.MkdirAll(e.set.Downloads, 0755)
					openFile(e.set.Downloads)
				case <-mQuit.ClickedCh:
					kvmStop()
					systray.Quit()
					return
				}
			}
		}()
	}, func() { os.Exit(0) })
}

// ---------- periféricos compartidos (hooks de bajo nivel) ----------

type msllHook struct {
	Pt        point
	MouseData uint32
	Flags     uint32
	Time      uint32
	Extra     uintptr
}

type kbdllHook struct {
	VK, Scan, Flags, Time uint32
	Extra                 uintptr
}

type kvmState struct {
	mu         sync.Mutex
	armed      bool
	active     bool
	edge       string
	send       func(Msg)
	onChange   func()
	threadID   uint32
	q          chan Msg
	cx, cy     int32
	entryY     float64
	edgeHits   int
	ctrl, alt  bool
	shift, win bool
	accDX      float64
	accDY      float64
}

var kvm = &kvmState{}

func kvmActive() Msg {
	kvm.mu.Lock()
	defer kvm.mu.Unlock()
	if !kvm.armed {
		return nil
	}
	return Msg{"armed": true, "active": kvm.active, "edge": kvm.edge}
}

func virtualScreen() (x, y, w, h int32) {
	g := func(i uintptr) int32 { r, _, _ := pGetSystemMetrics.Call(i); return int32(r) }
	return g(76), g(77), g(78), g(79)
}

func kvmArm(edge string, send func(Msg), onChange func()) {
	kvmStop()
	kvm.mu.Lock()
	kvm.armed, kvm.active, kvm.edge, kvm.send, kvm.onChange = true, false, edge, send, onChange
	kvm.q = make(chan Msg, 512)
	q := kvm.q
	kvm.mu.Unlock()
	// Envío fuera del hook (los hooks deben responder en milisegundos).
	go func() {
		for m := range q {
			if m.S("k") == "rel" {
				// Agrupar movimientos pendientes.
				dx, dy := m.F("dx"), m.F("dy")
			drain:
				for {
					select {
					case n, ok := <-q:
						if !ok {
							return
						}
						if n.S("k") == "rel" {
							dx += n.F("dx")
							dy += n.F("dy")
							continue
						}
						send(Msg{"t": "in", "k": "rel", "dx": dx, "dy": dy})
						dx, dy = 0, 0
						send(n)
						break drain
					default:
						break drain
					}
				}
				if dx != 0 || dy != 0 {
					send(Msg{"t": "in", "k": "rel", "dx": dx, "dy": dy})
				}
				continue
			}
			send(m)
		}
	}()
	ready := make(chan struct{})
	go hookThread(ready)
	<-ready
}

func enqueue(m Msg) {
	select {
	case kvm.q <- m:
	default:
	}
}

func kvmEnter(y float64) {
	vx, vy, vw, vh := virtualScreen()
	kvm.active = true
	kvm.entryY = y
	kvm.cx, kvm.cy = vx+vw/2, vy+vh/2
	pSetCursorPos.Call(uintptr(kvm.cx), uintptr(kvm.cy))
	enqueue(Msg{"t": "kvm_enter", "edge": kvm.edge, "y": y})
	if kvm.onChange != nil {
		go kvm.onChange()
	}
}

// kvmLeave: el cursor vuelve al PC (y en 0..1, o <0 para usar la de entrada).
func kvmLeave(y float64) {
	kvm.mu.Lock()
	defer kvm.mu.Unlock()
	if !kvm.active {
		return
	}
	kvm.active = false
	if y < 0 {
		y = kvm.entryY
	}
	vx, vy, vw, vh := virtualScreen()
	py := vy + int32(clamp01(y)*float64(vh-1))
	px := vx + 2
	switch kvm.edge {
	case "right":
		px = vx + vw - 3
	case "top", "bottom":
		px = vx + int32(clamp01(y)*float64(vw-1))
		py = vy + 2
		if kvm.edge == "bottom" {
			py = vy + vh - 3
		}
	}
	pSetCursorPos.Call(uintptr(px), uintptr(py))
	// Soltar modificadores en el equipo remoto.
	kvm.ctrl, kvm.alt, kvm.shift, kvm.win = false, false, false, false
	if kvm.onChange != nil {
		go kvm.onChange()
	}
}

func kvmStop() {
	kvm.mu.Lock()
	if !kvm.armed {
		kvm.mu.Unlock()
		return
	}
	wasActive := kvm.active
	kvm.armed, kvm.active = false, false
	tid := kvm.threadID
	q := kvm.q
	kvm.q = nil
	kvm.mu.Unlock()
	if wasActive {
		select {
		case q <- Msg{"t": "kvm_leave"}:
		default:
		}
	}
	if tid != 0 {
		pPostThreadMessageW.Call(uintptr(tid), 0x0012, 0, 0) // WM_QUIT
	}
	time.AfterFunc(300*time.Millisecond, func() {
		if q != nil {
			close(q)
		}
	})
	if kvm.onChange != nil {
		go kvm.onChange()
	}
}

var (
	mouseCB = windows.NewCallback(mouseProc)
	keyCB   = windows.NewCallback(keyProc)
)

func hookThread(ready chan struct{}) {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	tid, _, _ := pGetCurrentThreadId.Call()
	hm, _, _ := pSetWindowsHookExW.Call(14, mouseCB, 0, 0)
	hk, _, _ := pSetWindowsHookExW.Call(13, keyCB, 0, 0)
	kvm.mu.Lock()
	kvm.threadID = uint32(tid)
	kvm.mu.Unlock()
	close(ready)
	var msg [48]byte
	for {
		r, _, _ := pGetMessageW.Call(uintptr(unsafe.Pointer(&msg[0])), 0, 0, 0)
		if int32(r) <= 0 {
			break
		}
	}
	pUnhookWindowsHookEx.Call(hm)
	pUnhookWindowsHookEx.Call(hk)
	kvm.mu.Lock()
	kvm.threadID = 0
	kvm.mu.Unlock()
}

func callNext(code int, w, l uintptr) uintptr {
	r, _, _ := pCallNextHookEx.Call(0, uintptr(code), w, l)
	return r
}

func mouseProc(code int, wparam, lparam uintptr) uintptr {
	if code < 0 {
		return callNext(code, wparam, lparam)
	}
	h := (*msllHook)(unsafe.Pointer(lparam))
	if h.Flags&0x01 != 0 { // LLMHF_INJECTED
		return callNext(code, wparam, lparam)
	}
	kvm.mu.Lock()
	defer kvm.mu.Unlock()
	if !kvm.armed {
		return callNext(code, wparam, lparam)
	}
	if !kvm.active {
		if wparam == 0x0200 { // WM_MOUSEMOVE
			vx, vy, vw, vh := virtualScreen()
			hit := false
			var y float64
			switch kvm.edge {
			case "right":
				hit = h.Pt.X >= vx+vw-1
				y = float64(h.Pt.Y-vy) / float64(vh)
			case "left":
				hit = h.Pt.X <= vx
				y = float64(h.Pt.Y-vy) / float64(vh)
			case "top":
				hit = h.Pt.Y <= vy
				y = float64(h.Pt.X-vx) / float64(vw)
			case "bottom":
				hit = h.Pt.Y >= vy+vh-1
				y = float64(h.Pt.X-vx) / float64(vw)
			}
			if hit {
				kvm.edgeHits++
				if kvm.edgeHits >= 3 {
					kvm.edgeHits = 0
					kvmEnter(y)
					return 1
				}
			} else {
				kvm.edgeHits = 0
			}
		}
		return callNext(code, wparam, lparam)
	}
	switch wparam {
	case 0x0200:
		dx, dy := h.Pt.X-kvm.cx, h.Pt.Y-kvm.cy
		if dx != 0 || dy != 0 {
			enqueue(Msg{"t": "in", "k": "rel", "dx": float64(dx), "dy": float64(dy)})
		}
	case 0x0201:
		enqueue(Msg{"t": "in", "k": "down", "b": 0})
	case 0x0202:
		enqueue(Msg{"t": "in", "k": "up", "b": 0})
	case 0x0204:
		enqueue(Msg{"t": "in", "k": "down", "b": 1})
	case 0x0205:
		enqueue(Msg{"t": "in", "k": "up", "b": 1})
	case 0x0207:
		enqueue(Msg{"t": "in", "k": "down", "b": 2})
	case 0x0208:
		enqueue(Msg{"t": "in", "k": "up", "b": 2})
	case 0x020A:
		d := int16(h.MouseData >> 16)
		enqueue(Msg{"t": "in", "k": "wheel", "dy": -float64(d) / 120})
	case 0x020E:
		d := int16(h.MouseData >> 16)
		enqueue(Msg{"t": "in", "k": "wheel", "dx": float64(d) / 120})
	}
	return 1 // tragar el evento: el cursor del PC queda quieto
}

var vkName = map[uint32]string{
	0x0D: "Enter", 0x08: "Backspace", 0x09: "Tab", 0x1B: "Escape", 0x20: "Space",
	0x25: "ArrowLeft", 0x26: "ArrowUp", 0x27: "ArrowRight", 0x28: "ArrowDown",
	0x2E: "Delete", 0x24: "Home", 0x23: "End", 0x21: "PageUp", 0x22: "PageDown",
	0xAF: "VolumeUp", 0xAE: "VolumeDown", 0xAD: "VolumeMute", 0xB3: "MediaPlayPause", 0xB0: "MediaNext", 0xB1: "MediaPrev",
}

func keyProc(code int, wparam, lparam uintptr) uintptr {
	if code < 0 {
		return callNext(code, wparam, lparam)
	}
	h := (*kbdllHook)(unsafe.Pointer(lparam))
	if h.Flags&0x10 != 0 { // LLKHF_INJECTED
		return callNext(code, wparam, lparam)
	}
	down := wparam == 0x0100 || wparam == 0x0104
	kvm.mu.Lock()
	defer kvm.mu.Unlock()
	if !kvm.armed || !kvm.active {
		return callNext(code, wparam, lparam)
	}
	switch h.VK {
	case 0x10, 0xA0, 0xA1:
		kvm.shift = down
		return 1
	case 0x11, 0xA2, 0xA3:
		kvm.ctrl = down
		return 1
	case 0x12, 0xA4, 0xA5:
		kvm.alt = down
		return 1
	case 0x5B, 0x5C:
		kvm.win = down
		return 1
	}
	// Ctrl+Alt+Q: devolver el control al PC.
	if down && kvm.ctrl && kvm.alt && h.VK == 'Q' {
		kvm.mu.Unlock()
		kvmLeave(-1)
		kvm.mu.Lock()
		enqueue(Msg{"t": "kvm_leave"})
		return 1
	}
	m := Msg{"t": "in", "k": "key", "down": down, "ctrl": kvm.ctrl, "alt": kvm.alt, "shift": kvm.shift, "meta": kvm.win}
	if n, ok := vkName[h.VK]; ok {
		m["code"] = n
	} else {
		if down {
			if ch := vkToChar(h.VK, h.Scan, kvm.shift); ch != "" {
				m["ch"] = ch
			}
		}
		if h.VK >= 'A' && h.VK <= 'Z' {
			m["code"] = strings.ToLower(string(rune(h.VK)))
		}
	}
	enqueue(m)
	return 1
}

func vkToChar(vk, scan uint32, shift bool) string {
	var state [256]byte
	if shift {
		state[0x10] = 0x80
	}
	if r, _, _ := pGetKeyState.Call(0x14); r&1 != 0 {
		state[0x14] = 0x01
	}
	layout, _, _ := pGetKeyboardLayout.Call(0)
	var buf [8]uint16
	n, _, _ := pToUnicodeEx.Call(uintptr(vk), uintptr(scan), uintptr(unsafe.Pointer(&state[0])), uintptr(unsafe.Pointer(&buf[0])), 8, 4, layout)
	if int32(n) > 0 {
		return string(utf16.Decode(buf[:n]))
	}
	return ""
}
