package com.ghostnexora.vpn

import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.ghostnexora.vpn.data.model.VpnProfile
import com.ghostnexora.vpn.security.AppManagedConfigKeyProvider
import com.ghostnexora.vpn.security.DeviceBoundConfigCodec
import com.ghostnexora.vpn.security.LockedProfileVault
import com.ghostnexora.vpn.util.BundleExportOptions
import com.ghostnexora.vpn.util.DeviceIdentity
import com.ghostnexora.vpn.util.ImportResult
import com.ghostnexora.vpn.util.IndividualExportOptions
import com.ghostnexora.vpn.util.JsonManager
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ProfileBundleExportTest {
    private fun assertNxt(bytes: ByteArray) {
        assertEquals("NXT1", bytes.copyOfRange(0, 4).toString(Charsets.US_ASCII))
    }

    @Test
    fun roundTripsProtectedFilesWithOptionalPasswordAndDeviceLock() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = JsonManager(context, AppManagedConfigKeyProvider(context), LockedProfileVault(), DeviceBoundConfigCodec())
        val profiles = listOf(
            VpnProfile(id = "first", name = "First", host = "first.example", port = 22),
            VpnProfile(id = "second", name = "Second", host = "second.example", port = 443)
        )
        val file = File.createTempFile("bundle", ".nxt", context.cacheDir)
        val uri = Uri.fromFile(file)
        val password = "fixture-password-123".toCharArray()
        try {
            for (selection in listOf(profiles.take(1), profiles)) {
                assertTrue(manager.exportToUri(uri, selection, BundleExportOptions()))
                val exported = file.readBytes()
                assertNxt(exported)
                assertFalse(exported.toString(Charsets.ISO_8859_1).contains("first.example"))
                val imported = manager.importFromUri(uri) as ImportResult.Success
                assertEquals(selection.map { it.host }, imported.profiles.map { it.host })
                assertTrue(imported.profiles.none { profile -> selection.any { it.id == profile.id } })
            }

            assertTrue(manager.exportToUri(uri, profiles, BundleExportOptions(password = password.copyOf())))
            val protectedFile = file.readBytes()
            assertNxt(protectedFile)
            assertFalse(protectedFile.toString(Charsets.ISO_8859_1).contains("fixture-password-123"))
            assertTrue(manager.importFromUri(uri) is ImportResult.PasswordRequired)
            assertTrue(manager.importFromUri(uri, "wrong-password".toCharArray()) is ImportResult.PasswordRequired)
            val protected = manager.importFromUri(uri, password.copyOf()) as ImportResult.Success
            assertEquals(profiles.map { it.host }, protected.profiles.map { it.host })

            for (offset in listOf(5, 30, protectedFile.lastIndex)) {
                val altered = protectedFile.copyOf()
                altered[offset] = (altered[offset].toInt() xor 1).toByte()
                file.writeBytes(altered)
                assertFalse(manager.importFromUri(uri, password.copyOf()) is ImportResult.Success)
            }

            val ownDevice = DeviceIdentity.id(context)
            assertTrue(manager.exportToUri(uri, profiles, BundleExportOptions(deviceId = ownDevice)))
            assertTrue(manager.importFromUri(uri) is ImportResult.Success)
            assertTrue(
                manager.exportToUri(uri, profiles, BundleExportOptions(deviceId = "0123456789abcdef0123456789abcdef"))
            )
            assertTrue(manager.importFromUri(uri) is ImportResult.Error)

            val single = manager.exportIndividualToCache(
                profiles.first(),
                IndividualExportOptions(locked = false, noteHtml = ""),
                "Mi perfil"
            )
            try {
                assertEquals("Mi perfil.nxt", single.name)
                assertNxt(single.readBytes())
                val imported = manager.importFromUri(Uri.fromFile(single)) as ImportResult.Success
                assertEquals(profiles.first().host, imported.profiles.single().host)
            } finally {
                single.delete()
            }
        } finally {
            password.fill('\u0000')
            file.delete()
        }
    }
}
