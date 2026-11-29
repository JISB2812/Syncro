# Publicar una actualización

> **La carpeta `keys/` es privada.** Con esas claves se cifran y firman las actualizaciones. No la subas a ningún sitio.

1. Sube `versionCode` y `versionName` en `android/app/build.gradle.kts`. Sube `AppVersion` y `AppCode` en `desktop/update.go`. El `code` siempre debe aumentar.
2. Compila:
   - `cd android && gradle :app:assembleRelease`
   - `cd desktop && GOOS=windows GOARCH=amd64 CGO_ENABLED=0 go build -trimpath -ldflags "-H windowsgui -s -w" -o Syncro.exe .`
3. Empaqueta (cifra y firma): `cd desktop && go run ./cmd/release -keys ../keys -apk ../android/app/build/outputs/apk/release/app-release.apk -exe Syncro.exe -v X.Y.Z -code N -notes "Novedades" -out dist`
4. En GitHub (`JISB2812/sx-dist`), crea una *Release* nueva y adjunta `dist/m.bin`, `dist/a.bin` y `dist/w.bin`. No subas el código.
5. Las apps la detectan en menos de 6 horas, o al instante con *Buscar actualizaciones*.

## Actualizar teléfonos sin internet (vía PC)
Coloca junto a `Syncro.exe` el archivo `Syncro.apk` y un `Syncro.apk.json` con `{"v":"X.Y.Z","code":N}`. El PC avisará a los teléfonos y tablets, y estos la instalan desde Ajustes → Actualizaciones.
