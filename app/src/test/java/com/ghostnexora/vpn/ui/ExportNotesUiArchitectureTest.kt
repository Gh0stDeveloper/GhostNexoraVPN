package com.ghostnexora.vpn.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class ExportNotesUiArchitectureTest {
    @Test
    fun individualExportExposesExclusiveProtectionAndEditabilityChoices() {
        val source = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/profiles/ProfileListScreen.kt"
        )
        val strings = sourceFile("src/main/res/values/strings.xml")
        listOf(
            "export_editable" to "Configuración editable",
            "export_choice_locked" to "Configuración bloqueada",
            "export_custom_password" to "Contraseña personalizada",
            "export_device_lock" to "Bloquear a un dispositivo (HWID)",
            "export_footer" to "Todos los archivos .nxt van protegidos con la clave interna de la aplicación"
        ).forEach { (key, text) ->
            assertTrue(source.contains("R.string.$key"))
            assertTrue(strings.contains("<string name=\"$key\">$text"))
        }
        assertTrue(source.contains("RadioButton"))
        val nativeExport = sourceFile("src/main/java/com/ghostnexora/vpn/security/NativeGuard.kt")
        assertTrue(nativeExport.contains("exportRandom.nextBytes(randomness)"))
    }

    @Test
    fun importedProfileBecomesActiveSoItsCreatorNoteAppearsOnHome() {
        val source = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/importexport/ImportExportViewModel.kt"
        )
        val saveIndex = source.indexOf("repository.saveProfiles(unique)")
        val activateIndex = source.indexOf("repository.setActiveProfileId(unique.first().id)")
        assertTrue(saveIndex >= 0)
        assertTrue(activateIndex > saveIndex)
    }

    @Test
    fun dashboardRendersSanitizedCreatorNoteBelowTheActiveProfile() {
        val source = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/dashboard/DashboardScreen.kt"
        )
        val profileIndex = source.indexOf("ActiveProfileCard(state.activeProfile, onProfiles)")
        val noteIndex = source.indexOf("val note = state.activeProfile?.displayNoteHtml.orEmpty()")
        val renderIndex = source.indexOf("ProfileNoteContent(")
        assertTrue(profileIndex >= 0)
        assertTrue(noteIndex > profileIndex)
        assertTrue(renderIndex > noteIndex)
        val note = source.substring(noteIndex, renderIndex)
        assertTrue(note.contains("if (note.isNotBlank())"))
        assertFalse(note.contains("GhostCard("))
        assertFalse(note.contains("Text("))
    }

    @Test
    fun dashboardCreatorNoteGoesLastAndFitsItsContent() {
        val dashboard = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/dashboard/DashboardScreen.kt"
        )
        val noteView = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/components/HtmlNoteView.kt"
        )

        val overview = dashboard.substringAfter("private fun OverviewPage")
            .substringBefore("private fun ConnectionHero")
        // The page scrolls; the creator note goes last and fits its content.
        assertTrue(overview.contains("verticalScroll(rememberScrollState())"))
        assertTrue(overview.indexOf("ProfileNoteContent(") > overview.indexOf("SwitchRow("))
        assertTrue(overview.contains("fitContent = true"))
        assertTrue(noteView.contains("HtmlNoteSanitizer.sanitize(note)"))
        assertTrue(noteView.contains("contentHeight.dp"))
        assertTrue(noteView.contains("overflow-y: hidden"))
        // Dialog previews keep their own scroll.
        assertTrue(noteView.contains("modifier.height(htmlViewportHeight)"))
    }

    @Test
    fun logPageUsesOneFullHeightConsoleInsteadOfOneCardPerEvent() {
        val logs = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/logs/LogsScreen.kt"
        )
        assertFalse(logs.contains("GhostCard("))
        assertTrue(logs.contains("maxHeight = null"))

        val console = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/components/VpnLogConsole.kt"
        )
        assertTrue(console.contains("Surface("))
        assertTrue(console.contains("items(orderedLogs"))
        assertFalse(console.contains("GhostCard("))
        assertTrue(console.contains("maxHeight: Dp?"))
    }

    private fun sourceFile(relativePath: String): String {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath"),
            File("../app/$relativePath")
        )
        val file = candidates.firstOrNull(File::isFile)
            ?: error("Unable to locate source file: $relativePath")
        return file.readText()
    }
}
