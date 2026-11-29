package main

import (
	"fmt"
	"os"
	"path/filepath"
	"time"
)

// selfTest: pruebas de funciones (no solo de conexión) para «Probar todo» en Diagnóstico.
// Pensado para ejecutarlo en el PC real y enviar el informe: así se corrige con datos y no a ciegas.
func (e *Engine) selfTest() []diagItem {
	out := []diagItem{}
	add := func(k string, ok bool, msg string) { out = append(out, diagItem{k, ok, msg, ""}) }
	if v, m, ok := readMasterVolume(); ok {
		add("Volumen del PC (estado en vivo)", true, fmt.Sprintf("Se lee bien: %d %%%s.", v, map[bool]string{true: ", silenciado", false: ""}[m]))
	} else {
		add("Volumen del PC (estado en vivo)", false, "No se pudo leer el volumen (Core Audio). Los teléfonos no verán el volumen del PC.")
	}
	if b := brightnessLevel(true); b >= 0 {
		add("Brillo de pantalla", true, fmt.Sprintf("Se lee bien: %d %%.", b))
	} else {
		add("Brillo de pantalla", true, "No disponible (normal en PC de escritorio con monitor externo).")
	}
	e.mu.Lock()
	dl := e.set.Downloads
	nph := len(e.photos)
	e.mu.Unlock()
	if dl == "" {
		dl = defaultDownloads()
	}
	probe := filepath.Join(dl, ".syncro-prueba")
	if err := os.MkdirAll(dl, 0755); err == nil && os.WriteFile(probe, []byte("ok"), 0644) == nil {
		os.Remove(probe)
		add("Carpeta de descargas", true, dl+" admite escritura.")
	} else {
		add("Carpeta de descargas", false, "No se puede escribir en "+dl+": los archivos recibidos fallarán. Cámbiala en Ajustes.")
	}
	add("Fotos recibidas", true, fmt.Sprintf("%d en la lista.", nph))
	if a := localApk(); a != nil {
		add("App de Android incluida", true, "Syncro "+a.V+" lista para actualizar teléfonos sin internet.")
	} else {
		add("App de Android incluida", false, "Falta Syncro.apk / Syncro.apk.json junto a Syncro.exe: no se podrán actualizar los teléfonos desde el PC.")
	}
	sy := e.SyncStatus()
	if sy.S("dir") != "" {
		add("Carpeta sincronizada", sy.S("err") == "", fmt.Sprintf("%s · %d archivos%s", sy.S("dir"), sy.I("files"), map[bool]string{true: " · " + sy.S("err"), false: ""}[sy.S("err") != ""]))
	}
	for _, t := range e.TVList() {
		if !t.B("paired") {
			add("TV "+t.S("name"), false, "Añadida pero sin emparejar.")
			continue
		}
		t0 := time.Now()
		if _, err := e.tvEnsure(t.S("id")); err != nil {
			add("TV "+t.S("name"), false, err.Error())
		} else {
			mac := t.S("mac")
			if mac == "" {
				mac = "sin MAC (no se podrá encender por red)"
			}
			add("TV "+t.S("name"), true, fmt.Sprintf("Responde en %d ms · %s.", time.Since(t0).Milliseconds(), mac))
		}
	}
	return out
}
