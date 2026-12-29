package com.odkan.android.agent.runtime.tools

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

object GetLocationTool : AgentTool {
    override val name = "get_location"
    override val description = "Gets the device's current GPS/network latitude, longitude, accuracy, and approximate street address."
    override val parametersSchema = schema()

    @SuppressLint("MissingPermission")
    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val context = ctx.appContext
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

        if (!hasFine && !hasCoarse) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Location permission (ACCESS_FINE_LOCATION / ACCESS_COARSE_LOCATION) is not granted.")
                }
            )
        }

        val fusedClient = LocationServices.getFusedLocationProviderClient(context)
        var location: Location? = withTimeoutOrNull(4000L) {
            suspendCancellableCoroutine { cont ->
                fusedClient.lastLocation
                    .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                    .addOnFailureListener { if (cont.isActive) cont.resume(null) }
            }
        }

        if (location == null) {
            val cts = CancellationTokenSource()
            location = withTimeoutOrNull(8000L) {
                suspendCancellableCoroutine { cont ->
                    cont.invokeOnCancellation { cts.cancel() }
                    val priority = if (hasFine) Priority.PRIORITY_HIGH_ACCURACY else Priority.PRIORITY_BALANCED_POWER_ACCURACY
                    fusedClient.getCurrentLocation(priority, cts.token)
                        .addOnSuccessListener { loc -> if (cont.isActive) cont.resume(loc) }
                        .addOnFailureListener { if (cont.isActive) cont.resume(null) }
                }
            }
        }

        if (location == null) {
            val lm = context.getSystemService(LocationManager::class.java)
            location = lm?.getLastKnownLocation(LocationManager.GPS_PROVIDER)
                ?: lm?.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
        }

        if (location == null) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Unable to obtain current device location. Make sure GPS/Location is turned on.")
                }
            )
        }

        val addressText = withContext(Dispatchers.IO) {
            try {
                @Suppress("DEPRECATION")
                val list = Geocoder(context, Locale.getDefault()).getFromLocation(location.latitude, location.longitude, 1)
                list?.firstOrNull()?.getAddressLine(0)
            } catch (_: Exception) {
                null
            }
        }

        return ToolExecutionOutcome.Continue(
            responsePayload = JSONObject().apply {
                put("success", true)
                put("latitude", location.latitude)
                put("longitude", location.longitude)
                put("accuracy_meters", location.accuracy.toDouble())
                if (!addressText.isNullOrBlank()) {
                    put("address", addressText)
                }
            },
            statusMessage = trEn("Konum alındı", "Location retrieved"),
            voiceMessage = trEn("Konum bilgisi alındı", "Location retrieved")
        )
    }
}

object OpenMapWithRouteTool : AgentTool {
    override val name = "open_map_with_route"
    override val description = "Opens navigation/directions in Maps to a destination address, place name, or 'lat,lng' coordinates."
    override val parametersSchema = schema(
        properties = mapOf(
            "destination" to prop("STRING", "Destination place name, address, or 'latitude,longitude'."),
            "mode" to prop("STRING", "Travel mode: 'driving' (default), 'walking', or 'transit'.")
        ),
        required = listOf("destination")
    )

    override suspend fun execute(args: JSONObject, ctx: ToolExecutionContext): ToolExecutionOutcome {
        val destination = args.optString("destination", "").trim()
        if (destination.isBlank()) {
            return ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", "Destination is required.")
                }
            )
        }

        val modeChar = when (args.optString("mode", "driving").lowercase()) {
            "walking", "walk" -> "w"
            "bicycling", "bike" -> "b"
            "transit" -> "r"
            else -> "d"
        }

        return try {
            val navIntent = Intent(
                Intent.ACTION_VIEW,
                Uri.parse("google.navigation:q=${Uri.encode(destination)}&mode=$modeChar")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (navIntent.resolveActivity(ctx.appContext.packageManager) != null) {
                ctx.appContext.startActivity(navIntent)
            } else {
                val geoIntent = Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse("geo:0,0?q=${Uri.encode(destination)}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                ctx.appContext.startActivity(geoIntent)
            }

            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", true)
                    put("destination", destination)
                    put("mode", modeChar)
                },
                statusMessage = trEn("Rota açılıyor: $destination", "Opening route: $destination"),
                voiceMessage = trEn("$destination için rota açılıyor", "Opening route to $destination")
            )
        } catch (e: Exception) {
            ToolExecutionOutcome.Continue(
                responsePayload = JSONObject().apply {
                    put("success", false)
                    put("error", e.localizedMessage ?: "Failed to open map route")
                }
            )
        }
    }
}
