package dev.owl.app.ui.components

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.net.toUri
import dev.owl.app.location.LocationRecorder

/** Permission checks for the onboarding checklist and the location switch. The UI never calls BLE itself. */
object OwlPermissions {
    val nearby = arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    val foregroundLocation = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    const val BACKGROUND_LOCATION = Manifest.permission.ACCESS_BACKGROUND_LOCATION

    fun granted(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasNearby(context: Context): Boolean = nearby.all { granted(context, it) }

    fun hasNotifications(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            granted(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }

    /** Precise or approximate: either is enough to record and to ask for "항상 허용" ([LocationRecorder] accepts both). */
    fun hasForegroundLocation(context: Context): Boolean = foregroundLocation.any { granted(context, it) }

    fun hasBackgroundLocation(context: Context): Boolean = granted(context, BACKGROUND_LOCATION)

    fun ignoresBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    /** System dialog asking to exempt Owl from Doze app standby (A2: sync must keep running). */
    fun batteryOptimizationIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:${context.packageName}".toUri())

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())

    /** The system's 사용 정보 접근 list (A18). This permission has no in-app prompt. */
    fun usageAccessIntent(): Intent = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
}

/** Opens [intent], else [fallback]. If neither exists the caller's row keeps showing what is missing. */
fun Context.startSafely(intent: Intent, fallback: Intent? = null) {
    try {
        startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        if (fallback != null) {
            try {
                startActivity(fallback)
            } catch (_: ActivityNotFoundException) {
                // Nothing to open on this phone.
            }
        }
    }
}

/**
 * Returns a function that asks for runtime permissions, then calls [onResult]. Once the system stops
 * showing its dialog (asked before, no rationale: "don't ask again" or two denials), it opens the
 * app's settings page instead, so the button never does nothing.
 *
 * Asking for [OwlPermissions.BACKGROUND_LOCATION] on Android 11+ opens the app's location permission
 * page, where "항상 허용" is offered; the in-app dialog never offers it.
 */
@Composable
fun rememberPermissionRequest(onResult: () -> Unit): (Array<String>) -> Unit {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val multiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onResult() }
    val singleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onResult() }
    return { perms ->
        // Kept across app restarts: after one, a blocked permission would otherwise cost a tap that shows nothing.
        val prefs = context.getSharedPreferences(ASKED_PREFS, Context.MODE_PRIVATE)
        val asked = prefs.getStringSet(KEY_ASKED, emptySet()).orEmpty()
        val blocked = activity != null && perms.any { it in asked } &&
            perms.none { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }
        if (blocked) {
            context.startSafely(OwlPermissions.appDetailsIntent(context))
        } else {
            prefs.edit { putStringSet(KEY_ASKED, asked + perms) }
            if (perms.size == 1) singleLauncher.launch(perms[0]) else multiLauncher.launch(perms)
        }
    }
}

private const val ASKED_PREFS = "permission_requests"
private const val KEY_ASKED = "asked"
