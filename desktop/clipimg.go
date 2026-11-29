package main

import (
	"bytes"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"image"
	"image/color"
	"image/jpeg"
	"image/png"
	"time"

	"golang.org/x/image/draw"
)

const maxClipImage = 5 << 20

func hashHex(b []byte) string {
	h := sha256.Sum256(b)
	return hex.EncodeToString(h[:8])
}

// Miniatura JPEG (máx. 240 px) para el historial.
func thumbB64(data []byte) (string, int, int) {
	img, _, err := image.Decode(bytes.NewReader(data))
	if err != nil {
		return "", 0, 0
	}
	b := img.Bounds()
	w, h := b.Dx(), b.Dy()
	tw, th := w, h
	if w > 240 || h > 240 {
		if w >= h {
			tw, th = 240, h*240/w
		} else {
			tw, th = w*240/h, 240
		}
	}
	dst := image.NewRGBA(image.Rect(0, 0, max(tw, 1), max(th, 1)))
	draw.ApproxBiLinear.Scale(dst, dst.Bounds(), img, b, draw.Src, nil)
	var buf bytes.Buffer
	jpeg.Encode(&buf, dst, &jpeg.Options{Quality: 70})
	return base64.StdEncoding.EncodeToString(buf.Bytes()), w, h
}

func (e *Engine) imageHist(data []byte, from string) {
	th, w, h := thumbB64(data)
	e.addHist(&e.clipHist, Msg{"img": true, "thumb": th, "w": w, "h": h, "from": from, "ts": time.Now().Unix(), "text": ""}, 40)
}

func (e *Engine) onClipImage(s *Session, m Msg) {
	data, err := base64.StdEncoding.DecodeString(m.S("data"))
	if err != nil || len(data) == 0 || len(data) > maxClipImage {
		return
	}
	if k, w := clipKey(m, "i", string(data)); clipDup(k, w) {
		return
	}
	clipDup("i:"+hashHex(data), 20*time.Second)
	if m.S("cid") == "" {
		m["cid"] = newCid()
	}
	e.mu.Lock()
	e.lastImg = hashHex(data)
	on := e.set.ClipSync
	e.mu.Unlock()
	if on {
		clipboardSetImage(data)
	}
	e.imageHist(data, s.Peer.Name)
	e.broadcast(m, s.Peer.ID)
}

// Imagen copiada en este PC → enviar a todos.
func (e *Engine) OnLocalClipImage(png []byte) {
	if len(png) == 0 || len(png) > maxClipImage {
		return
	}
	h := hashHex(png)
	e.mu.Lock()
	if !e.set.ClipSync || h == e.lastImg {
		e.mu.Unlock()
		return
	}
	e.lastImg = h
	e.mu.Unlock()
	if clipDup("i:"+h, 20*time.Second) {
		return
	}
	cid := newCid()
	clipDup("c:"+cid, 10*time.Minute)
	e.imageHist(png, e.set.Name)
	e.broadcast(Msg{"t": "clip_img", "mime": "image/png", "data": base64.StdEncoding.EncodeToString(png), "cid": cid}, "")
}

func le32(b []byte) uint32 {
	return uint32(b[0]) | uint32(b[1])<<8 | uint32(b[2])<<16 | uint32(b[3])<<24
}

func dibToPNG(raw []byte) []byte {
	if len(raw) < 40 {
		return nil
	}
	hs := int(le32(raw[0:]))
	w := int(int32(le32(raw[4:])))
	hh := int(int32(le32(raw[8:])))
	bpp := int(uint16(raw[14]) | uint16(raw[15])<<8)
	comp := le32(raw[16:])
	if w <= 0 || hh == 0 || (bpp != 24 && bpp != 32) || w > 16000 {
		return nil
	}
	off := hs
	if comp == 3 && hs == 40 {
		off += 12
	}
	topDown := hh < 0
	if topDown {
		hh = -hh
	}
	stride := (w*bpp/8 + 3) &^ 3
	if off+stride*hh > len(raw) {
		return nil
	}
	img := image.NewNRGBA(image.Rect(0, 0, w, hh))
	hasAlpha := false
	if bpp == 32 {
		for i := off + 3; i < off+stride*hh; i += 4 {
			if raw[i] != 0 {
				hasAlpha = true
				break
			}
		}
	}
	for y := 0; y < hh; y++ {
		row := raw[off+stride*y:]
		dy := hh - 1 - y
		if topDown {
			dy = y
		}
		for x := 0; x < w; x++ {
			i := x * bpp / 8
			a := byte(255)
			if bpp == 32 && hasAlpha {
				a = row[i+3]
			}
			img.SetNRGBA(x, dy, color.NRGBA{row[i+2], row[i+1], row[i], a})
		}
	}
	var buf bytes.Buffer
	png.Encode(&buf, img)
	return buf.Bytes()
}
