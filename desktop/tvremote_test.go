package main

import (
	"bufio"
	"crypto/rsa"
	"crypto/sha256"
	"crypto/tls"
	"crypto/x509"
	"encoding/hex"
	"net"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// fakeTV imita una TV Android: servidor de emparejamiento y de control con los mismos mensajes
// y números de campo que la TV real (verificados contra remotemessage.proto / polo.proto).
type fakeTV struct {
	cert     tls.Certificate
	pairL    net.Listener
	remoteL  net.Listener
	code     string
	keys     chan int
	texts    chan string
	links    chan string
	paired   chan bool
	clientPK *rsa.PublicKey
}

func newFakeTV(t *testing.T) *fakeTV {
	c, err := tvLoadOrCreateCert(filepath.Join(t.TempDir(), "c.pem"), filepath.Join(t.TempDir(), "k.pem"))
	if err != nil {
		t.Fatal(err)
	}
	f := &fakeTV{cert: c, keys: make(chan int, 8), texts: make(chan string, 8), links: make(chan string, 8), paired: make(chan bool, 1)}
	cfg := &tls.Config{Certificates: []tls.Certificate{c}, ClientAuth: tls.RequestClientCert, MinVersion: tls.VersionTLS12}
	f.pairL, _ = tls.Listen("tcp", "127.0.0.1:0", cfg)
	f.remoteL, _ = tls.Listen("tcp", "127.0.0.1:0", cfg)
	tvPairPort = f.pairL.Addr().(*net.TCPAddr).Port
	tvRemotePort = f.remoteL.Addr().(*net.TCPAddr).Port
	go f.servePair()
	go f.serveRemote()
	t.Cleanup(func() { f.pairL.Close(); f.remoteL.Close(); tvPairPort, tvRemotePort = 6467, 6466 })
	return f
}

func (f *fakeTV) servePair() {
	for {
		c, err := f.pairL.Accept()
		if err != nil {
			return
		}
		go func(c net.Conn) {
			defer c.Close()
			tc := c.(*tls.Conn)
			if tc.Handshake() != nil {
				return
			}
			rd := bufio.NewReader(c)
			for {
				b, err := readFrame(rd)
				if err != nil {
					return
				}
				fs := parsePB(b)
				switch {
				case has(fs, 10):
					writeFrame(c, poloMsg(pbBytes(11, pbStr(1, "TCL"))))
				case has(fs, 20):
					writeFrame(c, poloMsg(pbBytes(20, pbInt(3, 2))))
				case has(fs, 30):
					writeFrame(c, poloMsg(pbBytes(31, nil)))
				case has(fs, 40):
					sec, _ := pbGet(fs, 40)
					got, _ := pbGet(parsePB(sec.b), 1)
					st := tc.ConnectionState()
					cli := st.PeerCertificates[0].PublicKey.(*rsa.PublicKey)
					srv := f.cert.Leaf
					if srv == nil {
						srv, _ = x509.ParseCertificate(f.cert.Certificate[0])
					}
					want := hashFor(cli, srv.PublicKey.(*rsa.PublicKey), f.code)
					if string(got.b) == string(want) {
						writeFrame(c, poloMsg(pbBytes(41, pbBytes(1, want))))
						f.paired <- true
					} else {
						writeFrame(c, cat(pbInt(1, polo), pbInt(2, 402)))
					}
				}
			}
		}(c)
	}
}

func has(fs []pbField, n int) bool { _, ok := pbGet(fs, n); return ok }

func hashFor(cli, srv *rsa.PublicKey, code string) []byte {
	raw, _ := hex.DecodeString(code)
	cm, ce := rsaBytes(cli)
	sm, se := rsaBytes(srv)
	h := sha256.New()
	h.Write(cm)
	h.Write(ce)
	h.Write(sm)
	h.Write(se)
	h.Write(raw[1:])
	return h.Sum(nil)
}

// pickCode elige un código válido para (cliente, TV): el primer byte debe ser el del hash.
func (f *fakeTV) pickCode(cli *rsa.PublicKey) {
	srv, _ := x509.ParseCertificate(f.cert.Certificate[0])
	tail := "BEEF"
	raw, _ := hex.DecodeString("00" + tail)
	cm, ce := rsaBytes(cli)
	sm, se := rsaBytes(srv.PublicKey.(*rsa.PublicKey))
	h := sha256.New()
	h.Write(cm)
	h.Write(ce)
	h.Write(sm)
	h.Write(se)
	h.Write(raw[1:])
	f.code = strings.ToUpper(hex.EncodeToString(h.Sum(nil)[:1])) + tail
}

func (f *fakeTV) serveRemote() {
	for {
		c, err := f.remoteL.Accept()
		if err != nil {
			return
		}
		go func(c net.Conn) {
			defer c.Close()
			rd := bufio.NewReader(c)
			dev := cat(pbStr(1, "TCL-55"), pbStr(2, "TCL"), pbStr(6, "9.9"))
			writeFrame(c, pbBytes(1, cat(pbInt(1, 615), pbBytes(2, dev)))) // remote_configure
			for {
				b, err := readFrame(rd)
				if err != nil {
					return
				}
				fs := parsePB(b)
				switch {
				case has(fs, 1): // configure del cliente → set_active, start, volumen, app actual, ping
					writeFrame(c, pbBytes(2, pbInt(1, 615)))
					writeFrame(c, pbBytes(40, pbInt(1, 1)))
					writeFrame(c, pbBytes(50, cat(pbInt(6, 100), pbInt(7, 30), pbInt(8, 0))))
					writeFrame(c, pbBytes(20, pbBytes(1, cat(pbInt(1, 7), pbStr(12, "com.netflix.ninja"))))) // ime_key_inject
					writeFrame(c, pbBytes(8, pbInt(1, 42)))
				case has(fs, 10):
					k, _ := pbGet(fs, 10)
					in := parsePB(k.b)
					code, _ := pbGet(in, 1)
					dir, _ := pbGet(in, 2)
					if dir.v == 3 {
						f.keys <- int(code.v)
					}
				case has(fs, 21):
					be, _ := pbGet(fs, 21)
					edit, _ := pbGet(parsePB(be.b), 3)
					obj, _ := pbGet(parsePB(edit.b), 2)
					val, _ := pbGet(parsePB(obj.b), 3)
					f.texts <- string(val.b)
				case has(fs, 90):
					l, _ := pbGet(fs, 90)
					v, _ := pbGet(parsePB(l.b), 1)
					f.links <- string(v.b)
				}
			}
		}(c)
	}
}

func TestTVPairAndControl(t *testing.T) {
	f := newFakeTV(t)
	dir := t.TempDir()
	cert, err := tvLoadOrCreateCert(filepath.Join(dir, "c.pem"), filepath.Join(dir, "k.pem"))
	if err != nil {
		t.Fatal(err)
	}
	cx, _ := x509.ParseCertificate(cert.Certificate[0])
	f.pickCode(cx.PublicKey.(*rsa.PublicKey))

	// código mal tecleado: lo detecta el cliente sin molestar a la TV
	p, err := tvPairStart("127.0.0.1", cert)
	if err != nil {
		t.Fatal(err)
	}
	if err := p.Finish("000000"); err == nil || !strings.Contains(err.Error(), "incorrecto") {
		t.Fatalf("debía rechazar el código: %v", err)
	}
	// código correcto
	p, err = tvPairStart("127.0.0.1", cert)
	if err != nil {
		t.Fatal(err)
	}
	if err := p.Finish(strings.ToLower(f.code)); err != nil {
		t.Fatal(err)
	}
	select {
	case <-f.paired:
	case <-time.After(2 * time.Second):
		t.Fatal("la TV no vio el secreto")
	}

	// control
	r, err := tvConnect("127.0.0.1", cert, nil)
	if err != nil {
		t.Fatal(err)
	}
	defer r.Close()
	time.Sleep(200 * time.Millisecond)
	st := r.State()
	if !st.On || st.Vol != 30 || st.VolMax != 100 || st.Muted || st.Model != "TCL-55" || st.Vendor != "TCL" || st.App != "com.netflix.ninja" {
		t.Fatalf("estado: %+v", st)
	}
	if err := r.Key("vol_up"); err != nil {
		t.Fatal(err)
	}
	if k := <-f.keys; k != 24 {
		t.Fatalf("tecla %d", k)
	}
	r.Key("power")
	if k := <-f.keys; k != 26 {
		t.Fatalf("tecla %d", k)
	}
	if r.Key("nada") == nil {
		t.Fatal("tecla inválida debe fallar")
	}
	r.Text("hola ñ")
	if s := <-f.texts; s != "hola ñ" {
		t.Fatalf("texto %q", s)
	}
	r.Launch("https://www.youtube.com")
	if s := <-f.links; s != "https://www.youtube.com" {
		t.Fatalf("enlace %q", s)
	}
}

func TestSecretFor(t *testing.T) {
	if _, err := secretFor(nil, nil, "12"); err == nil {
		t.Fatal("longitud")
	}
	if _, err := secretFor(nil, nil, "ZZZZZZ"); err == nil {
		t.Fatal("hex")
	}
}
