package com.fearmikey.handyprinter.ui.files

import android.content.ActivityNotFoundException
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.fearmikey.handyprinter.R

/** Model sites offered by "Find models". They open in the user's browser, never inside the app. */
private val MODEL_SITES = listOf(
    "MakerWorld" to "https://makerworld.com/",
    "Printables" to "https://www.printables.com/",
    "Thingiverse" to "https://www.thingiverse.com/",
)

/**
 * Points the user to model sites in their own browser. Handy Printer stays LAN-only: the browser
 * downloads the file, then the user shares it (or opens it) with Handy Printer to send it to a printer.
 */
@Composable
fun FindModelsDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val noBrowser = stringResource(R.string.find_models_no_browser)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.find_models_title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.find_models_message))
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.find_models_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(8.dp))
                MODEL_SITES.forEach { (name, url) ->
                    ListItem(
                        modifier = Modifier.clickable {
                            try {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE),
                                )
                                onDismiss()
                            } catch (_: ActivityNotFoundException) {
                                Toast.makeText(context, noBrowser, Toast.LENGTH_SHORT).show()
                            }
                        },
                        headlineContent = { Text(name) },
                        supportingContent = { Text(url.removePrefix("https://").trimEnd('/')) },
                        trailingContent = { Icon(Icons.AutoMirrored.Filled.OpenInNew, stringResource(R.string.find_models_opens_in_browser)) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) } },
    )
}
