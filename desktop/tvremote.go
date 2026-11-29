package main

// Cliente del protocolo «Android TV Remote v2» (el mismo que usa la app Google TV / Control remoto).
// Sin dependencias: protobuf mínimo escrito a mano. Números de campo verificados contra los
// descriptores de la librería androidtvremote2 (polo.proto y remotemessage.proto).
//
//   Emparejamiento (puerto 6467, TLS con certificado cliente RSA):
//     pairing_request → pairing_request_ack → options → options → configuration → configuration_ack
//     → la TV muestra un código de 6 dígitos hex → secret → secret_ack
//   Control (puerto 6466): configure ⇄ configure, set_active, ping/pong, start; luego key/texto/app.

import (
	"bufio"
	"crypto/rand"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"crypto/x509/pkix"
	"encoding/binary"
	"encoding/hex"
	"encoding/pem"
	"errors"
	"fmt"
	"io"
	"math/big"
	"net"
	"os"
	"strings"
	"sync"
	"time"
)

// ---------- protobuf mínimo ----------

func pbVarint(b []byte, v uint64) []byte {
	for v >= 0x80 {
		b = append(b, byte(v)|0x80)
		v >>= 7
	}
	return append(b, byte(v))
}
func pbInt(field int, v int64) []byte { return pbVarint(pbVarint(nil, uint64(field)<<3), uint64(v)) }
func pbBytes(field int, v []byte) []byte {
	b := pbVarint(nil, uint64(field)<<3|2)
	b = pbVarint(b, uint64(len(v)))
	return append(b, v...)
}
func pbStr(field int, s string) []byte { return pbBytes(field, []byte(s)) }
func cat(parts ...[]byte) []byte {
	var o []byte
	for _, p := range parts {
		o = append(o, p...)
	}
	return o
}

type pbField struct {
	num int
	v   uint64 // varint
	b   []byte // longitud-delimitado
}

func readVarint(b []byte) (uint64, int) {
	var v uint64
	for i := 0; i < len(b) && i < 10; i++ {
		v |= uint64(b[i]&0x7f) << (7 * uint(i))
		if b[i] < 0x80 {
			return v, i + 1
		}
	}
	return 0, 0
}

func parsePB(b []byte) []pbField {
	var out []pbField
	for len(b) > 0 {
		tag, n := readVarint(b)
		if n == 0 {
			return out
		}
		b = b[n:]
		f := pbField{num: int(tag >> 3)}
		switch tag & 7 {
		case 0:
			v, n := readVarint(b)
			if n == 0 {
				return out
			}
			f.v, b = v, b[n:]
		case 2:
			l, n := readVarint(b)
			if n == 0 || uint64(len(b)-n) < l {
				return out
			}
			f.b, b = b[n:n+int(l)], b[n+int(l):]
		case 1:
			if len(b) < 8 {
				return out
			}
			b = b[8:]
		case 5:
			if len(b) < 4 {
				return out
			}
			b = b[4:]
		default:
			return out
		}
		out = append(out, f)
	}
	return out
}

func pbGet(fs []pbField, num int) (pbField, bool) {
	for _, f := range fs {
		if f.num == num {
			return f, true
		}
	}
	return pbField{}, false
}

func writeFrame(w io.Writer, body []byte) error {
	_, err := w.Write(append(pbVarint(nil, uint64(len(body))), body...))
	return err
}

func readFrame(r *bufio.Reader) ([]byte, error) {
	l, err := binary.ReadUvarint(r)
	if err != nil {
		return nil, err
	}
	if l > 1<<20 {
		return nil, errors.New("trama demasiado grande")
	}
	b := make([]byte, l)
	_, err = io.ReadFull(r, b)
	return b, err
}

// ---------- certificado cliente (RSA 2048, como espera la TV) ----------

