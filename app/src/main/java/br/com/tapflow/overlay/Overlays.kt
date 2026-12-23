package br.com.tapflow.overlay

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings as AndroidSettings
import android.view.Gravity
import android.view.WindowManager
import android.widget.Toast
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.data.Settings
import br.com.tapflow.playback.Player

/**
 * Ponto único de controle das sobreposições (painel, pinos, gravação).
 * Tudo vive dentro do processo do serviço de acessibilidade.
 */
object Overlays {

    private var service: TapService? = null
    private var panel: PanelOverlay? = null
    private var points: PointOverlay? = null
    private var record: RecordOverlay? = null
    private var pinEditing = false
    private val main = Handler(Looper.getMainLooper())

    val isAttached: Boolean get() = service != null
    val panelShown: Boolean get() = panel?.isShown == true

    fun attach(svc: TapService) {
        // se o serviço reconectou, as janelas antigas já não existem: começa do zero
        panel = null
        points = null
        record = null
        service = svc
        if (Settings(svc).panelEnabled) showPanel()
    }

    fun detach() {
        panel?.dispose()
        panel = null
        points?.hide()
        points = null
        pinEditing = false
        // serviço caiu no meio da gravação: mantém o rascunho para recuperar depois
        record?.cancel()
        record = null
        service = null
    }

    fun showPanel() {
        val svc = service ?: return
        main.post {
            if (panel == null) panel = PanelOverlay(svc)
            panel?.show()
        }
    }

    fun hidePanel() {
        main.post {
            panel?.hide()
        }
    }

    fun togglePanel() {
        if (panelShown) hidePanel() else showPanel()
        main.postDelayed({ refreshPanel() }, 120)
    }

    fun refreshPanel() {
        panel?.render()
    }

    fun openApp() {
        val ctx = service ?: return
        val intent = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { ctx.startActivity(intent) }
    }

    // ----- pinos -----

    fun showPoints(script: Script) {
        val svc = service ?: return
        val settings = Settings(svc)
        main.post {
            if (points == null) {
                points = PointOverlay(svc) { edited ->
                    // salva a posição corrigida; o Player usa o mesmo objeto do script
                    if (!br.com.tapflow.data.ScriptRepo(svc).save(edited)) {
                        toast(svc, "Falha ao salvar a posição do pino")
                    } else {
                        br.com.tapflow.data.TapLog.d("Pins", "posição salva para ${edited.id}")
                    }
                }
            }
            points?.bind(script, settings.pointOpacity, settings.showPoints)
        }
    }

    fun hidePoints() {
        pinEditing = false
        main.post {
            points?.setEditable(false)
            points?.hide()
            points = null
        }
    }

    val isPinEditing: Boolean get() = pinEditing
    val pinCanUndo: Boolean get() = points?.canUndo == true
    val pinSelectedCount: Int get() = points?.selectedCount ?: 0
    val pinMovableCount: Int get() = points?.movableCount ?: 0

    fun pinUndo() {
        main.post {
            val ok = points?.undo() == true
            service?.let { toast(it, if (ok) "Ajuste desfeito" else "Nada para desfazer") }
        }
    }

    fun pinSelectAll() {
        main.post { points?.selectAll() }
    }

    fun pinClearSelection() {
        main.post { points?.clearSelection() }
    }

    /**
     * Liga/desliga o ajuste dos pinos durante a execução. Ao ligar, pausa a execução
     * se necessário, mostra os pinos, torna-os arrastáveis e traz o painel para frente
     * (para o botão "Concluir ajuste" continuar acessível).
     */
    fun setPinEditMode(on: Boolean) {
        if (!on) {
            endPinEdit()
            return
        }
        val st = Player.state.value
        if (!st.running) {
            service?.let { toast(it, "Execute um script e pause para ajustar os pinos") }
            return
        }
        if (!st.paused) Player.pause()
        main.post {
            pinEditing = true
            points?.setVisible(true)
            points?.setEditable(true)
            panel?.bringToFront()
            service?.let { toast(it, "Arraste os pinos. Toque num pino para selecionar vários.") }
        }
    }

    /** Sai do modo de ajuste de pinos (chamado ao continuar, parar ou trocar de execução). */
    fun endPinEdit() {
        val wasEditing = pinEditing
        pinEditing = false
        main.post {
            points?.setEditable(false)
            if (wasEditing) {
                val show = Player.state.value.pointsVisible &&
                    (service?.let { Settings(it).showPoints } ?: true)
                points?.setVisible(show)
            }
        }
    }

    fun highlightPin(index: Int) {
        main.post { points?.highlight(index) }
    }

