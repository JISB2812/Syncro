package main

import (
	"runtime"
	"strconv"
	"strings"
	"sync"
	"syscall"
	"time"
	"unsafe"

	"golang.org/x/sys/windows"
)

var (
	ole32               = windows.NewLazySystemDLL("ole32.dll")
	pCoCreateInstance   = ole32.NewProc("CoCreateInstance")
	clsidMMDevEnum      = windows.GUID{Data1: 0xBCDE0395, Data2: 0xE52F, Data3: 0x467C, Data4: [8]byte{0x8E, 0x3D, 0xC4, 0x57, 0x92, 0x91, 0x69, 0x2E}}
	iidIMMDevEnum       = windows.GUID{Data1: 0xA95664D2, Data2: 0x9614, Data3: 0x4F35, Data4: [8]byte{0xA7, 0x46, 0xDE, 0x8D, 0xB6, 0x36, 0x17, 0xE6}}
	iidIAudioEndpointVo = windows.GUID{Data1: 0x5CDF2C82, Data2: 0x841E, Data3: 0x4546, Data4: [8]byte{0x97, 0x22, 0x0C, 0xF7, 0x40, 0x78, 0x22, 0x9A}}
)

// vtbl devuelve el puntero a la función n de la tabla virtual de un objeto COM.
func vtbl(obj unsafe.Pointer, n int) uintptr {
	tbl := *(*unsafe.Pointer)(obj)
	return *(*uintptr)(unsafe.Add(tbl, n*int(unsafe.Sizeof(uintptr(0)))))
}

func comCall(obj unsafe.Pointer, n int, args ...uintptr) uintptr {
	r, _, _ := syscall.SyscallN(vtbl(obj, n), append([]uintptr{uintptr(obj)}, args...)...)
	return r
}

func comRelease(obj unsafe.Pointer) {
	if obj != nil {
		comCall(obj, 2)
	}
}

// readMasterVolume lee el volumen maestro (0–100) y si está silenciado, vía Core Audio.
// Devuelve ok=false ante cualquier fallo (sin dispositivo de audio, COM no disponible…).
func readMasterVolume() (vol int, muted bool, ok bool) {
	type res struct {
		v int
		m bool
		o bool
	}
	ch := make(chan res, 1)
	go func() {
		runtime.LockOSThread() // COM es por hilo; el hilo termina con la goroutine
		defer func() { recover() }()
		windows.CoInitializeEx(0, 0) // el error S_FALSE (ya inicializado) es inofensivo
		var enum, dev, epv unsafe.Pointer
		hr, _, _ := pCoCreateInstance.Call(uintptr(unsafe.Pointer(&clsidMMDevEnum)), 0, 23, uintptr(unsafe.Pointer(&iidIMMDevEnum)), uintptr(unsafe.Pointer(&enum)))
		if hr != 0 || enum == nil {
			ch <- res{}
			return
		}
		defer comRelease(enum)
		// IMMDeviceEnumerator::GetDefaultAudioEndpoint(eRender=0, eMultimedia=1)
		if comCall(enum, 4, 0, 1, uintptr(unsafe.Pointer(&dev))) != 0 || dev == nil {
			ch <- res{}
			return
		}
		defer comRelease(dev)
		// IMMDevice::Activate(IID_IAudioEndpointVolume, CLSCTX_ALL, NULL, &epv)
		if comCall(dev, 3, uintptr(unsafe.Pointer(&iidIAudioEndpointVo)), 23, 0, uintptr(unsafe.Pointer(&epv))) != 0 || epv == nil {
			ch <- res{}
			return
		}
		defer comRelease(epv)
		var lvl float32
		var mute int32
		if comCall(epv, 9, uintptr(unsafe.Pointer(&lvl))) != 0 { // GetMasterVolumeLevelScalar
			ch <- res{}
			return
		}
		comCall(epv, 15, uintptr(unsafe.Pointer(&mute))) // GetMute
		v := int(lvl*100 + 0.5)
		if v < 0 {
			v = 0
		} else if v > 100 {
			v = 100
		}
		ch <- res{v, mute != 0, true}
	}()
	select {
	case r := <-ch:
		return r.v, r.m, r.o
	case <-time.After(2 * time.Second):
		return 0, false, false
	}
}

var (
	briMu   sync.Mutex
	briVal  = -1
	briAt   time.Time
	briBusy bool
)

// brightnessLevel devuelve el brillo del monitor interno (0–100) o -1 si no tiene (PC de escritorio).
// Se consulta por WMI con PowerShell: sin force devuelve el último valor y refresca en segundo plano (60 s);
// con force espera la lectura nueva.
func brightnessLevel(force bool) int {
	briMu.Lock()
	fresh := time.Since(briAt) < 60*time.Second && !force
	val, busy := briVal, briBusy
	if !fresh && !busy {
		briBusy = true
	}
	briMu.Unlock()
	if fresh || busy {
		return val
	}
	read := func() int {
		out, _ := psRun(`$m=Get-CimInstance -Namespace root/WMI -ClassName WmiMonitorBrightness -ErrorAction SilentlyContinue | Select -First 1; if($m){$m.CurrentBrightness}`)
		n := -1
		if v, err := strconv.Atoi(strings.TrimSpace(out)); err == nil && v >= 0 && v <= 100 {
			n = v
		}
		briMu.Lock()
		briVal, briAt, briBusy = n, time.Now(), false
		briMu.Unlock()
		return n
	}
	if force {
		return read()
	}
	go read()
	return val
}