func tvLoadOrCreateCert(certFile, keyFile string) (tls.Certificate, error) {
	if c, err := tls.LoadX509KeyPair(certFile, keyFile); err == nil {
		return c, nil
	}
	key, err := rsa.GenerateKey(rand.Reader, 2048)
	if err != nil {
		return tls.Certificate{}, err
	}
	tpl := &x509.Certificate{
		SerialNumber: big.NewInt(1000), Subject: pkix.Name{CommonName: "syncro"}, DNSNames: []string{"syncro"},
		NotBefore: time.Now().Add(-time.Hour), NotAfter: time.Now().AddDate(10, 0, 0),
		BasicConstraintsValid: true, IsCA: true, MaxPathLen: 0, MaxPathLenZero: true,
	}
	der, err := x509.CreateCertificate(rand.Reader, tpl, tpl, &key.PublicKey, key)
	if err != nil {
		return tls.Certificate{}, err
	}
	cp := pem.EncodeToMemory(&pem.Block{Type: "CERTIFICATE", Bytes: der})
	kp := pem.EncodeToMemory(&pem.Block{Type: "RSA PRIVATE KEY", Bytes: x509.MarshalPKCS1PrivateKey(key)})
	if err := os.WriteFile(certFile, cp, 0600); err != nil {
		return tls.Certificate{}, err
	}
	if err := os.WriteFile(keyFile, kp, 0600); err != nil {
		return tls.Certificate{}, err
	}
	return tls.X509KeyPair(cp, kp)
}

// Puertos del protocolo (variables para poder probar con una TV falsa).
var tvPairPort, tvRemotePort = 6467, 6466

func tvDial(host string, port int, cert tls.Certificate, timeout time.Duration) (*tls.Conn, error) {
	d := &net.Dialer{Timeout: timeout}
	return tls.DialWithDialer(d, "tcp", net.JoinHostPort(host, fmt.Sprint(port)),
		&tls.Config{Certificates: []tls.Certificate{cert}, InsecureSkipVerify: true, MinVersion: tls.VersionTLS12})
}

// ---------- emparejamiento ----------

const (
	polo       = 2 // protocol_version
	poloOK     = 200
	encHex     = 3
	roleInput  = 1
	codeLength = 6
)

func poloMsg(payload []byte) []byte { return cat(pbInt(1, polo), pbInt(2, poloOK), payload) }

type tvPairing struct {
	conn   *tls.Conn
	rd     *bufio.Reader
	client tls.Certificate
}

// intBytes: entero positivo en big-endian sin ceros a la izquierda (así lo hashea la TV).
func rsaBytes(pub *rsa.PublicKey) (mod, exp []byte) {
	return pub.N.Bytes(), big.NewInt(int64(pub.E)).Bytes()
}

// tvPairStart abre el emparejamiento; al volver la TV ya muestra el código en pantalla.
// tvPairStart: un reintento si la TV corta la primera conexión (pasa al despertar o con la red cargada).
func tvPairStart(host string, cert tls.Certificate) (*tvPairing, error) {
	p, err := tvPairStartOnce(host, cert)
	if err != nil && !strings.Contains(err.Error(), "rechaz") {
		time.Sleep(600 * time.Millisecond)
		p, err = tvPairStartOnce(host, cert)
	}
	return p, err
}

func tvPairStartOnce(host string, cert tls.Certificate) (*tvPairing, error) {
	c, err := tvDial(host, tvPairPort, cert, 6*time.Second)
	if err != nil {
		return nil, fmt.Errorf("no se pudo conectar a la TV (%v)", err)
	}
	p := &tvPairing{conn: c, rd: bufio.NewReader(c), client: cert}
	enc := cat(pbInt(1, encHex), pbInt(2, codeLength))
	steps := []struct {
		msg    []byte
		expect int
	}{
		{pbBytes(10, cat(pbStr(1, "atvremote"), pbStr(2, "Syncro"))), 11}, // pairing_request → ack
		{pbBytes(20, cat(pbBytes(1, enc), pbInt(3, roleInput))), 20},      // options → options de la TV
		{pbBytes(30, cat(pbBytes(1, enc), pbInt(2, roleInput))), 31},      // configuration → ack (aparece el código)
	}
	for _, s := range steps {
		c.SetWriteDeadline(time.Now().Add(5 * time.Second))
		if err := writeFrame(c, poloMsg(s.msg)); err != nil {
			c.Close()
			return nil, err
		}
		c.SetReadDeadline(time.Now().Add(10 * time.Second))
		b, err := readFrame(p.rd)
		if err != nil {
			c.Close()
			return nil, errors.New("la TV no respondió al emparejar")
		}
		fs := parsePB(b)
		if st, ok := pbGet(fs, 2); ok && st.v != poloOK {
			c.Close()
			return nil, fmt.Errorf("la TV rechazó el emparejamiento (estado %d)", st.v)
		}
		if _, ok := pbGet(fs, s.expect); !ok {
			c.Close()
			return nil, fmt.Errorf("respuesta inesperada de la TV (esperaba campo %d)", s.expect)
		}
	}
	return p, nil
}

