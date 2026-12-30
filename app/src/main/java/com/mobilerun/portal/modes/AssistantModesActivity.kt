package com.mobilerun.portal.modes

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.mobilerun.portal.R
import com.mobilerun.portal.skydive.SkydiveService

class AssistantModesActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_assistant_modes)
        list = findViewById(R.id.mode_list)
        status = findViewById(R.id.mode_status)
        findViewById<View>(R.id.mode_back).setOnClickListener { finish() }
        findViewById<View>(R.id.mode_new).setOnClickListener { whenIdle { edit(null) } }
        findViewById<View>(R.id.mode_off).setOnClickListener {
            if (SkydiveService.hasSession()) stopCurrent()
            else {
                ModeStore.clearRuntime()
                render()
            }
        }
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
        list.removeAllViews()
        val book = read() ?: return
        val current = book.active
        status.text = if (current == null) getString(R.string.mode_none) else getString(R.string.mode_active, current.name)
        findViewById<View>(R.id.mode_off).isEnabled = current != null || SkydiveService.hasSession()
        book.entries.forEach { m ->
            val row = LayoutInflater.from(this).inflate(R.layout.item_assistant_mode, list, false)
            row.findViewById<TextView>(R.id.mode_item_name).text = m.name
            row.findViewById<TextView>(R.id.mode_item_wake).text = getString(R.string.mode_wake_label, m.wake)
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
                whenIdle {
                    when (which) {
                        0 -> startActivity(ModeLaunchRequest.intent(this, m))
                        1 -> edit(m)
                        2 -> AlertDialog.Builder(this).setTitle(R.string.mode_delete).setMessage(getString(R.string.mode_delete_confirm, m.name))
                            .setNegativeButton(R.string.assistant_cancel, null)
                            .setPositiveButton(R.string.mode_delete) { _, _ ->
                                if (!SkydiveService.hasSession()) change { it.delete(m.id) } else stopCurrent()
                            }.show()
                    }
                }
            }.setNegativeButton(R.string.assistant_cancel, null).show()
    }

    private fun whenIdle(action: () -> Unit) {
        if (SkydiveService.hasSession()) stopCurrent() else action()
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

    private fun edit(mode: AssistantMode?) {
        val content = LayoutInflater.from(this).inflate(R.layout.dialog_assistant_mode, null)
        val name = content.findViewById<EditText>(R.id.mode_edit_name)
        val wake = content.findViewById<EditText>(R.id.mode_edit_wake)
        val instructions = content.findViewById<EditText>(R.id.mode_edit_instructions)
        val error = content.findViewById<TextView>(R.id.mode_edit_error)
        name.setText(mode?.name.orEmpty())
        wake.setText(mode?.wake.orEmpty())
        instructions.setText(mode?.instructions.orEmpty())
        val dialog = AlertDialog.Builder(this).setTitle(if (mode == null) R.string.mode_new else R.string.mode_edit)
            .setView(content).setNegativeButton(R.string.assistant_cancel, null)
            .setPositiveButton(R.string.mode_save, null).create()
        dialog.setOnShowListener {
            dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (SkydiveService.hasSession()) {
                    dialog.dismiss()
                    stopCurrent()
                } else try {
                    ModeStore.update(this) { it.save(mode?.id, name.text.toString(), wake.text.toString(), instructions.text.toString()) }
                    dialog.dismiss()
                    render()
                } catch (e: InvalidMode) {
                    error.setText(when (e.problem) {
                        ModeProblem.NAME -> R.string.mode_error_name
                        ModeProblem.WAKE -> R.string.mode_error_wake
                        ModeProblem.RESERVED, ModeProblem.DUPLICATE -> R.string.mode_error_collision
                        ModeProblem.INSTRUCTIONS -> R.string.mode_error_instructions
                        ModeProblem.LIMIT -> R.string.mode_error_limit
                        ModeProblem.NOT_FOUND -> R.string.mode_storage_error
                    })
                } catch (_: Exception) { error.setText(R.string.mode_storage_error) }
            }
        }
        dialog.show()
    }
}
