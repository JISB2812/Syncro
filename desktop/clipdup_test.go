package main

import (
	"testing"
	"time"
)

func TestClipDupBreaksLoops(t *testing.T) {
	m := Msg{"t": "clip", "text": "hola", "cid": "abc123"}
	k, w := clipKey(m, "t", "hola")
	if clipDup(k, w) {
		t.Fatal("el primer mensaje no es duplicado")
	}
	for i := 0; i < 5; i++ { // rebotes del mismo mensaje por otros equipos
		if k2, w2 := clipKey(m, "t", "hola"); !clipDup(k2, w2) {
			t.Fatal("el rebote debe descartarse")
		}
	}
	old := Msg{"t": "clip", "text": "otro"} // versión antigua sin cid: se compara el contenido
	ko, wo := clipKey(old, "t", "otro")
	if clipDup(ko, wo) || !clipDup(ko, wo) {
		t.Fatal("sin cid debe deduplicar por contenido")
	}
	if wo > 10*time.Second {
		t.Fatal("ventana de contenido demasiado larga")
	}
}
