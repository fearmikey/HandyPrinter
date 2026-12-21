package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.data.WhatsNew
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** When the "What's new" dialog shows after an update, and when a launch just records the version. */
class WhatsNewTest {
    @Test
    fun freshInstallShowsNothingAndRecordsTheVersion() {
        assertFalse(WhatsNew.shouldShow(stored = null, current = 4, hasExistingData = false, launchedForShare = false))
        assertTrue(WhatsNew.recordSilently(stored = null, hasExistingData = false))
    }

    @Test
    fun upgradeFromBeforeTheFeatureShowsWhenPrintersOrSettingsExist() {
        assertTrue(WhatsNew.shouldShow(stored = null, current = 4, hasExistingData = true, launchedForShare = false))
        assertFalse(WhatsNew.recordSilently(stored = null, hasExistingData = true))
    }

    @Test
    fun updateFromAnOlderSeenVersionShows() {
        assertTrue(WhatsNew.shouldShow(stored = 3, current = 4, hasExistingData = true, launchedForShare = false))
        // Data doesn't matter once a version was recorded (the user may have removed every printer).
        assertTrue(WhatsNew.shouldShow(stored = 3, current = 4, hasExistingData = false, launchedForShare = false))
        assertFalse(WhatsNew.recordSilently(stored = 3, hasExistingData = false))
    }

    @Test
    fun alreadySeenOrDowngradedShowsNothing() {
        assertFalse(WhatsNew.shouldShow(stored = 4, current = 4, hasExistingData = true, launchedForShare = false))
        assertFalse(WhatsNew.shouldShow(stored = 5, current = 4, hasExistingData = true, launchedForShare = false))
        assertFalse(WhatsNew.recordSilently(stored = 4, hasExistingData = true))
    }

    @Test
    fun launchForAShareOrOpenWithDefersToTheNextNormalLaunch() {
        assertFalse(WhatsNew.shouldShow(stored = 3, current = 4, hasExistingData = true, launchedForShare = true))
        assertFalse(WhatsNew.shouldShow(stored = null, current = 4, hasExistingData = true, launchedForShare = true))
        // Nothing is recorded for a deferred update, so the next normal launch still shows it.
        assertFalse(WhatsNew.recordSilently(stored = 3, hasExistingData = true))
    }

    @Test
    fun unknownCurrentVersionShowsNothing() {
        assertFalse(WhatsNew.shouldShow(stored = 3, current = 0, hasExistingData = true, launchedForShare = false))
    }
}
