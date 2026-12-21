package com.bacon.launcher.model

import android.content.Context
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.util.Log
import java.text.Collator
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Enumerates launchable apps with LauncherApps (no QUERY_ALL_PACKAGES needed on
 * Android 11+ for this call) and streams icons in from a single background thread.
 */
class AppRepository(
    private val context: Context,
    private val icons: IconCache,
) {
    interface Listener {
        /** Called on the main thread once labels are known; icons may still be loading. */
        fun onAppsLoaded(apps: List<AppEntry>)

        /** Called on the main thread after an icon has been rendered and cached. */
        fun onIconReady(key: String)
    }

    private val launcherApps: LauncherApps? = context.getSystemService(LauncherApps::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val infoByKey = ConcurrentHashMap<String, LauncherActivityInfo>()
    private val executor: ExecutorService = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "bacon-icons").apply { isDaemon = true }
    }
    private val generation = AtomicInteger(0)

    @Volatile
    private var apps: List<AppEntry> = emptyList()

    @Volatile
    private var listener: Listener? = null

    fun load(listener: Listener) {
        this.listener = listener
        val gen = generation.incrementAndGet()
        executor.execute {
            val loaded = try {
                val list = launcherApps?.getActivityList(null, Process.myUserHandle()).orEmpty()
                val ownPackage = context.packageName
                val entries = ArrayList<AppEntry>(list.size)
                infoByKey.clear()
                for (info in list) {
                    val appInfo = info.applicationInfo
                    val pkg = appInfo.packageName
                    if (pkg == ownPackage) continue
                    val activityName = info.name
                    if (activityName.isNullOrEmpty()) continue
                    val label = (info.label ?: pkg).toString().trim()
                    if (label.isEmpty()) continue
                    val key = "$pkg/$activityName"
                    if (infoByKey.putIfAbsent(key, info) != null) continue
                    entries.add(
                        AppEntry(
                            key = key,
                            packageName = pkg,
                            activityName = activityName,
                            label = label,
                            user = Process.myUserHandle(),
                        ),
                    )
                }
                val collator = Collator.getInstance()
                entries.sortWith { a, b ->
                    val byLabel = collator.compare(a.label.lowercase(), b.label.lowercase())
                    if (byLabel != 0) byLabel else a.key.compareTo(b.key)
                }
                entries
            } catch (t: Throwable) {
                Log.w(TAG, "Could not enumerate activities", t)
                emptyList()
            }
            if (generation.get() != gen) return@execute
            main.post {
                if (generation.get() != gen) return@post
                apps = loaded
                icons.retainOnly(loaded.mapTo(HashSet()) { it.key })
                this.listener?.onAppsLoaded(loaded)
            }
        }
    }

    /**
     * Renders icons for [priority] keys first (dock + Home), then everything else.
     * Safe to call repeatedly; icons already in the cache are skipped.
     */
    fun loadIcons(priority: List<String>) {
        val gen = generation.get()
        val current = apps
        if (current.isEmpty()) return
        val ordered = ArrayList<AppEntry>(current.size)
        val byKey = current.associateBy { it.key }
        val seen = HashSet<String>()
        for (key in priority) {
            val entry = byKey[key] ?: continue
            if (seen.add(key)) ordered.add(entry)
        }
        for (entry in current) {
            if (seen.add(entry.key)) ordered.add(entry)
        }
        executor.execute {
            val dpi = context.resources.displayMetrics.densityDpi
            for (entry in ordered) {
                if (generation.get() != gen) return@execute
                if (icons.getReal(entry.key) != null) continue
                val info = infoByKey[entry.key] ?: continue
                try {
                    val drawable = info.getIcon(dpi) ?: continue
                    val rendered = icons.makeIcon(drawable, entry)
                    if (generation.get() != gen) return@execute
                    icons.putReal(entry.key, rendered)
                    main.post {
                        if (generation.get() == gen) listener?.onIconReady(entry.key)
                    }
                } catch (t: Throwable) {
                    Log.w(TAG, "Could not render icon for ${entry.key}", t)
                }
            }
        }
    }

    fun dispose() {
        generation.incrementAndGet()
        listener = null
        executor.shutdownNow()
    }

    companion object {
        private const val TAG = "BaconApps"
    }
}
