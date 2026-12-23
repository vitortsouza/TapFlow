package br.com.tapflow.ui

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import br.com.tapflow.access.TapService
import br.com.tapflow.core.Script
import br.com.tapflow.core.ScriptValidator
import br.com.tapflow.core.Schedule
import br.com.tapflow.core.Step
import br.com.tapflow.core.StepType
import br.com.tapflow.core.Trigger
import br.com.tapflow.data.ScriptRepo
import br.com.tapflow.receiver.Scheduler
import br.com.tapflow.overlay.Overlays
import br.com.tapflow.playback.Player

/** Editor de passos: arrastar para reordenar, tocar para editar, pínos e teste. */
class EditorActivity : Activity() {

    companion object {
        const val EXTRA_ID = "scriptId"
    }

    private lateinit var repo: ScriptRepo
    private lateinit var script: Script
    private lateinit var list: RecyclerView
    private lateinit var titleView: TextView
    private lateinit var subView: TextView
    private val adapter = StepAdapter()
    private lateinit var touchHelper: ItemTouchHelper
    private var pinsOn = false
    private lateinit var pinsBtn: TextView
    private var stepDialog: AlertDialog? = null
    private val undoStack = ArrayDeque<String>()
    private val redoStack = ArrayDeque<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repo = ScriptRepo(this)
        val id = intent.getStringExtra(EXTRA_ID)
        val loaded = id?.let { repo.get(it) }
        if (loaded == null) {
            finish()
            return
        }
        script = loaded
        build()
    }

    override fun onResume() {
        super.onResume()
        val fresh = repo.get(script.id)
        if (fresh != null) script = fresh
        adapter.notifyDataSetChanged()
        updateHeader()
    }

    private fun build() {
        window.statusBarColor = Ui.BG
        window.navigationBarColor = Ui.BG

        val rootView = Ui.column(this).apply {
            setBackgroundColor(Ui.BG)
            setPadding(Ui.dp(this@EditorActivity, 14f), Ui.dp(this@EditorActivity, 22f),
                Ui.dp(this@EditorActivity, 14f), Ui.dp(this@EditorActivity, 18f))
        }
        setContentView(rootView)

        // cabeçalho
        val header = Ui.row(this)
        val back = Ui.tv(this, "‹", 28f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Voltar"
            setOnClickListener { finish() }
        }
        header.addView(back, LinearLayout.LayoutParams(Ui.dp(this@EditorActivity, 48f), Ui.dp(this@EditorActivity, 48f)))
        val titleCol = Ui.column(this)
        titleView = Ui.tv(this, script.name, 18f, Ui.FG, true)
        subView = Ui.tv(this, script.summaryLine(), 12f, Ui.MUTED)
        titleCol.addView(titleView)
        titleCol.addView(subView)
        titleCol.isClickable = true
        titleCol.setOnClickListener { rename() }
        header.addView(titleCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val undoBtn = Ui.tv(this, "↶", 20f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Desfazer"
            setOnClickListener { undo() }
        }
        header.addView(undoBtn, LinearLayout.LayoutParams(Ui.dp(this@EditorActivity, 48f), Ui.dp(this@EditorActivity, 48f)))
        val redoBtn = Ui.tv(this, "↷", 20f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Refazer"
            setOnClickListener { redo() }
        }
        header.addView(redoBtn, LinearLayout.LayoutParams(Ui.dp(this@EditorActivity, 48f), Ui.dp(this@EditorActivity, 48f)))
        val play = Ui.tv(this, "▶", 16f, Ui.BG, true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(Ui.ACCENT, 20f, this@EditorActivity)
            isClickable = true
            contentDescription = "Testar script"
            setOnClickListener { test() }
        }
        header.addView(play, LinearLayout.LayoutParams(Ui.dp(this@EditorActivity, 48f), Ui.dp(this@EditorActivity, 48f)))
        val moreBtn = Ui.tv(this, "⋮", 20f, Ui.FG, true).apply {
            gravity = Gravity.CENTER
            isClickable = true
            contentDescription = "Mais opções"
            setOnClickListener { scriptMenu() }
        }
        header.addView(moreBtn, LinearLayout.LayoutParams(Ui.dp(this@EditorActivity, 48f), Ui.dp(this@EditorActivity, 48f)))
        rootView.addView(header, Ui.matchWrap())
        rootView.addView(Ui.spacer(this, 10f))

        // lista de passos
        list = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@EditorActivity)
            adapter = this@EditorActivity.adapter
            setBackgroundColor(0x00000000)
            clipToPadding = false
            setPadding(0, 0, 0, Ui.dp(this@EditorActivity, 8f))
        }
        touchHelper = ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(
            ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0
        ) {
            override fun onMove(
                recyclerView: RecyclerView,
                viewHolder: RecyclerView.ViewHolder,
                target: RecyclerView.ViewHolder
            ): Boolean {
                val from = viewHolder.bindingAdapterPosition
                val to = target.bindingAdapterPosition
                if (from < 0 || to < 0 || from >= script.steps.size || to >= script.steps.size) return false
                if (from != to) pushUndo()
                val moved = script.steps.removeAt(from)
                script.steps.add(to, moved)
                adapter.notifyItemMoved(from, to)
                return true
            }

            override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) = Unit

            override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
                super.clearView(recyclerView, viewHolder)
                saveScript()
                updateHeader()
            }

            override fun isLongPressDragEnabled(): Boolean = false
        })
        touchHelper.attachToRecyclerView(list)
        rootView.addView(list, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // ações
        val actions = Ui.row(this)
        actions.addView(Ui.btn(this, "＋ Passo") { addStep() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(Ui.tv(this, " ", 4f))
        actions.addView(Ui.btn(this, "● Gravar mais") { recordMore() }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        actions.addView(Ui.tv(this, " ", 4f))
        pinsBtn = Ui.btn(this, pinLabel()) { togglePins() }
        actions.addView(pinsBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        rootView.addView(Ui.spacer(this, 10f))
        rootView.addView(actions, Ui.matchWrap())
        rootView.addView(Ui.spacer(this, 6f))
        rootView.addView(Ui.tv(this, "Toque em um passo para editar · arraste pelo ≡ para reordenar", 11f, Ui.MUTED))

        updateHeader()
    }

    private fun updateHeader() {
        titleView.text = script.name
        val extras = buildString {
            val t = script.trigger
            if (t != null && t.type != "none" && t.value.isNotBlank()) {
                append(" · gatilho ") 
                append(if (t.type == "viewId") "ID" else "texto")
            }
            val s = script.schedule
            if (s != null && s.enabled) append(" · %02d:%02d".format(s.hour, s.minute))
            if (script.targetPackage.isNotBlank()) {
                append(" · abre ")
                append(AppPicker.labelFor(this@EditorActivity, script.targetPackage))
            }
        }
        subView.text = script.summaryLine() + extras
    }

    override fun onDestroy() {
        stepDialog?.dismiss()
        stepDialog = null
        super.onDestroy()
    }

    private fun rename() {
        val input = EditText(this).apply {
            setText(script.name)
            setTextColor(Ui.FG)
            setPadding(Ui.dp(this@EditorActivity, 12f), Ui.dp(this@EditorActivity, 10f),
                Ui.dp(this@EditorActivity, 12f), Ui.dp(this@EditorActivity, 10f))
        }
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Nome do script")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val n = input.text.toString().trim()
                if (n.isNotEmpty()) {
                    script.name = n
                    saveScript()
                    updateHeader()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun scriptMenu() {
        val items = arrayOf(
            "Configurar execução", "Pré-visualizar pinos", "↶ Desfazer", "↷ Refazer",
            "Compartilhar", "Exportar arquivo", "Duplicar", "Excluir"
        )
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle(script.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> execOptions()
                    1 -> previewPins()
                    2 -> undo()
                    3 -> redo()
                    4 -> share()
                    5 -> exportFile()
                    6 -> {
                        val copy = repo.duplicate(script)
                        finish()
                        startActivity(intent.putExtra(EXTRA_ID, copy.id))
                    }
                    7 -> confirmDelete()
                }
            }
            .show()
    }

    private fun previewPins() {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            return
        }
        ScriptValidator.validate(script) { repo.get(it) }?.let { msg ->
            Overlays.toast(this, "Corrija: $msg")
            return
        }
        Player.preview(this, script)
    }

    /** Salva o script atual e avisa se a escrita em disco falhar. */
    private fun saveScript(): Boolean {
        val ok = repo.save(script, markDirty = true)
        if (!ok) Overlays.toast(this, "Falha ao salvar o script")
        return ok
    }

    /** Guarda o estado atual (JSON) antes de uma alteração; mantém as 20 últimas. */
    private fun pushUndo() {
        val json = script.toJson().toString()
        if (undoStack.lastOrNull() == json) return
        undoStack.addLast(json)
        while (undoStack.size > 20) undoStack.removeFirst()
        redoStack.clear()
    }

    private fun undo() {
        val previous = undoStack.removeLastOrNull()
        if (previous == null) {
            Overlays.toast(this, "Nada para desfazer")
            return
        }
        redoStack.addLast(script.toJson().toString())
        restore(previous)
    }

    private fun redo() {
        val next = redoStack.removeLastOrNull()
        if (next == null) {
            Overlays.toast(this, "Nada para refazer")
            return
        }
        undoStack.addLast(script.toJson().toString())
        restore(next)
    }

    private fun restore(json: String) {
        val restored = runCatching { Script.fromJson(org.json.JSONObject(json)) }.getOrNull() ?: return
        restored.id = script.id
        script = restored
        saveScript()
        adapter.notifyDataSetChanged()
        updateHeader()
    }

    private fun share() {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, repo.exportText(script))
            putExtra(Intent.EXTRA_SUBJECT, "TapFlow · ${script.name}")
        }
        runCatching { startActivity(Intent.createChooser(intent, "Compartilhar script")) }
    }

    private fun exportFile() {
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "tapflow-${script.name.replace(' ', '-')}.json")
        }
        runCatching { startActivityForResult(intent, 700) }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 700 && resultCode == RESULT_OK && data?.data != null) {
            runCatching {
                contentResolver.openOutputStream(data.data!!)?.use { out ->
                    out.write(repo.exportText(script).toByteArray())
                }
                Overlays.toast(this, "Arquivo salvo")
            }.onFailure { Overlays.toast(this, "Falha ao salvar") }
        }
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Excluir “${script.name}”?")
            .setPositiveButton("Excluir") { _, _ ->
                repo.delete(script.id)
                finish()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun execOptions() {
        val ctx = this
        val col = Ui.column(ctx).apply {
            setPadding(Ui.dp(ctx, 16f), Ui.dp(ctx, 8f), Ui.dp(ctx, 16f), Ui.dp(ctx, 4f))
        }
        val delayField = numericField("Intervalo (ms)", script.delayMs)
        col.addView(Ui.tv(ctx, "Intervalo entre ciclos (ms)", 12f, Ui.MUTED))
        col.addView(delayField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val repeatField = numericField("Repetições", script.repeat.toLong())
        col.addView(Ui.tv(ctx, "Repetições (0 = infinito)", 12f, Ui.MUTED))
        col.addView(repeatField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val jitterField = numericField("Variação de tempo (%)", script.jitterTimePct.toLong())
        col.addView(Ui.tv(ctx, "Variação de tempo (%) · 0–40", 12f, Ui.MUTED))
        col.addView(jitterField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val jitterPosField = numericField("Variação de posição (px)", script.jitterPosPx.toLong())
        col.addView(Ui.tv(ctx, "Variação de posição (px) · 0–40", 12f, Ui.MUTED))
        col.addView(jitterPosField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 10f))
        var targetBtn: android.widget.TextView? = null
        targetBtn = Ui.btn(ctx, "App alvo: ${AppPicker.labelFor(ctx, script.targetPackage)}") {
            AppPicker.show(this, script.targetPackage) { app ->
                script.targetPackage = app?.packageName ?: ""
                saveScript()
                updateHeader()
                targetBtn?.text = "App alvo: ${AppPicker.labelFor(ctx, script.targetPackage)}"
            }
        }
        col.addView(targetBtn, Ui.matchWrap())
        col.addView(Ui.tv(ctx, "Ao rodar, o TapFlow abre este app e só começa os passos quando ele estiver na tela.", 11f, Ui.MUTED), Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val autoRunBox = android.widget.CheckBox(ctx).apply {
            text = "Rodar sozinho ao abrir o app alvo"
            isChecked = script.autoRun
            setTextColor(Ui.FG)
            buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
        }
        col.addView(autoRunBox, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        col.addView(Ui.btn(ctx, triggerLabel()) { triggerDialog() }, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        col.addView(Ui.btn(ctx, scheduleLabel()) { scheduleDialog() }, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 6f))
        col.addView(Ui.tv(ctx, "Gatilho roda o script quando o texto/ID aparece. Agendamento roda no horário escolhido (precisa de acessibilidade ativa).", 11f, Ui.MUTED), Ui.matchWrap())

        AlertDialog.Builder(ctx, Ui.dialogTheme())
            .setTitle("Execução")
            .setView(col)
            .setPositiveButton("Salvar") { _, _ ->
                script.delayMs = delayField.text.toString().toLongOrNull()?.coerceIn(0L, 120000L) ?: script.delayMs
                script.repeat = repeatField.text.toString().toIntOrNull()?.coerceIn(0, 100000) ?: script.repeat
                script.jitterTimePct = jitterField.text.toString().toIntOrNull()?.coerceIn(0, 40) ?: script.jitterTimePct
                script.jitterPosPx = jitterPosField.text.toString().toIntOrNull()?.coerceIn(0, 40) ?: script.jitterPosPx
                script.autoRun = autoRunBox.isChecked
                saveScript()
                updateHeader()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun triggerLabel(): String {
        val t = script.trigger
        return when {
            t == null || t.type == "none" -> "Gatilho: nenhum"
            t.type == "viewId" -> "Gatilho: ID “${t.value}”"
            t.type == "notification" -> "Gatilho: notificação “${t.value}”"
            else -> "Gatilho: texto “${t.value}”"
        }
    }

    private fun scheduleLabel(): String {
        val s = script.schedule
        return if (s != null && s.enabled) "Agendado: %02d:%02d".format(s.hour, s.minute) else "Agendar diariamente: não"
    }

    private fun triggerDialog() {
        val options = arrayOf("Nenhum", "Texto de botão", "ID de view", "Texto de notificação")
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Gatilho")
            .setItems(options) { _, which ->
                if (which == 0) {
                    script.trigger = null
                    saveScript()
                    updateHeader()
                    return@setItems
                }
                val type = when (which) {
                    1 -> "text"
                    2 -> "viewId"
                    else -> "notification"
                }
                triggerForm(type)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun triggerForm(type: String) {
        val ctx = this
        val col = Ui.column(ctx).apply {
            setPadding(Ui.dp(ctx, 16f), Ui.dp(ctx, 8f), Ui.dp(ctx, 16f), Ui.dp(ctx, 4f))
        }
        val valueField = android.widget.EditText(ctx).apply {
            setText(script.trigger?.takeIf { it.type == type }?.value ?: "")
            hint = when (type) {
                "viewId" -> "com.app:id/botao"
                "notification" -> "palavra na notificação"
                else -> "texto do botão"
            }
            setTextColor(Ui.FG)
            setHintTextColor(Ui.MUTED)
        }
        col.addView(Ui.tv(ctx, "Texto/ID", 12f, Ui.MUTED))
        col.addView(valueField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val pkgField = android.widget.EditText(ctx).apply {
            setText(script.trigger?.packageName.orEmpty())
            hint = "pacote do app (opcional)"
            setTextColor(Ui.FG)
            setHintTextColor(Ui.MUTED)
        }
        col.addView(Ui.tv(ctx, "Restringir a um app (opcional)", 12f, Ui.MUTED))
        col.addView(pkgField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val once = android.widget.CheckBox(ctx).apply {
            text = "Rodar uma vez só"
            isChecked = script.trigger?.once == true
            setTextColor(Ui.FG)
            buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
        }
        col.addView(once, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 6f))
        col.addView(Ui.tv(ctx, "Dica: abra o app alvo com o gatilho ativo; o script roda quando o botão aparecer.", 11f, Ui.MUTED), Ui.matchWrap())

        AlertDialog.Builder(ctx, Ui.dialogTheme())
            .setTitle("Gatilho")
            .setView(col)
            .setPositiveButton("Salvar") { _, _ ->
                val value = valueField.text.toString().trim()
                if (value.isBlank()) {
                    Overlays.toast(ctx, "Informe o texto ou ID")
                    return@setPositiveButton
                }
                script.trigger = Trigger(
                    type = type,
                    value = value,
                    packageName = pkgField.text.toString().trim(),
                    once = once.isChecked
                )
                saveScript()
                updateHeader()
                Overlays.toast(ctx, "Gatilho salvo")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun scheduleDialog() {
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Agendamento")
            .setItems(arrayOf("Desativar", "Definir horário")) { _, which ->
                if (which == 0) {
                    script.schedule = Schedule(enabled = false)
                    saveScript()
                    Scheduler.cancel(this, script.id)
                    updateHeader()
                    return@setItems
                }
                val s = script.schedule
                android.app.TimePickerDialog(
                    this,
                    { _, hour, minute ->
                        val sched = Schedule(hour, minute, true)
                        script.schedule = sched
                        saveScript()
                        Scheduler.scheduleNext(this, script)
                        updateHeader()
                        Overlays.toast(this, "Agendado para %02d:%02d".format(hour, minute))
                    },
                    s?.hour ?: 8,
                    s?.minute ?: 0,
                    true
                ).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    /** P1: repetir o passo N vezes com deslocamento (padrão “grade”). */
    private fun duplicateWithOffset(index: Int) {
        val ctx = this
        val col = Ui.column(ctx).apply { setPadding(Ui.dp(ctx, 16f), Ui.dp(ctx, 8f), Ui.dp(ctx, 16f), Ui.dp(ctx, 4f)) }
        val countField = numericField("Quantidade", 3)
        col.addView(Ui.tv(ctx, "Quantas cópias (1–20)", 12f, Ui.MUTED))
        col.addView(countField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val dxField = numericField("Deslocamento X (%)", 10)
        col.addView(Ui.tv(ctx, "Deslocamento X em % da tela", 12f, Ui.MUTED))
        col.addView(dxField, Ui.matchWrap())
        col.addView(Ui.spacer(ctx, 8f))
        val dyField = numericField("Deslocamento Y (%)", 0)
        col.addView(Ui.tv(ctx, "Deslocamento Y em % da tela", 12f, Ui.MUTED))
        col.addView(dyField, Ui.matchWrap())

        AlertDialog.Builder(ctx, Ui.dialogTheme())
            .setTitle("Repetir com deslocamento")
            .setView(col)
            .setPositiveButton("Criar") { _, _ ->
                pushUndo()
                val count = (countField.text.toString().toIntOrNull() ?: 3).coerceIn(1, 20)
                val dx = (dxField.text.toString().toFloatOrNull() ?: 10f) / 100f
                val dy = (dyField.text.toString().toFloatOrNull() ?: 0f) / 100f
                val base = script.steps[index]
                for (i in 1..count) {
                    val copy = base.copyDeep()
                    copy.x = (base.x + dx * i).coerceIn(0f, 1f)
                    copy.y = (base.y + dy * i).coerceIn(0f, 1f)
                    copy.x2 = (base.x2 + dx * i).coerceIn(0f, 1f)
                    copy.y2 = (base.y2 + dy * i).coerceIn(0f, 1f)
                    // o swipe executa por path, então o caminho também precisa andar
                    offsetPath(copy.path, dx * i, dy * i)
                    offsetPath(copy.path2, dx * i, dy * i)
                    script.steps.add(index + i, copy)
                }
                saveScript()
                adapter.notifyDataSetChanged()
                updateHeader()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun test() {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            return
        }
        if (script.steps.isEmpty()) {
            Overlays.toast(this, "Adicione um passo primeiro")
            return
        }
        ScriptValidator.validate(script) { repo.get(it) }?.let { msg ->
            Overlays.toast(this, "Corrija: $msg")
            return
        }
        setPins(false)
        Player.start(this, script)
        moveTaskToBack(true)
    }

    private fun pinLabel(): String = if (pinsOn) "👁 Pinos ✓" else "👁 Pinos"

    private fun setPins(on: Boolean) {
        pinsOn = on
        if (::pinsBtn.isInitialized) pinsBtn.text = pinLabel()
        if (on) {
            if (TapService.isConnected) Overlays.showPoints(script)
            else Overlays.toast(this, "Pinos precisam da acessibilidade ativa")
        } else {
            Overlays.hidePoints()
        }
    }

    private fun offsetPath(path: MutableList<Float>, dx: Float, dy: Float) {
        var i = 0
        while (i + 1 < path.size) {
            path[i] = (path[i] + dx).coerceIn(0f, 1f)
            path[i + 1] = (path[i + 1] + dy).coerceIn(0f, 1f)
            i += 2
        }
    }

    private fun pickScript(onPick: (br.com.tapflow.core.Script?) -> Unit) {
        val scripts = repo.list().filter { it.id != script.id }
        if (scripts.isEmpty()) {
            Overlays.toast(this, "Nenhum outro script")
            onPick(null)
            return
        }
        val labels = scripts.map { it.name }.toTypedArray()
        val dlg = AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Executar script")
            .setItems(labels) { _, which -> onPick(scripts[which]) }
            .setNegativeButton("Cancelar") { _, _ -> onPick(null) }
            .create()
        dlg.setOnCancelListener { onPick(null) }
        dlg.show()
    }

    private fun scriptName(id: String): String =
        repo.get(id)?.name ?: if (id.isBlank()) "nenhum" else id

    private fun togglePins() {
        setPins(!pinsOn)
    }

    private fun recordMore() {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            return
        }
        Overlays.startRecording(onSaved = { rec ->
            runOnUiThread {
                pushUndo()
                script.steps.addAll(rec.steps)
                saveScript()
                adapter.notifyDataSetChanged()
                updateHeader()
                Overlays.toast(this, "${rec.steps.size} passos adicionados")
            }
        })
        Overlays.toast(this, "Abra o app e toque…")
        moveTaskToBack(true)
    }

    /**
     * Regrava o script a partir do passo [index]: mantém os passos anteriores e
     * substitui este e os seguintes pelo que for gravado agora.
     */
    private fun recordFrom(index: Int) {
        if (!TapService.isConnected) {
            Overlays.toast(this, "Ative a acessibilidade primeiro")
            return
        }
        val step = script.steps.getOrNull(index) ?: return
        if (step.type == StepType.LOOP_START || step.type == StepType.LOOP_END) {
            Overlays.toast(this, "Escolha um passo comum para regravar daqui")
            return
        }
        val id = script.id
        val base = script.copyDeep()
        val keep = script.steps.take(index).map { it.copyDeep() }
        pushUndo()
        Overlays.startRecording(
            onSaved = { saved ->
                runOnUiThread {
                    if (saved.id == id) {
                        repo.get(id)?.let { fresh -> script = fresh }
                        adapter.notifyDataSetChanged()
                        updateHeader()
                        Overlays.toast(this, "Regravado a partir do passo ${index + 1} · ${saved.steps.size} passos")
                    }
                }
            },
            baseScript = base,
            keepSteps = keep
        )
        Overlays.toast(this, "Abra o app e toque…")
        moveTaskToBack(true)
    }

    private fun addStep() {
        val items = arrayOf(
            "Toque no centro", "Toque longo no centro", "Deslizar", "Deslizar 2 dedos",
            "Espera", "Executar script", "Loop (repetir trecho)"
        )
        AlertDialog.Builder(this, Ui.dialogTheme())
            .setTitle("Novo passo")
            .setItems(items) { _, which ->
                if (which == 6) {
                    pushUndo()
                    val start = Step(type = StepType.LOOP_START, repeat = 2, delayMs = 0)
                    val end = Step(type = StepType.LOOP_END, delayMs = 0)
                    script.steps.add(start)
                    script.steps.add(end)
                    saveScript()
                    adapter.notifyDataSetChanged()
                    updateHeader()
                    showStepDialog(script.steps.size - 2)
                    return@setItems
                }
                if (which == 5) {
                    pickScript { target ->
                        if (target == null) return@pickScript
                        pushUndo()
                        val step = Step(type = StepType.RUN_SCRIPT, scriptId = target.id, repeat = 1, delayMs = 500)
                        script.steps.add(step)
                        saveScript()
                        adapter.notifyItemInserted(script.steps.size - 1)
                        updateHeader()
                        showStepDialog(script.steps.size - 1)
                    }
                    return@setItems
                }
                pushUndo()
                val step = Step()
                step.x = 0.5f
                step.y = 0.5f
                step.x2 = 0.5f
                step.y2 = 0.3f
                step.delayMs = 500
                when (which) {
                    0 -> step.type = StepType.TAP
                    1 -> {
                        step.type = StepType.LONG_PRESS
                        step.holdMs = 800
                    }
                    2 -> step.type = StepType.SWIPE
                    3 -> {
                        step.type = StepType.SWIPE
                        step.fingers = 2
                        step.path = mutableListOf(0.4f, 0.7f, 0.4f, 0.3f)
                        step.path2 = mutableListOf(0.6f, 0.7f, 0.6f, 0.3f)
                    }
                    4 -> step.type = StepType.WAIT
                }
                script.steps.add(step)
                saveScript()
                adapter.notifyItemInserted(script.steps.size - 1)
                updateHeader()
                showStepDialog(script.steps.size - 1)
            }
            .show()
    }

    private fun numericField(label: String, value: Long): EditText {
        val ctx = this
        return EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
            setText(value.toString())
            setTextColor(Ui.FG)
            hint = label
            setHintTextColor(Ui.MUTED)
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
        }
    }

    private fun chip(label: String, active: Boolean, onClick: () -> Unit): TextView =
        Ui.tv(this, label, 12f, if (active) Ui.BG else Ui.FG, true).apply {
            gravity = Gravity.CENTER
            background = Ui.rounded(if (active) Ui.ACCENT else Ui.CARD2, 14f, this@EditorActivity)
            setPadding(Ui.dp(this@EditorActivity, 10f), Ui.dp(this@EditorActivity, 7f),
                Ui.dp(this@EditorActivity, 10f), Ui.dp(this@EditorActivity, 7f))
            isClickable = true
            setOnClickListener { onClick() }
        }

    private fun showStepDialog(index: Int) {
        if (index !in script.steps.indices) return
        // trocar o tipo reabre o diálogo: fecha o anterior para não empilhar janelas
        stepDialog?.dismiss()
        stepDialog = null
        val step = script.steps[index]
        val ctx = this
        val isLoop = step.type == StepType.LOOP_START || step.type == StepType.LOOP_END
        val content = Ui.column(ctx).apply {
            setPadding(Ui.dp(ctx, 16f), Ui.dp(ctx, 6f), Ui.dp(ctx, 16f), Ui.dp(ctx, 4f))
        }

        if (step.type == StepType.LOOP_END) {
            content.addView(Ui.tv(ctx,
                "Fim do loop. O trecho entre “Início do loop” e “Fim do loop” repete as vezes configuradas no início.",
                13f, Ui.MUTED), Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 8f))
        } else if (step.type == StepType.LOOP_START) {
            content.addView(Ui.tv(ctx,
                "Início do loop. Os passos até o “Fim do loop” repetem a quantidade abaixo. Passos antes e depois do loop rodam uma vez.",
                13f, Ui.MUTED), Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 8f))
        } else {
            // tipo
            val typeRow = Ui.row(ctx)
            val types = listOf(
                StepType.TAP to "Toque",
                StepType.LONG_PRESS to "Longo",
                StepType.SWIPE to "Deslizar",
                StepType.WAIT to "Espera",
                StepType.RUN_SCRIPT to "Script"
            )
            types.forEach { (type, label) ->
                typeRow.addView(chip(label, step.type == type) {
                    pushUndo()
                    if (type == StepType.RUN_SCRIPT) {
                        if (step.scriptId.isBlank()) {
                            pickScript { target ->
                                if (target != null) {
                                    step.scriptId = target.id
                                    step.type = StepType.RUN_SCRIPT
                                    if (step.repeat < 1) step.repeat = 1
                                    saveScript()
                                    adapter.notifyItemChanged(index)
                                    showStepDialog(index)
                                }
                            }
                            return@chip
                        }
                    }
                    step.type = type
                    if (type == StepType.LONG_PRESS && step.holdMs < 400) step.holdMs = 800
                    if (type == StepType.SWIPE && step.durationMs < 80) step.durationMs = 240
                    if (type == StepType.RUN_SCRIPT && step.repeat < 1) step.repeat = 1
                    saveScript()
                    adapter.notifyItemChanged(index)
                    showStepDialog(index)
                })
                typeRow.addView(Ui.tv(ctx, " ", 4f))
            }
            content.addView(typeRow, Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 12f))
        }

        // mapa
        if (!isLoop && step.type != StepType.WAIT && step.type != StepType.RUN_SCRIPT) {
            val map = MiniMapView(ctx).apply {
                startX = step.x
                startY = step.y
                endX = step.x2
                endY = step.y2
                hasEnd = step.type == StepType.SWIPE
                aspect = scriptAspect()
                onChange = {
                    step.x = startX
                    step.y = startY
                    step.x2 = endX
                    step.y2 = endY
                }
            }
            content.addView(map, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                Ui.dp(ctx, 240f)))
            content.addView(Ui.spacer(ctx, 10f))
        }

        var repeatField: EditText? = null
        if (step.type == StepType.RUN_SCRIPT) {
            val name = scriptName(step.scriptId)
            val changeBtn = Ui.btn(ctx, "Script: $name") {
                pickScript { target ->
                    if (target != null) {
                        pushUndo()
                        step.scriptId = target.id
                        saveScript()
                        adapter.notifyItemChanged(index)
                        showStepDialog(index)
                    }
                }
            }
            content.addView(changeBtn, Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 8f))
            content.addView(Ui.tv(ctx, "Repetições do script (1 = uma vez)", 12f, Ui.MUTED))
            repeatField = numericField("Repetições", step.repeat.toLong())
            content.addView(repeatField, Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 8f))
        } else if (step.type == StepType.LOOP_START) {
            content.addView(Ui.tv(ctx, "Repetições do trecho em loop (1 = uma vez)", 12f, Ui.MUTED))
            repeatField = numericField("Repetições", step.repeat.toLong())
            content.addView(repeatField, Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 8f))
        }

        var delayField: EditText? = null
        if (!isLoop) {
            delayField = numericField("Atraso antes (ms)", step.delayMs)
            content.addView(Ui.tv(ctx, "Atraso antes (ms)", 12f, Ui.MUTED))
            content.addView(delayField, Ui.matchWrap())
        }

        // espera inteligente: aguarda um texto ou ID aparecer antes do gesto
        var waitTextField: EditText? = null
        var waitIdBox: android.widget.CheckBox? = null
        var waitTimeoutField: EditText? = null
        if (step.type == StepType.TAP || step.type == StepType.LONG_PRESS || step.type == StepType.SWIPE) {
            content.addView(Ui.spacer(ctx, 8f))
            content.addView(Ui.tv(ctx,
                "Espera inteligente (opcional): aguarda o texto/ID aparecer antes de agir. Deixe vazio para desligar.",
                12f, Ui.MUTED), Ui.matchWrap())
            content.addView(Ui.spacer(ctx, 4f))
            waitTextField = EditText(ctx).apply {
                setText(step.waitText)
                hint = "texto do botão ou ID da view"
                setTextColor(Ui.FG)
                setHintTextColor(Ui.MUTED)
                setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
            }
            content.addView(waitTextField, Ui.matchWrap())
            waitIdBox = android.widget.CheckBox(ctx).apply {
                text = "É um ID de view (com.app:id/botao)"
                isChecked = step.waitKind == "viewId"
                setTextColor(Ui.FG)
                buttonTintList = android.content.res.ColorStateList.valueOf(Ui.ACCENT)
            }
            content.addView(waitIdBox, Ui.matchWrap())
            waitTimeoutField = numericField("Tempo máximo (ms)", step.waitTimeoutMs.takeIf { it > 0L } ?: 5000L)
            content.addView(Ui.tv(ctx, "Tempo máximo de espera (ms) · 100–60000", 12f, Ui.MUTED))
            content.addView(waitTimeoutField, Ui.matchWrap())
        }

        var xField: EditText? = null
        var yField: EditText? = null
        var x2Field: EditText? = null
        var y2Field: EditText? = null
        if (!isLoop && step.type != StepType.RUN_SCRIPT && step.type != StepType.WAIT) {
            content.addView(Ui.spacer(ctx, 8f))
            val row = Ui.row(ctx)
            xField = decimalField("X %", step.x * 100f)
            yField = decimalField("Y %", step.y * 100f)
            row.addView(xField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(Ui.tv(ctx, " ", 6f))
            row.addView(yField, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            content.addView(Ui.tv(ctx, "Posição em % da tela (0–100)", 12f, Ui.MUTED))
            content.addView(row, Ui.matchWrap())
            if (step.type == StepType.SWIPE) {
                content.addView(Ui.spacer(ctx, 6f))
                val row2 = Ui.row(ctx)
                x2Field = decimalField("X2 %", step.x2 * 100f)
                y2Field = decimalField("Y2 %", step.y2 * 100f)
                row2.addView(x2Field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                row2.addView(Ui.tv(ctx, " ", 6f))
                row2.addView(y2Field, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                content.addView(Ui.tv(ctx, "Fim do deslize em % da tela", 12f, Ui.MUTED))
                content.addView(row2, Ui.matchWrap())
            }
        }

        var durationField: EditText? = null
        if (step.type == StepType.TAP || step.type == StepType.LONG_PRESS) {
            content.addView(Ui.spacer(ctx, 8f))
            content.addView(Ui.tv(ctx, "Duração do toque (ms)", 12f, Ui.MUTED))
            durationField = numericField("Duração (ms)", step.holdMs)
            content.addView(durationField, Ui.matchWrap())
        } else if (step.type == StepType.SWIPE) {
            content.addView(Ui.spacer(ctx, 8f))
            content.addView(Ui.tv(ctx, "Duração do deslize (ms)", 12f, Ui.MUTED))
            durationField = numericField("Duração (ms)", step.durationMs)
            content.addView(durationField, Ui.matchWrap())
        }

        val dialog = AlertDialog.Builder(ctx, Ui.dialogTheme())
            .setTitle("Passo ${index + 1} · ${step.summary()}")
            .setView(android.widget.ScrollView(ctx).apply { addView(content) })
            .setPositiveButton("Salvar", null)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Mais", null)
            .create()
        stepDialog = dialog
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                pushUndo()
                delayField?.let { f ->
                    step.delayMs = f.text.toString().toLongOrNull()?.coerceIn(0L, 60000L) ?: step.delayMs
                }
                waitTextField?.let { f ->
                    val value = f.text.toString().trim()
                    step.waitText = value
                    step.waitKind = if (waitIdBox?.isChecked == true) "viewId" else "text"
                    step.waitTimeoutMs = if (value.isEmpty()) 0L else {
                        (waitTimeoutField?.text?.toString()?.toLongOrNull() ?: 5000L).coerceIn(100L, 60000L)
                    }
                }
                durationField?.let { f ->
                    val v = f.text.toString().toLongOrNull()
                    if (v != null) {
                        if (step.type == StepType.SWIPE) step.durationMs = v.coerceIn(40L, 5000L)
                        else step.holdMs = v.coerceIn(20L, 10000L)
                    }
                }
                repeatField?.let { f ->
                    val v = f.text.toString().toIntOrNull()
                    if (v != null) step.repeat = v.coerceIn(1, 100_000)
                }
                xField?.let { f ->
                    f.text.toString().toFloatOrNull()?.let { v -> step.x = (v / 100f).coerceIn(0f, 1f) }
                }
                yField?.let { f ->
                    f.text.toString().toFloatOrNull()?.let { v -> step.y = (v / 100f).coerceIn(0f, 1f) }
                }
                x2Field?.let { f ->
                    f.text.toString().toFloatOrNull()?.let { v -> step.x2 = (v / 100f).coerceIn(0f, 1f) }
                }
                y2Field?.let { f ->
                    f.text.toString().toFloatOrNull()?.let { v -> step.y2 = (v / 100f).coerceIn(0f, 1f) }
                }
                syncSwipePath(step)
                saveScript()
                adapter.notifyDataSetChanged()
                updateHeader()
                dialog.dismiss()
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val items = arrayOf(
                    "Duplicar passo", "Inserir espera depois", "Criar loop ao redor",
                    "Repetir com deslocamento", "Regravar a partir deste passo", "Excluir passo"
                )
                AlertDialog.Builder(ctx, Ui.dialogTheme()).setItems(items) { _, which ->
                    when (which) {
                        0 -> {
                            pushUndo()
                            script.steps.add(index + 1, step.copyDeep())
                            saveScript()
                            adapter.notifyItemInserted(index + 1)
                        }
                        1 -> {
                            pushUndo()
                            val w = Step(type = StepType.WAIT, delayMs = 1000)
                            script.steps.add(index + 1, w)
                            saveScript()
                            adapter.notifyItemInserted(index + 1)
                        }
                        2 -> {
                            if (step.type == StepType.LOOP_START || step.type == StepType.LOOP_END) {
                                Overlays.toast(ctx, "Escolha um passo comum para envolver em loop")
                            } else {
                                pushUndo()
                                script.steps.add(index, Step(type = StepType.LOOP_START, repeat = 2, delayMs = 0))
                                script.steps.add(index + 2, Step(type = StepType.LOOP_END, delayMs = 0))
                                saveScript()
                                adapter.notifyDataSetChanged()
                            }
                        }
                        3 -> {
                            duplicateWithOffset(index)
                        }
                        4 -> {
                            if (step.type == StepType.LOOP_START || step.type == StepType.LOOP_END) {
                                Overlays.toast(ctx, "Escolha um passo comum para regravar daqui")
                            } else {
                                dialog.dismiss()
                                recordFrom(index)
                            }
                        }
                        5 -> {
                            pushUndo()
                            deleteStepAt(index)
                            saveScript()
                            adapter.notifyDataSetChanged()
                        }
                    }
                    updateHeader()
                    dialog.dismiss()
                }.show()
            }
        }
        dialog.show()
    }

    /** Proporção do mini-mapa conforme a tela em que o script foi gravado. */
    private fun scriptAspect(): Float {
        val w = if (script.recW > 0) script.recW else resources.displayMetrics.widthPixels
        val h = if (script.recH > 0) script.recH else resources.displayMetrics.heightPixels
        val ratio = h.toFloat() / w.coerceAtLeast(1)
        return ratio.coerceIn(0.4f, 3f)
    }

    /** Mantém o caminho do swipe coerente com x/y/x2/y2 editados. */
    private fun syncSwipePath(step: Step) {
        if (step.type != StepType.SWIPE || step.path.size < 4) return
        step.path[0] = step.x
        step.path[1] = step.y
        step.path[step.path.size - 2] = step.x2
        step.path[step.path.size - 1] = step.y2
    }

    private fun findLoopEnd(steps: List<Step>, start: Int): Int {
        var depth = 0
        for (j in start + 1 until steps.size) {
            when (steps[j].type) {
                StepType.LOOP_START -> depth++
                StepType.LOOP_END -> {
                    if (depth == 0) return j
                    depth--
                }
                else -> Unit
            }
        }
        return -1
    }

    private fun findLoopStart(steps: List<Step>, end: Int): Int {
        var depth = 0
        for (j in end - 1 downTo 0) {
            when (steps[j].type) {
                StepType.LOOP_END -> depth++
                StepType.LOOP_START -> {
                    if (depth == 0) return j
                    depth--
                }
                else -> Unit
            }
        }
        return -1
    }

    /** Remove o passo; se for início/fim de loop, remove o par correspondente. */
    private fun deleteStepAt(index: Int) {
        val step = script.steps.getOrNull(index) ?: return
        when (step.type) {
            StepType.LOOP_START -> {
                val end = findLoopEnd(script.steps, index)
                if (end > index) {
                    script.steps.removeAt(end)
                    script.steps.removeAt(index)
                } else {
                    script.steps.removeAt(index)
                }
            }
            StepType.LOOP_END -> {
                val start = findLoopStart(script.steps, index)
                if (start >= 0) {
                    script.steps.removeAt(index)
                    script.steps.removeAt(start)
                } else {
                    script.steps.removeAt(index)
                }
            }
            else -> script.steps.removeAt(index)
        }
    }

    private fun decimalField(label: String, value: Float): EditText {
        val ctx = this
        return EditText(ctx).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
            setText(String.format(java.util.Locale.US, "%.1f", value))
            setTextColor(Ui.FG)
            hint = label
            setHintTextColor(Ui.MUTED)
            setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 8f), Ui.dp(ctx, 10f), Ui.dp(ctx, 8f))
        }
    }

    private inner class StepAdapter : RecyclerView.Adapter<StepAdapter.VH>() {

        inner class VH(val row: LinearLayout, val badge: TextView, val title: TextView,
                       val sub: TextView, val handle: TextView, val more: TextView) :
            RecyclerView.ViewHolder(row)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val ctx = this@EditorActivity
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = Ui.rounded(Ui.CARD, 14f, ctx, 0x1AFFFFFF)
                setPadding(Ui.dp(ctx, 10f), Ui.dp(ctx, 10f), Ui.dp(ctx, 6f), Ui.dp(ctx, 10f))
                layoutParams = RecyclerView.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = Ui.dp(ctx, 8f) }
            }
            val badge = Ui.tv(ctx, "", 12f, Ui.BG, true).apply {
                gravity = Gravity.CENTER
                background = Ui.rounded(Ui.ACCENT, 14f, ctx)
            }
            row.addView(badge, LinearLayout.LayoutParams(Ui.dp(ctx, 28f), Ui.dp(ctx, 28f)).apply {
                marginEnd = Ui.dp(ctx, 10f)
            })
            val col = Ui.column(ctx)
            val title = Ui.tv(ctx, "", 14f, Ui.FG, true)
            title.setTypeface(null, Typeface.BOLD)
            val sub = Ui.tv(ctx, "", 12f, Ui.MUTED)
            col.addView(title)
            col.addView(sub)
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val handle = Ui.tv(ctx, "≡", 20f, Ui.MUTED, true).apply {
                gravity = Gravity.CENTER
                contentDescription = "Arrastar para reordenar"
            }
            row.addView(handle, LinearLayout.LayoutParams(Ui.dp(ctx, 44f), Ui.dp(ctx, 48f)))
            val more = Ui.tv(ctx, "⋮", 18f, Ui.FG, true).apply {
                gravity = Gravity.CENTER
                contentDescription = "Opções do passo"
            }
            row.addView(more, LinearLayout.LayoutParams(Ui.dp(ctx, 48f), Ui.dp(ctx, 48f)))
            return VH(row, badge, title, sub, handle, more)
        }

        private fun depthAt(pos: Int): Int {
            var d = 0
            for (i in 0 until pos) {
                when (script.steps[i].type) {
                    StepType.LOOP_START -> d++
                    StepType.LOOP_END -> d = (d - 1).coerceAtLeast(0)
                    else -> Unit
                }
            }
            return d
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val step = script.steps[position]
            val ctx = this@EditorActivity
            var depth = depthAt(position)
            if (step.type == StepType.LOOP_END) depth = (depth - 1).coerceAtLeast(0)
            val leftPad = Ui.dp(ctx, 10f + depth * 14f)
            holder.row.setPadding(leftPad, Ui.dp(ctx, 10f), Ui.dp(ctx, 6f), Ui.dp(ctx, 10f))
            holder.badge.text = "${position + 1}"
            holder.title.text = buildString {
                append(step.summary())
                when (step.type) {
                    StepType.SWIPE -> append(" · ${step.durationMs} ms")
                    StepType.WAIT -> append(" · ${step.delayMs} ms")
                    StepType.RUN_SCRIPT -> append(" · ${step.repeat}×")
                    StepType.LOOP_START -> append(" · ${step.repeat}×")
                    StepType.LOOP_END -> Unit
                    else -> append(" · segura ${step.holdMs} ms")
                }
            }
            holder.sub.text = when (step.type) {
                StepType.WAIT -> "Espera antes do próximo passo"
                StepType.RUN_SCRIPT -> "executa ${scriptName(step.scriptId)}"
                StepType.LOOP_START -> {
                    val end = findLoopEnd(script.steps, position)
                    if (end > position) "repete os passos ${position + 2} a ${end + 1}"
                    else "loop sem “Fim do loop"
                }
                StepType.LOOP_END -> "fim do trecho em loop"
                else -> buildString {
                    append("espera ${step.delayMs} ms · x ${(step.x * 100).toInt()}% y ${(step.y * 100).toInt()}%")
                    if (step.waitText.isNotBlank() && step.waitTimeoutMs > 0L) {
                        append(" · aguarda ")
                        append(if (step.waitKind == "viewId") "ID" else "texto")
                        append(" “${step.waitText}” (${step.waitTimeoutMs} ms)")
                    }
                }
            }
            holder.row.setOnClickListener { showStepDialog(holder.bindingAdapterPosition) }
            holder.more.setOnClickListener {
                val i = holder.bindingAdapterPosition
                if (i == RecyclerView.NO_POSITION) return@setOnClickListener
                val items = arrayOf("Editar", "Duplicar", "Excluir", "Regravar daqui")
                AlertDialog.Builder(this@EditorActivity, Ui.dialogTheme()).setItems(items) { _, which ->
                    when (which) {
                        0 -> showStepDialog(i)
                        1 -> {
                            val step = script.steps.getOrNull(i) ?: return@setItems
                            if (step.type == StepType.LOOP_START || step.type == StepType.LOOP_END) {
                                Overlays.toast(ctx, "Duplique os passos dentro do loop, ou crie outro loop")
                            } else {
                                pushUndo()
                                script.steps.add(i + 1, step.copyDeep())
                                saveScript()
                                adapter.notifyDataSetChanged()
                                updateHeader()
                            }
                        }
                        2 -> {
                            pushUndo()
                            deleteStepAt(i)
                            saveScript()
                            adapter.notifyDataSetChanged()
                            updateHeader()
                        }
                        3 -> recordFrom(i)
                    }
                }.show()
            }
            holder.handle.setOnTouchListener { _, event ->
                if (event.actionMasked == android.view.MotionEvent.ACTION_DOWN) {
                    touchHelper.startDrag(holder)
                }
                false
            }
        }

        override fun getItemCount(): Int = script.steps.size
    }
}
