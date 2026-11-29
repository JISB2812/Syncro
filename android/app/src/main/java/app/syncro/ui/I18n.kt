package app.syncro.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit

/** Traducción de textos fijos de la interfaz (es → en/pt). Los textos no listados quedan en español. */
object I18n {
    @Volatile var lang = "es"

    private const val DATA = """
Inicio|Home|Início
Comandos|Commands|Comandos
Equipos|Devices|Dispositivos
Archivos|Files|Arquivos
Más|More|Mais
Portapapeles|Clipboard|Área de transferência
Continuidad|Continuity|Continuidade
Notificaciones|Notifications|Notificações
Control remoto|Remote control|Controle remoto
Explorador|Explorer|Explorador
Galería|Gallery|Galeria
Salud|Health|Saúde
Rutinas|Routines|Rotinas
Leer después|Read later|Ler depois
Mando|Remote|Controle
Voz y búsqueda|Voice & search|Voz e busca
Actividad|Activity|Atividade
Diagnóstico|Diagnostics|Diagnóstico
Vincular|Pair|Vincular
Personalizar|Customize|Personalizar
Ajustes|Settings|Ajustes
Todas las funciones de Syncro|All Syncro features|Todos os recursos do Syncro
Estado, batería, almacenamiento y conexión|Status, battery, storage and connection|Estado, bateria, armazenamento e conexão
Un toque y listo|One tap and done|Um toque e pronto
Sin equipos vinculados.|No paired devices.|Nenhum dispositivo vinculado.
Sin equipos conectados|No connected devices|Nenhum dispositivo conectado
Conecta tu PC, teléfono o tablet para ver sus comandos.|Connect your PC, phone or tablet to see its commands.|Conecte seu PC, telefone ou tablet para ver os comandos.
Más funciones de|More functions of|Mais funções de
Bloquear|Lock|Bloquear
Suspender|Sleep|Suspender
Apagar pantalla|Screen off|Desligar tela
Reiniciar|Restart|Reiniciar
Apagar|Shut down|Desligar
Cancelar apagado|Cancel shutdown|Cancelar desligamento
Vol −|Vol −|Vol −
Vol +|Vol +|Vol +
Silencio|Mute|Silenciar
Anterior|Previous|Anterior
Siguiente|Next|Próxima
Play / pausa|Play / pause|Play / pausa
Escritorio|Desktop|Área de trabalho
Cambiar app|Switch app|Trocar app
Cerrar ventana|Close window|Fechar janela
Vista de tareas|Task view|Visão de tarefas
Captura al móvil|Screenshot to phone|Captura para o celular
Captura|Screenshot|Captura
Recorte|Snip|Recorte
Copiar|Copy|Copiar
Pegar|Paste|Colar
Deshacer|Undo|Desfazer
Pantalla completa|Fullscreen|Tela cheia
Admin. tareas|Task manager|Gerenc. tarefas
Configuración|Settings|Configurações
Brillo −|Brightness −|Brilho −
Brillo +|Brightness +|Brilho +
Hacer sonar|Ring|Tocar
Dejar de sonar|Stop ringing|Parar de tocar
Linterna|Flashlight|Lanterna
Menú apagado|Power menu|Menu de energia
Vibrar / sonar|Vibrate / ring|Vibrar / tocar
No molestar|Do not disturb|Não perturbe
Panel volumen|Volume panel|Painel de volume
Atrás|Back|Voltar
Recientes|Recents|Recentes
Ajustes rápidos|Quick settings|Ajustes rápidos
Pantalla dividida|Split screen|Tela dividida
Cámara|Camera|Câmera
Enviar|Send|Enviar
Ver pantalla|View screen|Ver tela
Funciones|Functions|Funções
Encender|Power on|Ligar
Desvincular|Unpair|Desvincular
Permisos|Permissions|Permissões
Cancelar|Cancel|Cancelar
Guardar|Save|Salvar
Editar|Edit|Editar
Borrar|Delete|Excluir
Cerrar|Close|Fechar
Aceptar|Accept|Aceitar
Rechazar|Reject|Recusar
Listo|Done|Pronto
Activar|Enable|Ativar
Nueva|New|Nova
Nuevo|New|Novo
Ejecutar|Run|Executar
Usar|Use|Usar
Abrir|Open|Abrir
Leído|Read|Lido
Pendiente|Pending|Pendente
Cortar|Cut off|Cortar
En línea|Online|Online
Desconectado|Offline|Desconectado
Cargando…|Loading…|Carregando…
Conectando…|Connecting…|Conectando…
Midiendo…|Measuring…|Medindo…
Carpeta vacía.|Empty folder.|Pasta vazia.
Carpeta|Folder|Pasta
Nueva carpeta|New folder|Nova pasta
Renombrar|Rename|Renomear
Traer aquí|Bring here|Trazer para cá
Traer a este teléfono|Bring to this phone|Trazer para este telefone
Mira y trae archivos de otro equipo|Browse and fetch files from another device|Veja e traga arquivos de outro dispositivo
Fotos y videos recientes de otro teléfono o tablet|Recent photos and videos from another phone or tablet|Fotos e vídeos recentes de outro telefone ou tablet
Uso en vivo del equipo elegido|Live usage of the selected device|Uso ao vivo do dispositivo escolhido
Procesador|Processor|Processador
Memoria|Memory|Memória
Discos|Disks|Discos
Temperatura y encendido|Temperature & uptime|Temperatura e tempo ligado
Procesos que más memoria usan|Top memory processes|Processos que mais usam memória
Qué hicieron otros equipos en este teléfono|What other devices did on this phone|O que outros dispositivos fizeram neste telefone
Aún no hay actividad.|No activity yet.|Ainda não há atividade.
Por qué algo no conecta y cómo arreglarlo|Why something won't connect and how to fix it|Por que algo não conecta e como corrigir
Este teléfono|This phone|Este telefone
Respaldo cifrado|Encrypted backup|Backup criptografado
Exportar|Export|Exportar
Restaurar|Restore|Restaurar
Contraseña del respaldo|Backup password|Senha do backup
Varias acciones con un toque, o automáticas|Several actions with one tap, or automatic|Várias ações com um toque, ou automáticas
Disparadores|Triggers|Gatilhos
Mis botones|My buttons|Meus botões
Rutina|Routine|Rotina
Disparador|Trigger|Gatilho
Botón|Button|Botão
Acción|Action|Ação
Añadir paso|Add step|Adicionar passo
Cuándo|When|Quando
Equipo|Device|Dispositivo
Ejecutar rutina|Run routine|Executar rotina
Enlaces guardados que se sincronizan entre tus equipos|Saved links synced across your devices|Links salvos sincronizados entre seus dispositivos
Pega un enlace|Paste a link|Cole um link
Presentaciones y multimedia con botones enormes|Presentations and media with huge buttons|Apresentações e mídia com botões enormes
Presentación|Presentation|Apresentação
Multimedia|Media|Multimídia
Iniciar (F5)|Start (F5)|Iniciar (F5)
Salir (Esc)|Exit (Esc)|Sair (Esc)
Pantalla negra|Black screen|Tela preta
Pantalla blanca|White screen|Tela branca
Habla o escribe para controlar y encontrar|Speak or type to control and find|Fale ou digite para controlar e encontrar
Hablar|Speak|Falar
Hacer|Do it|Fazer
Sin resultados.|No results.|Sem resultados.
Privacidad|Privacy|Privacidade
Silenciar notificaciones|Mute notifications|Silenciar notificações
Accesibilidad e idioma|Accessibility & language|Acessibilidade e idioma
Alto contraste|High contrast|Alto contraste
Idioma|Language|Idioma
Respaldo automático de fotos|Automatic photo backup|Backup automático de fotos
Burbuja flotante|Floating bubble|Bolha flutuante
Color por equipo|Color per device|Cor por dispositivo
Solo con Wi‑Fi|Wi‑Fi only|Somente Wi‑Fi
Enviar a|Send to|Enviar para
Permisos, conexión siempre activa y seguridad|Permissions, always-on connection and security|Permissões, conexão sempre ativa e segurança
Configuración inicial|Initial setup|Configuração inicial
Actualizaciones|Updates|Atualizações
Buscar actualización|Check for updates|Buscar atualização
Descargar e instalar|Download and install|Baixar e instalar
Seguridad|Security|Segurança
Comportamiento|Behavior|Comportamento
Nombre de este equipo|Name of this device|Nome deste dispositivo
Permitir control remoto|Allow remote control|Permitir controle remoto
Abrir automáticamente|Open automatically|Abrir automaticamente
Portapapeles compartido|Shared clipboard|Área de transferência compartilhada
Enviar notificaciones|Send notifications|Enviar notificações
Bloqueo de la app|App lock|Bloqueio do app
Pedir huella o PIN|Ask for fingerprint or PIN|Pedir digital ou PIN
Transferencias|Transfers|Transferências
Sin transferencias.|No transfers.|Sem transferências.
Envío rápido|Quick send|Envio rápido
Mis equipos|My devices|Meus dispositivos
Este equipo|This device|Este dispositivo
Acciones del PC|PC actions|Ações do PC
Conexión remota|Remote connection|Conexão remota
Elegir archivos|Choose files|Escolher arquivos
Enviar texto|Send text|Enviar texto
Historial|History|Histórico
Limpiar|Clear|Limpar
Escanear código QR|Scan QR code|Escanear QR
Mostrar mi código|Show my code|Mostrar meu código
Conectar|Connect|Conectar
Solicitud de vinculación|Pairing request|Solicitação de vinculação
Confirma en el otro equipo|Confirm on the other device|Confirme no outro dispositivo
Temas|Themes|Temas
Colores|Colors|Cores
Tipografía|Typography|Tipografia
Densidad|Density|Densidade
Restablecer|Reset|Redefinir
Aplicar|Apply|Aplicar
Último error|Last error|Último erro
Hola|Hello|Olá
Empezar|Start|Começar
Saltar|Skip|Pular
Todos tus equipos, uno solo|All your devices, as one|Todos os seus dispositivos, como um
Syncro está bloqueado|Syncro is locked|Syncro está bloqueado
Desbloquear|Unlock|Desbloquear
Foto|Photo|Foto
Tomar foto|Take photo|Tirar foto
Trasera|Rear|Traseira
Frontal|Front|Frontal
Compartir|Share|Compartilhar
Controlar|Control|Controlar
Automatizar|Automate|Automatizar
Equipos y seguridad|Devices & security|Dispositivos e segurança
Aplicación|App|Aplicativo
Conexión|Connection|Conexão
Revocar|Revoke|Revogar
Invitado|Guest|Convidado
Todas|All|Todas
Exportar registro|Export log|Exportar registro
Registro de diagnóstico|Diagnostic log|Registro de diagnóstico
Ahorro de batería|Battery saver|Economia de bateria
Modo ahorro|Saver mode|Modo economia
Reintentar|Retry|Tentar de novo
Fijados|Pinned|Fixados
Fijar|Pin|Fixar
Enviar esta foto a…|Send this photo to…|Enviar esta foto para…
Permitir fotos remotas|Allow remote photos|Permitir fotos remotas
Proteger datos sensibles|Protect sensitive data|Proteger dados sensíveis
Visible en la red local|Visible on local network|Visível na rede local
Modo privado|Private mode|Modo privado
Permitir vincular (3 min)|Allow pairing (3 min)|Permitir vincular (3 min)
Botón de pánico|Panic button|Botão de pânico
Intentos bloqueados|Blocked attempts|Tentativas bloqueadas
Equipos vinculados|Paired devices|Dispositivos vinculados
"""
    private val table: Map<String, Pair<String, String>> by lazy {
        DATA.lines().mapNotNull { l -> l.split("|").takeIf { it.size == 3 }?.let { it[0] to (it[1] to it[2]) } }.toMap()
    }

