package co.leancode.inlay

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import androidx.fragment.app.DialogFragment
import androidx.fragment.app.FragmentContainerView

/**
 * A [DialogFragment] that hosts a Flutter engine with a fullscreen transparent window.
 *
 * The dialog presents a transparent overlay — Flutter renders the dialog content
 * (barrier, animation, positioning). No manifest or theme changes are needed;
 * the transparent window is configured programmatically.
 *
 * Usage:
 * ```kotlin
 * InlayNavigator.presentDialog(activity, ConfirmDeleteDialog(itemId = "42"))
 * ```
 *
 * Flutter's `pop()` in the child [InlayFlutterFragment] dismisses this
 * DialogFragment.
 */
class InlayFlutterDialogFragment : DialogFragment() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setStyle(STYLE_NO_FRAME, android.R.style.Theme_Translucent_NoTitleBar)
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?,
    ): View {
        // The child Flutter fragment is restored into the container with the
        // id it was added to, so the id must survive recreation - keep it in
        // the arguments instead of generating a new one each time.
        val args = requireArguments()
        val containerId = args.getInt(ARG_CONTAINER_ID, View.NO_ID).takeIf { it != View.NO_ID }
            ?: View.generateViewId().also { args.putInt(ARG_CONTAINER_ID, it) }
        return FragmentContainerView(requireContext()).apply { id = containerId }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        if (savedInstanceState == null) {
            // Route data lives in this fragment's arguments (see
            // InlayNavigator.createDialogFragment).
            val routeData = InlayNavigator.readRouteData(arguments) ?: return
            val fragment = InlayNavigator.createDialogFlutterFragment(
                requireContext(),
                routeData,
            )
            // The result callback (if any) is registered under this dialog's
            // result id; the child fragment's engine delivers pop(result) to it.
            arguments?.getString(InlayNavigator.EXTRA_RESULT_ID)?.let {
                fragment.requireArguments().putString(InlayNavigator.EXTRA_RESULT_ID, it)
            }
            childFragmentManager.beginTransaction()
                .replace(view.id, fragment)
                .commitNow()
        }
    }

    override fun onDestroyView() {
        // Dismissed without an explicit result (barrier tap, back) - the
        // caller still gets its result, null. deliverResult is exactly-once,
        // so this is a no-op after pop(result). Skipped on a config change:
        // the dialog is restored and stays open.
        if (activity?.isChangingConfigurations != true) {
            InlayNavigator.deliverResult(arguments?.getString(InlayNavigator.EXTRA_RESULT_ID), null)
        }
        super.onDestroyView()
    }

    override fun onStart() {
        super.onStart()
        dialog?.window?.apply {
            setLayout(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            // Extend the window behind system bars so no black bars appear.
            addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)
        }
    }

    private companion object {
        const val ARG_CONTAINER_ID = "inlay_dialog_container_id"
    }
}
