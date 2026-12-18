package com.fearmikey.handyprinter.printer

/**
 * Decides when a connected MQTT session has gone quiet. P1/A1 printers push a report about once
 * a second while printing, so a silent session during a print (or one that never delivered its
 * first report) is stuck even when PINGRESPs still arrive. First it asks again with a `pushall`,
 * then gives up so the connection reconnects. Pure logic with an injected clock for tests.
 */
class ReportWatchdog(
    private val retryAfterMs: Long = RETRY_AFTER_MS,
    private val giveUpAfterMs: Long = GIVE_UP_AFTER_MS,
) {
    enum class Action { NONE, PUSHALL, RECONNECT }

    private var lastActivityMs = 0L
    private var retried = false

    /** A session (re)started or a report arrived at [nowMs]. */
    fun reset(nowMs: Long) {
        lastActivityMs = nowMs
        retried = false
    }

    /**
     * [watching]: true while a print is active or no report arrived yet in this session. Idle
     * printers may stay silent for a long time, so they're left to the MQTT keepalive.
     */
    fun check(nowMs: Long, watching: Boolean): Action {
        if (!watching) {
            lastActivityMs = nowMs
            retried = false
            return Action.NONE
        }
        val quiet = nowMs - lastActivityMs
        return when {
            !retried && quiet >= retryAfterMs -> {
                retried = true
                Action.PUSHALL
            }
            retried && quiet >= giveUpAfterMs -> Action.RECONNECT
            else -> Action.NONE
        }
    }

    companion object {
        const val RETRY_AFTER_MS = 30_000L
        const val GIVE_UP_AFTER_MS = 45_000L
    }
}
