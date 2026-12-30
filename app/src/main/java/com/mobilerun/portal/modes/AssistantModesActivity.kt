package com.mobilerun.portal.modes

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import android.widget.Spinner
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.mobilerun.portal.R
import com.mobilerun.portal.skydive.SkydiveService

class AssistantModesActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var status: TextView
    private data class Draft(val original: AssistantMode?, val name: String, val wake: String,
        val instructions: String, val isGame: Boolean, val game: GameProfile?, val cursors: Int)
    private var snapshot: (() -> Draft)? = null
    private var editor: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_assistant_modes)
        list = findViewById(R.id.mode_list)
        status = findViewById(R.id.mode_status)
        findViewById<View>(R.id.mode_back).setOnClickListener { finish() }
        findViewById<View>(R.id.mode_new).setOnClickListener { newMode() }
        findViewById<View>(R.id.mode_off).setOnClickListener {
            if (SkydiveService.hasSession()) stopCurrent()
            else {
                ModeStore.clearRuntime()
                render()
            }
        }
        @Suppress("DEPRECATION")
        val draft = lastCustomNonConfigurationInstance as? Draft
        if (draft != null) edit(draft.original, draft)
        else if (savedInstanceState == null && intent.getBooleanExtra(CREATE, false)) newMode()
    }

    // Retain unfinished editing across rotation in RAM only; private draft text never enters
    // Android's saved-state bundle, backups, server, or the persisted definitions before Save.
    @Deprecated("Memory-only configuration retention")
    override fun onRetainCustomNonConfigurationInstance(): Any? = snapshot?.invoke()

    override fun onDestroy() {
        editor?.dismiss()
        super.onDestroy()
    }

    companion object {
        private const val CREATE = "new_mode_editor"
        fun newModeIntent(context: Context): Intent =
            Intent(context, AssistantModesActivity::class.java).putExtra(CREATE, true)
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    private fun read(): ModeBook? = runCatching { ModeStore.read(this) }.getOrElse {
        status.setText(R.string.mode_storage_error)
        null
    }

    private fun render() {
        val book = read() ?: return
        list.removeAllViews()
        val current = book.active
        status.text = if (current == null) getString(R.string.mode_none) else getString(R.string.mode_active, current.name)
        findViewById<View>(R.id.mode_off).isEnabled = current != null || SkydiveService.hasSession()
        book.entries.forEach { m ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_assistant_mode, list, false)
            row.findViewById<TextView>(R.id.mode_item_name).text = m.name
            row.findViewById<TextView>(R.id.mode_item_wake).text = getString(R.string.mode_wake_label, m.wake)
            m.game?.let { game ->
                row.findViewById<TextView>(R.id.mode_item_game).apply {
                    visibility = View.VISIBLE
                    text = getString(R.string.mode_game_summary, game.appTitle, game.desiredCursors, GameProfile.ACTUAL_CURSORS)
                }
            }
            row.findViewById<TextView>(R.id.mode_item_active).visibility = if (m.id == current?.id) View.VISIBLE else View.GONE
            row.setOnClickListener { choose(m) }
            list.addView(row)
        }
        if (book.entries.isEmpty()) status.setText(R.string.mode_empty)
    }

    private fun choose(m: AssistantMode) {
        AlertDialog.Builder(this)
            .setTitle(m.name)
            .setItems(arrayOf(getString(R.string.mode_use), getString(R.string.mode_edit), getString(R.string.mode_delete))) { _, which ->
                when (which) {
                    0 -> startActivity(ModeLaunchRequest.intent(this, m))
                    1 -> edit(m)
                    2 -> AlertDialog.Builder(this).setTitle(R.string.mode_delete).setMessage(getString(R.string.mode_delete_confirm, m.name))
                            .setNegativeButton(R.string.assistant_cancel, null)
                            .setPositiveButton(R.string.mode_delete) { _, _ ->
                                if (SkydiveService.hasSession() && read()?.active?.id == m.id) {
                                    Toast.makeText(this, R.string.mode_delete_active_first, Toast.LENGTH_LONG).show()
                                } else change { book -> book.delete(m.id) }
                            }.show()
                }
            }.setNegativeButton(R.string.assistant_cancel, null).show()
    }

    private fun stopCurrent() {
        AlertDialog.Builder(this).setTitle(R.string.mode_stop_title).setMessage(R.string.mode_stop_hint)
            .setNegativeButton(R.string.assistant_cancel, null)
            .setPositiveButton(R.string.mode_stop) { _, _ ->
                SkydiveService.stop(this)
                ModeStore.clearRuntime()
                status.setText(R.string.mode_stopping)
            }.show()
    }

    private fun change(block: (ModeBook) -> ModeBook) {
        runCatching { ModeStore.update(this, block) }.onSuccess { render() }.onFailure { status.setText(R.string.mode_storage_error) }
    }

    private fun newMode() = edit(null)

    private fun pickGame(onChosen: (GamePicker.Choice) -> Unit, onEmpty: () -> Unit) {
        val choices = runCatching { GamePicker.choices(this) }.getOrDefault(emptyList())
        if (choices.isEmpty()) {
            onEmpty()
            return
        }
        val labels = choices.map { getString(R.string.mode_game_picker_item, it.title, it.packageName) }.toTypedArray()
        val picker = AlertDialog.Builder(this).setTitle(R.string.mode_game_pick)
            .setItems(labels) { _, which -> onChosen(choices[which]) }
            .setNegativeButton(R.string.assistant_cancel, null).create()
        picker.setOnShowListener { picker.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        picker.show()
    }

    private fun edit(mode: AssistantMode?, draft: Draft? = null) {
        val content = LayoutInflater.from(this).inflate(R.layout.dialog_assistant_mode, null)
        val name = content.findViewById<EditText>(R.id.mode_edit_name)
        val wake = content.findViewById<EditText>(R.id.mode_edit_wake)
        val instructions = content.findViewById<EditText>(R.id.mode_edit_instructions)
        val error = content.findViewById<TextView>(R.id.mode_edit_error)
        var selectedGame = if (draft == null) mode?.game else draft.game
        val gameSelection = content.findViewById<TextView>(R.id.mode_game_selection)
        val cursorCount = content.findViewById<Spinner>(R.id.mode_game_cursors)
        val gameFields = content.findViewById<View>(R.id.mode_game_fields)
        val gameToggle = content.findViewById<CheckBox>(R.id.mode_edit_game_toggle) ?: CheckBox(this).apply {
            setText(R.string.mode_game_title)
            val holder = gameFields.parent as LinearLayout
            holder.addView(this, holder.indexOfChild(gameFields))
        }
        gameToggle.isChecked = draft?.isGame ?: (selectedGame != null)
        gameFields.visibility = if (gameToggle.isChecked) View.VISIBLE else View.GONE
        gameToggle.setOnCheckedChangeListener { _, checked ->
            gameFields.visibility = if (checked) View.VISIBLE else View.GONE
        }
        run {
            val counts = (1..GameProfile.MAX_DESIRED_CURSORS).map { it.toString() }
            cursorCount.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, counts)
            cursorCount.setSelection((draft?.cursors ?: selectedGame?.desiredCursors ?: 1) - 1)
            fun showSelection() {
                gameSelection.text = selectedGame?.let { getString(R.string.mode_game_picker_item, it.appTitle, it.packageName) }
                    ?: getString(R.string.mode_game_no_selection)
            }
            showSelection()
            content.findViewById<View>(R.id.mode_game_pick).setOnClickListener {
                pickGame(onChosen = { chosen ->
                    selectedGame = GameProfile(chosen.packageName, chosen.title, cursorCount.selectedItemPosition + 1)
                    showSelection()
                    error.text = ""
                }, onEmpty = { error.setText(R.string.mode_game_empty) })
            }
        }
        name.setText(draft?.name ?: mode?.name.orEmpty())
        wake.setText(draft?.wake ?: mode?.wake.orEmpty())
        instructions.setText(draft?.instructions ?: mode?.instructions.orEmpty())
        val dialog = AlertDialog.Builder(this).setTitle(if (mode == null) R.string.mode_new else R.string.mode_edit)
            .setView(content).setNegativeButton(R.string.assistant_cancel, null)
            .setPositiveButton(R.string.mode_save, null).create()
        editor = dialog
        snapshot = { Draft(mode, name.text.toString(), wake.text.toString(), instructions.text.toString(),
            gameToggle.isChecked, selectedGame, cursorCount.selectedItemPosition + 1) }
        dialog.setOnDismissListener {
            if (editor === dialog) { editor = null; snapshot = null }
        }
        dialog.setOnShowListener {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val game = if (gameToggle.isChecked) {
                        val chosen = selectedGame ?: throw InvalidMode(ModeProblem.GAME)
                        if (!GamePicker.available(this, chosen)) throw InvalidMode(ModeProblem.GAME)
                        chosen.copy(desiredCursors = cursorCount.selectedItemPosition + 1)
                    } else null
                    ModeStore.update(this) {
                        if (mode != null && it.get(mode.id)?.revision != mode.revision) throw InvalidMode(ModeProblem.NOT_FOUND)
                        it.save(mode?.id, name.text.toString(), wake.text.toString().ifBlank { name.text.toString() }, instructions.text.toString(), game)
                    }
                    dialog.dismiss()
                    render()
                    Toast.makeText(this, getString(R.string.mode_saved_verified, name.text.toString().trim()), Toast.LENGTH_SHORT).show()
                } catch (e: InvalidMode) {
                    error.setText(when (e.problem) {
                        ModeProblem.NAME -> R.string.mode_error_name
                        ModeProblem.WAKE -> R.string.mode_error_wake
                        ModeProblem.RESERVED, ModeProblem.DUPLICATE -> R.string.mode_error_collision
                        ModeProblem.INSTRUCTIONS -> R.string.mode_error_instructions
                        ModeProblem.GAME -> R.string.mode_game_error
                        ModeProblem.LIMIT -> R.string.mode_error_limit
                        ModeProblem.NOT_FOUND -> R.string.mode_storage_error
                    })
                } catch (_: Exception) { error.setText(R.string.mode_storage_error) }
            }
        }
        dialog.show()
    }
}
