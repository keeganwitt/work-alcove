package com.github.keeganwitt.workalcove.ui

import android.app.Dialog
import android.os.Bundle
import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.core.os.bundleOf
import androidx.core.text.bold
import androidx.core.text.buildSpannedString
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.github.keeganwitt.workalcove.R

class HelpDialog : AppCompatDialogFragment() {
    override fun onCreateDialog(savedInstanceState: Bundle?): Dialog {
        val builder = MaterialAlertDialogBuilder(requireContext())
        val topic = arguments?.getString(ARG_TOPIC)?.let(Topic::valueOf)

        if (topic == null) {
            val topics = Topic.entries
            return builder
                .setTitle(R.string.help_title)
                .setItems(topics.map { getText(it.title) }.toTypedArray()) { _, index ->
                    forTopic(topics[index]).show(parentFragmentManager, TAG)
                }.setNegativeButton(android.R.string.cancel, null)
                .create()
        }

        return builder
            .setTitle(topic.title)
            .setMessage(topic.body?.let { getText(it) } ?: setupMessage())
            .setNeutralButton(R.string.help_topics) { _, _ ->
                HelpDialog().show(parentFragmentManager, TAG)
            }.setPositiveButton(android.R.string.ok, null)
            .create()
    }

    private fun setupMessage(): CharSequence =
        buildSpannedString {
            bold { append(getText(R.string.setup_wizard_permissions)) }
            append("\n\n")
            append(getText(R.string.setup_wizard_permissions_text))
            append("\n\n")
            bold { append(getText(R.string.setup_wizard_compatibility)) }
            append("\n\n")
            append(getText(R.string.setup_wizard_compatibility_text))
        }

    private enum class Topic(
        @StringRes val title: Int,
        @StringRes val body: Int?,
    ) {
        WORK_APPS(R.string.help_work_apps_title, R.string.help_work_apps_text),
        FREEZING(R.string.help_freezing_title, R.string.help_freezing_text),
        FILES(R.string.help_files_title, R.string.help_files_text),
        PRIVACY(R.string.help_privacy_title, R.string.help_privacy_text),
        CALENDAR(R.string.help_calendar_title, R.string.help_calendar_text),
        SETUP(R.string.setup_help, null),
    }

    companion object {
        const val TAG = "help"
        private const val ARG_TOPIC = "topic"

        fun forSetup(): HelpDialog = forTopic(Topic.SETUP)

        private fun forTopic(topic: Topic): HelpDialog =
            HelpDialog().apply {
                arguments = Bundle().apply { putString(ARG_TOPIC, topic.name) }
            }
    }
}
