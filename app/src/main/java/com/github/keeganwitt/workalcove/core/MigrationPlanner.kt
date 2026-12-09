package com.github.keeganwitt.workalcove.core

data class ScannedWorkApp(
    val packageName: String,
    val label: String,
)

data class ReclonePlan(
    val cloneableFromMain: List<ScannedWorkApp>,
    val alreadyInWork: List<ScannedWorkApp>,
    val manualReinstall: List<ScannedWorkApp>,
)

object MigrationPlanner {
    private val KNOWN_WORK_PROFILE_MANAGERS: Set<String> =
        setOf(
            "com.github.keeganwitt.workalcove",
            "net.typeblog.shelter",
            "com.arcturus.haven",
            "io.github.kennethchoinfosec.haven",
            "com.monstera.harbor",
            "com.oasisfeng.island",
            "com.oasisfeng.island.fdroid",
        )

    fun filterMigratableApps(apps: List<ScannedWorkApp>): List<ScannedWorkApp> =
        apps
            .asSequence()
            .filter { it.packageName.isNotBlank() && it.packageName !in KNOWN_WORK_PROFILE_MANAGERS }
            .distinctBy { it.packageName }
            .sortedBy { it.label.lowercase() }
            .toList()

    fun plan(
        scannedApps: List<ScannedWorkApp>,
        mainProfilePackages: Set<String>,
        currentWorkPackages: Set<String>,
    ): ReclonePlan {
        val eligible = filterMigratableApps(scannedApps)
        val alreadyInWork = ArrayList<ScannedWorkApp>()
        val cloneable = ArrayList<ScannedWorkApp>()
        val manual = ArrayList<ScannedWorkApp>()
        for (app in eligible) {
            when {
                app.packageName in currentWorkPackages -> alreadyInWork.add(app)
                app.packageName in mainProfilePackages -> cloneable.add(app)
                else -> manual.add(app)
            }
        }
        return ReclonePlan(
            cloneableFromMain = cloneable,
            alreadyInWork = alreadyInWork,
            manualReinstall = manual,
        )
    }

    fun mergeIntoChecklist(
        existingChecklist: String,
        scannedApps: List<ScannedWorkApp>,
    ): String {
        val eligible = filterMigratableApps(scannedApps)
        val lines =
            existingChecklist
                .lines()
                .map { it.trimEnd() }
                .filter { it.isNotBlank() }
                .toMutableList()
        for (app in eligible) {
            val alreadyPresent = lines.any { it.contains(app.packageName) }
            if (!alreadyPresent) {
                lines.add("${app.label} (${app.packageName})")
            }
        }
        return lines.joinToString("\n")
    }

    fun serialize(apps: List<ScannedWorkApp>): String =
        filterMigratableApps(apps).joinToString("\n") { app ->
            val safeLabel = app.label.replace('\t', ' ').replace('\n', ' ').trim()
            "${app.packageName}\t$safeLabel"
        }

    fun deserialize(raw: String?): List<ScannedWorkApp> {
        if (raw.isNullOrBlank()) return emptyList()
        return raw
            .lines()
            .mapNotNull { line ->
                val idx = line.indexOf('\t')
                if (idx <= 0) return@mapNotNull null
                val pkg = line.substring(0, idx).trim()
                val label = line.substring(idx + 1).trim().ifEmpty { pkg }
                if (pkg.isEmpty()) null else ScannedWorkApp(pkg, label)
            }.let { filterMigratableApps(it) }
    }
}
