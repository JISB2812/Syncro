package main

// Periféricos compartidos: el ratón/teclado del PC pasan al equipo Android al
// cruzar el borde configurado. Volver: cruzar el borde opuesto en Android o Ctrl+Alt+Q.
func (e *Engine) StartKVM(peerID string) {
	e.mu.Lock()
	e.set.KvmPeer = peerID
	edge := e.set.KvmEdge
	e.mu.Unlock()
	e.saveSettings()
	kvmArm(edge, func(m Msg) {
		s := e.session(peerID)
		if s == nil {
			kvmStop()
			return
		}
		s.C.Send(m)
	}, func() { e.ui.Push() })
}
