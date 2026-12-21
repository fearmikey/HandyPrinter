package com.fearmikey.handyprinter.data

/**
 * Rules for the one-time "What's new in version N" dialog after an app update. The last version
 * the user has seen is kept in [PrinterStore] (`whatsNewSeenVersion`); the dialog text is bundled
 * (`whats_new_items` in strings_app.xml), never fetched.
 */
object WhatsNew {
    /**
     * Show the dialog on this launch?
     * [stored]: last seen versionCode, null when none was ever recorded (fresh install, or an
     * update from a version before this feature: told apart by [hasExistingData], i.e. saved
     * printers or settings). [launchedForShare]: the app was opened to send a shared / opened
     * file; the dialog waits for the next normal launch instead of covering that flow.
     */
    fun shouldShow(stored: Int?, current: Int, hasExistingData: Boolean, launchedForShare: Boolean): Boolean {
        if (launchedForShare || current <= 0) return false
        return if (stored == null) hasExistingData else stored < current
    }

    /** A fresh install: record the current version without showing anything. */
    fun recordSilently(stored: Int?, hasExistingData: Boolean): Boolean = stored == null && !hasExistingData
}
