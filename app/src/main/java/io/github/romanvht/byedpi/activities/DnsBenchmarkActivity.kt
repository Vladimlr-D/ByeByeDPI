package io.github.romanvht.byedpi.activities

import android.os.Bundle
import android.view.View
import android.view.MenuItem
import android.widget.FrameLayout
import androidx.core.view.isVisible
import com.google.android.material.appbar.MaterialToolbar
import io.github.romanvht.byedpi.R

class DnsBenchmarkActivity : BaseActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_lab)
        findViewById<View>(R.id.lab_navigation).isVisible = false
        findViewById<MaterialToolbar>(R.id.toolbar).apply {
            setTitle(R.string.lab_dns)
            logo = getDrawable(R.drawable.netevolve_dns_mark)
            setNavigationIcon(R.drawable.ic_r2_library_back)
            navigationContentDescription = getText(R.string.r5_dns_back)
            setNavigationOnClickListener { finish() }
            menu.add(R.string.theme_settings).apply {
                setIcon(R.drawable.ic_palette)
                setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                setOnMenuItemClickListener { showThemeChooser(); true }
            }
        }

        val previous = findViewById<View>(R.id.lab_scroll)
        val parent = previous.parent as android.view.ViewGroup
        val index = parent.indexOfChild(previous)
        val params = previous.layoutParams
        parent.removeView(previous)
        parent.addView(FrameLayout(this).apply { id = R.id.r2_dns_container }, index, params)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(R.id.r2_dns_container, DnsBenchmarkFragment()).commit()
        }
    }
}