// secretFor calcula el secreto: SHA256(mod_cliente, exp_cliente, mod_tv, exp_tv, código[2:]) y exige que su
// primer byte coincida con los dos primeros dígitos del código (comprobación de que lo tecleaste bien).
func secretFor(client, server *rsa.PublicKey, code string) ([]byte, error) {
	code = strings.ToUpper(strings.TrimSpace(code))
	if len(code) != codeLength {
		return nil, errors.New("el código tiene 6 caracteres")
	}
	raw, err := hex.DecodeString(code)
	if err != nil {
		return nil, errors.New("el código solo tiene dígitos 0-9 y letras A-F")
	}
	cm, ce := rsaBytes(client)
	sm, se := rsaBytes(server)
	h := sha256.New()
	h.Write(cm)
	h.Write(ce)
	h.Write(sm)
	h.Write(se)
	h.Write(raw[1:])
	sum := h.Sum(nil)
	if sum[0] != raw[0] {
		return nil, errors.New("código incorrecto")
	}
	return sum, nil
}

// Finish envía el secreto calculado con el código que muestra la TV.
func (p *tvPairing) Finish(code string) error {
	defer p.conn.Close()
	st := p.conn.ConnectionState()
	if len(st.PeerCertificates) == 0 {
		return errors.New("la TV no presentó certificado")
	}
	srv, ok := st.PeerCertificates[0].PublicKey.(*rsa.PublicKey)
	if !ok {
		return errors.New("certificado de la TV no soportado")
	}
	cli, err := x509.ParseCertificate(p.client.Certificate[0])
	if err != nil {
		return err
	}
	secret, err := secretFor(cli.PublicKey.(*rsa.PublicKey), srv, code)
	if err != nil {
		return err
	}
	p.conn.SetWriteDeadline(time.Now().Add(5 * time.Second))
	if err := writeFrame(p.conn, poloMsg(pbBytes(40, pbBytes(1, secret)))); err != nil {
		return err
	}
	p.conn.SetReadDeadline(time.Now().Add(10 * time.Second))
	b, err := readFrame(p.rd)
	if err != nil {
		return errors.New("la TV no confirmó el emparejamiento")
	}
	fs := parsePB(b)
	if st, ok := pbGet(fs, 2); ok && st.v != poloOK {
		return errors.New("la TV rechazó el código")
	}
	if _, ok := pbGet(fs, 41); !ok {
		return errors.New("respuesta inesperada de la TV")
	}
	return nil
}

func (p *tvPairing) Close() { p.conn.Close() }

// ---------- control ----------

// Funciones anunciadas en remote_configure.code1
const (
	tvFeatPing   = 1 << 0
	tvFeatKey    = 1 << 1
	tvFeatIME    = 1 << 2
	tvFeatPower  = 1 << 5
	tvFeatVolume = 1 << 6
	tvFeatApp    = 1 << 9
	tvWanted     = tvFeatPing | tvFeatKey | tvFeatIME | tvFeatPower | tvFeatVolume | tvFeatApp
)

