package com.mobilerun.portal.modes

import com.mobilerun.portal.assistant.WakePhrase
import java.util.UUID

internal data class AssistantMode(
    val id: String, val revision: String, val name: String, val wake: String, val instructions: String,
    val game: GameProfile? = null,
) {
    /** The single initial typed message for this fresh session; never include other profiles. */
    fun prompt(): String =
        "Selected user mode: $name\n" + (game?.promptContext() ?: "") +
            "Use the following user preferences and instructions for this session only:\n" +
            instructions + "\nEnd of selected mode instructions. Do not assume instructions from other modes. " +
            "Apply these mode instructions now, carrying out only explicit startup actions requested in this mode, " +
            "with normal safety and confirmation checks. Otherwise wait for the user's next request."
}

internal enum class ModeProblem { NAME, WAKE, RESERVED, DUPLICATE, INSTRUCTIONS, GAME, LIMIT, NOT_FOUND }
internal class InvalidMode(val problem: ModeProblem) : IllegalArgumentException(problem.name)

internal data class ModeBook(
    val entries: List<AssistantMode> = emptyList(),
    val selectedId: String? = null,
    val installedPresetIds: Set<String> = emptySet(),
) {
    val active: AssistantMode? get() = entries.firstOrNull { it.id == selectedId }
    fun get(id: String) = entries.firstOrNull { it.id == id }

    fun save(editId: String?, name: String, wake: String, instructions: String, game: GameProfile? = null): ModeBook {
        val title = name.trim()
        val key = WakePhrase.normalize(wake)
        val content = instructions.trim()
        if (title.isEmpty() || title.length > 80) throw InvalidMode(ModeProblem.NAME)
        if (!key.matches(Regex("[\\p{L}\\p{N}][\\p{L}\\p{N} ]{1,79}"))) throw InvalidMode(ModeProblem.WAKE)
        if (WakePhrase.aliases.any { key == it || key.startsWith("$it ") }) throw InvalidMode(ModeProblem.RESERVED)
        if (entries.any { it.id != editId && it.wake == key }) throw InvalidMode(ModeProblem.DUPLICATE)
        if (content.isEmpty() || content.length > 7000) throw InvalidMode(ModeProblem.INSTRUCTIONS)
        if (editId != null && get(editId) == null) throw InvalidMode(ModeProblem.NOT_FOUND)
        if (editId == null && entries.size >= MAX_MODES) throw InvalidMode(ModeProblem.LIMIT)
        val entry = AssistantMode(editId ?: UUID.randomUUID().toString(), UUID.randomUUID().toString(), title, key, content, game)
        if (entry.prompt().length > 8192) throw InvalidMode(ModeProblem.INSTRUCTIONS)
        return copy(entries = if (editId == null) entries + entry else entries.map { if (it.id == editId) entry else it })
    }

    fun select(id: String?): ModeBook {
        if (id != null && get(id) == null) throw InvalidMode(ModeProblem.NOT_FOUND)
        return copy(selectedId = id)
    }

    fun clearRuntime() = copy(selectedId = null)

    fun delete(id: String) = copy(entries = entries.filterNot { it.id == id }, selectedId = selectedId.takeUnless { it == id })

    /** Local wake listener also accepts an exact key (with or without the assistant name). */
    fun match(transcript: String?): AssistantMode? {
        if (transcript == null || transcript.length > 256) return null
        ModeActivationCommand.parse(transcript)?.let { return it.resolve(this) }
        val text = WakePhrase.normalize(transcript)
        val bare = WakePhrase.aliases.firstOrNull { text.startsWith("$it ") }
            ?.let { text.removePrefix("$it ") } ?: text
        return entries.firstOrNull { it.wake == bare }
    }

    /** Hints remain small and contain names only, never mode instructions. */
    fun hints() = entries.map { it.wake }

    companion object { const val MAX_MODES = 20 }
}
