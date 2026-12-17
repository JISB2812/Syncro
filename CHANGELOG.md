# Changelog — Syncro

Formato: `vX.Y.Z` · es/en. Fuente: commits + `claude/syncro-plan-mejoras-v4.md`.

## v2.30.0

**es** — Lote de mejoras de bajo riesgo y esfuerzo chico del plan de 360 mejoras (12 áreas): texto corregido
del interruptor "acciones sensibles" (ahora dice que bloquea, no que confirma), aviso honesto sobre el
procesado Camera2 vs. la app nativa del fabricante en la pantalla de Foto, pluralización correcta de
"archivo/archivos" en Sincronización/widgets/compartir, poda automática de `photos.json` en el PC cuando
una foto se borra fuera de la app, y documentación del rol real (ofuscación, no integridad) del cifrado
AES del actualizador. Ver `claude/syncro-plan-mejoras-v4.md` para el detalle completo de qué quedó hecho,
qué ya estaba cubierto y qué se difiere por depender de infraestructura aún no construida (CI/CD, relay,
telemetría).

**en** — Batch of low-priority, low-effort improvements from the 360-item plan (12 areas): corrected copy
on the "sensitive actions" toggle (now says it blocks, not that it confirms), an honest note about
Camera2 processing vs. the manufacturer's native camera app on the Photo screen, correct singular/plural
for "file/files" in Sync/widgets/share, automatic pruning of the PC's `photos.json` when a photo is
deleted outside the app, and documentation of the updater's AES encryption's real role (obfuscation, not
integrity). See `claude/syncro-plan-mejoras-v4.md` for the full accounting of what shipped, what was
already covered, and what's deferred pending infrastructure not yet built (CI/CD, relay, telemetry).

## v2.29.0
Fotos más nítidas (espera de AE/AF completa en todas las calidades) y videos hasta 3 min con la mejor
resolución que soporte cada cámara. / Sharper photos (full AE/AF wait at every quality level) and videos
up to 3 min at the best resolution each camera supports.

## v2.28.0
Tema "Synth", fondos mesh/grano, botones primarios con degradado. / "Synth" theme, mesh/grain backgrounds,
gradient primary buttons.

## v2.27.0
Registro de fallos (crash log), variantes de ícono, acento por widget, cursor KVM personalizable, háptico
opcional en control remoto. / Crash logging, icon variants, per-widget accent color, customizable KVM
cursor, optional haptics on remote control.
