package co.leancode.inlay.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import co.leancode.inlay.FlutterDialogRoute
import co.leancode.inlay.FlutterDialogRouteWithResult
import co.leancode.inlay.InlayNavigator
import java.util.UUID

/**
 * Present a Flutter dialog over the current Compose screen.
 *
 * The Compose counterpart of SwiftUI's `.inlayDialog` modifier. While
 * [isPresented] is `true`, the framework's transparent
 * `InlayFlutterDialogFragment` is shown over the Activity - the underlying
 * screen stays visible and Flutter renders the dialog content (barrier,
 * animation, positioning).
 *
 * Do **not** wrap this in a Compose `Dialog` or a Compose Navigation
 * `dialog()` destination - the fragment manages its own window.
 *
 * ```kotlin
 * var showDialog by rememberSaveable { mutableStateOf(false) }
 * var lastResult by rememberSaveable { mutableStateOf<Boolean?>(null) }
 *
 * Button(onClick = { showDialog = true }) { Text("Delete") }
 * InlayFlutterDialog(
 *     isPresented = showDialog,
 *     route = ConfirmDeleteDialog(itemId = "42"),
 *     onDismissRequest = { showDialog = false },
 *     onResult = { confirmed -> lastResult = confirmed },
 * )
 * ```
 *
 * [onDismissRequest] is called when the dialog goes away for any reason
 * (Flutter pop, barrier tap, back) - flip [isPresented] back to `false`
 * there. For dialog routes with a `result:` type, the typed overload's
 * [onResult] is invoked exactly once - with the decoded result, or `null`
 * on dismissal without one.
 *
 * Keep [isPresented] in saveable state (`rememberSaveable`): after a config
 * change the dialog is restored only while it is still presented.
 */
@Composable
fun InlayFlutterDialog(
    isPresented: Boolean,
    route: FlutterDialogRoute,
    onDismissRequest: () -> Unit,
) {
    val activity = requireFragmentActivity()
    DialogFragmentHost(activity, isPresented, route, onDismissRequest) {
        InlayNavigator.createDialogFragment(activity, route.toPageSettings())
    }
}

/**
 * Overload for dialog routes that return a typed result.
 *
 * [onResult] is invoked exactly once - with the decoded result the dialog
 * pops with, or `null` on dismissal without one (barrier tap, back). A
 * config change (rotation) keeps the dialog open, and the result reaches
 * the recreated composable.
 */
@Composable
fun <R : Any> InlayFlutterDialog(
    isPresented: Boolean,
    route: FlutterDialogRouteWithResult<R>,
    onDismissRequest: () -> Unit,
    onResult: (R?) -> Unit,
) {
    val activity = requireFragmentActivity()
    val launcher = rememberResultLauncher(activity, onResult)
    DialogFragmentHost(activity, isPresented, route, onDismissRequest) {
        launcher.createDialogFragment(route)
    }
}

@Composable
private fun DialogFragmentHost(
    activity: FragmentActivity,
    isPresented: Boolean,
    route: Any,
    onDismissRequest: () -> Unit,
    createDialog: () -> DialogFragment,
) {
    val currentOnDismissRequest by rememberUpdatedState(onDismissRequest)
    val fragmentManager = activity.supportFragmentManager
    // Saved with the composition, so after a config change the dialog the
    // FragmentManager restored can be found and adopted instead of shown
    // twice.
    val tag = rememberSaveable { "inlay_dialog_${UUID.randomUUID()}" }
    val restored = remember { fragmentManager.findFragmentByTag(tag) as? DialogFragment }
    val adoptRestored = remember { booleanArrayOf(restored != null) }

    if (!isPresented) {
        // Restored dialog the caller no longer presents - take it down.
        DisposableEffect(Unit) {
            if (adoptRestored[0]) restored?.dismissAllowingStateLoss()
            adoptRestored[0] = false
            onDispose {}
        }
        return
    }

    DisposableEffect(route) {
        val fragment = if (adoptRestored[0] && restored != null) {
            restored
        } else {
            createDialog().also { it.show(fragmentManager, tag) }
        }
        adoptRestored[0] = false
        val observer = object : DefaultLifecycleObserver {
            override fun onDestroy(owner: LifecycleOwner) {
                // Torn down for a config change - it comes back restored.
                if (!activity.isChangingConfigurations) currentOnDismissRequest()
            }
        }
        fragment.lifecycle.addObserver(observer)

        onDispose {
            fragment.lifecycle.removeObserver(observer)
            // isPresented flipped to false (or the host left the
            // composition) while the dialog is still up - dismiss it.
            if (!activity.isChangingConfigurations && fragment.isAdded) {
                fragment.dismissAllowingStateLoss()
            }
        }
    }
}
