package com.mobilerun.portal.modes

/** Shared by the keyboard and opt-in local dictation. Ordinary messages never read mode storage. */
internal sealed class ModeCommandRoute {
    object Ordinary : ModeCommandRoute()
    object NotFound : ModeCommandRoute()
    object CannotRead : ModeCommandRoute()
    data class Confirm(val mode: AssistantMode) : ModeCommandRoute()

    companion object {
        fun resolve(text: String, read: () -> ModeBook): ModeCommandRoute {
            val command = ModeActivationCommand.parse(text) ?: return Ordinary
            val book = try { read() } catch (_: Exception) { return CannotRead }
            return command.resolve(book)?.let { Confirm(it) } ?: NotFound
        }
    }
}
