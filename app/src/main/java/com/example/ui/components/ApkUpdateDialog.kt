package com.example.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.apkupdate.ApkUpdateManifest
import com.example.ui.theme.TrackerColors
import java.io.File
import java.util.Locale

sealed class ApkUpdateDialogState {
    data object Hidden : ApkUpdateDialogState()
    data class Available(val manifest: ApkUpdateManifest) : ApkUpdateDialogState()
    data class Downloading(
        val manifest: ApkUpdateManifest,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : ApkUpdateDialogState()
    data class PermissionRequired(
        val manifest: ApkUpdateManifest,
        val verifiedApkFile: File
    ) : ApkUpdateDialogState()
    data class ReadyToInstall(
        val manifest: ApkUpdateManifest,
        val verifiedApkFile: File
    ) : ApkUpdateDialogState()
    data class Error(
        val manifest: ApkUpdateManifest,
        val message: String
    ) : ApkUpdateDialogState()
}

@Composable
fun ApkUpdateDialog(
    state: ApkUpdateDialogState,
    onStartDownload: (ApkUpdateManifest) -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onInstallVerifiedApk: (ApkUpdateManifest, File) -> Unit,
    onDismiss: () -> Unit
) {
    if (state is ApkUpdateDialogState.Hidden) return
    val c = TrackerColors

    val manifest = when (state) {
        is ApkUpdateDialogState.Available -> state.manifest
        is ApkUpdateDialogState.Downloading -> state.manifest
        is ApkUpdateDialogState.PermissionRequired -> state.manifest
        is ApkUpdateDialogState.ReadyToInstall -> state.manifest
        is ApkUpdateDialogState.Error -> state.manifest
        ApkUpdateDialogState.Hidden -> return
    }

    AlertDialog(
        onDismissRequest = {
            if (state !is ApkUpdateDialogState.Downloading) onDismiss()
        },
        containerColor = c.cardSurface,
        titleContentColor = c.inkPrimary,
        textContentColor = c.inkSecondary,
        shape = RoundedCornerShape(18.dp),
        icon = {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = "App update available",
                tint = c.orangePrimary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Update Available — v${manifest.versionName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = c.inkPrimary
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = c.paidGreen,
                        modifier = Modifier.size(14.dp)
                    )
                    val verificationPrefix = if (manifest.isCryptographicallySigned) {
                        "Signed & verified"
                    } else {
                        "Verified package"
                    }
                    val sizeSuffix = if (manifest.apkSize > 0L) {
                        " (${formatMegabytes(manifest.apkSize)})"
                    } else {
                        ""
                    }
                    Text(
                        text = "$verificationPrefix • Build ${manifest.versionCode}$sizeSuffix",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.paidGreen
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (manifest.releaseDate.isNotBlank()) {
                    Text(
                        text = "Released: ${formatReleaseDate(manifest.releaseDate)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = c.inkMuted
                    )
                }
                if (manifest.releaseNotes.isNotBlank()) {
                    Text(
                        text = manifest.releaseNotes,
                        style = MaterialTheme.typography.bodyMedium,
                        color = c.inkPrimary
                    )
                }

                when (state) {
                    is ApkUpdateDialogState.Downloading -> {
                        val hasKnownTotal = state.totalBytes > 0L
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            if (hasKnownTotal) {
                                val fraction = (state.downloadedBytes.toFloat() / state.totalBytes.toFloat()).coerceIn(0f, 1f)
                                val percent = (fraction * 100f).toInt()
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apk_update_progress"),
                                    color = c.orangePrimary,
                                    trackColor = c.surfaceSoft
                                )
                                Text(
                                    text = "Downloading & verifying... $percent% (${formatMegabytes(state.downloadedBytes)} / ${formatMegabytes(state.totalBytes)})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.inkSecondary
                                )
                            } else {
                                LinearProgressIndicator(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("apk_update_progress"),
                                    color = c.orangePrimary,
                                    trackColor = c.surfaceSoft
                                )
                                Text(
                                    text = "Downloading & verifying... (${formatMegabytes(state.downloadedBytes)} downloaded)",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = c.inkSecondary
                                )
                            }
                        }
                    }

                    is ApkUpdateDialogState.PermissionRequired -> {
                        Text(
                            text = "APK verified safely. Allow 'Install unknown apps' for SAMYGRAPHER in Android Settings, then return to complete the update without losing any data.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.orangePrimary
                        )
                    }

                    is ApkUpdateDialogState.ReadyToInstall -> {
                        Text(
                            text = "Update downloaded, signature verified, and signing certificate confirmed. Tap Install to update safely in place.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.paidGreen
                        )
                    }

                    is ApkUpdateDialogState.Error -> {
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.dangerRed
                        )
                    }

                    else -> {
                        Text(
                            text = "Your existing projects, shoots, payments, login session, and PIN settings will remain untouched.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            when (state) {
                is ApkUpdateDialogState.Available -> {
                    Button(
                        onClick = { onStartDownload(manifest) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("apk_update_download_button")
                    ) {
                        Text("Update Now")
                    }
                }

                is ApkUpdateDialogState.Downloading -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        )
                    ) {
                        Text("Downloading...")
                    }
                }

                is ApkUpdateDialogState.PermissionRequired -> {
                    Button(
                        onClick = onOpenInstallPermissionSettings,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("apk_update_permission_button")
                    ) {
                        Text("Allow Install")
                    }
                }

                is ApkUpdateDialogState.ReadyToInstall -> {
                    Button(
                        onClick = { onInstallVerifiedApk(manifest, state.verifiedApkFile) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.paidGreen,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("apk_update_install_button")
                    ) {
                        Text("Install Now")
                    }
                }

                is ApkUpdateDialogState.Error -> {
                    Button(
                        onClick = { onStartDownload(manifest) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("apk_update_retry_button")
                    ) {
                        Text("Retry")
                    }
                }

                ApkUpdateDialogState.Hidden -> Unit
            }
        },
        dismissButton = {
            if (state !is ApkUpdateDialogState.Downloading) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("apk_update_dismiss_button")
                ) {
                    Text("Later", color = c.inkSecondary)
                }
            }
        }
    )
}

private fun formatMegabytes(bytes: Long): String {
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return String.format(Locale.US, "%.1f MB", mb)
}

private fun formatReleaseDate(raw: String): String {
    val clean = raw.trim()
    val datePart = clean.substringBefore('T').take(10)
    return if (datePart.length == 10 && datePart[4] == '-' && datePart[7] == '-') {
        com.example.data.FormatUtils.formatDateDisplay(datePart)
    } else {
        clean
    }
}
