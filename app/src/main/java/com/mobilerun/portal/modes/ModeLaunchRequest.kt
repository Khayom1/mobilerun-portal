package com.mobilerun.portal.modes

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.mobilerun.portal.assistant.AssistantLaunchActivity
import java.util.UUID

/** The exported ACTION_ASSIST alias never accepts mode IDs from an outside caller. */
internal object ModeLaunchRequest {
    private const val KEY = "internal_mode_token"
    private data class Request(val token: String, val id: String, val expiresAt: Long)
    private var pending: Request? = null

    @Synchronized fun intent(context: Context, mode: AssistantMode): Intent {
        val token = UUID.randomUUID().toString()
        pending = Request(token, mode.id, SystemClock.elapsedRealtime() + 30_000L)
        return Intent(context, AssistantLaunchActivity::class.java).putExtra(KEY, token)
    }

    fun hasToken(intent: Intent) = intent.hasExtra(KEY)

    @Synchronized fun clear() { pending = null }

    @Synchronized fun consume(intent: Intent): String? {
        val request = pending ?: return null
        if (intent.getStringExtra(KEY) != request.token) return null
        pending = null
        return request.id.takeIf { SystemClock.elapsedRealtime() <= request.expiresAt }
    }
}
