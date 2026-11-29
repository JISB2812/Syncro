package main

import (
	"encoding/json"
	"os"
	"path/filepath"
)

// El PC guarda la última app de Android (Syncro.apk + Syncro.apk.json junto al .exe)
// y se la entrega a los teléfonos y tablets vinculados: actualización sin internet.
type apkInfo struct {
	V    string `json:"v"`
	Code int    `json:"code"`
	path string
	size int64
}

func apkDir() string {
	if d := os.Getenv("SYNCRO_APK_DIR"); d != "" {
		return d
	}
	exe, err := os.Executable()
	if err != nil {
		return "."
	}
	return filepath.Dir(exe)
}

func localApk() *apkInfo {
	dir := apkDir()
	b, err := os.ReadFile(filepath.Join(dir, "Syncro.apk.json"))
	if err != nil {
		return nil
	}
	var a apkInfo
	if json.Unmarshal(b, &a) != nil || a.Code <= 0 {
		return nil
	}
	a.path = filepath.Join(dir, "Syncro.apk")
	st, err := os.Stat(a.path)
	if err != nil {
		return nil
	}
	a.size = st.Size()
	return &a
}

func (e *Engine) offerApk(s *Session, onlyIfNewer bool) {
	a := localApk()
	if a == nil {
		if !onlyIfNewer {
			s.C.Send(Msg{"t": "upd_info", "code": 0})
		}
		return
	}
	if onlyIfNewer && s.Peer.AppCode >= a.Code {
		return
	}
	s.C.Send(Msg{"t": "upd_info", "v": a.V, "code": a.Code, "size": a.size, "from": e.set.Name})
}

func (e *Engine) sendApk(s *Session) {
	a := localApk()
	if a == nil {
		return
	}
	f, err := os.Open(a.path)
	if err != nil {
		return
	}
	defer f.Close()
	e.sendStreamX(s.Peer.ID, "Syncro-"+a.V+".apk", "", a.size, f, false, Msg{"upd": true})
}
