package com.bacon.launcher.model

import android.os.UserHandle

/** One launchable activity. [key] is stable across reloads: "package/activity". */
data class AppEntry(
    val key: String,
    val packageName: String,
    val activityName: String,
    val label: String,
    val user: UserHandle,
)
