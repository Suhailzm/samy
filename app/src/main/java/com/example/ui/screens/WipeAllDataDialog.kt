package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.fragment.app.FragmentActivity
import com.example.data.PrivacyLockHelper
import com.example.data.PrivacyLockSettings
import com.example.ui.components.trackerTextFieldColors
import com.example.ui.theme.TrackerColors

private enum class WipeStep {
    AUTHENTICATE,
    WARNING,
    FINAL_CONFIRM
}

object WipeAllDataSecurity {
    const val REQUIRED_CONFIRM_KEYWORD = "DELETE"
    const val WARNING_MESSAGE =
        "WARNING: This action will permanently delete all your SAMYGRAPHER work records. This action cannot be undone."
    const val SUCCESS_MESSAGE = "All application data has been successfully deleted."

    fun isFinalConfirmValid(typedText: String, checkboxConfirmed: Boolean): Boolean {
        return checkboxConfirmed && typedText.trim().equals(REQUIRED_CONFIRM_KEYWORD, ignoreCase = true)
    }
}

@Composable
fun WipeAllDataDialog(
    settings: PrivacyLockSettings,
    isSubmitting: Boolean,
    externalError: String?,
    onClearExternalError: () -> Unit,
    onOpenLockSettings: () -> Unit,
    onConfirmWipe: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val biometricSupported = remember(context) { PrivacyLockHelper.isBiometricAvailable(context) }
    val canUseBiometric = biometricSupported && settings.biometricEnabled && activity != null
    val hasPin = settings.hasPin()

    var step by remember { mutableStateOf(WipeStep.AUTHENTICATE) }
    var authVerified by remember { mutableStateOf(false) }

    var pinInput by remember { mutableStateOf("") }
    var authError by remember { mutableStateOf<String?>(null) }

    var confirmCheckbox by remember { mutableStateOf(false) }
    var confirmKeywordInput by remember { mutableStateOf("") }

    val triggerBiometric: () -> Unit = {
        if (activity != null && canUseBiometric) {
            authError = null
            PrivacyLockHelper.authenticateWithBiometric(
                activity = activity,
                title = "Wipe All Data — Verify Identity",
                subtitle = "Fingerprint se verify karein",
                negativeButtonText = if (hasPin) "PIN use karo" else "Cancel",
                onSuccess = {
                    authVerified = true
                    authError = null
                    step = WipeStep.WARNING
                },
                onError = { err ->
                    authError = err
                }
            )
        }
    }

    // Automatically prompt Fingerprint first when device supports it and it is configured
    LaunchedEffect(canUseBiometric) {
        if (canUseBiometric && !authVerified) {
            triggerBiometric()
        }
    }

    // Guard invariant: never allow Warning or Final Confirm without successful authentication
    val effectiveStep = if (!authVerified) WipeStep.AUTHENTICATE else step

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isSubmitting,
            dismissOnClickOutside = !isSubmitting
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 440.dp)
                .testTag("wipe_all_data_dialog"),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(
                1.dp,
                if (effectiveStep == WipeStep.AUTHENTICATE) c.cardBorder else c.dangerRed.copy(alpha = 0.45f)
            )
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp)
            ) {
                when (effectiveStep) {
                    WipeStep.AUTHENTICATE -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = c.dangerRed,
                                modifier = Modifier.size(22.dp)
                            )
                            Text(
                                text = "Security Verification",
                                style = MaterialTheme.typography.titleLarge,
                                color = c.inkPrimary
                            )
                        }

                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = when {
                                canUseBiometric && hasPin ->
                                    "Wipe All Data ke liye pehle Fingerprint ya apna Security PIN verify karein."
                                canUseBiometric ->
                                    "Wipe All Data ke liye Fingerprint verify karein."
                                hasPin ->
                                    "Wipe All Data ke liye apna existing Security PIN dalein."
                                else ->
                                    "Deletion ke liye security verification zaroori hai. Pehle Lock Settings mein apna Security PIN set karein."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )

                        Spacer(Modifier.height(14.dp))

                        if (canUseBiometric) {
                            OutlinedButton(
                                onClick = triggerBiometric,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("wipe_biometric_button"),
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, c.orangePrimary),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = c.orangeSoftBg,
                                    contentColor = c.orangePrimary
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Fingerprint,
                                    contentDescription = "Fingerprint authentication",
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Fingerprint se verify karein", fontWeight = FontWeight.SemiBold)
                            }
                            if (hasPin) {
                                Spacer(Modifier.height(12.dp))
                            }
                        }

                        if (hasPin) {
                            OutlinedTextField(
                                value = pinInput,
                                onValueChange = {
                                    pinInput = it.filter { ch -> ch.isDigit() }.take(6)
                                    authError = null
                                },
                                label = { Text("Existing Security PIN") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("wipe_pin_input"),
                                shape = RoundedCornerShape(12.dp),
                                colors = trackerTextFieldColors()
                            )
                        } else if (!canUseBiometric) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = c.dangerSoftBg,
                                border = BorderStroke(1.dp, c.dangerRed.copy(alpha = 0.35f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "Fingerprint available/enabled nahi hai aur abhi koi Security PIN set nahi hai. Bina verification ke data delete nahi kiya ja sakta.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.dangerRed,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }

                        if (authError != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = authError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.dangerRed,
                                modifier = Modifier.testTag("wipe_auth_error")
                            )
                        }

                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("wipe_auth_cancel_button")
                            ) {
                                Text("Cancel", color = c.inkSecondary)
                            }
                            Spacer(Modifier.width(8.dp))
                            if (hasPin) {
                                Button(
                                    onClick = {
                                        if (PrivacyLockHelper.verifyPin(pinInput, settings.pinHash)) {
                                            pinInput = ""
                                            authError = null
                                            authVerified = true
                                            step = WipeStep.WARNING
                                        } else {
                                            authError = "Galat PIN hai. Sahi PIN dalein."
                                        }
                                    },
                                    enabled = pinInput.length >= 4,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.dangerRed,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.testTag("wipe_pin_verify_button")
                                ) {
                                    Text("Verify PIN", fontWeight = FontWeight.Bold)
                                }
                            } else if (!canUseBiometric) {
                                Button(
                                    onClick = onOpenLockSettings,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.orangePrimary,
                                        contentColor = Color.White
                                    ),
                                    modifier = Modifier.testTag("wipe_open_lock_settings_button")
                                ) {
                                    Text("Lock Settings", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    WipeStep.WARNING -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = "Warning",
                                tint = c.dangerRed,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "Wipe All Data",
                                style = MaterialTheme.typography.titleLarge,
                                color = c.dangerRed,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = c.dangerSoftBg,
                            border = BorderStroke(1.dp, c.dangerRed.copy(alpha = 0.4f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = WipeAllDataSecurity.WARNING_MESSAGE,
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = c.dangerRed,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = "Yeh permanently delete hoga:",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.inkPrimary,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "• All Projects, editing dates & workflow history\n• All Shoot records\n• All Payment records",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Safe rahega: Aapka Google account login aur Security PIN settings.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkMuted
                        )

                        Spacer(Modifier.height(18.dp))
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = {
                                    onClearExternalError()
                                    confirmCheckbox = false
                                    confirmKeywordInput = ""
                                    step = WipeStep.FINAL_CONFIRM
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("wipe_warning_continue_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.dangerRed,
                                    contentColor = Color.White
                                )
                            ) {
                                Text(
                                    text = "Permanently Delete Everything",
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            OutlinedButton(
                                onClick = onDismiss,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("wipe_warning_cancel_button"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, c.cardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = c.cardSurface,
                                    contentColor = c.inkPrimary
                                )
                            ) {
                                Text("Cancel", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }

                    WipeStep.FINAL_CONFIRM -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteForever,
                                contentDescription = "Final delete confirmation",
                                tint = c.dangerRed,
                                modifier = Modifier.size(24.dp)
                            )
                            Text(
                                text = "Final Confirmation",
                                style = MaterialTheme.typography.titleLarge,
                                color = c.dangerRed,
                                fontWeight = FontWeight.ExtraBold
                            )
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Aakhiri baar confirm karein: sabhi Projects, Shoots aur Payments hamesha ke liye delete ho jayenge.",
                            style = MaterialTheme.typography.bodySmall,
                            color = c.inkSecondary
                        )

                        Spacer(Modifier.height(12.dp))
                        Surface(
                            onClick = {
                                if (!isSubmitting) {
                                    confirmCheckbox = !confirmCheckbox
                                    onClearExternalError()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = c.surfaceSoft,
                            border = BorderStroke(1.dp, c.cardBorder),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wipe_final_checkbox_row")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = confirmCheckbox,
                                    onCheckedChange = {
                                        if (!isSubmitting) {
                                            confirmCheckbox = it
                                            onClearExternalError()
                                        }
                                    },
                                    colors = CheckboxDefaults.colors(
                                        checkedColor = c.dangerRed,
                                        checkmarkColor = Color.White
                                    ),
                                    modifier = Modifier.testTag("wipe_final_checkbox")
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Main samajhta hoon ki mera sara SAMYGRAPHER work data permanently delete ho jayega.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkPrimary
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = confirmKeywordInput,
                            onValueChange = {
                                confirmKeywordInput = it.take(12)
                                onClearExternalError()
                            },
                            enabled = !isSubmitting,
                            label = { Text("Type DELETE to confirm") },
                            placeholder = { Text("DELETE") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.Characters,
                                autoCorrectEnabled = false
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("wipe_final_keyword_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )

                        if (externalError != null) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = externalError,
                                style = MaterialTheme.typography.bodySmall,
                                color = c.dangerRed,
                                modifier = Modifier.testTag("wipe_execution_error")
                            )
                        }

                        Spacer(Modifier.height(18.dp))
                        val canExecute = authVerified &&
                            !isSubmitting &&
                            WipeAllDataSecurity.isFinalConfirmValid(confirmKeywordInput, confirmCheckbox)

                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = onConfirmWipe,
                                enabled = canExecute,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("wipe_final_execute_button"),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.dangerRed,
                                    contentColor = Color.White
                                )
                            ) {
                                if (isSubmitting) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Deleting all data...", fontWeight = FontWeight.Bold)
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.DeleteForever,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Permanently Delete Everything", fontWeight = FontWeight.Bold)
                                }
                            }
                            OutlinedButton(
                                onClick = onDismiss,
                                enabled = !isSubmitting,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("wipe_final_cancel_button"),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, c.cardBorder),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    containerColor = c.cardSurface,
                                    contentColor = c.inkPrimary
                                )
                            ) {
                                Text("Cancel", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}
