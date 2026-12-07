package io.github.romanvht.byedpi.fragments

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import io.github.romanvht.byedpi.ui.ApplicationPicker
import io.github.romanvht.byedpi.utility.getPreferences

class AppSelectionFragment : Fragment() {
    private var picker: ApplicationPicker? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View =
        FrameLayout(requireContext())

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val preferences = requireContext().getPreferences()
        val selected = savedInstanceState?.getStringArrayList("selection")?.toSet()
            ?: preferences.getStringSet("selected_apps", emptySet()).orEmpty()
        val selector = ApplicationPicker(requireContext(), viewLifecycleOwner.lifecycleScope, selected, multiple = true) {
            preferences.edit().putStringSet("selected_apps", it).apply()
            if (parentFragmentManager.backStackEntryCount > 0) parentFragmentManager.popBackStack()
            else requireActivity().finish()
        }
        picker = selector
        val layout = android.widget.LinearLayout(requireContext()).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            addView(io.github.romanvht.byedpi.ui.guideHelp(requireActivity(), "routing"))
            addView(selector.view(), android.widget.LinearLayout.LayoutParams(-1, 0, 1f))
        }
        (view as FrameLayout).addView(layout, FrameLayout.LayoutParams(-1, -1))
    }

    override fun onSaveInstanceState(outState: Bundle) {
        picker?.let { outState.putStringArrayList("selection", ArrayList(it.selection())) }
        super.onSaveInstanceState(outState)
    }

    override fun onDestroyView() {
        picker = null
        super.onDestroyView()
    }
}
