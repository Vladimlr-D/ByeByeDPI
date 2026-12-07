package io.github.romanvht.byedpi.ui

import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import io.github.romanvht.byedpi.R
import io.github.romanvht.byedpi.activities.GuideActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal fun guideHelp(activity: FragmentActivity, articleId: String): MaterialButton {
    val ui = R2Ui(activity)
    return MaterialButton(activity).apply {
        text = "?"
        contentDescription = activity.getText(R.string.r4_guide_help)
        minWidth = ui.dp(48)
        minimumWidth = ui.dp(48)
        minHeight = ui.dp(48)
        ui.styleR3Button(this, primary = false)
        setOnClickListener {
            activity.lifecycleScope.launch {
                val article = withContext(Dispatchers.IO) {
                    runCatching { GuideCatalog.load(activity).find(articleId) }.getOrNull()
                } ?: return@launch
                if (activity.isFinishing) return@launch
                val text = article.text(GuideCatalog.russian(activity))
                if (activity.resources.configuration.screenWidthDp >= 600) {
                    AlertDialog.Builder(activity).setTitle(text.title).setMessage(text.summary)
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.r4_guide_full) { _, _ ->
                            activity.startActivity(GuideActivity.intent(activity, articleId))
                        }.show()
                } else {
                    val dialog = BottomSheetDialog(activity)
                    val body = ui.panel(padding = 18)
                    ui.add(body, ui.label(text.title, 18, bold = true))
                    ui.add(body, ui.label(text.summary, 14), 8)
                    ui.add(body, MaterialButton(activity).apply {
                        ui.styleR3Button(this, primary = true)
                        setText(R.string.r4_guide_full)
                        setOnClickListener {
                            dialog.dismiss()
                            activity.startActivity(GuideActivity.intent(activity, articleId))
                        }
                    }, 10)
                    dialog.setContentView(body)
                    dialog.show()
                }
            }
        }
    }
}
