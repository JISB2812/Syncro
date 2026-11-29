package main

import (
	"bufio"
	"crypto/tls"
	"encoding/binary"
	"encoding/json"
	"errors"
	"io"
	"net"
	"sync"
	"time"
)

// Framing: [uint32 BE longitud][uint8 tipo][payload]
const (
	FrameJSON   = 1
	FrameChunk  = 2 // [uint32 xid][datos]
	FrameScreen = 3 // JPEG
	FrameVideo  = 4 // [u8 clave][H.264 Annex B]
	FrameCam    = 5 // JPEG de la cámara del teléfono
	MaxFrame    = 8 << 20
	Port        = 47800
	ProtoVer    = 1
)

type Msg map[string]any

func (m Msg) S(k string) string {
	if v, ok := m[k].(string); ok {
		return v
	}
	return ""
}
func (m Msg) F(k string) float64 {
	if v, ok := m[k].(float64); ok {
		return v
	}
	return 0
}
func (m Msg) I(k string) int64 { return int64(m.F(k)) }
func (m Msg) B(k string) bool {
	if v, ok := m[k].(bool); ok {
		return v
	}
	return false
}

type Conn struct {
	raw      *tls.Conn
	r        *bufio.Reader
	wmu      sync.Mutex
	PeerFP   string
	Outgoing bool
	closed   chan struct{}
	once     sync.Once
}

func newConn(c *tls.Conn, outgoing bool) (*Conn, error) {
	c.SetDeadline(time.Now().Add(10 * time.Second))
	if err := c.Handshake(); err != nil {
		c.Close()
		return nil, err
	}
	c.SetDeadline(time.Time{})
	st := c.ConnectionState()
	if len(st.PeerCertificates) == 0 {
		c.Close()
		return nil, errors.New("sin certificado del par")
	}
	return &Conn{raw: c, r: bufio.NewReaderSize(c, 64<<10), PeerFP: fingerprint(st.PeerCertificates[0].Raw), Outgoing: outgoing, closed: make(chan struct{})}, nil
}

func (c *Conn) RemoteIP() string {
	if a, ok := c.raw.RemoteAddr().(*net.TCPAddr); ok {
		return a.IP.String()
	}
	return ""
}

func (c *Conn) writeFrame(typ byte, parts ...[]byte) error {
	n := 1
	for _, p := range parts {
		n += len(p)
	}
	hdr := make([]byte, 5)
	binary.BigEndian.PutUint32(hdr, uint32(n))
	hdr[4] = typ
	c.wmu.Lock()
	defer c.wmu.Unlock()
	c.raw.SetWriteDeadline(time.Now().Add(30 * time.Second))
	if _, err := c.raw.Write(hdr); err != nil {
		c.Close()
		return err
	}
	for _, p := range parts {
		if _, err := c.raw.Write(p); err != nil {
			c.Close()
			return err
		}
	}
	return nil
}

func (c *Conn) Send(m Msg) error {
	if c == nil || c.raw == nil {
		return nil // sesión local (rutinas): no hay a quién responder
	}
	b, _ := json.Marshal(m)
	return c.writeFrame(FrameJSON, b)
}

func (c *Conn) SendChunk(xid uint32, data []byte) error {
	h := make([]byte, 4)
	binary.BigEndian.PutUint32(h, xid)
	return c.writeFrame(FrameChunk, h, data)
}

func (c *Conn) SendScreen(jpeg []byte) error { return c.writeFrame(FrameScreen, jpeg) }

// SendVideo envía un fragmento de vídeo H.264 (primer byte: 1 = fotograma clave).
func (c *Conn) SendVideo(key bool, nal []byte) error {
	k := []byte{0}
	if key {
		k[0] = 1
	}
	return c.writeFrame(FrameVideo, k, nal)
}

func (c *Conn) ReadFrame() (byte, []byte, error) {
	hdr := make([]byte, 5)
	if _, err := io.ReadFull(c.r, hdr); err != nil {
		return 0, nil, err
	}
	n := binary.BigEndian.Uint32(hdr)
	if n < 1 || n > MaxFrame {
		return 0, nil, errors.New("frame inválido")
	}
	buf := make([]byte, n-1)
	if _, err := io.ReadFull(c.r, buf); err != nil {
		return 0, nil, err
	}
	return hdr[4], buf, nil
}

func (c *Conn) Close() {
	c.once.Do(func() {
		close(c.closed)
		c.raw.Close()
	})
}

func (c *Conn) Done() <-chan struct{} { return c.closed }
