package io.github.romanvht.byedpi

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4

import io.github.romanvht.byedpi.utility.SettingsUtils
import org.junit.Test
import org.junit.runner.RunWith

import org.junit.Assert.*
import java.io.File

/**
 * Instrumented test, which will execute on an Android device.
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
@RunWith(AndroidJUnit4::class)
class ExampleInstrumentedTest {
    @Test
    fun useAppContext() {
        // Context of the app under test.
        val appContext = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals("io.github.romanvht.byedpi.lab", appContext.packageName)
    }

    @Test
    fun readsUpstreamSettingsExport() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val export = File.createTempFile("upstream-settings", ".json", app.cacheDir)
        try {
            export.writeText("""{"app":"io.github.romanvht.byedpi","version":"1.8.2","settings":{"ipv6_enable":true}}""")
            assertEquals(true, SettingsUtils.readSettings(app, export)?.settings?.get("ipv6_enable"))
        } finally {
            export.delete()
        }
    }
}