package com.fearmikey.handyprinter.ui.common

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.pm.PackageInfoCompat
import com.fearmikey.handyprinter.R

/** The installed app's versionCode and versionName (0 / "?" if the package manager can't say). */
data class AppVersion(val code: Int, val name: String) {
    companion object {
        fun of(context: Context): AppVersion = runCatching {
            val info = context.packageManager.getPackageInfo(context.packageName, 0)
            AppVersion(PackageInfoCompat.getLongVersionCode(info).toInt(), info.versionName ?: "?")
        }.getOrDefault(AppVersion(0, "?"))
    }
}

/**
 * "What's new in version N": the bundled highlights of this release (`whats_new_items`), in a
 * scrollable body with one Got it button. Back and outside taps dismiss it the same way.
 */
@Composable
fun WhatsNewDialog(versionName: String, onDismiss: () -> Unit) {
    val items = stringArrayResource(R.array.whats_new_items)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.whats_new_title, versionName)) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items.forEach { item ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("•", style = MaterialTheme.typography.bodyMedium)
                        Text(item, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.whats_new_got_it)) } },
    )
}
