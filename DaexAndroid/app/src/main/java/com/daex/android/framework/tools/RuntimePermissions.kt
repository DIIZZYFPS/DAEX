package com.daex.android.framework.tools

import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat

/** Asks Android for a permission the first time a tool needs it. The activity sets [ask]. */
class RuntimePermissions(private val context: Context) {
    @Volatile var ask: (suspend (String) -> Boolean)? = null

    private val asked = mutableSetOf<String>()

    /** Like [has], but doesn't ask again after a no until DAEX is restarted: there is another way. */
    suspend fun hasOrAskOnce(permission: String): Boolean =
        if (asked.add(permission)) {
            has(permission)
        } else {
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }

    suspend fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED ||
            ask?.invoke(permission) == true
}
