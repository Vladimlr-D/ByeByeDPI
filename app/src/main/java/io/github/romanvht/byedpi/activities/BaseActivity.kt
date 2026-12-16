package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.content.Context
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import io.github.romanvht.byedpi.ui.WindowRefreshController
import io.github.romanvht.byedpi.ui.AppearanceProfile
import io.github.romanvht.byedpi.ui.AppearancePreset
import io.github.romanvht.byedpi.ui.AppearancePreferences
import io.github.romanvht.byedpi.ui.AppearanceTheme
import io.github.romanvht.byedpi.ui.NativeAppearance
import io.github.romanvht.byedpi.ui.AppearanceFocus
import android.graphics.Color
import android.view.ViewGroup
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.utility.SettingsUtils
import io.github.romanvht.byedpi.utility.getPreferences
import io.github.romanvht.byedpi.utility.getStringNotNull

abstract class BaseActivity : AppCompatActivity() {
    internal var activeAppearance = AppearanceProfile.builtIn(AppearancePreset.CLASSIC)
        private set
    private var pendingAppearanceFocus: Bundle? = null

    override fun attachBaseContext(newBase: Context) {
        // Use a per-activity configuration, not global resource mutation.
        // AppCompat still owns language and night-mode configuration.
        val profile = AppearancePreferences(newBase).read()
        super.attachBaseContext(NativeAppearance.scaledContext(newBase, profile))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = getPreferences()

        val lang = prefs.getStringNotNull("language", "system")
        val selected = if (lang in setOf("ru", "en", "system")) lang else "system"
        if (selected != lang) prefs.edit().putString("language", selected).apply()
        SettingsUtils.setLang(this, selected)

        activeAppearance = AppearancePreferences(this).read()
        val theme = SettingsUtils.migrateTheme(this)
        SettingsUtils.setTheme(theme)


        super.onCreate(savedInstanceState)
        pendingAppearanceFocus = savedInstanceState?.getBundle("nps_focus")
        NativeAppearance.applyTheme(this, activeAppearance)
        if (activeAppearance.theme == AppearanceTheme.AMOLED) {
            window.setBackgroundDrawableResource(android.R.color.black)
            window.statusBarColor = Color.BLACK
            window.navigationBarColor = Color.BLACK
        }
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        window.decorView.post { restoreAppearanceFocus() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        val focus = AppearanceFocus.capture(window.decorView, currentFocus) ?: pendingAppearanceFocus
        if (focus != null) outState.putBundle("nps_focus", focus)
        super.onSaveInstanceState(outState)
    }

    protected fun restoreAppearanceFocus() {
        val state = pendingAppearanceFocus ?: return
        if (AppearanceFocus.restore(window.decorView, state)) pendingAppearanceFocus = null
    }

    override fun onContentChanged() {
        super.onContentChanged()
        if (activeAppearance.theme == AppearanceTheme.AMOLED) {
            findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0)?.setBackgroundColor(Color.BLACK)
        }
        (findViewById<android.view.View>(R.id.toolbar) as? MaterialToolbar)
            ?.let { NativeAppearance.styleToolbar(it, activeAppearance) }
        (findViewById<android.view.View>(R.id.lab_navigation) as? com.google.android.material.navigation.NavigationBarView)
            ?.let { NativeAppearance.styleNavigation(it, activeAppearance) }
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
        // Recreate only the UI on a profile change; research is service-owned.
        if (activeAppearance != AppearancePreferences(this).read() && !isFinishing) recreate()
    }

    internal fun refreshAppearanceAfterSave() {
        // AppCompat may not recreate when FOLLOW_SYSTEM and an explicit mode
        // resolve to the same night bit. Also avoid a second recreation after
        // its own night-mode transition has already stopped this activity.
        window.decorView.post {
            if (!isFinishing && !isDestroyed && !isChangingConfigurations &&
                lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED) &&
                activeAppearance != AppearancePreferences(this).read()) recreate()
        }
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
        val values = listOf("system", "light", "dark", "amoled")
        val labels = listOf(R.string.r5_theme_system, R.string.r5_theme_light, R.string.r5_theme_dark, R.string.nps_preset_amoled)
        AlertDialog.Builder(this).setTitle(R.string.theme_settings)
            .setSingleChoiceItems(labels.map(::getText).toTypedArray(), values.indexOf(SettingsUtils.migrateTheme(this))) { dialog, index ->
                val selected = values[index]
                getPreferences().edit().putString("app_theme", selected).apply()
                dialog.dismiss()
                SettingsUtils.setTheme(selected)
                refreshAppearanceAfterSave()
            }
            .setNegativeButton(android.R.string.cancel, null).show()
    }

}
