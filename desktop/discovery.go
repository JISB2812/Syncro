package main

import (
	"context"
	"strings"
	"time"

	"github.com/grandcat/zeroconf"
)

const mdnsService = "_syncro._tcp"

func (e *Engine) Discovery() {
	go func() {
		var srv *zeroconf.Server
		var since time.Time
		for {
			vis := e.visibleOnLAN()
			if srv != nil && (!vis || time.Since(since) > 10*time.Minute) {
				srv.Shutdown() // se deja de anunciar (o se re-registra por cambios de red)
				srv = nil
			}
			if srv == nil && vis {
				if s, err := zeroconf.Register("syncro-"+e.id.ID, mdnsService, "local.", Port,
					[]string{"id=" + e.id.ID, "n=" + e.set.Name, "pl=windows"}, nil); err == nil {
					srv, since = s, time.Now()
				}
			}
			time.Sleep(3 * time.Second)
		}
	}()
	go func() {
		for {
			if !e.visibleOnLAN() {
				time.Sleep(3 * time.Second)
				continue
			}
			res, err := zeroconf.NewResolver(nil)
			if err != nil {
				time.Sleep(20 * time.Second)
				continue
			}
			ch := make(chan *zeroconf.ServiceEntry, 16)
			ctx, cancel := context.WithTimeout(context.Background(), 12*time.Second)
			go func() {
				for se := range ch {
					e.onDiscovered(se)
				}
			}()
			res.Browse(ctx, mdnsService, "local.", ch)
			<-ctx.Done()
			cancel()
			time.Sleep(8 * time.Second)
		}
	}()
}

func (e *Engine) onDiscovered(se *zeroconf.ServiceEntry) {
	txt := map[string]string{}
	for _, t := range se.Text {
		if i := strings.IndexByte(t, '='); i > 0 {
			txt[t[:i]] = t[i+1:]
		}
	}
	id := txt["id"]
	if id == "" || id == e.id.ID || len(se.AddrIPv4) == 0 {
		return
	}
	e.mu.Lock()
	e.disc[id] = &Discovered{ID: id, Name: txt["n"], Plat: txt["pl"], Addr: se.AddrIPv4[0].String(), Seen: time.Now().Unix()}
	_, paired := e.peers[id]
	e.mu.Unlock()
	if !paired {
		e.ui.Push()
	}
}
