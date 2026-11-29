package main

import (
	"bytes"
	"context"
	"crypto/tls"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"sync"
	"time"

	"github.com/grandcat/zeroconf"
)

// Televisores Android TV / Google TV controlados con el protocolo oficial de «Control remoto».
// No requiere instalar nada en la TV; se empareja una vez con el código que muestra la pantalla.

type TVDev struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	Host   string `json:"host"`
	Paired bool   `json:"paired"`
	Mac    string `json:"mac,omitempty"` // para encenderla por red (Wake-on-LAN); se aprende sola de la tabla ARP
}

type tvManager struct {
	mu      sync.Mutex
	loaded  bool
	devs    []*TVDev
	conns   map[string]*tvRemote
	pairing map[string]*tvPairing
	cert    *tls.Certificate
}

func (e *Engine) tvPath(n string) string { return filepath.Join(e.dir, n) }

func (e *Engine) tvLoad() {
	t := &e.tvm
	if t.loaded {
		return
	}
	t.loaded = true
	t.conns, t.pairing = map[string]*tvRemote{}, map[string]*tvPairing{}
	if b, err := os.ReadFile(e.tvPath("tvs.json")); err == nil {
		json.Unmarshal(b, &t.devs)
	}
}

func (e *Engine) tvSave() { // llamar con t.mu tomado
	b, _ := json.Marshal(e.tvm.devs)
	os.WriteFile(e.tvPath("tvs.json"), b, 0600)
}

func (e *Engine) tvCert() (tls.Certificate, error) {
	t := &e.tvm
	if t.cert != nil {
		return *t.cert, nil
	}
	c, err := tvLoadOrCreateCert(e.tvPath("tv_cert.pem"), e.tvPath("tv_key.pem"))
	if err != nil {
		return c, err
	}
	t.cert = &c
	return c, nil
}

func (e *Engine) tvFind(id string) *TVDev { // t.mu tomado
	for _, d := range e.tvm.devs {
		if d.ID == id {
			return d
		}
	}
	return nil
}

// TVList: estado para la UI.
func (e *Engine) TVList() []Msg {
	t := &e.tvm
	t.mu.Lock()
	defer t.mu.Unlock()
	e.tvLoad()
	out := []Msg{}
	for _, d := range t.devs {
		m := Msg{"id": d.ID, "name": d.Name, "host": d.Host, "paired": d.Paired, "online": false, "mac": d.Mac}
		if r := t.conns[d.ID]; r != nil && r.Alive() {
			m["online"], m["st"] = true, r.State()
		}
		out = append(out, m)
	}
	return out
}

func (e *Engine) TVAdd(name, host string) error {
	host = strings.TrimSpace(host)
	if net.ParseIP(host) == nil && !strings.Contains(host, ".") {
		return errors.New("escribe la dirección IP de la TV (Ajustes de la TV → Red)")
	}
	t := &e.tvm
	t.mu.Lock()
	e.tvLoad()
	for _, d := range t.devs {
		if d.Host == host {
			t.mu.Unlock()
			return errors.New("esa TV ya está en la lista")
		}
	}
	if strings.TrimSpace(name) == "" {
		name = "TV " + host
	}
	t.devs = append(t.devs, &TVDev{ID: "tv" + randomID()[:6], Name: strings.TrimSpace(name), Host: host})
	e.tvSave()
	t.mu.Unlock()
	e.ui.Push()
	return nil
}

func (e *Engine) TVRemove(id string) {
	t := &e.tvm
	t.mu.Lock()
	e.tvLoad()
	if r := t.conns[id]; r != nil {
		r.Close()
	}
	delete(t.conns, id)
	if p := t.pairing[id]; p != nil {
		p.Close()
	}
	delete(t.pairing, id)
	k := t.devs[:0]
	for _, d := range t.devs {
		if d.ID != id {
			k = append(k, d)
		}
	}
	t.devs = k
	e.tvSave()
	t.mu.Unlock()
	e.ui.Push()
}

