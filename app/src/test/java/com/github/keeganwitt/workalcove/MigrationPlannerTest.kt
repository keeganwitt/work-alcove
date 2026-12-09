package com.github.keeganwitt.workalcove

import com.github.keeganwitt.workalcove.core.MigrationPlanner
import com.github.keeganwitt.workalcove.core.ScannedWorkApp
import org.junit.Assert.assertEquals
import org.junit.Test

class MigrationPlannerTest {
    @Test
    fun filterAndPlan_excludesManagersAndSplitsByProfilePresence() {
        val scanned =
            listOf(
                ScannedWorkApp("net.typeblog.shelter", "Shelter"),
                ScannedWorkApp("com.oasisfeng.island", "Island"),
                ScannedWorkApp("dev.workalcove.android", "Work Alcove"),
                ScannedWorkApp("com.example.cloned", "Slack"),
                ScannedWorkApp("com.example.cloned", "Slack Duplicate"),
                ScannedWorkApp("com.example.already", "Calendar"),
                ScannedWorkApp("com.example.workonly", "Work VPN"),
            )

        val plan =
            MigrationPlanner.plan(
                scannedApps = scanned,
                mainProfilePackages = setOf("com.example.cloned", "com.example.already"),
                currentWorkPackages = setOf("com.example.already"),
            )

        assertEquals(listOf("com.example.cloned"), plan.cloneableFromMain.map { it.packageName })
        assertEquals(listOf("com.example.already"), plan.alreadyInWork.map { it.packageName })
        assertEquals(listOf("com.example.workonly"), plan.manualReinstall.map { it.packageName })
    }

    @Test
    fun mergeIntoChecklist_preservesManualNotesAndAvoidsDuplicates() {
        val merged =
            MigrationPlanner.mergeIntoChecklist(
                existingChecklist = "Export 2FA codes\nSlack (com.example.slack)",
                scannedApps =
                    listOf(
                        ScannedWorkApp("com.example.slack", "Slack"),
                        ScannedWorkApp("com.example.mail", "Mail"),
                    ),
            )
        assertEquals(
            "Export 2FA codes\nSlack (com.example.slack)\nMail (com.example.mail)",
            merged,
        )
    }

    @Test
    fun serializeAndDeserialize_roundTripsCleanly() {
        val apps =
            listOf(
                ScannedWorkApp("com.example.b", "Beta", isSystem = true),
                ScannedWorkApp("com.example.a", "Alpha\tApp", isSystem = false),
            )
        val restored = MigrationPlanner.deserialize(MigrationPlanner.serialize(apps))
        assertEquals(
            listOf(
                ScannedWorkApp("com.example.a", "Alpha App", isSystem = false),
                ScannedWorkApp("com.example.b", "Beta", isSystem = true),
            ),
            restored,
        )
    }
}
