# Syncro: instalación y uso

## 1. Windows (Syncro.exe)
1. Copia `Syncro.exe` a una carpeta fija, por ejemplo `C:\Programas\Syncro\`, y ábrelo.
2. **SmartScreen** ("Windows protegió su PC"): pulsa *Más información* → *Ejecutar de todas formas*. El aviso sale porque la app no tiene firma comercial.
3. **Firewall**: cuando Windows pregunte, marca **Redes privadas y públicas**. Tailscale suele aparecer como red pública.
4. Syncro queda en la **bandeja del sistema** (junto al reloj) y arranca con Windows. Al iniciarse crea:
   - un acceso en el menú Inicio;
   - la opción *Enviar a → Syncro* en el clic derecho del Explorador.
5. Los archivos recibidos se guardan en `Descargas\Syncro`.

## 2. Android (Syncro.apk)
1. Copia el APK al teléfono o tablet, ábrelo y permite *Instalar apps desconocidas*. Requiere Android 11 o superior.
2. Abre Syncro → **Ajustes → Configuración inicial** y activa:
   - Notificaciones.
   - Sin restricción de batería.
   - **Accesibilidad de Syncro**: control remoto, teclado y ratón del PC, y portapapeles automático.
   - **Acceso a notificaciones**: para ver las del teléfono en el PC.
   - Si Android muestra "Ajuste restringido": *Info de la app → ⋮ → Permitir ajustes restringidos* y repite el paso.

## 3. Vincular
- **PC ↔ teléfono:** en el PC abre Syncro → **Vincular → Mostrar código**. En el teléfono: **Vincular → Escanear**.
- **Teléfono ↔ tablet:** en uno toca **Mostrar mi código** y en el otro, **Escanear**.
- **Sin QR:** en *Detectados en la red* toca **Vincular** y confirma el mismo código de 6 dígitos en ambos equipos.

## 4. Tailscale siempre activo (fuera de casa)
- **Android:**
  - Ajustes → Red → VPN → engranaje de Tailscale → **VPN siempre activa**.
  - Info de Tailscale → Batería → **Sin restricciones**.
- **Windows:** Tailscale → Preferences → **Run unattended** y **Launch at login**.
- Syncro usa la Wi‑Fi local cuando puede y, si no, la IP 100.x de Tailscale. Se reconecta solo cada pocos segundos.

## 5. Funciones
| Función | Cómo |
|---|---|
| Control remoto | PC → *Control remoto* (ver y controlar Android). Android → *Equipos → Controlar* (ver y controlar el PC; modos Táctil y Trackpad). |
| Archivos | Arrastra archivos o carpetas a la ventana del PC. En Android: *Archivos*, o *Compartir → Syncro* desde cualquier app. |
| Portapapeles | Automático en ambos sentidos. Respaldo en Android: botón de la notificación, acceso rápido "Enviar portapapeles" o widget. |
| Panel de equipos | Batería, almacenamiento, red, Tailscale y notificaciones de todos tus equipos. |
| Continuidad | *Compartir → Syncro → Continuar allí*. YouTube y Vimeo se abren en el minuto indicado; los documentos se envían y se abren solos. |
| Teclado y ratón compartidos | PC → *Teclado y ratón* → Activar. Lleva el cursor al borde elegido. Para volver, cruza el borde opuesto o pulsa **Ctrl+Alt+Q**. |
| Temas y widgets | *Personalizar*: 4 temas (Aurora, Grafito, Terminal, Arena), colores, esquinas, tipografía, fondo y widgets reordenables. Widget de inicio de Android incluido. |

## Novedades 1.4
- **Control al compartir pantalla:**
  - En Android 14 o superior se comparte siempre la pantalla completa. Con "una sola app" el control no coincidía con la pantalla.
  - Los arrastres siguen el recorrido real del dedo o del ratón.
  - La rueda del ratón desplaza poco a poco, sin lanzamientos.
  - Clic derecho = Atrás y clic central = Inicio.
- **Cada botón responde:** muestra "✓ Hecho" o el motivo por el que no funcionó, con un botón para arreglarlo en el otro equipo.
  - Wi‑Fi, Bluetooth, apps y ajustes necesitan el permiso **"Mostrar sobre otras apps"** (en Xiaomi también "Mostrar ventanas emergentes en segundo plano").
  - El brillo necesita **"Modificar ajustes del sistema"**.
  - Atrás, Inicio y Bloquear necesitan la **Accesibilidad de Syncro**.
- **Actualizar desde la app:** en Ajustes → Actualizaciones → **Buscar actualización**.
  - El PC guarda la nueva app de Android (`Syncro.apk`, junto a `Syncro.exe`) y se la pasa a tus teléfonos y tablets sin internet.
  - Cuando conectas, el PC avisa solo si tiene una versión más nueva.

## Novedades 1.3
- **Comandos:** nueva sección con 30 botones básicos. En el teléfono está en la barra inferior; en el PC, en el menú.
- **Si el control no responde**, Syncro dice por qué y cómo arreglarlo:
  - **Teléfono o tablet:** la accesibilidad de Syncro está apagada. Usa el botón "Abrir ajustes en el teléfono"; si no se abre solo, toca la notificación que aparece en el teléfono.
  - **PC con "Permitir control remoto" desactivado:** actívalo en los Ajustes de Syncro del PC.
  - **Ventanas de administrador** (Administrador de tareas, instaladores): Windows las protege. Ajustes → "Reiniciar como admin".
  - **Pantalla de bloqueo o aviso de seguridad (UAC):** Windows no permite controlarla.
- Cada toque en el control remoto muestra un círculo, para saber que se envió.

## Novedades 1.2: panel de funciones
- **Desde el teléfono hacia el PC:** *Equipos → Funciones*, o *Todas las funciones del PC* en el inicio.
  - **Energía:** bloquear, suspender, hibernar, apagar pantalla, cerrar sesión, reiniciar y apagar.
  - **Sonido:** volumen, silencio, reproducir/pausa, anterior y siguiente.
  - **Sistema:** escritorio, vista de tareas, cambiar app, cerrar ventana, recorte, captura enviada al teléfono, administrador de tareas, explorador, configuración, vaciar papelera y brillo (solo portátiles).
  - **Apps:** abrir cualquier app del PC, como Spotify o Chrome, con buscador.
  - **Ventanas abiertas:** traer al frente o cerrar.
- **Desde el PC hacia el teléfono o tablet:** sección *Funciones*. También funciona entre teléfono y tablet.
  - **Reproduciendo ahora:** canción, artista y carátula de Spotify, YouTube u otra app, con controles.
  - **Energía:** bloquear, menú de apagado y hacer sonar.
  - **Sonido:** volumen, silencio, vibrar/sonar, No molestar y panel de volumen.
  - **Sistema:** linterna, captura, notificaciones, ajustes rápidos, inicio, atrás, recientes, pantalla dividida, Wi‑Fi, Bluetooth, cámara y brillo.
  - **Apps:** abrir cualquier app instalada, con su ícono y buscador.
- **Requisitos en Android:**
  - Accesibilidad: bloquear, captura, inicio, atrás, abrir apps.
  - Acceso a notificaciones: multimedia y No molestar.
  - "Modificar ajustes del sistema": solo para el brillo.

## Novedades 1.1
| Función | Cómo |
|---|---|
| Responder notificaciones | En el PC, en *Notificaciones*: escribe la respuesta (WhatsApp, Telegram, etc.) o toca una acción. También puedes descartarlas. |
| Portapapeles con imágenes | Copias una imagen o captura en un equipo y la pegas en el otro. |
| Acciones del PC | Desde el teléfono, en el widget *Acciones del PC*: bloquear, suspender, apagar pantalla, volumen, multimedia, reiniciar y apagar (con 10 s para cancelar). |
| Encender el PC | Botón *Encender* (Wake-on-LAN). Requiere activar Wake-on-LAN en la BIOS o en la tarjeta de red, y estar en la misma red. |
| Buscar dispositivo | *Hacer sonar*: suena a todo volumen aunque esté en silencio. Funciona en ambos sentidos. |
| Alertas de batería | Aviso cuando otro equipo baja del 15 % o termina de cargar. |
| Latencia | Cada equipo muestra si usa la red local o Tailscale, y los milisegundos de respuesta. |
| Control remoto | Elegir monitor (PC con varias pantallas), calidad Alta/Media/Ahorro, zoom con dos dedos y calidad que se ajusta sola. |
| Transferencias | Velocidad, tiempo restante, botón de cancelar y verificación SHA‑256 de cada archivo. |
| Bloqueo de la app | Ajustes → *Bloqueo de la app*: pide huella o PIN. |
| Temas | Nuevos temas *Automático* (sigue el modo oscuro) y *Dinámico* (colores de tu fondo de pantalla). |
| Actualizaciones | Ajustes → *Actualizaciones* en Android y en Windows. Se descargan cifradas y se verifica la firma. |

## Seguridad
- Todo viaja cifrado con TLS mediante certificados propios de cada equipo.
- Solo se aceptan conexiones de equipos vinculados, comprobados por su huella. Al vincular, el QR o el código de 6 dígitos confirma esa huella.
- No hay nube ni servidores intermedios.

## Límites conocidos
- La continuidad funciona con enlaces, la posición de videos y documentos. No puede leer el punto exacto dentro de cualquier app.
- Para que Android envíe automáticamente lo que copias, el servicio de accesibilidad debe estar activo. Syncro detecta la acción de copiar y lee el portapapeles un instante.
- Las notificaciones de Windows no se envían a Android, porque Windows no permite leerlas fácilmente. Las de Android sí llegan al PC.
- Ver la pantalla de Android requiere aceptar "Compartir pantalla" en el teléfono cada vez. Es una regla de Android.

## 6. Novedades de la versión 2.0
| Función | Dónde |
|---|---|
| Explorador remoto, galería del teléfono, salud del equipo | PC: menú lateral. Android: *Más → Explorador / Galería / Salud*. En Android, el explorador remoto necesita *Acceso a todos los archivos* (Ajustes). |
| Rutinas, disparadores (hora, Wi‑Fi, batería, cargador, equipo conectado) y botones propios | *Rutinas* en ambos. Los botones favoritos (máx. 6) salen en la **burbuja flotante** de Android. |
| Leer después (se sincroniza entre equipos) | *Leer después*; también *Compartir → Syncro*. |
| Permisos por equipo, registro de **Actividad**, aviso rojo de control y botón **CORTAR** (pánico) | *Equipos → Permisos*, *Actividad*. |
| Transferencias reanudables y verificadas | Automático: si se corta la conexión, continúan donde quedaron. |
| Respaldo cifrado, diagnóstico con arreglos | *Diagnóstico* (PC y Android). El respaldo de Android solo restaura en Android. |
| Voz y búsqueda global, mando de presentación/multimedia | Android: *Más → Voz y búsqueda / Mando*. PC: Ctrl+K. |
| Respaldo automático de fotos al PC, escáner de documentos | Android: *Ajustes* y *Archivos*. |
| Cámara del teléfono como webcam | PC → *Cámara* (para Meet/Zoom usa OBS Virtual Camera). |
| Idiomas es/en/pt, tamaño de texto, alto contraste, lectura en voz alta | *Ajustes*. |
| Reversión de actualización (Windows) | Si la nueva versión no arranca 3 veces, vuelve sola a la anterior. |

## 7. Novedades de la versión 2.1

- **Modo privado (red compartida):** por defecto nadie en tu Wi‑Fi (p. ej. tu papá) puede ver tus equipos ni pedir vincularse. Para vincular uno nuevo: pulsa «Permitir vincular (3 min)» en el equipo que recibe (Ajustes en Android / pestaña Vincular en el PC) o usa el código QR. Los equipos ya vinculados siguen conectándose siempre. El interruptor «Visible en la red local» deja el anuncio permanente (no recomendado). Los intentos bloqueados quedan en el registro de actividad.
- **Enviar archivos:** corregido el caso en que el receptor rechazaba o no podía crear el archivo y el emisor seguía enviando y marcaba «ok». Ahora se detiene y muestra el motivo (permiso «archivos» desactivado, disco lleno…). Más: copia final a Descargas fuera del hilo de red, avisos si el equipo está desconectado y reintentos visibles.
- **Actualizar desde la app:** Ajustes → Actualizaciones → «Buscar y descargar actualización» con estado de la búsqueda (PC / servidor de Syncro), progreso y errores claros. El repositorio público `JISB2812/sx-dist` aún debe crearse para actualizar por GitHub; mientras, funciona la actualización servida por tu PC (Syncro.apk + Syncro.apk.json junto a Syncro.exe).

## 8. Novedades de la versión 2.2

- **Error 404 al buscar actualizaciones:** significa que el repositorio público `JISB2812/sx-dist` aún no existe. Ahora la app lo explica en vez de mostrar un error. Mientras tanto, actualiza desde el PC (Syncro.apk + Syncro.apk.json junto a Syncro.exe) o instalando el APK nuevo.
- **Fotos frontal/trasera:** en el teléfono, pestaña «Foto» (Más → Foto): se guarda en Imágenes/Syncro, sin notificaciones ni sonido. Desde el PC, sección Cámara → «Foto trasera/frontal»: llega a Descargas\Syncro\Fotos y se abre sola, sin notificación en el PC. Requiere activar «Permitir fotos remotas» en el teléfono (Ajustes → Privacidad) y el permiso de control del equipo. Queda registrado en Actividad.
- Limitación de Android: al usar la cámara en segundo plano el sistema muestra su punto verde de cámara y una entrada mínima del servicio; no se puede ocultar.

## 9. Versión 2.2.1

- **Portapapeles en bucle:** con 3 o más equipos (p. ej. dos teléfonos + PC) el texto copiado rebotaba entre ellos sin fin. Ahora cada copia lleva un identificador y cada equipo ignora los que ya vio (también las imágenes). Instala la versión nueva en **todos** los equipos; con versiones mezcladas se descartan duplicados por contenido durante 8 s.
- **Fotos:** acceso directo «Foto trasera / Foto frontal» en la pantalla Inicio del teléfono (también en Más → Foto). En el PC: sección Cámara (menú lateral «Cámara»), necesita el PC con Syncro 2.2 y el teléfono conectado.

## 10. Versión 2.2.2

- **Fotos con varios teléfonos:** en Más → Foto eliges con cuáles tomarla (este teléfono y/o otros teléfonos vinculados con Syncro 2.2.2) y pulsas Trasera o Frontal. Las fotos remotas llegan a Descargas/Syncro/Fotos sin notificación. Cada teléfono debe tener activado «Permitir fotos remotas» (Ajustes → Privacidad). En el PC: Cámara → elige teléfono o usa «en todos los teléfonos».

## 11. Versión 2.3 — interfaz más ordenada

- **Teléfono:** «Más» agrupado por secciones (Compartir, Controlar, Automatizar, Equipos y seguridad, Aplicación) con una línea de descripción por función. Ajustes en pestañas: Conexión, Privacidad, Personal y Versión. Inicio más corto: un solo acceso «Tomar foto», 8 acciones del PC (el resto en «Todas las funciones del PC») y Continuidad/Notificaciones ocultas por defecto en instalaciones nuevas (se activan en Editar). En tablet la barra lateral queda separada por secciones.
- **PC:** barra lateral con secciones y títulos; Personalizar y Ajustes fijos abajo; el resto se desplaza. Panel con menos tarjetas por defecto (instalaciones nuevas; en «Editar panel» puedes volver a activarlas).

## 12. Versión 2.4.0

- **Reintentar envíos:** un archivo que falló o se canceló muestra «Reintentar» (Android). Los envíos se reanudan solos si se corta la conexión.
- **Foto con vista previa:** tras tomarla en el teléfono aparece «Enviar esta foto a…» con los equipos en línea (sin notificación en el destino).
- **Conexión lenta:** si la latencia con un equipo supera 250 ms de forma sostenida, aviso con sugerencia (acercarse al router, 5 GHz o Tailscale) y etiqueta «lenta» junto a la latencia.
- **Notificaciones:** filtros por equipo y por app (teléfono y PC).
- **Ahorro de batería** (Ajustes → Personal): sondeos de conexión/estado menos frecuentes y pantalla compartida a máx. 1280 px, 55 % y 10 fps.
- **Modo invitado** (Seguridad → «Invitado», teléfono y PC): el equipo solo puede enviar/recibir archivos y portapapeles y se desvincula solo a las 1, 8 o 24 h (PC: 1–168 h). Es una política local de cada dispositivo.
- **Registro de diagnóstico exportable:** Ajustes → Conexión → «Exportar registro» (teléfono) y Ajustes → «Exportar registro» (PC). Incluye versión, equipos y eventos; sin claves ni contenido.
- **Atajos en el PC:** `Ctrl+K` o `/` busca; `Alt+1…9` abre la sección n-ésima del menú; `Alt+0` abre Ajustes.
- **Traducciones** en/pt de las pantallas nuevas.
- **Publicar releases:** `go run ./cmd/release … -publish JISB2812/sx-dist` crea la Release en GitHub con `gh` (debes haber creado antes el repositorio público).
- No incluido: agente Linux/macOS (solo existe la base sin portapapeles/pantalla/entrada), carpeta sincronizada, acceso web remoto con PIN, webcam del PC en el teléfono, llamadas/SMS desde el PC, audio del teléfono en el PC, widget de favoritos, rotación de claves, respaldo común Android↔Windows.

## 13. Versión 2.5.0 — estado en vivo y control de TV

- **Estado de los otros equipos** (Comandos y Funciones, teléfono y PC): tarjeta «Estado de …» y etiqueta bajo cada botón, p. ej. Linterna *Encendida/Apagada*, Silencio *Con sonido/Silenciado*, Vol *60 %*, Brillo *45 %*, Modo *Vibración*, No molestar, Wi‑Fi, Bluetooth, Pantalla, Bloqueo, Reproduciendo. El equipo reenvía su estado ~1 s después de cada comando y al cambiar la linterna. Del PC se informa volumen/silencio y, en portátiles, brillo. Si el equipo está sin conexión no se afirma nada.
- **Televisor (Android TV / Google TV, p. ej. TCL):** Más → Televisor (teléfono) y «Televisor» en el menú (PC). Sin instalar nada en la TV: usa el protocolo oficial del «Control remoto de Google TV».
  1. TV encendida y en la misma red. «Buscar en la red» o escribe su IP (TV: Ajustes → Red).
  2. «Emparejar» → la TV muestra un código de 6 caracteres (0‑9, A‑F) → escríbelo → Confirmar. Solo una vez por dispositivo (teléfono y PC se emparejan por separado).
  3. Mando: encender/apagar, Inicio, Atrás, Menú, flechas+OK, volumen, silencio, canal, entrada, HDMI 1‑4, reproducción, escribir texto, y atajos a YouTube/Netflix/Disney+/Prime/Max/Spotify. Estado: encendida, volumen, silenciada y app abierta.
  - PC: con la pantalla abierta, flechas, Enter = OK, Esc = Atrás, +/− volumen, M silencio.
  - Si la TV está totalmente apagada (no en espera) no responde: enciéndela con su control. Si tras un cambio de red falla, quita la TV y empareja de nuevo.
  - Experimental: verificado contra una TV simulada, no contra una TV real.

## 14. Versión 2.6.0 — descarga de fotos y widget de favoritos

- **Foto en el teléfono** (Más → Foto): tras tomarla aparece «Esta foto» con **Descargar** (copia a Descargas/Syncro/Fotos, visible en «Archivos») y **Compartir** (selector del sistema). Además sigue guardándose en Imágenes/Syncro y se puede enviar a otros equipos.
- **Foto pedida desde el PC** (Cámara → Foto trasera/frontal): ya no se abre sola. Llega a Descargas\Syncro\Fotos y aparece en **Fotos recibidas** (vista previa, **Descargar**, Abrir, Abrir carpeta, borrar). Las últimas 12 se conservan mientras Syncro esté abierto.
- **Widget «Syncro: favoritos»** (pantalla de inicio del teléfono): hasta 6 botones propios marcados como favoritos (Rutinas → Mis botones → estrella); un toque los ejecuta. Se actualiza al cambiar los favoritos.

## 15. Versión 2.6.1 — corrección en tablet

- **Tablet (pantalla ancha ≥ 720 dp):** la barra lateral ocupaba toda la pantalla y el contenido quedaba en blanco, sin poder usar nada. Ahora la barra tiene ancho fijo (88 dp, con scroll) y el contenido ocupa el resto. Probado con una captura simulada de 1280×800 dp (Inicio y Vincular).

## 16. Versión 2.7.0 — autoprueba, tablet, carpeta sincronizada, TV en rutinas

- **Probar todo** (Diagnóstico, teléfono y PC): prueba descargas, compartir, linterna, estado en vivo, widgets, permisos, volumen/brillo del PC, carpeta sincronizada, cada TV y cada equipo. «Compartir informe» (teléfono) / «Descargar informe» (PC): envíalo si algo sale en rojo.
- **Tablet:** contenido con ancho máximo y centrado; en Equipos, al abrir un equipo se ven dos paneles (lista a la izquierda, control a la derecha) sin perder la barra lateral.
- **Actualizar desde el PC:** en Inicio del teléfono aparece «Syncro X disponible · Actualizar» cuando el PC tiene una versión más nueva. En el PC, Equipos → «Actualizar app a X» envía el aviso al teléfono.
- **Carpeta sincronizada** (Más → Sincronizar / PC: Compartir → Carpeta sincronizada). Actívala en ambos. PC: `C:\Users\<tú>\Syncro Sincronizada` (se puede cambiar). Teléfono: Documentos/Syncro Sincronizada (con «Acceso a todos los archivos»). Se revisa cada 15 s; gana la versión más reciente; borrar en un lado borra en el otro; lo reemplazado o borrado queda 30 días en `.syncro/anteriores`. Máx. 5000 archivos. Archivos ocultos (que empiezan con «.») no se sincronizan.
- **TV en rutinas y botones:** elige «📺 tu TV» como equipo en un paso de rutina o en un botón (encender, apagar, volumen, HDMI, abrir YouTube/Netflix…).
- **Encender la TV por red (Wake-on-LAN):** el PC aprende la MAC solo cuando la TV está encendida; en el teléfono escríbela (TV: Ajustes → Red → Estado). Requiere activar en la TV «Encender por red / Wi‑Fi» (el nombre varía). Si la TV está apagada del todo, «Encender» usa la MAC automáticamente.
- **Respaldo cifrado:** ahora incluye TVs emparejadas, su certificado, la lista de fotos recibidas (PC) y la configuración de la carpeta sincronizada (teléfono). La lista de fotos recibidas del PC sobrevive a reinicios.
- **Estabilidad:** el emparejado con la TV reintenta una vez si la TV corta la primera conexión.

## 17. Versión 2.8.0 — widgets para cada área

Añádelos desde Ajustes → Personal → «Widgets de pantalla de inicio» → Añadir, o manteniendo pulsada la pantalla de inicio → Widgets → Syncro. Se actualizan solos al cambiar el estado.

| Área | Widget | Qué hace |
|---|---|---|
| Equipos | Equipos | Quién está en línea, batería y espacio (ya existía) |
| Equipos | Control rápido | Primer equipo conectado: bloquear, silencio, play/pausa, vol −/+, suspender (PC) o linterna (teléfono); estado en vivo en el título |
| Controlar | Televisor | Primera TV emparejada: encender/apagar (o por red si está apagada y tiene MAC), silencio, inicio, vol −/+, atrás |
| Controlar | Foto | Foto trasera/frontal sin avisos en este teléfono (va a Imágenes/Syncro) o en otro teléfono conectado |
| Automatizar | Rutinas | Hasta 6 rutinas con un toque |
| Automatizar | Favoritos | Tus 6 botones favoritos (ya existía) |
| Compartir | Portapapeles | Lo último copiado en otros equipos (toca para copiarlo) y «Enviar lo copiado» |
| Compartir | Notificaciones | Las 3 últimas de tus otros equipos |
| Compartir | Leer después | 3 enlaces pendientes (toca para abrir) |
| Compartir | Carpeta sincronizada | Archivos, última recepción, actividad y «Sincronizar ahora» |
| Seguridad | Seguridad | Quién controla el teléfono, intentos bloqueados en 24 h, «Cortar todo» (pánico) |

Nota: la foto desde el widget usa la cámara en segundo plano; si tu Android lo impide, sale un aviso y puedes usar «Abrir Foto».

## 18. Versión 2.9.0 — Inicio con más funciones y personalizable

En el teléfono/tablet: Inicio → **Editar**. Cada tarjeta se puede mover (flechas), cambiar de tamaño (media fila / fila completa), ocultar o mostrar, y las que tienen **⚙** se configuran. También en Personalizar → Widgets del inicio (con «Mostrar todos» y «Restablecer») y el **saludo** («Hola» por defecto).

Nuevas tarjetas (además de Mis equipos, Acciones del PC, Envío rápido, Portapapeles, Continuidad, Notificaciones, Transferencias, Conexión remota y Este equipo):

| Tarjeta | Qué hace | ⚙ |
|---|---|---|
| Tomar foto | Abre Foto (ahora se puede mover u ocultar) | — |
| Mis botones | Tus botones favoritos con un toque | — |
| Rutinas | Ejecuta hasta 9 rutinas | — |
| Estado de un equipo | Estado en vivo (linterna, volumen, modo, brillo…) y 6 acciones que muestran su estado | Equipo |
| Mando de TV | Estado de la TV + encender, inicio, atrás, volumen, silencio, flechas, OK y play | TV |
| Accesos directos | Hasta 8 secciones de Syncro con un toque | Secciones |
| Batería de todos | Barra de batería de este y de cada equipo conectado | — |
| Carpeta sincronizada | Archivos, último movimiento y «Sincronizar ahora» | — |
| Leer después | 3 enlaces pendientes | — |
| Seguridad | Quién te controla, intentos bloqueados y «Cortar todo» | — |
| Nota rápida | Nota guardada en el teléfono; «A <equipo>» la copia en su portapapeles | — |

También con ⚙: **Acciones del PC** (qué PC) y **Envío rápido** (equipo por defecto).
Por defecto se activan Tomar foto, Mis botones y Rutinas; el resto se activa en Editar.

## 19. Versión 2.10.0 — accesibilidad estable y control de TV completo

**Accesibilidad que no se apaga**
- Un error en segundo plano ya no cierra la app. Antes, un cierre así hacía que Android apagara la accesibilidad.
- Syncro revisa cada 15 s si la accesibilidad sigue activa. Si Android la apaga, te avisa con una notificación que abre directamente el ajuste.
- **Reactivación automática (recomendada, una sola vez):** en el teléfono activa Opciones de desarrollador → «Depuración USB». En el PC instala «SDK Platform-Tools» de Google, conecta el teléfono por cable y ejecuta:
  `adb shell pm grant app.syncro android.permission.WRITE_SECURE_SETTINGS`
  Desde ese momento Syncro vuelve a encender la accesibilidad sola, también después de reiniciar o actualizar. El permiso se mantiene hasta que desinstales la app.
- En Ajustes → Conexión → «Accesibilidad siempre activa» ves el estado y tienes un botón al inicio automático del fabricante (Xiaomi, Oppo, Vivo, Huawei, Samsung).

**Televisor**
- Nuevo «Control TV» en Controlar (también desde Comandos y Equipos). Incluye encendido, entrada, D‑pad con repetición al mantener, OK/Atrás/Inicio con pulsación larga, panel táctil, volumen y canal, multimedia, números, botones de colores, subtítulos, audio, guía, HDMI 1–4, teclado y apps.
- Las conexiones a la TV salen siempre por la Wi‑Fi. Antes, si la Wi‑Fi «no tenía internet» o había una VPN activa, Android las mandaba por datos móviles y la TV no aparecía.
- La búsqueda encuentra la TV por su nombre en la red (mDNS), además de por IP. Si el router le cambia la IP, Syncro la encuentra y se actualiza solo.
- Se reconecta sola mientras la pantalla de TV está abierta. «¿Por qué no conecta?» revisa la conexión paso a paso.

## 20. Versión 2.11.0 — TV de casa desde fuera y más funciones

**Controlar la TV de casa estando fuera**
- Cómo funciona: teléfono → VPN (Tailscale) → equipo que quedó en casa (PC o tablet con Syncro) → Wi‑Fi de la casa → TV.
- Requisitos:
  1. El equipo de casa queda encendido, con Syncro abierto y Tailscale activo («Run unattended» en Windows; VPN siempre activa en Android).
  2. La TV está emparejada **en ese equipo de casa** (PC: vista Televisor; tablet: Televisor).
  3. El equipo de casa le da al teléfono el permiso «Control» (viene activado por defecto).
  4. Para encender la TV desde fuera, el equipo de casa debe tener guardada la MAC de la TV y la TV debe tener activado «Encender por red / Wi‑Fi».
- En el teléfono, en «Control TV», aparece como «TV · vía <equipo>». Funciona el mando completo. En casa, si el teléfono ya está conectado directo a esa TV, solo se muestra la conexión directa.

**Más funciones en Comandos y rutinas**
- PC (+33): dejar de sonar, hibernar, cerrar sesión, minimizar todo, buscar, ejecutar, proyectar, ajustes rápidos, notificaciones, lupa, grabar pantalla, barra de juegos, captura en el PC, pestañas (nueva/cerrar/reabrir), recargar, atrás/adelante, zoom, buscar en página, guardar, seleccionar todo, rehacer, vaciar papelera, Calculadora, Bloc de notas y accesos a Configuración (Wi‑Fi, Bluetooth, luz nocturna, pantalla, sonido, Windows Update).
- Teléfono/tablet (+24): encender pantalla, vibrar, volumen máximo, modo silencio/sonido, girar pantalla automático, internet, ubicación, modo avión, NFC, zona Wi‑Fi, ahorro de batería, ajustes de pantalla y sonido, asistente, marcador, temporizadores de 5 y 15 min, alarmas, Maps, Calculadora, Galería, Chrome y Netflix.
- TV (+15) para rutinas y botones: entrada, HDMI 4, ajustes, subtítulos, idioma de audio, guía, TV en vivo, flechas, OK, Disney+, Prime Video y Spotify.

## 21. Versión 2.12.0 — ubicación, apps ocultas, video sin avisos y 4 temas

**Encontrar un equipo (ubicación)**
- En el panel de un teléfono o tablet (pestaña Comandos → «Funciones de…», o Comandos → «Dónde está») aparece una tarjeta «Ubicación»: botón «Actualizar» pide una posición (GPS o red) a ese equipo, y «Ver en el mapa» la abre en tu app de mapas.
- Necesita el permiso de ubicación activo en el equipo consultado y el permiso «Control» del vínculo.
- No disponible en PC (Windows no expone una ubicación fiable sin hardware GPS).

**Apps ocultas (solo en este teléfono)**
- Nuevo apartado «Apps ocultas» (en Más → Seguridad y privacidad). Marca qué apps piden tu huella o PIN antes de abrirse.
- Android no permite esconder el icono de otra app sin ser el «administrador del equipo» (Device Owner), así que Syncro usa su servicio de accesibilidad: detecta cuándo abres una app marcada, te manda a Inicio y pide desbloqueo antes de reabrirla. Necesita la accesibilidad de Syncro activa.

**Grabar video (igual que las fotos: sin avisos)**
- En Comandos aparecen «Grabar video trasero/frontal» para otro teléfono vinculado: graba un clip corto (8 s) y te lo envía solo a ti, sin notificar al otro equipo — mismo comportamiento que «Tomar foto».

**4 temas nuevos en Personalizar**
- Océano, Bosque, Lava y Pastel, junto a los 4 ya existentes.

**Plan: controlar tus equipos sin VPN ni la misma red** (documento, no una función ya activa)
- Ver la sección «Plan: acceso sin VPN» del documento de arquitectura del proyecto para la propuesta (servidor relay propio + notificaciones push) y sus pasos.

## 22. Novedades v2.13.0
- Al abrir la app se pide ubicación y, después, «Permitir todo el tiempo» (necesario para «Dónde está» con la pantalla apagada).
- Apps ocultas: no se pueden bloquear el launcher, SystemUI ni Syncro (evita bucles).
- Video remoto: mejor limpieza de recursos y descarte de clips corruptos.
- Límite Android 11+: cámara/micrófono desde segundo plano pueden ser rechazados por el sistema; si falla, abre Syncro una vez.

## 23. Novedades v2.14.0 (fotos)
- Cámara «caliente»: se abre una vez, converge exposición/foco con un flujo pequeño y dispara sin esperar 8 cuadros JPEG.
- Ráfaga: pide 1/3/5/10 fotos seguidas (PC: Cámara → «Fotos seguidas»; teléfono: pantalla Foto). La siguiente foto se dispara mientras la anterior se envía; varias peticiones juntas reutilizan la misma cámara abierta.
- Vista previa instantánea: el teléfono manda una miniatura al PC en cuanto dispara y el PC la muestra mientras llega la foto completa.
- Calidad: hasta 20 MP, JPEG 96, reducción de ruido y nitidez en alta calidad cuando el teléfono lo soporta.

## 24. Novedades v2.15.0 (Foto)
- Pantalla Foto con visor en vivo (la cámara queda abierta: la foto sale al instante), flash apagado/auto/encendido, zoom, HDR, calidad Rápida/Alta/Máxima, temporizador y ráfaga 1/3/5/10.
- «Llegando ahora»: miniaturas de las fotos pedidas a otros teléfonos, dentro de Foto, mientras llega la original.
- «Historial de fotos»: cuadrícula con las recibidas y las tomadas aquí; toca una para verla a pantalla completa, compartirla, abrirla, copiarla a Descargas o borrarla.
- Orientación del JPEG corregida según el giro de la pantalla (tablets/horizontal).
- El panel Cámara del PC también envía flash/zoom/calidad/HDR al pedir fotos.

## 25. Novedades v2.16.0 (Foto reordenada + limpiar historial)
- Pantalla Foto en dos pestañas: «Cámara» (visor, disparador, teléfono/cámara, flash, temporizador, ráfaga; calidad/zoom/HDR en un bloque plegable) e «Historial».
- Historial: filtro Todas/Tomadas aquí/Recibidas, selección múltiple (mantén pulsada una foto), compartir y borrar varias.
- «Limpiar historial»: borra todas, solo recibidas, solo tomadas aquí o las de más de 7 días, con cuenta previa y confirmación. También vacía «Llegando ahora». Solo afecta a este teléfono.

## 26. Novedades v2.16.1 (Foto)
- La miniatura de la foto pedida («Llegando ahora») y las fotos de la sesión aparecen en la tarjeta de arriba, justo bajo el botón.
- «Limpiar historial» ya NO borra fotos del teléfono: solo las quita de la lista (siguen en la Galería). «Volver a mostrar todas» las recupera. La selección múltiple ahora es «Quitar»; borrar de verdad se hace desde el visor («Borrar del teléfono»).

## 27. Novedades v2.17.0 (candado de Syncro, Historial protegido y camuflaje)
- «Apps ocultas» ahora incluye a Syncro mismo: actívalo y Syncro pedirá huella/PIN cada vez que lo abras, igual que a cualquier otra app bloqueada (no afecta a la pantalla de desbloqueo ni a la lectura rápida del portapapeles).
- Nuevo «Pedir huella o PIN» para el Historial de fotos (Ajustes → Seguridad y privacidad): protege entrar al Historial y «Limpiar historial» aunque el teléfono ya esté desbloqueado.
- Nuevo «Camuflaje del ícono» (misma sección): cambia el ícono y el nombre del lanzador a «Herramientas». Ajustes → Apps de Android sigue mostrando «Syncro»: eso no se puede ocultar sin ser administrador del equipo.

## 28. Novedades v2.17.1 (diagnóstico de vinculación)
- Si falla al vincular (código QR, equipo detectado o IP), el aviso ahora dice la causa por dirección: sin respuesta (router con aislamiento de clientes o app dormida), rechazada (Syncro cerrado en el otro equipo), sin ruta (redes distintas) o fallo de conexión segura.
- Vincular → «Este equipo» muestra tu IP del Wi‑Fi y el botón «Permitir vincular (3 min)». En el otro equipo escribe esa IP en «Por dirección IP».

## 29. Novedades v2.17.2
- El motivo del fallo al vincular queda escrito en una tarjeta en la pantalla Vincular (no solo en un aviso que desaparece) y reconoce ECONNREFUSED, EHOSTUNREACH, ENETUNREACH y tiempo agotado.

## 30. Novedades v2.18.0 (video remoto, control de apps y +60 comandos)
- **Foto → pestaña «Video»**: graba o pide un video (5/8/15/30 s, cámara trasera o frontal) a uno o varios equipos a la vez. El equipo que graba nunca se queda con el video: lo manda y lo borra de inmediato, sin notificación ni sonido ahí (igual que las fotos). Si grabas en este mismo teléfono, queda en Películas/Syncro con botones Abrir/Compartir; si lo pides a otro equipo, llega sin avisos a Descargas/Syncro/Videos.
- **Controlar apps** (panel del otro equipo, junto a «Abrir aplicaciones»): bloquea cualquier app del otro teléfono/tablet (pedirá huella/PIN allá, igual que «Apps ocultas») o ponle un tope de minutos al día (15/30/60/120 o sin límite); al agotarse el tope se bloquea sola hasta el día siguiente. Nunca se puede bloquear el sistema ni el launcher.
- **+20 funciones nuevas de teléfono/tablet** en Comandos: Almacenamiento, Fecha y hora, Opciones de desarrollador, Seguridad, Privacidad, VPN, Impresión, Sincronización, Teclado e idiomas, Uso de batería, Fondo de pantalla, Añadir cuenta, Red móvil, Administrar apps, Acceso a uso, Idioma del sistema, Optimización de batería, tres duraciones de apagado de pantalla y No molestar on/off.
- **+20 apps con un toque**: Instagram, TikTok, Facebook, X, Telegram, Messenger, Gmail, Outlook, Drive, Calendario, Uber, Mercado Pago, Disney+, Prime Video, Amazon, AliExpress, LinkedIn, Discord, Zoom, Meet y Play Store.
- **TV mejorada**: teclado numérico, Menú, Buscar, Info, Borrar, Detener, Retroceder/Avanzar rápido, Grabar, DVR, Último canal, Marcador, los 4 botones de color, y accesos directos a HBO Max, Star+, Paramount+, Pluto TV y Apple TV.

## 31. Novedades v2.19.0 (mejor calidad de foto/video + acceso directo a TV)
- **Fotos más fieles al sensor**: Syncro ahora pide a la cámara su modo de color de alta calidad (antes usaba el modo "rápido" de Camera2, que sale más plano/apagado que la app de cámara del fabricante) y también alta calidad de corrección de aberración y de curva de tono cuando el teléfono lo soporta. La calidad «Alta» ya casi no recorta megapíxeles (subió de 20 a 32 MP): en sensores de 50 MP tipo Leica solo hace falta pasar a «Máxima» para la resolución nativa completa. *No hay forma, con las herramientas públicas de Android, de replicar exactamente el procesado de imagen propio del fabricante (eso vive dentro de su app de cámara); esto acerca el resultado todo lo que la API de Android permite.*
- **Video en alta resolución**: antes se grababa siempre a 720p con el bitrate limitado a 4 Mbps aunque el teléfono pudiera más. Ahora Syncro usa la resolución más alta que soporte esa cámara (hasta 4K si el equipo lo permite, si no 1080p, si no 720p) con el bitrate recomendado para esa resolución, y ya no fuerza el límite de 4 Mbps.
- **Acceso directo a Control TV en el Inicio del teléfono**: en Más → Control TV o en la tarjeta «Mando de TV» del Inicio aparece «Fijar en Inicio»: crea un ícono en la pantalla de inicio del teléfono que abre Syncro directo en el control remoto completo de tu TV (sin pasar por el menú de Syncro). La tarjeta «Mando de TV» ahora viene activada de fábrica en el Inicio (en equipos ya configurados, actívala una vez en Personalizar → Mostrar todos si no aparece).

## 32. Novedades v2.20.0 (cámara frontal/trasera por equipo + mejor lente automática)
- **Cámara frontal/trasera por equipo**: en Foto y en Video, si eliges varios equipos a la vez (por ejemplo este teléfono y una tablet), ya no comparten un solo interruptor de "Frontal/Trasera". Cada equipo elegido tiene su propia fila "Cámara — <nombre>": puedes dejar la tablet con la trasera y el teléfono con la frontal, cada uno con lo que necesites.
- **Mejor cámara automática**: en equipos con varias cámaras traseras (principal + gran angular + teleobjetivo, frecuente en teléfonos con óptica Leica), Syncro ya no toma siempre la primera que reporta el sistema — ahora detecta cuál da más resolución y la usa por defecto ("Automática (mejor)"), tanto al fotografiar como al grabar video. Esto aplica también cuando otro equipo te envía una foto o video por tu pedido.
- **Elegir lente a mano (este teléfono)**: cuando este equipo tiene más de una cámara trasera o frontal detectable, aparece una fila "Lente (este teléfono)" con las opciones disponibles (Principal, Ultra gran angular, Teleobjetivo, o "Automática (mejor)"). *Esta selección de lente concreto solo aplica al teléfono que estás usando: en los equipos remotos siempre se usa automáticamente su mejor cámara, ya que no todos los fabricantes exponen cada lente como cámara independiente para que Syncro pueda detectarlos a distancia.*

## 33. Novedades v2.21.0 (accesibilidad más firme ante desconexiones)
- **Detección casi instantánea**: antes, si Android apagaba la accesibilidad de Syncro, podían pasar hasta ~35 s antes de intentar reactivarla y hasta 2 min antes de avisar. Ahora Syncro se entera al instante (observador sobre el ajuste del sistema, no solo el sondeo cada 15 s) y, con el permiso de reactivación automática concedido, la enciende de nuevo en unos pocos segundos en vez de medio minuto o más; sin ese permiso, el aviso para reactivarla a mano llega en 45 s en vez de 2 min.
- **Respaldo cada 15 minutos aunque el proceso entero muera**: en marcas que matan la app completa pese a la excepción de batería (Xiaomi, Oppo, Vivo, Huawei…), ni el sondeo ni el observador pueden correr porque no hay proceso vivo. Ahora un trabajo del propio sistema operativo (`JobScheduler`, persistido: sobrevive a un reinicio) revisa cada ~15 min —el mínimo que Android permite— si Syncro sigue corriendo y si la accesibilidad sigue activa, y los vuelve a levantar sin depender de que ningún proceso de Syncro siga en memoria.
- **Importante (límite real):** esto reduce el tiempo sin control remoto cuando Android apaga la accesibilidad, pero no lo elimina del todo — sigue dependiendo de que el permiso de reactivación automática esté concedido (ver más abajo) y de que el fabricante no bloquee además el inicio automático (tarjeta «Abrir inicio automático del fabricante» en Ajustes → Conexión). 15 min es el mínimo que Android permite para un trabajo periódico: en el peor caso (proceso muerto y sin el permiso concedido) la demora máxima baja de "indefinida hasta que abras la app" a "como mucho 15 min".

## 34. Novedades v2.22.0 (galería dedicada de videos recibidos)
- **Pestaña Video con historial propio:** hasta ahora, un video pedido a otro equipo llegaba sin aviso a Descargas/Syncro/Videos y solo se podía encontrar abriendo la app Archivos. Ahora la pestaña «Video» de Foto muestra debajo, igual que ya pasaba con las fotos en «Historial», una lista con miniatura, duración y origen de cada video (grabado aquí o recibido), con filtro Todos/Grabados aquí/Recibidos.
- **Reproducir, compartir y borrar:** tocar un video lo abre con el reproductor del sistema; pulsación larga activa selección múltiple para Compartir o Borrar del teléfono varios a la vez. «Volver a mostrar todos» revierte un filtrado por fecha (igual que en Historial de fotos).
- **Protegido igual que el historial de fotos:** si activaste «Historial de fotos» en Seguridad y privacidad, la lista de videos pide la misma huella o PIN antes de mostrarse (grabar o pedir un video sigue sin pedirla, solo ver lo ya grabado/recibido).

## 35. Novedades v2.23.0 (envíos más rápidos con Wi‑Fi y Tailscale a la vez)
- **El problema:** si un teléfono y un PC (o dos teléfonos) tienen activos Wi‑Fi y Tailscale al mismo tiempo, Syncro a veces quedaba conectado por Tailscale (más lento, a veces pasa por un relé) en vez de por la misma Wi‑Fi — y ya no volvía a intentar la ruta rápida mientras la conexión siguiera viva. Eso podía hacer que una foto o video tardara minutos en llegar, o pareciera quedarse pegada en «Enviando a…».
- **La solución:** ahora, si una conexión activa resulta ser por Tailscale y hay una dirección de la misma Wi‑Fi disponible, Syncro intenta en segundo plano pasarse a esa ruta más rápida cada que corresponda, sin que tengas que hacer nada. Si había un envío en curso, se reanuda solo (no se pierde lo ya enviado) una vez que la conexión cambia.
- **Si sigue lento:** revisa también la calidad elegida en Foto → Calidad, zoom y HDR — «Máxima» no tiene tope de resolución y puede pesar bastante en sensores grandes; «Alta» suele ser un buen equilibrio.

## 36. Novedades v2.24.0 (cámara frontal y fotos más rápidas)
- **Frontal que no se podía usar:** la «mejor cámara» ahora ignora sensores auxiliares (profundidad, IR de desbloqueo facial, monocromo) que en algunos equipos tienen más resolución pero no sirven para fotos y hacían fallar la frontal. Al cambiar de trasera a frontal, si Android aún está cerrando la otra cámara, Syncro reintenta solo unas veces en vez de rendirse.
- **Errores visibles:** si la cámara elegida no se puede abrir, ahora lo dice en la pantalla Foto (antes quedaba en silencio y parecía que solo funcionaba la trasera).
- **Fotos más rápidas:** «Alta» pasa de hasta 32 MP a ≈16 MP (mucho menos tiempo de procesado y de envío); «Rápida» (≈8 MP) omite el procesado de alta calidad en cada disparo. «Máxima» sigue dando la resolución nativa.
- **Si la frontal sigue sin salir:** el mensaje en Foto dirá la causa (p. ej. «cámara en uso por otra app» o «no tiene cámara frontal»).

## 37. Novedades v2.24.1 (fotos sin errores de memoria)
- Corregido el cierre por «OutOfMemoryError» al tomar fotos seguidas: Syncro ahora pide más memoria a Android y, si aun así falta, avisa «Memoria insuficiente» en vez de cerrarse.

## 38. Novedades v2.25.0 (foto frontal fiable + notificación personalizable)
- Si la cámara (frontal o trasera) del teléfono remoto no abre o no configura, Syncro reintenta solo con otro lente y resolución ≤8,5 MP (muchas frontales no aceptan 16–32 MP junto al visor).
- Si aun así falla, el equipo que pidió la foto ahora ve la causa exacta (p. ej. «No se pudo configurar la cámara frontal (id 1)»). Antes solo decía que la foto «llegaría» y nunca llegaba.
- La cámara de un equipo remoto se cierra casi de inmediato tras la última foto (antes esperaba 1,5 s), así que el indicador de cámara de Android (que ningún app puede ocultar) se ve por menos tiempo.
- **Notificación de Syncro personalizable:** en Ajustes → "Yo" ahora puedes elegir el icono de la notificación persistente (círculos, punto, rayo o corazón). Sigue siendo de prioridad mínima (sin sonido, colapsada); el aviso no se puede quitar porque Android lo exige, pero se ve lo menos posible.

## 39. Novedades v2.26.0 (más diseños y color para la notificación)
- 12 iconos para elegir (antes 4): círculos, punto, rayo, corazón, estrella, wifi, luna, hoja, cuadrado, triángulo, escudo y sincronización.
- Color a elección (o "sin color", el del sistema) para la notificación persistente, en Ajustes → "Yo" → "Notificación de Syncro".
- El icono en la barra de estado sigue siendo blanco/monocromo: es una regla de Android que ninguna app puede cambiar. El color sí se nota al desplegar el panel de notificaciones.

## 40. Novedades v2.26.1 (accesibilidad más estable)
- Corregidos varios puntos del servicio de accesibilidad (control remoto, arrastre, cursor KVM, teclado remoto) donde una excepción podía escapar en el hilo principal y cerrar la app. Eso es lo que hace que Android marque el servicio como "no funciona correctamente" y lo desactive, aunque el interruptor en Ajustes siga mostrando "activado" — son dos cosas distintas: el interruptor del sistema y si el proceso sigue vivo.
- Si ves "Este servicio no funciona correctamente" bajo el interruptor de Syncro en Accesibilidad, es ese aviso del sistema; con este arreglo debería dejar de aparecer. Si vuelve a pasar, avísame qué estabas haciendo en ese momento (controlando el teléfono, escribiendo texto remoto, moviendo el cursor, etc.) para acotar la causa.

## 41. Novedades v2.26.2 (corrección menor de arrastre)
- Corregido un caso donde el arrastre continuo (mantener y mover) podía quedar "atascado" si un gesto fallaba a mitad de camino, encontrado al revisar la accesibilidad por el reporte de desconexiones.