// Códigos de tecla (RemoteKeyCode = KeyEvent de Android).
var tvKeys = map[string]int{
	"up": 19, "down": 20, "left": 21, "right": 22, "ok": 23, "back": 4, "home": 3, "menu": 82,
	"vol_up": 24, "vol_down": 25, "mute": 164, "power": 26, "play_pause": 85, "play": 126, "pause": 127,
	"stop": 86, "next": 87, "prev": 88, "rewind": 89, "ffwd": 90, "ch_up": 166, "ch_down": 167,
	"info": 165, "guide": 172, "settings": 176, "tv_input": 178, "search": 84, "enter": 66, "del": 67,
	"hdmi1": 243, "hdmi2": 244, "hdmi3": 245, "hdmi4": 246, "wake": 224, "sleep": 223,
	"0": 7, "1": 8, "2": 9, "3": 10, "4": 11, "5": 12, "6": 13, "7": 14, "8": 15, "9": 16,
	"red": 183, "green": 184, "yellow": 185, "blue": 186,
	"captions": 175, "audio_track": 222, "live_tv": 170, "dvr": 173, "last_channel": 229, "recents": 187,
	"assist": 219, "record": 130, "page_up": 92, "page_down": 93, "tv_power": 177, "bookmark": 174,
}

type TVState struct {
	On        bool   `json:"on"`
	Vol       int    `json:"vol"`
	VolMax    int    `json:"volMax"`
	Muted     bool   `json:"muted"`
	App       string `json:"app"`
	Model     string `json:"model"`
	Vendor    string `json:"vendor"`
	HasVolume bool   `json:"hasVol"`
}

type tvRemote struct {
	conn  *tls.Conn
	wmu   sync.Mutex
	mu    sync.Mutex
	st    TVState
	imeC  int
	imeF  int
	feat  int
	ready chan struct{}
	done  chan struct{}
	onChg func(TVState)
}

// tvConnect abre el canal de control y espera a que la TV esté lista (remote_start).
func tvConnect(host string, cert tls.Certificate, onChg func(TVState)) (*tvRemote, error) {
	c, err := tvDial(host, tvRemotePort, cert, 6*time.Second)
	if err != nil {
		return nil, err
	}
	r := &tvRemote{conn: c, ready: make(chan struct{}), done: make(chan struct{}), onChg: onChg, feat: tvWanted}
	go r.loop()
	select {
	case <-r.ready:
		return r, nil
	case <-r.done:
		return nil, errors.New("la TV cerró la conexión (¿hay que volver a emparejar?)")
	case <-time.After(10 * time.Second):
		c.Close()
		return nil, errors.New("la TV no respondió")
	}
}

func (r *tvRemote) send(m []byte) error {
	r.wmu.Lock()
	defer r.wmu.Unlock()
	r.conn.SetWriteDeadline(time.Now().Add(5 * time.Second))
	return writeFrame(r.conn, m)
}

func (r *tvRemote) State() TVState { r.mu.Lock(); defer r.mu.Unlock(); return r.st }
func (r *tvRemote) Close()         { r.conn.Close() }
func (r *tvRemote) Alive() bool {
	select {
	case <-r.done:
		return false
	default:
		return true
	}
}

func (r *tvRemote) changed() {
	if r.onChg != nil {
		r.onChg(r.State())
	}
}

