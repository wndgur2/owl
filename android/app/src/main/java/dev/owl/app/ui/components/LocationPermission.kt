package dev.owl.app.ui.components

import android.content.Context
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.owl.app.R

/** What the guide dialog is about to send the user to (decisions #56). */
enum class LocationGuide {
    /** No location permission yet: the in-app dialog, then the system page with "항상 허용". */
    BOTH_STEPS,

    /** "앱 사용 중" already granted: only the system page with "항상 허용". */
    ALWAYS,
}

/**
 * A5 needs "항상 허용", which Android 11+ only offers on a second system screen after the in-app
 * dialog (that dialog never shows it). Going there unannounced looks broken, so [start] first shows
 * [LocationPermissionGuide] saying what to pick on each screen, and only then moves on.
 */
@Stable
class LocationPermissionFlow internal constructor(
    private val context: Context,
    guideState: MutableState<LocationGuide?>,
    private val awaitingForeground: MutableState<Boolean>,
    private val request: (Array<String>) -> Unit,
) {
    var guide by guideState
        private set

    fun start() {
        guide = when {
            OwlPermissions.hasBackgroundLocation(context) -> null
            OwlPermissions.hasForegroundLocation(context) -> LocationGuide.ALWAYS
            else -> LocationGuide.BOTH_STEPS
        }
    }

    internal fun confirm() {
        val shown = guide
        guide = null
        when (shown) {
            LocationGuide.BOTH_STEPS -> {
                awaitingForeground.value = true
                request(OwlPermissions.foregroundLocation)
            }
            LocationGuide.ALWAYS -> request(arrayOf(OwlPermissions.BACKGROUND_LOCATION))
            null -> Unit
        }
    }

    internal fun dismiss() {
        guide = null
    }
}

/**
 * [onForegroundGranted] runs once "앱 사용 중" is granted during the two-step flow (before moving
 * on to "항상 허용"); [onChanged] after every system screen closes, to re-read permission state.
 */
@Composable
fun rememberLocationPermissionFlow(onForegroundGranted: () -> Unit = {}, onChanged: () -> Unit = {}): LocationPermissionFlow {
    val context = LocalContext.current
    val guide = rememberSaveable { mutableStateOf<LocationGuide?>(null) }
    val awaiting = rememberSaveable { mutableStateOf(false) }
    val request = rememberPermissionRequest(onChanged)
    // Back from the in-app dialog (or the app settings page, if the system no longer shows the dialog):
    // the guide already said a second screen follows, so go straight on to it.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        if (awaiting.value) {
            awaiting.value = false
            if (OwlPermissions.hasForegroundLocation(context)) {
                onForegroundGranted()
                if (!OwlPermissions.hasBackgroundLocation(context)) request(arrayOf(OwlPermissions.BACKGROUND_LOCATION))
            }
        }
    }
    return remember(context, request) { LocationPermissionFlow(context, guide, awaiting, request) }
}

@Composable
fun LocationPermissionGuide(flow: LocationPermissionFlow) {
    val guide = flow.guide ?: return
    AlertDialog(
        onDismissRequest = flow::dismiss,
        title = { Text(stringResource(R.string.location_guide_title)) },
        text = {
            Text(
                stringResource(
                    when (guide) {
                        LocationGuide.BOTH_STEPS -> R.string.location_guide_both_steps
                        LocationGuide.ALWAYS -> R.string.location_guide_always
                    },
                ),
            )
        },
        confirmButton = {
            TextButton(onClick = flow::confirm) {
                Text(
                    stringResource(
                        when (guide) {
                            LocationGuide.BOTH_STEPS -> R.string.action_continue
                            LocationGuide.ALWAYS -> R.string.action_open_settings
                        },
                    ),
                )
            }
        },
        dismissButton = { TextButton(onClick = flow::dismiss) { Text(stringResource(R.string.action_later)) } },
    )
}