    fun setPointsVisible(visible: Boolean) {
        main.post { points?.setVisible(visible) }
    }

    // ----- gravação -----

    fun startRecording(
        onSaved: (br.com.tapflow.core.Script) -> Unit,
        baseScript: Script? = null,
        keepSteps: List<br.com.tapflow.core.Step> = emptyList()
    ) {
        val svc = service ?: return
        main.post {
            record?.finish()
            record = null
            hidePoints()
            if (panelShown) hidePanel()
            record = RecordOverlay(
                svc,
                onSaved = { script ->
                    if (Settings(svc).panelEnabled) showPanel()
                    onSaved(script)
                },
                captureTouches = !Settings(svc).eventRecording,
                baseScript = baseScript,
                keepSteps = keepSteps
            )
            record?.show()
        }
    }

    fun stopRecording() {
        main.post {
            record?.finish()
            record = null
        }
    }

    val isRecording: Boolean get() = record != null

    /** Mostra/oculta os pinos durante a gravação em andamento. */
    fun setRecordingPinsVisible(visible: Boolean) {
        main.post { record?.setPinsVisible(visible) }
    }

    // ----- utilidades -----

    fun toast(ctx: Context, msg: String) {
        if (Settings(ctx).silentMode) return
        main.post { Toast.makeText(ctx.applicationContext, msg, Toast.LENGTH_SHORT).show() }
    }

    fun hasOverlayPermission(ctx: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) AndroidSettings.canDrawOverlays(ctx) else true

    /** Tipo de janela: overlay de acessibilidade quando possível, senão overlay normal. */
    fun overlayType(): Int =
        if (service != null) WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    fun windowManager(ctx: Context): WindowManager =
        ctx.getSystemService(Context.WINDOW_SERVICE) as WindowManager

    fun addOverlay(ctx: Context, view: android.view.View, params: WindowManager.LayoutParams) {
        params.format = PixelFormat.TRANSLUCENT
        params.gravity = params.gravity or Gravity.TOP or Gravity.START
        windowManager(ctx).addView(view, params)
    }

    fun removeOverlay(ctx: Context, view: android.view.View) {
        runCatching { windowManager(ctx).removeViewImmediate(view) }
    }

    // ----- notificação -----

    private const val CH_ID = "tapflow_status"
    private const val NOTIF_ID = 4711

    fun showNotification(ctx: Context, scriptName: String) {
        if (!Settings(ctx).showNotification) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = android.app.NotificationChannel(
                CH_ID, "Execução", android.app.NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
            nm.createNotificationChannel(ch)
        }
        val open = android.app.PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, br.com.tapflow.ui.MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            android.app.PendingIntent.FLAG_IMMUTABLE
        )
        fun action(code: Int, action: String, label: String): android.app.Notification.Action {
            val pi = android.app.PendingIntent.getBroadcast(
                ctx, code,
                Intent(ctx, br.com.tapflow.receiver.ControlReceiver::class.java).setAction(action),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE
            )
            return android.app.Notification.Action.Builder(android.graphics.drawable.Icon.createWithResource(ctx, code), label, pi).build()
        }
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            android.app.Notification.Builder(ctx, CH_ID) else @Suppress("DEPRECATION") android.app.Notification.Builder(ctx)
        val notif = b.setSmallIcon(android.R.drawable.ic_media_play)
            .setContentTitle("TapFlow executando")
            .setContentText(scriptName)
            .setOngoing(true)
            .setContentIntent(open)
            .addAction(action(android.R.drawable.ic_media_pause, br.com.tapflow.receiver.ControlReceiver.ACTION_PAUSE, "Pausar"))
            .addAction(action(android.R.drawable.ic_menu_edit, br.com.tapflow.receiver.ControlReceiver.ACTION_EDIT_PINS, "Ajustar"))
            .addAction(action(android.R.drawable.ic_menu_view, br.com.tapflow.receiver.ControlReceiver.ACTION_POINTS, "Cliques"))
            .addAction(action(android.R.drawable.ic_menu_close_clear_cancel, br.com.tapflow.receiver.ControlReceiver.ACTION_STOP, "Parar"))
            .build()
        runCatching { nm.notify(NOTIF_ID, notif) }
    }

    fun hideNotification(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        runCatching { nm.cancel(NOTIF_ID) }
    }

    fun panelStateFromPlayer(): PanelState = PanelState(
        running = Player.state.value.running,
        paused = Player.state.value.paused,
        index = Player.state.value.index,
        total = Player.state.value.total,
        pointsVisible = Player.state.value.pointsVisible,
        scriptName = Player.state.value.scriptName
    )
}
