package io.github.romanvht.byedpi.activities

import android.content.Intent
import android.net.Uri
import android.net.VpnService
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.BuildConfig
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.data.AppStatus
import io.github.romanvht.byedpi.data.Mode
import io.github.romanvht.byedpi.services.NativeEngine
import io.github.romanvht.byedpi.services.ServiceManager
import io.github.romanvht.byedpi.services.TestService
import io.github.romanvht.byedpi.services.appStatus
import io.github.romanvht.byedpi.services.appStatusState
import io.github.romanvht.byedpi.ui.R2Ui
import io.github.romanvht.byedpi.utility.getPreferences
import kotlinx.coroutines.launch

class ConnectionControlsActivity : BaseActivity() {
    private val vpnPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) ServiceManager.start(this, Mode.VPN)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = R2Ui(this)
        val content = setupDetailScreen(R.string.lab_vpn)
        val panel = ui.panel(padding = 14)
        val label = ui.label("", 20, bold = true)
        ui.add(panel, label)
        for ((mode, title) in listOf(Mode.VPN to R.string.lab_vpn_active, Mode.Proxy to R.string.lab_proxy_active)) {
            ui.add(panel, ui.actionRow(R.drawable.ic_power, getText(title)) { startIfIdle(mode) }, 8)
        }
        ui.add(panel, ui.actionRow(R.drawable.ic_close, getText(R.string.vpn_disconnect), danger = true) {
            ServiceManager.stop()
        }, 8)
        ui.add(content, panel)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                appStatusState.collect { (status, mode) -> label.setText(connectionLabel(status, mode)) }
            }
        }
        ServiceManager.refresh(this)
    }

    private fun startIfIdle(mode: Mode) {
        if (TestService.isRunning) {
            Toast.makeText(this, R.string.test_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        if (appStatus.first == AppStatus.Running || NativeEngine.running(this) != null) {
            Toast.makeText(this, R.string.settings_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        getPreferences().edit().putString("byedpi_mode", mode.name.lowercase(java.util.Locale.ROOT)).apply()
        val consent = if (mode == Mode.VPN) VpnService.prepare(this) else null
        if (consent == null) ServiceManager.start(this, mode) else vpnPermission.launch(consent)
    }
}

class ToolsDetailsActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val licenses = intent.getBooleanExtra("licenses", false)
        val content = setupDetailScreen(if (licenses) R.string.ne_source else R.string.diagnostics)
        val ui = R2Ui(this)
        val panel = ui.panel(padding = 14)
        ui.add(content, panel)
        if (licenses) {
            val sources = listOf(
                Triple("NetEvolve / ByeByeDPI", "GPL-3.0", "https://github.com/Vladimlr-D/ByeByeDPI"),
                Triple("ByeDPI", "MIT", "https://github.com/hufrea/byedpi"),
                Triple("HevSocks5Tunnel", "MIT", "https://github.com/heiher/hev-socks5-tunnel"),
                Triple("AndroidX / Material / Gson", "Apache-2.0", "https://www.apache.org/licenses/LICENSE-2.0"),
            )
            for ((name, license, url) in sources) {
                ui.add(panel, ui.actionRow(R.drawable.ic_code, name, license) {
                    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                }, 6)
            }
        } else {
            val (status, mode) = appStatus
            ui.add(panel, ui.label(getText(connectionLabel(status, mode)), 20, bold = true))
            ui.add(panel, ui.label("NetEvolve ${BuildConfig.VERSION_NAME} · Android ${android.os.Build.VERSION.SDK_INT}", 14), 6)
            ui.add(panel, ui.label("ByeDPI · ba53229 / HEV · 4d6c334", 14), 6)
            val preferences = getPreferences()
            ui.add(panel, ui.label("${getString(R.string.ne_dns_tab)} · " +
                (preferences.getString("dns_ip", null) ?: getString(R.string.dns_system)), 14), 6)
            ui.add(panel, ui.label(getString(if (TestService.isRunning) R.string.r2_research_active else R.string.r2_dns_empty), 14), 6)
        }
    }
}

private fun BaseActivity.setupDetailScreen(title: Int): LinearLayout {
    setContentView(R.layout.activity_lab)
    findViewById<View>(R.id.lab_navigation).visibility = View.GONE
    findViewById<MaterialToolbar>(R.id.toolbar).apply {
        setTitle(title)
        setNavigationIcon(R.drawable.ic_r2_library_back)
        setNavigationContentDescription(android.R.string.cancel)
        setNavigationOnClickListener { finish() }
    }
    return findViewById(R.id.lab_content)
}

private fun connectionLabel(status: AppStatus, mode: Mode) = when {
    status != AppStatus.Running -> R.string.lab_disconnected
    mode == Mode.VPN -> R.string.lab_vpn_active
    else -> R.string.lab_proxy_active
}
