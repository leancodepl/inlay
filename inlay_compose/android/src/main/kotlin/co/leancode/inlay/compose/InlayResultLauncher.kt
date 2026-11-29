@file:OptIn(InlayInternalApi::class)

package co.leancode.inlay.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.fragment.app.FragmentActivity
import co.leancode.inlay.InlayInternalApi
import co.leancode.inlay.InlayResultLauncher
import co.leancode.inlay.InlayResultRegistry
import java.util.UUID

/**
 * A result launcher owned by the calling composable.
 *
 * Its key is saved with the composition, so a screen or dialog launched
 * before a config change still reports to the recreated composable. When
 * the composable leaves the composition for good, the screens it launched
 * complete with `null` (they are torn down with it).
 */
@Composable
internal fun <R : Any> rememberResultLauncher(
    activity: FragmentActivity,
    onResult: (R?) -> Unit,
): InlayResultLauncher<R> {
    val key = rememberSaveable { "compose:${UUID.randomUUID()}" }
    val currentOnResult by rememberUpdatedState(onResult)

    DisposableEffect(key, activity) {
        InlayResultRegistry.attach(key, activity) { raw ->
            @Suppress("UNCHECKED_CAST")
            currentOnResult(raw as R?)
        }
        onDispose {
            val permanent = !activity.isChangingConfigurations
            if (permanent) InlayResultRegistry.dismissPending(key)
            InlayResultRegistry.detach(key, activity, permanent)
        }
    }

    return remember(key, activity) {
        InlayResultRegistry.launcher(
            context = { activity },
            fragmentManager = { activity.supportFragmentManager },
            key = key,
        )
    }
}