// TVScan busca TVs con Android TV Remote en la red (mDNS, ~4 s).
func (e *Engine) TVScan() []Msg {
	res, err := zeroconf.NewResolver(nil)
	if err != nil {
		return nil
	}
	ch := make(chan *zeroconf.ServiceEntry, 16)
	ctx, cancel := context.WithTimeout(context.Background(), 4*time.Second)
	defer cancel()
	var out []Msg
	done := make(chan struct{})
	go func() {
		for se := range ch {
			if len(se.AddrIPv4) > 0 {
				out = append(out, Msg{"name": strings.TrimSuffix(se.Instance, "."), "host": se.AddrIPv4[0].String()})
			}
		}
		close(done)
	}()
	res.Browse(ctx, "_androidtvremote2._tcp", "local.", ch)
	<-ctx.Done()
	<-done
	return out
}

// TVPairStart inicia el emparejamiento: la TV muestra un código de 6 caracteres.
func (e *Engine) TVPairStart(id string) error {
	t := &e.tvm
	t.mu.Lock()
	e.tvLoad()
	d := e.tvFind(id)
	if d == nil {
		t.mu.Unlock()
		return errors.New("TV desconocida")
	}
	host := d.Host
	if p := t.pairing[id]; p != nil {
		p.Close()
		delete(t.pairing, id)
	}
	t.mu.Unlock()
	cert, err := e.tvCert()
	if err != nil {
		return err
	}
	p, err := tvPairStart(host, cert)
	if err != nil {
		return err
	}
	t.mu.Lock()
	t.pairing[id] = p
	t.mu.Unlock()
	return nil
}

// TVPairFinish completa el emparejamiento con el código de la pantalla.
func (e *Engine) TVPairFinish(id, code string) error {
	t := &e.tvm
	t.mu.Lock()
	p := t.pairing[id]
	delete(t.pairing, id)
	t.mu.Unlock()
	if p == nil {
		return errors.New("empieza de nuevo: pulsa «Emparejar»")
	}
	if err := p.Finish(code); err != nil {
		return err
	}
	t.mu.Lock()
	if d := e.tvFind(id); d != nil {
		d.Paired = true
		e.tvSave()
	}
	t.mu.Unlock()
	e.ui.Push()
	go e.tvEnsure(id)
	return nil
}

// tvEnsure devuelve la conexión de control viva (la abre si hace falta).
func (e *Engine) tvEnsure(id string) (*tvRemote, error) {
	t := &e.tvm
	t.mu.Lock()
	e.tvLoad()
	d := e.tvFind(id)
	if d == nil {
		t.mu.Unlock()
		return nil, errors.New("TV desconocida")
	}
	if !d.Paired {
		t.mu.Unlock()
		return nil, errors.New("primero empareja la TV")
	}
	if r := t.conns[id]; r != nil && r.Alive() {
		t.mu.Unlock()
		return r, nil
	}
	host := d.Host
	t.mu.Unlock()
	cert, err := e.tvCert()
	if err != nil {
		return nil, err
	}
	r, err := tvConnect(host, cert, func(TVState) { e.ui.PushThrottled() })
	if err != nil {
		return nil, errors.New("no se pudo conectar a la TV: ¿está encendida y en la misma red? (" + err.Error() + ")")
	}
	t.mu.Lock()
	t.conns[id] = r
	learn := d.Mac == ""
	t.mu.Unlock()
	e.ui.Push()
	if learn { // con la TV encendida su MAC está en la tabla ARP: se guarda para poder encenderla después
		go func() {
			if mac := arpMac(host); mac != "" {
				e.TVSetMac(id, mac)
			}
		}()
	}
	return r, nil
}

var macRe = regexp.MustCompile(`(?i)\b([0-9a-f]{2}[-:]){5}[0-9a-f]{2}\b`)

// normMac deja la MAC como AA:BB:CC:DD:EE:FF ("" si no es válida).
func normMac(s string) string {
	h := strings.Map(func(r rune) rune {
		if (r >= '0' && r <= '9') || (r >= 'a' && r <= 'f') || (r >= 'A' && r <= 'F') {
			return r
		}
		return -1
	}, strings.ToUpper(s))
	if len(h) != 12 {
		return ""
	}
	out := make([]string, 6)
	for i := range out {
		out[i] = h[i*2 : i*2+2]
	}
	return strings.Join(out, ":")
}