func (r *tvRemote) loop() {
	defer close(r.done)
	defer r.conn.Close()
	rd := bufio.NewReader(r.conn)
	var once sync.Once
	for {
		r.conn.SetReadDeadline(time.Now().Add(20 * time.Second)) // la TV hace ping cada 5 s
		b, err := readFrame(rd)
		if err != nil {
			return
		}
		fs := parsePB(b)
		if len(fs) == 0 {
			continue
		}
		f := fs[0]
		switch f.num {
		case 1: // remote_configure: code1=1, device_info=2{model=1, vendor=2}
			in := parsePB(f.b)
			if c1, ok := pbGet(in, 1); ok {
				r.feat = int(c1.v) & tvWanted
			}
			if di, ok := pbGet(in, 2); ok {
				d := parsePB(di.b)
				r.mu.Lock()
				if m, ok := pbGet(d, 1); ok {
					r.st.Model = string(m.b)
				}
				if v, ok := pbGet(d, 2); ok {
					r.st.Vendor = string(v.b)
				}
				r.mu.Unlock()
			}
			dev := cat(pbInt(3, 1), pbStr(4, "1"), pbStr(5, "atvremote"), pbStr(6, "1.0.0"))
			r.send(pbBytes(1, cat(pbInt(1, int64(r.feat)), pbBytes(2, dev))))
		case 2: // remote_set_active
			r.send(pbBytes(2, pbInt(1, int64(r.feat))))
		case 8: // ping
			in := parsePB(f.b)
			var v int64
			if x, ok := pbGet(in, 1); ok {
				v = int64(x.v)
			}
			r.send(pbBytes(9, pbInt(1, v)))
		case 40: // remote_start{started=1}
			in := parsePB(f.b)
			r.mu.Lock()
			if s, ok := pbGet(in, 1); ok {
				r.st.On = s.v != 0
			}
			r.mu.Unlock()
			once.Do(func() { close(r.ready) })
			r.changed()
		case 50: // remote_set_volume_level{volume_max=6, volume_level=7, volume_muted=8}
			in := parsePB(f.b)
			r.mu.Lock()
			r.st.HasVolume = true
			if x, ok := pbGet(in, 6); ok {
				r.st.VolMax = int(x.v)
			}
			if x, ok := pbGet(in, 7); ok {
				r.st.Vol = int(x.v)
			}
			if x, ok := pbGet(in, 8); ok {
				r.st.Muted = x.v != 0
			}
			r.mu.Unlock()
			r.changed()
		case 20: // remote_ime_key_inject{app_info=1{counter=1, app_package=12}, text_field_status=2{counter_field=1}}
			in := parsePB(f.b)
			r.mu.Lock()
			if ai, ok := pbGet(in, 1); ok {
				a := parsePB(ai.b)
				if p, ok := pbGet(a, 12); ok {
					r.st.App = string(p.b)
				}
				if c, ok := pbGet(a, 1); ok {
					r.imeC = int(c.v)
				}
			}
			if tf, ok := pbGet(in, 2); ok {
				if c, ok := pbGet(parsePB(tf.b), 1); ok {
					r.imeF = int(c.v)
				}
			}
			r.mu.Unlock()
			r.changed()
		case 22: // remote_ime_show_request{text_field_status=2{counter_field=1}}
			if tf, ok := pbGet(parsePB(f.b), 2); ok {
				if c, ok := pbGet(parsePB(tf.b), 1); ok {
					r.mu.Lock()
					r.imeF = int(c.v)
					r.mu.Unlock()
				}
			}
		}
	}
}

// Key envía una pulsa­ción. direction: 3 = corta (SHORT).
func (r *tvRemote) Key(name string) error { return r.KeyDir(name, 3) }

// KeyDir: dir 3 = pulsación corta, 1 = empieza pulsación larga, 2 = termina.
func (r *tvRemote) KeyDir(name string, dir int) error {
	code, ok := tvKeys[strings.ToLower(name)]
	if !ok {
		return fmt.Errorf("tecla desconocida: %s", name)
	}
	return r.send(pbBytes(10, cat(pbInt(1, int64(code)), pbInt(2, int64(dir)))))
}

// Text escribe texto en el campo activo de la TV.
func (r *tvRemote) Text(s string) error {
	if s == "" {
		return errors.New("texto vacío")
	}
	n := int64(len([]rune(s)))
	r.mu.Lock()
	c, f := r.imeC, r.imeF
	r.mu.Unlock()
	obj := cat(pbInt(1, n), pbInt(2, n), pbStr(3, s))
	edit := cat(pbInt(1, 1), pbBytes(2, obj))
	return r.send(pbBytes(21, cat(pbInt(1, int64(c)), pbInt(2, int64(f)), pbBytes(3, edit))))
}

// Launch abre una app o enlace (p. ej. «https://www.youtube.com», «market://launch?id=com.netflix.ninja»).
func (r *tvRemote) Launch(link string) error {
	return r.send(pbBytes(90, pbStr(1, link)))
}
