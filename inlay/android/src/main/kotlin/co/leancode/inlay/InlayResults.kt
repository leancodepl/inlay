@file:OptIn(InlayInternalApi::class)

package co.leancode.inlay

import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.FragmentManager
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.savedstate.SavedStateRegistryOwner
import java.util.UUID
import java.util.WeakHashMap

/**
 * Receives the decoded result of a Flutter screen or dialog launched through
 * an [InlayResultLauncher]: the value the Flutter side popped with, or `null`
 * when it was dismissed without one (system back, barrier tap).
 */
fun interface InlayResultCallback<R : Any> {
    fun onResult(result: R?)
}

/**
 * Marks low-level result plumbing meant for inlay's own integrations
 * (e.g. `inlay_compose`). Not part of the stable API.
 */
@RequiresOptIn(
    message = "Low-level inlay result plumbing. Use InlayNavigator.registerForResult instead.",
    level = RequiresOptIn.Level.ERROR,
)
@Retention(AnnotationRetention.BINARY)
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
annotation class InlayInternalApi

/**
 * Launches Flutter screens and dialogs whose result goes back to the host
 * that created this launcher via [InlayNavigator.registerForResult].
 *
 * Unlike a plain callback, the result survives the host being recreated
 * (rotation, dark mode, multi-window resize): it is delivered to the host
 * instance that is current when the result arrives, once that instance is
 * at least `STARTED`. Each launched screen delivers exactly once.
 */
class InlayResultLauncher<R : Any> internal constructor(
    private val context: () -> Context,
    private val fragmentManager: () -> FragmentManager,
    private val key: () -> String,
) {
    /** Push a full-screen Flutter page (a new `InlayFlutterActivity`). */
    fun push(route: FlutterRouteWithResult<R>) {
        val ctx = context()
        val intent = InlayNavigator.createIntent(ctx, route.toPageSettings())
        intent.putExtra(InlayNavigator.EXTRA_RESULT_ID, register(route::decodeResult))
        ctx.startActivity(intent)
    }

    /** Present a Flutter dialog over the host. */
    fun presentDialog(route: FlutterDialogRouteWithResult<R>) {
        val page = route.toPageSettings()
        createDialogFragment(route).show(fragmentManager(), page.routeId)
    }

    /**
     * Create an embeddable [InlayFlutterFragment]. Add it only when the host
     * is created for the first time (`savedInstanceState == null`); after a
     * config change the FragmentManager restores it and the result still
     * reaches this launcher's host.
     */
    @JvmOverloads
    fun createFragment(
        route: FlutterRouteWithResult<R>,
        useBackDispatcher: Boolean = false,
    ): InlayFlutterFragment {
        val fragment = InlayNavigator.createFragment(context(), route.toPageSettings(), useBackDispatcher)
        fragment.requireArguments().putString(InlayNavigator.EXTRA_RESULT_ID, register(route::decodeResult))
        return fragment
    }

    /** Create a dialog fragment to show yourself; prefer [presentDialog]. */
    fun createDialogFragment(route: FlutterDialogRouteWithResult<R>): InlayFlutterDialogFragment {
        val fragment = InlayNavigator.createDialogFragment(context(), route.toPageSettings())
        fragment.requireArguments().putString(InlayNavigator.EXTRA_RESULT_ID, register(route::decodeResult))
        return fragment
    }

    private fun register(decode: (Any?) -> R?): String = InlayResultRegistry.registerKeyed(key(), decode)
}

/**
 * Process-wide bookkeeping that routes a Flutter result to whichever host
 * instance currently owns the launcher's key.
 *
 * - A *pending* entry exists per launched screen (its id travels in the
 *   Intent / Fragment arguments) and is removed on first delivery, which is
 *   what makes delivery exactly-once.
 * - A *listener* is the current host instance for a key. It is replaced when
 *   the host is recreated and removed when the host is destroyed.
 * - Results that arrive while no listener is `STARTED` are *buffered* per key
 *   and flushed when the next instance starts.
 *
 * Everything lives in process memory: after process death pending results
 * are gone (the restored Flutter screen pops into a no-op).
 * All state is touched on the main thread only.
 */
@InlayInternalApi
object InlayResultRegistry {

    private sealed class Pending {
        /** Delivered to a host through its launcher key. */
        class Keyed(val key: String, val decode: (Any?) -> Any?) : Pending()

        /** Delivered straight to a callback (Flutter-side callers awaiting a Future). */
        class Direct(val callback: (Any?) -> Unit) : Pending()
    }

    private class Listener(
        val owner: LifecycleOwner,
        val callback: (Any?) -> Unit,
        val observer: DefaultLifecycleObserver,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pending = HashMap<String, Pending>()
    private val listeners = HashMap<String, Listener>()
    private val buffered = HashMap<String, MutableList<Any?>>()

    internal fun registerKeyed(key: String, decode: (Any?) -> Any?): String =
        newId().also { pending[it] = Pending.Keyed(key, decode) }

    internal fun registerDirect(callback: (Any?) -> Unit): String =
        newId().also { pending[it] = Pending.Direct(callback) }

    /**
     * Delivers [raw] for the screen registered under [id]. Redundant calls
     * (e.g. `pop(result)` followed by the container's teardown) are no-ops.
     */
    internal fun deliver(id: String?, raw: Any?) {
        if (id == null) return
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { deliver(id, raw) }
            return
        }
        when (val entry = pending.remove(id) ?: return) {
            is Pending.Direct -> entry.callback(raw)
            is Pending.Keyed -> dispatch(entry.key, entry.decode(raw))
        }
    }

