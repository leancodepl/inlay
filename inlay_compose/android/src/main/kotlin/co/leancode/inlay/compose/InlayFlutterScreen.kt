package co.leancode.inlay.compose

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentContainerView
import co.leancode.inlay.FlutterRoute
import co.leancode.inlay.FlutterRouteWithResult
import co.leancode.inlay.InlayNavigator
import co.leancode.inlay.navigator.PageSettings

/**
 * Compose-ready wrapper that renders a Flutter page described by [route]
 * as a regular Compose destination.
 *
 * Drop it into a `NavHost` alongside native Compose screens:
 *
 * ```kotlin
 * NavHost(navController, startDestination = "home") {
 *     composable("home") { HomeScreen(...) }
 *
 *     composable("wallpaper/{recipientId}") { entry ->
 *         InlayFlutterScreen(
 *             route = PageSettings(
 *                 "setWallpaper",
 *                 mapOf("recipientId" to entry.arguments!!.getString("recipientId")!!)
 *             ),
 *             modifier = Modifier.fillMaxSize(),
 *         )
 *     }
 *
 *     composable("contact/{contactId}") { entry ->
 *         InlayFlutterScreen(
 *             route = PageSettings(
 *                 "contactDetails",
 *                 mapOf("contactId" to entry.arguments!!.getString("contactId")!!)
 *             ),
 *             modifier = Modifier.fillMaxSize(),
 *         )
 *     }
 *
 *     composable("settings") { NativeSettingsScreen() }
 * }
 * ```
 *
 * ### How it works
 *
 * Under the hood the composable creates an `InlayFlutterFragment` via
 * [InlayNavigator.createFragment] and embeds it with a
 * [FragmentContainerView]. The fragment is automatically added when the
 * composable enters the composition and removed when it leaves
 * (e.g. navigating away). On a config change the FragmentManager restores
 * the fragment and the composable re-attaches it.
 *
 * ### Pop integration
 *
 * When Flutter code calls `pop()`, the composable uses
 * `onBackPressedDispatcher.onBackPressed()` (via the back-dispatcher mode
 * on `InlayFlutterFragment`), which integrates naturally with Compose
 * Navigation's back-stack management.
 *
 * @param route    a [PageSettings] describing the Flutter page to display.
 * @param modifier layout modifier applied to the Flutter surface.
 */
/**
 * Overload that accepts a type-safe [FlutterRoute] object.
 */
@Composable
fun InlayFlutterScreen(
    route: FlutterRoute,
    modifier: Modifier = Modifier,
) {
    InlayFlutterScreen(route = route.toPageSettings(), modifier = modifier)
}

/**
 * Overload for routes that return a typed result.
 *
 * [onResult] is invoked exactly once - with the decoded result the Flutter
 * page pops with, or `null` when the composable leaves the composition
 * without one. A config change (rotation) does not count as leaving: the
 * page is restored and the result reaches the recreated composable.
 */
@Composable
fun <R : Any> InlayFlutterScreen(
    route: FlutterRouteWithResult<R>,
    modifier: Modifier = Modifier,
    onResult: (R?) -> Unit,
) {
    val activity = requireFragmentActivity()
    val launcher = rememberResultLauncher(activity, onResult)
    FlutterFragmentHost(activity, modifier) {
        launcher.createFragment(route, useBackDispatcher = true)
    }
}

/**
 * Low-level overload operating on raw [PageSettings]; prefer the typed
 * route overloads.
 */
@Composable
fun InlayFlutterScreen(
    route: PageSettings,
    modifier: Modifier = Modifier,
) {
    val activity = requireFragmentActivity()
    FlutterFragmentHost(activity, modifier) {
        InlayNavigator.createFragment(activity, route, useBackDispatcher = true)
    }
}

@Composable
private fun FlutterFragmentHost(
    activity: FragmentActivity,
    modifier: Modifier,
    createFragment: () -> Fragment,
) {
    val fragmentManager = activity.supportFragmentManager
    // Saved with the composition: after a config change the FragmentManager
    // restores the fragment under this tag, and it needs a container with
    // the same id.
    val containerId = rememberSaveable { View.generateViewId() }
    val fragmentTag = "inlay_flutter_$containerId"

    // 1. Create the container view for the fragment.
    AndroidView(
        factory = { ctx ->
            FragmentContainerView(ctx).apply { id = containerId }
        },
        modifier = modifier,
    )

    // 2. Add the fragment when entering composition; remove on dispose.
    //    Both sides live in a single DisposableEffect so they are always
    //    paired correctly.
    DisposableEffect(containerId, fragmentTag) {
        val restored = fragmentManager.findFragmentByTag(fragmentTag)
        if (restored != null) {
            // Restored after a config change, before this container existed,
            // so the fragment has no view in it yet - rebuild the view here.
            fragmentManager.beginTransaction().detach(restored).commitNowAllowingStateLoss()
            fragmentManager.beginTransaction().attach(restored).commitNowAllowingStateLoss()
        } else {
            fragmentManager.beginTransaction()
                .replace(containerId, createFragment(), fragmentTag)
                .commitNowAllowingStateLoss()
        }

        onDispose {
            // On a config change the fragment is restored with the new
            // Activity - keep it.
            if (activity.isChangingConfigurations) return@onDispose
            // Use async commit - the container view may already be detached
            // from the hierarchy by the time this runs, so a synchronous
            // commitNow can leave the FragmentManager in a broken state.
            try {
                if (!activity.isFinishing && !activity.isDestroyed) {
                    val existing = fragmentManager.findFragmentByTag(fragmentTag)
                    if (existing != null) {
                        fragmentManager.beginTransaction()
                            .remove(existing)
                            .commitAllowingStateLoss()
                    }
                }
            } catch (_: Exception) {
                // If cleanup fails the fragment will be destroyed together
                // with the hosting Activity - safe to swallow.
            }
        }
    }
}

@Composable
internal fun requireFragmentActivity(): FragmentActivity =
    // Inside dialog windows (e.g. a Compose Navigation dialog() destination)
    // LocalContext is a ContextThemeWrapper, not the Activity - unwrap it.
    LocalContext.current.findFragmentActivity()
        ?: error("inlay composables must be hosted in a FragmentActivity")

internal tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
