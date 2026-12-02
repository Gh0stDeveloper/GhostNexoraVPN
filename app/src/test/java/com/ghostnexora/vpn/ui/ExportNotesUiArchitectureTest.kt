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
            "export_app_encryption" to "Cifrado automático por la aplicación",
            "export_custom_password" to "Contraseña personalizada",
            "export_footer" to "Todos los archivos GNX4 se cifran con la clave de la aplicación"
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
    fun dashboardCreatorNoteKeepsItsCompleteContentVerticallyScrollable() {
        val dashboard = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/dashboard/DashboardScreen.kt"
        )
        val noteView = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/components/HtmlNoteView.kt"
        )

        val overview = dashboard.substringAfter("private fun OverviewPage")
            .substringBefore("private fun ConnectionHero")
        assertTrue(overview.contains("verticalScroll(rememberScrollState())"))
        assertTrue(overview.contains("ProfileNoteContent("))
        assertTrue(noteView.contains("modifier.height(htmlViewportHeight)"))
        assertTrue(noteView.contains("Text(safeNote, modifier = textModifier"))
        assertTrue(noteView.contains("HtmlNoteSanitizer.sanitize(note)"))
        assertTrue(noteView.contains("ScrollableNoteWebView(context)"))
        assertTrue(noteView.contains("rememberNestedScrollInteropConnection()"))
        assertTrue(noteView.contains(".nestedScroll(nestedScrollInteropConnection)"))
        assertTrue(noteView.contains("ViewCompat.setNestedScrollingEnabled(this, true)"))
        assertTrue(noteView.contains("requestDisallowInterceptTouchEvent"))
        assertTrue(noteView.contains("isScrollbarFadingEnabled = false"))
        assertTrue(noteView.contains("overflow-y: auto"))
    }

    @Test
    fun logPageUsesOneFullHeightConsoleInsteadOfOneCardPerEvent() {
        val dashboard = sourceFile(
            "src/main/java/com/ghostnexora/vpn/ui/screens/dashboard/DashboardScreen.kt"
        )
        val logSection = dashboard
            .substringAfter("private fun LogPage")
            .substringBefore("private fun stateColor")
        assertFalse(logSection.contains("GhostCard("))
        assertTrue(logSection.contains("maxHeight = null"))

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
