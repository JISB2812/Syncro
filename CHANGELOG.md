# Changelog — Syncro

Formato: `vX.Y.Z` · es/en. Fuente: commits + `claude/syncro-plan-mejoras-v4.md`.

## v2.33.1

**es** — Solo firma, sin cambios de código: el APK v2.33.0 salía firmado solo con v2 (AGP desactiva v1 con
minSdk 30), y MIUI/HyperOS rechazaba la instalación desde el explorador con "No se instaló la app". Ahora el
release se re-firma con v1+v2+v3 (mismo certificado `ffce48...08`) vía `android/firmar-release.sh`, así
instala sin problemas. Instala encima de v2.31.0+ sin perder datos.

**en** — Signing only, no code changes: the v2.33.0 APK shipped with v2-only signing (AGP disables v1 at
minSdk 30), and MIUI/HyperOS rejected the file-manager install with "App not installed". The release is now
re-signed v1+v2+v3 (same cert `ffce48...08`) via `android/firmar-release.sh`. Installs over v2.31.0+ without
data loss.

## v2.33.0

**es** — Estabilización de código, sin cambios de funciones: 0 warnings de compilación en Android (se
migraron todos los iconos deprecados a sus variantes AutoMirrored, se agregó la anotación opt-in que
faltaba y se limpió una condición redundante en el portapapeles). Crítico #3 de la auditoría externa
(permisos): se quitó `READ_CALL_LOG`, que estaba declarado en el manifiesto pero ningún código lo usaba;
el resto de permisos se verificaron como realmente usados por sus funciones. Go sigue compilando/vetando/
testeando limpio.

**en** — Code stabilization, no feature changes: 0 Android compile warnings (all deprecated icons migrated
to their AutoMirrored variants, missing opt-in annotation added, redundant clipboard condition cleaned up).
External-audit Critical #3 (permissions): removed `READ_CALL_LOG`, which was declared in the manifest but
used nowhere in code; the remaining permissions were verified as genuinely used by their features. Go still
builds/vets/tests clean.

## v2.32.0

**es** — Estabilización: escrituras atómicas de todos los archivos de estado (vínculos, ajustes, TVs,
sincronización, lista de recibidos) en Android y Windows. Si el proceso se muere a mitad de un guardado —algo
real acá, porque el ahorro de batería del fabricante mata Syncro sin aviso— el archivo queda intacto en vez de
corromperse: la diferencia entre "perdí un cambio" y "perdí todos mis vínculos". Nota: esta versión está
firmada con la misma clave que v2.31.0.

**en** — Stabilization: atomic writes for every state file (pairings, settings, TVs, folder sync, received
list) on both Android and Windows. If the process is killed mid-save — real here, since the manufacturer's
battery saver kills Syncro without warning — the file stays intact instead of corrupting: the difference
between "lost one change" and "lost all my pairings". Note: signed with the same key as v2.31.0.

## v2.31.0

**es** — 2 de los 4 críticos de la auditoría externa, resueltos: error de disco ignorado al recibir
archivos (ahora corta de inmediato en vez de seguir hasta fallar el hash final), y borrado remoto ya no
es permanente (papelera local de 7 días con restaurar/vaciar desde Ajustes). Más mejoras P3 del plan de
360: toggle "Reducir movimiento" y háptico diferenciado por tipo de evento (clic/tecla/arrastre/mantener
presionado ya no vibran todos igual).

**en** — 2 of the 4 external-audit criticals, fixed: disk write errors were silently ignored while
receiving files (now cuts immediately instead of failing only at the final hash check), and remote
deletion is no longer permanent (local 7-day trash with restore/empty in Settings). More P3 plan items:
a "Reduce motion" toggle and per-event-type haptic patterns (click/key/drag/long-press no longer all
vibrate the same way).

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