// arpMac busca la MAC de una IP en la tabla ARP del sistema («arp -a <ip>»).
func arpMac(ip string) string {
	out, err := hiddenCmd("arp", "-a", ip).Output()
	if err != nil {
		return ""
	}
	for _, ln := range strings.Split(string(out), "\n") {
		if strings.Contains(ln, ip+" ") || strings.Contains(ln, "("+ip+")") {
			if m := macRe.FindString(ln); m != "" {
				if n := normMac(m); n != "" && n != "FF:FF:FF:FF:FF:FF" {
					return n
				}
			}
		}
	}
	return ""
}

func (e *Engine) TVSetMac(id, mac string) error {
	n := normMac(mac)
	if n == "" && strings.TrimSpace(mac) != "" {
		return errors.New("MAC no válida (ej. AA:BB:CC:DD:EE:FF)")
	}
	t := &e.tvm
	t.mu.Lock()
	e.tvLoad()
	d := e.tvFind(id)
	if d != nil {
		d.Mac = n
		e.tvSave()
	}
	t.mu.Unlock()
	e.ui.Push()
	if d == nil {
		return errors.New("TV desconocida")
	}
	return nil
}

func magicPacket(mac string) []byte {
	hw, _ := hex.DecodeString(strings.ReplaceAll(mac, ":", ""))
	p := bytes.Repeat([]byte{0xFF}, 6)
	for i := 0; i < 16; i++ {
		p = append(p, hw...)
	}
	return p
}

// TVWake envía Wake-on-LAN (difusión general y de subred, puertos 9 y 7) y espera hasta ~20 s a que la TV responda.
func (e *Engine) TVWake(id string) error {
	t := &e.tvm
	t.mu.Lock()
	e.tvLoad()
	d := e.tvFind(id)
	var mac, host, name string
	if d != nil {
		mac, host, name = d.Mac, d.Host, d.Name
	}
	t.mu.Unlock()
	if d == nil {
		return errors.New("TV desconocida")
	}
	if mac == "" {
		return errors.New("falta la MAC de la TV: escríbela en Televisor (TV: Ajustes → Red → Estado)")
	}
	pkt := magicPacket(mac)
	targets := []string{"255.255.255.255", host[:strings.LastIndex(host, ".")+1] + "255", host}
	for i := 0; i < 3; i++ {
		for _, tg := range targets {
			for _, port := range []string{"9", "7"} {
				if c, err := net.Dial("udp", net.JoinHostPort(tg, port)); err == nil {
					c.Write(pkt)
					c.Close()
				}
			}
		}
		time.Sleep(300 * time.Millisecond)
	}
	e.ui.Event(Msg{"ev": "toast", "text": "Encendiendo " + name + "…"})
	for i := 0; i < 10; i++ {
		time.Sleep(2 * time.Second)
		if _, err := e.tvEnsure(id); err == nil {
			e.ui.Event(Msg{"ev": "toast", "text": name + " encendida"})
			return nil
		}
	}
	return errors.New(name + " no respondió: activa «Encender por red / Wi‑Fi» en la TV (Ajustes → Red) o enciéndela con su control")
}

// TVRun: acción de rutina o botón. c = wake | launch | text | nombre de tecla.
func (e *Engine) TVRun(id, c, arg string) error {
	switch c {
	case "wake":
		return e.TVWake(id)
	case "launch", "text":
		return e.TVSend(id, c, arg)
	}
	return e.TVSend(id, "key", c)
}

// TVSend ejecuta una acción: kind = key | text | launch.
func (e *Engine) TVSend(id, kind, arg string) error {
	r, err := e.tvEnsure(id)
	if err != nil {
		if kind == "key" && arg == "power" && e.tvHasMac(id) { // apagada del todo: se intenta encender por red
			return e.TVWake(id)
		}
		return err
	}
	switch kind {
	case "connect": // solo abrir el canal para ver el estado
	case "key":
		err = r.Key(arg)
	case "long_start":
		err = r.KeyDir(arg, 1)
	case "long_end":
		err = r.KeyDir(arg, 2)
	case "text":
		err = r.Text(arg)
	case "launch":
		err = r.Launch(arg)
	default:
		err = errors.New("acción desconocida")
	}
	if err != nil {
		r.Close()
	}
	return err
}

func (e *Engine) tvHasMac(id string) bool {
	t := &e.tvm
	t.mu.Lock()
	defer t.mu.Unlock()
	e.tvLoad()
	d := e.tvFind(id)
	return d != nil && d.Mac != ""
}
