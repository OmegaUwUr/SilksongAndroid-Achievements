package dev.silksong.launcher

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.ContextWrapper
import android.util.AttributeSet
import android.widget.Button

/** Transparent click target used by the portrait dashboard's Cloud Saves card. */
class CloudMenuButton @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = android.R.attr.buttonStyle,
) : Button(context, attrs, defStyleAttr) {

    init {
        isAllCaps = false
        isClickable = true
        isFocusable = true
        setOnClickListener { openCloudMenu() }
    }

    private fun openCloudMenu() {
        val activity = context.findActivity()
        if (activity == null) {
            LauncherLog.log("Cloud menu: could not resolve launcher Activity")
            return
        }

        LauncherLog.log("Cloud menu: opened")
        val account = CloudAccount.current(activity)
        if (account == null) {
            AlertDialog.Builder(activity)
                .setTitle("Sign-in required")
                .setMessage("Sign in to Steam or GOG first to manage synchronized saves.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val pull = activity.findViewById<Button>(R.id.btn_pull)
        val push = activity.findViewById<Button>(R.id.btn_push)
        if (!pull.isEnabled && !push.isEnabled) {
            AlertDialog.Builder(activity)
                .setTitle("Cloud sync is busy")
                .setMessage("Wait for the current cloud operation to finish before starting another one.")
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val retryUpload = CloudStatus.retryUpload(activity, account.statusKey)
        fun confirm(upload: Boolean) {
            AlertDialog.Builder(activity)
                .setTitle(if (upload) R.string.ui_cloud_upload else R.string.ui_cloud_download)
                .setMessage(activity.getString(
                    if (upload) R.string.ui_cloud_upload_explain else R.string.ui_cloud_download_explain, account.label))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.ui_continue) { _, _ ->
                    if (upload) push.performClick() else pull.performClick()
                }.show()
        }
        val choices = mutableListOf<Pair<Int, () -> Unit>>(
            R.string.ui_cloud_download to { confirm(false) },
            R.string.ui_cloud_upload to { confirm(true) },
        )
        // Steam keeps old versions of a save; GOG's cloud storage does not.
        if (account is CloudAccount.Steam && activity is LauncherActivity) choices.add(R.string.ui_save_history to { SaveHistoryDialog.show(activity) })
        if (retryUpload != null) choices.add(R.string.achievements_retry to { confirm(retryUpload) })
        AlertDialog.Builder(activity)
            .setTitle(CloudStatus.label(activity))
            .setItems(choices.map { activity.getString(it.first) }.toTypedArray()) { _, which -> choices[which].second() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()

    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }
}
