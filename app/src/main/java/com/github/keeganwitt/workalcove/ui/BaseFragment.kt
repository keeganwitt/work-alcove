package com.github.keeganwitt.workalcove.ui

import androidx.fragment.app.Fragment

// Some utility extensions to the Fragment class...
abstract class BaseFragment : Fragment() {
    // Convenience method to call getActivity().runOnUiThread()
    // without bothering about NPEs
    protected fun runOnUiThread(task: Runnable) {
        activity?.runOnUiThread(task)
    }
}
