package dev.puklic.desktop

import org.jetbrains.skia.FontMgr
import org.sqlite.SQLiteJDBCLoader
import kotlin.concurrent.thread

/**
 * Runs start-up work that has no dependency on the UI thread in parallel with it: the native
 * SQLite library is extracted and loaded, and Skia scans the system fonts. Both are otherwise
 * done lazily on the critical path (first database access, first text layout) and cost about
 * 0.1 s and 0.2 s of cold start respectively. Failures are ignored on purpose, because the
 * regular code path repeats the same initialisation and reports its own errors.
 */
internal object StartupWarmup {
    private val tasks: List<Pair<String, () -> Unit>> = listOf(
        "warmup-sqlite" to { SQLiteJDBCLoader.initialize() },
        "warmup-fonts" to { FontMgr.default.familiesCount },
    )

    fun start() {
        tasks.forEach { (name, task) ->
            thread(name = name, isDaemon = true) { runCatching { task() } }
        }
    }
}
