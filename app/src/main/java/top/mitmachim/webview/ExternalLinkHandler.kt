package top.mitmachim.webview

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

object ExternalLinkHandler {
    private const val TAG = "MitmachimWebView"

    enum class Result {
        OPENED_IN_BROWSER,
        BLOCKED_NO_BROWSER,
        IGNORED_INVALID
    }

    fun openOrBlock(context: Context, rawUrl: String): Result {
        val host = UrlPolicy.extractHost(rawUrl)
        if (host == null || UrlPolicy.isAllowedUrl(rawUrl)) {
            Log.w(TAG, "BLOCK_INVALID url scheme or internal mismatch")
            return Result.IGNORED_INVALID
        }

        val uri = try {
            Uri.parse(rawUrl.trim())
        } catch (e: Exception) {
            Log.w(TAG, "BLOCK_INVALID unparseable uri")
            return Result.IGNORED_INVALID
        }

        val pm = context.packageManager
        val baseIntent = Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

        val matchingActivities = try {
            pm.queryIntentActivities(baseIntent, PackageManager.MATCH_DEFAULT_ONLY)
                .filter { info ->
                    val pkg = info.activityInfo?.packageName
                    !pkg.isNullOrBlank() && pkg != context.packageName
                }
        } catch (e: Exception) {
            emptyList()
        }

        if (matchingActivities.isEmpty()) {
            Log.i(TAG, "BLOCK_NO_BROWSER host=$host")
            showBlockedDialog(context, host)
            return Result.BLOCKED_NO_BROWSER
        }

        val resolvedDefault = try {
            pm.resolveActivity(baseIntent, PackageManager.MATCH_DEFAULT_ONLY)
        } catch (e: Exception) {
            null
        }

        val launchIntent = Intent(baseIntent)
        val defaultPkg = resolvedDefault?.activityInfo?.packageName
        if (defaultPkg == context.packageName || defaultPkg.isNullOrBlank()) {
            val target = matchingActivities.first().activityInfo
            launchIntent.component = ComponentName(target.packageName, target.name)
            Log.i(TAG, "REDIRECT_EXTERNAL host=$host target=${target.packageName}")
        } else {
            Log.i(TAG, "REDIRECT_EXTERNAL host=$host target=$defaultPkg")
        }

        return try {
            context.startActivity(launchIntent)
            Toast.makeText(
                context,
                context.getString(R.string.opened_in_browser),
                Toast.LENGTH_SHORT
            ).show()
            Result.OPENED_IN_BROWSER
        } catch (e: ActivityNotFoundException) {
            Log.i(TAG, "BLOCK_NO_BROWSER host=$host reason=ActivityNotFound")
            showBlockedDialog(context, host)
            Result.BLOCKED_NO_BROWSER
        } catch (e: SecurityException) {
            Log.w(TAG, "BLOCK_NO_BROWSER host=$host reason=SecurityException")
            showBlockedDialog(context, host)
            Result.BLOCKED_NO_BROWSER
        }
    }

    private fun showBlockedDialog(context: Context, host: String?) {
        val message = if (!host.isNullOrBlank()) {
            context.getString(R.string.blocked_no_browser_message, host)
        } else {
            context.getString(R.string.blocked_no_browser_message_generic)
        }

        if (context is Activity && !context.isFinishing && !context.isDestroyed) {
            context.runOnUiThread {
                AlertDialog.Builder(context)
                    .setTitle(R.string.blocked_no_browser_title)
                    .setMessage(message)
                    .setPositiveButton(R.string.dialog_ok, null)
                    .show()
            }
        } else {
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }
}
