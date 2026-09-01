package com.dokeraj.androtainer.dialogs

import android.app.Dialog
import android.os.Bundle
import androidx.fragment.app.DialogFragment
import com.dokeraj.androtainer.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.noties.markwon.Markwon

/**
 * Tips sheet for the gestures that are not otherwise discoverable.
 *
 * Was a hand-built dialog layout titled "Hidden Functionalities", which read as
 * an easter egg rather than help. MaterialAlertDialogBuilder gives the M3 shape,
 * scrim and elevation for free instead of reproducing them by hand.
 */
class ShowHiddenFeaturesDiag : DialogFragment() {

    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val body = Markwon.builder(requireContext()).build()
            .toMarkdown(getString(R.string.hiddenExplanations))

        return MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.tips_title)
            .setMessage(body)
            .setPositiveButton(R.string.got_it) { d, _ -> d.dismiss() }
            .create()
    }
}