    private fun dispatch(key: String, result: Any?) {
        val listener = listeners[key]
        if (listener != null && listener.owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            listener.callback(result)
        } else {
            buffered.getOrPut(key) { mutableListOf() }.add(result)
        }
    }

    /**
     * Makes [owner] the current receiver for [key]. Buffered results are
     * delivered as soon as [owner] is `STARTED`. Call [detach] when [owner]
     * goes away.
     */
    fun attach(key: String, owner: LifecycleOwner, callback: (Any?) -> Unit) {
        listeners.remove(key)?.let { it.owner.lifecycle.removeObserver(it.observer) }
        val observer = object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = flush(key)
        }
        listeners[key] = Listener(owner, callback, observer)
        // Replays onStart (and so flushes) right away when already started.
        owner.lifecycle.addObserver(observer)
    }

    /**
     * Stops delivering to [owner]. With [permanent] (the host is gone for
     * good, not recreated) the key's buffered results and in-flight screens
     * are dropped too.
     */
    fun detach(key: String, owner: LifecycleOwner, permanent: Boolean) {
        val listener = listeners[key]
        if (listener?.owner === owner) {
            listeners.remove(key)
            owner.lifecycle.removeObserver(listener.observer)
        }
        if (permanent) {
            buffered.remove(key)
            pending.entries.removeAll { (it.value as? Pending.Keyed)?.key == key }
        }
    }

    /**
     * Completes every in-flight screen launched under [key] with `null`, as
     * if each was dismissed - for hosts that tear down the screens they
     * embed (a composable leaving the composition).
     */
    fun dismissPending(key: String) {
        val ids = pending.filterValues { (it as? Pending.Keyed)?.key == key }.keys.toList()
        ids.forEach { deliver(it, null) }
    }

    /** Delivers results buffered for [key] while its host was not started. */
    private fun flush(key: String) {
        val listener = listeners[key] ?: return
        val results = buffered.remove(key) ?: return
        results.forEach(listener.callback)
    }

    /** A launcher bound to an explicit [key] - for integrations with their own host model. */
    fun <R : Any> launcher(
        context: () -> Context,
        fragmentManager: () -> FragmentManager,
        key: String,
    ): InlayResultLauncher<R> = InlayResultLauncher(context, fragmentManager) { key }

    // ── Activity / Fragment hosts ────────────────────────────────────────

    private const val SAVED_STATE_KEY = "co.leancode.inlay.results"
    private const val SAVED_HOST_ID = "hostId"

    /** Per host instance: registration counter and the id that survives recreation. */
    private class HostKeys(val owner: SavedStateRegistryOwner) {
        var nextIndex = 0
        private var hostId: String? = null

        /**
         * Resolved lazily: the SavedStateRegistry is only readable after the
         * host's `super.onCreate`, while launchers are usually created earlier
         * (as properties).
         */
        fun hostId(): String = hostId ?: run {
            val registry = owner.savedStateRegistry
            val id = registry.consumeRestoredStateForKey(SAVED_STATE_KEY)?.getString(SAVED_HOST_ID)
                ?: UUID.randomUUID().toString()
            registry.registerSavedStateProvider(SAVED_STATE_KEY) {
                Bundle().apply { putString(SAVED_HOST_ID, id) }
            }
            hostId = id
            id
        }
    }

    private val hostKeys = WeakHashMap<SavedStateRegistryOwner, HostKeys>()

    internal fun <R : Any> register(
        activity: FragmentActivity,
        callback: InlayResultCallback<R>,
    ): InlayResultLauncher<R> = register(
        owner = activity,
        context = { activity },
        fragmentManager = { activity.supportFragmentManager },
        isChangingConfigurations = { activity.isChangingConfigurations },
        callback = callback,
    )

    internal fun <R : Any> register(
        fragment: Fragment,
        callback: InlayResultCallback<R>,
    ): InlayResultLauncher<R> = register(
        owner = fragment,
        context = { fragment.requireContext() },
        fragmentManager = { fragment.childFragmentManager },
        isChangingConfigurations = { fragment.activity?.isChangingConfigurations == true },
        callback = callback,
    )

    private fun <R : Any, H> register(
        owner: H,
        context: () -> Context,
        fragmentManager: () -> FragmentManager,
        isChangingConfigurations: () -> Boolean,
        callback: InlayResultCallback<R>,
    ): InlayResultLauncher<R> where H : LifecycleOwner, H : SavedStateRegistryOwner {
        val keys = hostKeys.getOrPut(owner) { HostKeys(owner) }
        // Hosts register their launchers in the same order on every
        // recreation (as properties or in onCreate), so the index is stable.
        val index = keys.nextIndex++
        val key by lazy { "${keys.hostId()}#$index" }

        @Suppress("UNCHECKED_CAST")
        val deliver: (Any?) -> Unit = { callback.onResult(it as R?) }

        owner.lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onCreate(owner: LifecycleOwner) = attach(key, owner, deliver)

            override fun onDestroy(owner: LifecycleOwner) =
                detach(key, owner, permanent = !isChangingConfigurations())
        })
        return InlayResultLauncher(context, fragmentManager) { key }
    }

    private fun newId() = UUID.randomUUID().toString()
}
