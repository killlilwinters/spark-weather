package com.sparkweather.core.data

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.sparkweather.core.model.DefaultLocations
import com.sparkweather.core.model.SavedLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.ZoneId
import java.util.Locale
import kotlin.coroutines.resume

/** Without a network Android cannot name a place. As long as it is the same one as [known], its name still holds. */
internal fun SavedLocation.orNamedAs(known: SavedLocation): SavedLocation =
    if (name == DefaultLocations.UNNAMED && known.isLocated && !isAwayFrom(known)) {
        copy(name = known.name, admin1 = known.admin1, country = known.country)
    } else {
        this
    }

class DeviceLocationProvider(context: Context) {
    private val appContext = context.applicationContext

    fun hasLocationPermission(): Boolean {
        val coarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val fine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        return coarse || fine
    }

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocation(): SavedLocation? {
        if (!hasLocationPermission()) return null
        val manager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null

        val loc = withTimeoutOrNull(3500L) {
            requestFromProvider(manager, LocationManager.FUSED_PROVIDER)
                ?: requestFromProvider(manager, LocationManager.NETWORK_PROVIDER)
        } ?: lastKnownFallback(manager) ?: return null

        val address = withTimeoutOrNull(2500L) { reverseGeocode(loc.latitude, loc.longitude) }
        val city = address?.locality
            ?: address?.subAdminArea
            ?: address?.adminArea
            ?: DefaultLocations.UNNAMED

        return SavedLocation(
            id = DefaultLocations.MY_LOCATION_ID,
            name = city,
            admin1 = address?.adminArea.orEmpty(),
            country = address?.countryName.orEmpty(),
            latitude = loc.latitude,
            longitude = loc.longitude,
            timezoneId = ZoneId.systemDefault().id,
            isCurrentLocation = true,
            sortOrder = 0
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestFromProvider(
        manager: LocationManager,
        provider: String
    ): Location? = suspendCancellableCoroutine { cont ->
        val enabled = runCatching { manager.isProviderEnabled(provider) }.getOrDefault(false)
        if (!enabled) {
            if (cont.isActive) cont.resume(null)
            return@suspendCancellableCoroutine
        }
        val signal = CancellationSignal()
        cont.invokeOnCancellation { signal.cancel() }
        runCatching {
            manager.getCurrentLocation(
                provider,
                signal,
                appContext.mainExecutor
            ) { location ->
                if (cont.isActive) cont.resume(location)
            }
        }.onFailure {
            if (cont.isActive) cont.resume(null)
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnownFallback(manager: LocationManager): Location? {
        val providers = listOf(
            LocationManager.FUSED_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        return providers.firstNotNullOfOrNull { provider ->
            runCatching { manager.getLastKnownLocation(provider) }.getOrNull()
        }
    }

    private suspend fun reverseGeocode(lat: Double, lon: Double): Address? =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            suspendCancellableCoroutine { cont ->
                runCatching {
                    val geocoder = Geocoder(appContext, ShownLanguage.locale)
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<Address>) {
                            if (cont.isActive) cont.resume(addresses.firstOrNull())
                        }

                        override fun onError(errorMessage: String?) {
                            if (cont.isActive) cont.resume(null)
                        }
                    })
                }.onFailure {
                    if (cont.isActive) cont.resume(null)
                }
            }
        }
}
