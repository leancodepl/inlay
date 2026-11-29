package co.leancode.inlay

import android.content.Context
import androidx.activity.ComponentActivity
import io.flutter.embedding.android.FlutterFragment
import io.flutter.embedding.engine.FlutterEngine

/**
 * Generic Flutter Fragment used by [InlayNavigator] for embedding Flutter pages
 * inside an existing Android Activity.
 *
 * This is the Fragment counterpart of [InlayFlutterActivity]. It can be used when
 * the developer wants to embed Flutter content within an Activity's view hierarchy
 * rather than launching a separate full-screen Flutter Activity.
 *
 * Use [InlayNavigator.createFragment] to create instances with the correct
 * engine group configuration, or build manually via
 * [FlutterFragment.NewEngineInGroupFragmentBuilder].
 *
 * ### Back-dispatcher mode
 *
 * When the [ARG_USE_BACK_DISPATCHER] argument is `true` (set automatically by
 * [InlayNavigator.createFragment] when `useBackDispatcher = true`, e.g. from
 * the `InlayFlutterScreen` composable in the `inlay_compose` plugin),
 * Flutter's `pop()` calls `onBackPressedDispatcher.onBackPressed()` instead
 * of `activity.finish()`. This integrates correctly with Compose Navigation,
 * Fragment back stacks, and any other `OnBackPressedCallback` consumers.
 */
class InlayFlutterFragment : FlutterFragment() {

    override fun onAttach(context: Context) {
        // setUpFlutterEngine (inside super.onAttach) resolves the cached engine
        // group. When the fragment is restored from saved state after process
        // death the in-memory cache is empty unless the app initialized inlay
        // in Application.onCreate, so re-register the group first to avoid an
        // IllegalStateException. Covers every host, including Flutter dialogs
        // shown over a purely native Activity via presentDialog.
        InlayNavigator.ensureInitialized(context)
        super.onAttach(context)
    }

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)

        // Inside InlayFlutterDialogFragment, pop dismisses the dialog directly,
        // bypassing onBackPressedDispatcher (which would re-enter the engine's
        // own back-pressed callback and finish the activity). Resolved from
        // the parent rather than a field set by it, so it also holds for a
        // child restored after a config change.
        val parentDialog = parentFragment as? InlayFlutterDialogFragment
        val customOnPop: (() -> Unit)? = parentDialog?.let { dialog -> { dialog.dismiss() } }
        val useBackDispatcher =
            arguments?.getBoolean(ARG_USE_BACK_DISPATCHER, false) ?: false
        val resultId = arguments?.getString(InlayNavigator.EXTRA_RESULT_ID)
        // Route data is stored in the arguments, so it survives process death.
        val routeData = InlayNavigator.readRouteData(arguments)

        if (customOnPop != null) {
            InlayNavigator.configureEngine(flutterEngine, requireActivity(), onPop = customOnPop, routeData = routeData, resultId = resultId)
        } else if (useBackDispatcher) {
            val componentActivity = requireActivity() as ComponentActivity
            InlayNavigator.configureEngine(flutterEngine, requireActivity(), onPop = {
                componentActivity.onBackPressedDispatcher.onBackPressed()
            }, routeData = routeData, resultId = resultId)
        } else {
            InlayNavigator.configureEngine(flutterEngine, requireActivity(), routeData = routeData, resultId = resultId)
        }
    }

    override fun cleanUpFlutterEngine(flutterEngine: FlutterEngine) {
        super.cleanUpFlutterEngine(flutterEngine)
        InlayNavigator.cleanUpEngine(flutterEngine)
    }

    override fun onDestroy() {
        // Removed without an explicit result (host disposed the fragment,
        // e.g. a Compose destination left the composition) - the caller
        // still gets its result, null. deliverResult is exactly-once, so this
        // is a no-op after pop(result). Skipped on a config change: the
        // FragmentManager restores this fragment and the screen stays open.
        if (activity?.isChangingConfigurations != true) {
            InlayNavigator.deliverResult(
                arguments?.getString(InlayNavigator.EXTRA_RESULT_ID),
                null,
            )
        }
        super.onDestroy()
    }

    companion object {
        /**
         * Bundle key that switches the fragment to *back-dispatcher* mode.
         *
         * When `true`, Flutter's `pop()` invokes
         * `ComponentActivity.onBackPressedDispatcher.onBackPressed()` instead
         * of finishing the hosting Activity.
         */
        internal const val ARG_USE_BACK_DISPATCHER = "inlay_use_back_dispatcher"
    }
}
