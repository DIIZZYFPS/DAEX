package com.daex.android.framework.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import com.daex.android.framework.cards.Spot
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

/**
 * Where the user is; null when that isn't known. `precise` asks for the exact position, which a
 * route needs and a forecast doesn't. The user may still give only the rough one; [Spot.isRough]
 * says so.
 */
fun interface Whereabouts {
    suspend fun here(precise: Boolean): Spot?

    companion object {
        private val words =
            setOf("", "now", "here", "me", "my", "your", "the", "user", "user's", "current", "location", "position")

        /** Whether the model's words for a place mean where the user is, rather than a name. */
        fun isHere(place: String) = place.lowercase().split(' ', '_').all { it in words }
    }
}

/** Where the phone is, if the user lets DAEX know. */
class PhoneWhereabouts(private val context: Context, private val permissions: RuntimePermissions) : Whereabouts {

    @SuppressLint("MissingPermission") // RuntimePermissions checks it
    override suspend fun here(precise: Boolean): Spot? {
        val isPrecise = precise && permissions.hasOrAskOnce(Manifest.permission.ACCESS_FINE_LOCATION)
        if (!isPrecise && !permissions.has(Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val known = manager.getProviders(true).mapNotNull { manager.getLastKnownLocation(it) }.maxByOrNull { it.time }
        val age = known?.let { System.currentTimeMillis() - it.time } ?: Long.MAX_VALUE
        val location = known?.takeIf { age < FRESH_MS }
            ?: withTimeoutOrNull(LOCATE_MS) { locate(manager) }
            ?: known?.takeIf { age < USABLE_MS }
        return location?.let { Spot(Spot.HERE, it.latitude, it.longitude, isRough = !isPrecise) }
    }

    @Suppress("ReturnCount")
    @SuppressLint("MissingPermission")
    private suspend fun locate(manager: LocationManager): Location? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }
        val provider = wanted.find { manager.isProviderEnabled(it) } ?: return null
        return suspendCancellableCoroutine { waiting ->
            val signal = CancellationSignal()
            waiting.invokeOnCancellation { signal.cancel() }
            manager.getCurrentLocation(provider, signal, context.mainExecutor) { waiting.resume(it) }
        }
    }

    private companion object {
        const val FRESH_MS = 2 * 60 * 1000L
        const val USABLE_MS = 60 * 60 * 1000L
        const val LOCATE_MS = 6_000L
    }
}
