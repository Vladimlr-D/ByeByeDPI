package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import io.github.romanvht.byedpi.ui.WindowRefreshController
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.utility.SettingsUtils
import io.github.romanvht.byedpi.utility.getPreferences
import io.github.romanvht.byedpi.utility.getStringNotNull

abstract class BaseActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = getPreferences()

        val lang = prefs.getStringNotNull("language", "system")
        val selected = if (lang in setOf("ru", "en", "system")) lang else "system"
        if (selected != lang) prefs.edit().putString("language", selected).apply()
        SettingsUtils.setLang(this, selected)

        val theme = SettingsUtils.migrateTheme(this)
        SettingsUtils.setTheme(theme)


        super.onCreate(savedInstanceState)
    }

    private val refreshDisplayManager by lazy { getSystemService(Context.DISPLAY_SERVICE) as DisplayManager }
    private val refreshDisplayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = WindowRefreshController.apply(this@BaseActivity)
        override fun onDisplayRemoved(displayId: Int) = WindowRefreshController.apply(this@BaseActivity)
        override fun onDisplayChanged(displayId: Int) {
            if (WindowRefreshController.displayId(this@BaseActivity) == displayId) {
                WindowRefreshController.apply(this@BaseActivity)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshDisplayManager.registerDisplayListener(refreshDisplayListener, Handler(Looper.getMainLooper()))
        WindowRefreshController.apply(this)
    }

    override fun onPause() {
        refreshDisplayManager.unregisterDisplayListener(refreshDisplayListener)
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        WindowRefreshController.apply(this)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) WindowRefreshController.apply(this)
    }

    protected fun setupToolbar() {
        val toolbar: MaterialToolbar = findViewById(R.id.toolbar)
        setSupportActionBar(toolbar)
    }

    protected fun showThemeChooser() {
        val values = listOf("system", "light", "dark")
        val labels = listOf(R.string.r5_theme_system, R.string.r5_theme_light, R.string.r5_theme_dark)
        AlertDialog.Builder(this).setTitle(R.string.theme_settings)
            .setSingleChoiceItems(labels.map(::getText).toTypedArray(), values.indexOf(SettingsUtils.migrateTheme(this))) { dialog, index ->
                val selected = values[index]
                getPreferences().edit().putString("app_theme", selected).apply()
                dialog.dismiss()
                SettingsUtils.setTheme(selected)
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

}
