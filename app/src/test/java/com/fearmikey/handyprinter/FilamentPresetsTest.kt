package com.fearmikey.handyprinter

import com.fearmikey.handyprinter.printer.Tray
import com.fearmikey.handyprinter.ui.printer.FilamentPresets
import org.junit.Assert.assertEquals
import org.junit.Test

class FilamentPresetsTest {
    private fun tray(type: String, min: Int = 0, max: Int = 0, idx: String = "") =
        Tray(0, 3, type, "000000FF", "", -1, min, max, idx)

    @Test
    fun nonPresetTypeIsOfferedAndSelectableInsteadOfCrashing() {
        val choices = FilamentPresets.choicesFor("PLA-CF")
        assertEquals("PLA-CF", choices.first())
        assertEquals(FilamentPresets.all.size + 1, choices.size)
        // Saving the unknown type (only the color changed) keeps the tray's own profile.
        val s = FilamentPresets.settingsFor(tray("PLA-CF", 210, 240, "GFA50"), "PLA-CF")
        assertEquals(FilamentPresets.Preset("PLA-CF", 210, 240, "GFA50"), s)
    }

    @Test
    fun presetTypeIsNotDuplicatedRegardlessOfCase() {
        assertEquals(FilamentPresets.all.map { it.type }, FilamentPresets.choicesFor("petg"))
        assertEquals(FilamentPresets.all.map { it.type }, FilamentPresets.choicesFor(""))
    }

    @Test
    fun unknownTypeWithoutTrayDataFallsBackToGenericPla() {
        val s = FilamentPresets.settingsFor(tray("Support"), "Support")
        assertEquals(FilamentPresets.Preset("Support", 190, 230, "GFL99"), s)
    }

    @Test
    fun switchingToAPresetUsesTheGenericPreset() {
        val s = FilamentPresets.settingsFor(tray("PLA", 190, 230, "GFA00"), "PETG")
        assertEquals(FilamentPresets.all.first { it.type == "PETG" }, s)
    }

    @Test
    fun keepingTheTypeKeepsTheVendorProfile() {
        val s = FilamentPresets.settingsFor(tray("PLA", 195, 225, "GFA00"), "PLA")
        assertEquals(FilamentPresets.Preset("PLA", 195, 225, "GFA00"), s)
    }
}
