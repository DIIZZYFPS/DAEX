package com.daex.android.framework.tools

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** Asks Android for a permission the first time a tool needs it. The activity sets [ask]. */
class RuntimePermissions(private val context: Context) {
    @Volatile var ask: (suspend (String) -> Boolean)? = null

    suspend fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED ||
            ask?.invoke(permission) == true
}
