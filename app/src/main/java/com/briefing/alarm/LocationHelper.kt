package com.briefing.alarm

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

object LocationHelper {

    /** (위도, 경도, 방금 잡은 위치인지). 실패하면 마지막 저장 위치, 그것도 없으면 null. */
    suspend fun current(context: Context): Triple<Double, Double, Boolean>? {
        val prefs = Prefs(context)
        val loc = if (hasPermission(context)) fetch(context) else null
        if (loc != null) {
            prefs.lastLat = loc.latitude
            prefs.lastLon = loc.longitude
            return Triple(loc.latitude, loc.longitude, true)
        }
        val lat = prefs.lastLat
        val lon = prefs.lastLon
        return if (lat != null && lon != null) Triple(lat, lon, false) else null
    }

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    private suspend fun fetch(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val providers = buildList {
            if (Build.VERSION.SDK_INT >= 31) add(LocationManager.FUSED_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            add(LocationManager.GPS_PROVIDER)
        }.filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        if (Build.VERSION.SDK_INT >= 30) {
            for (p in providers) {
                val l = withTimeoutOrNull(8000) {
                    suspendCancellableCoroutine<Location?> { cont ->
                        val signal = CancellationSignal()
                        cont.invokeOnCancellation { signal.cancel() }
                        lm.getCurrentLocation(p, signal, context.mainExecutor) { cont.resume(it) }
                    }
                }
                if (l != null) return l
            }
        }
        // 구형 기기 또는 실패 시: 최근 위치 중 가장 새 것
        return providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
    }
}