    fun tr(s: String): String {
        if (lang == "es" || s.isEmpty()) return s
        val e = table[s] ?: table[s.trim()] ?: return s
        return if (lang == "pt") e.second else e.first
    }
}

/** Sustituye a material3.Text en este paquete: traduce los textos fijos según el idioma elegido. */
@Composable
fun Text(
    text: String, modifier: Modifier = Modifier, color: Color = Color.Unspecified, fontSize: TextUnit = TextUnit.Unspecified, fontStyle: FontStyle? = null,
    fontWeight: FontWeight? = null, fontFamily: FontFamily? = null, letterSpacing: TextUnit = TextUnit.Unspecified, textDecoration: TextDecoration? = null,
    textAlign: TextAlign? = null, lineHeight: TextUnit = TextUnit.Unspecified, overflow: TextOverflow = TextOverflow.Clip, softWrap: Boolean = true,
    maxLines: Int = Int.MAX_VALUE, minLines: Int = 1, onTextLayout: ((TextLayoutResult) -> Unit)? = null, style: TextStyle = LocalTextStyle.current,
) = androidx.compose.material3.Text(I18n.tr(text), modifier, color, fontSize, fontStyle, fontWeight, fontFamily, letterSpacing, textDecoration, textAlign, lineHeight, overflow, softWrap, maxLines, minLines, onTextLayout, style)
