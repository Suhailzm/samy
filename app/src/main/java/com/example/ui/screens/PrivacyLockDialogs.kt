package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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

private val AutoLockOptions = listOf(
    30 to "30 sec",
    60 to "1 min",
    120 to "2 min",
    300 to "5 min"
)

@Composable
fun UnlockAmountsDialog(
    settings: PrivacyLockSettings,
    onUnlocked: () -> Unit,
    onSetInitialPinAndUnlock: (pinHash: String) -> Unit,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    val context = LocalContext.current
    val activity = context as? FragmentActivity
    val biometricSupported = remember(context) { PrivacyLockHelper.isBiometricAvailable(context) }
    val canUseBiometric = biometricSupported && settings.biometricEnabled && activity != null

    var pinInput by remember { mutableStateOf("") }
    var confirmPinInput by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf<String?>(null) }

    val triggerBiometric: () -> Unit = {
        if (activity != null) {
            PrivacyLockHelper.authenticateWithBiometric(
                activity = activity,
                title = "Amounts unlock karo",
                subtitle = "Fingerprint se verify karein",
                negativeButtonText = if (settings.hasPin()) "PIN use karo" else "Cancel",
                onSuccess = {
                    onUnlocked()
                },
                onError = { err ->
                    errorText = err
                }
            )
        }
    }

    LaunchedEffect(canUseBiometric) {
        if (canUseBiometric) {
            triggerBiometric()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.LockOpen,
                        contentDescription = null,
                        tint = c.orangePrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = if (settings.hasPin()) "Amounts Unlock Karo" else "Amount Privacy Lock",
                        style = MaterialTheme.typography.titleLarge,
                        color = c.inkPrimary
                    )
                }

                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (settings.hasPin()) {
                        "Amounts dekhne ke liye PIN dalein ya Fingerprint verify karein."
                    } else {
                        "Amounts hide hain. Pehli baar 4-6 digit PIN set karein ya Fingerprint use karein."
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
                            .testTag("unlock_biometric_button"),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, c.orangePrimary),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = c.orangeSoftBg,
                            contentColor = c.orangePrimary
                        )
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = "Fingerprint",
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Fingerprint se unlock karo", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (settings.hasPin()) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter { ch -> ch.isDigit() }.take(6)
                            errorText = null
                        },
                        label = { Text("PIN dalein") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("unlock_pin_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )
                } else {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter { ch -> ch.isDigit() }.take(6)
                            errorText = null
                        },
                        label = { Text("Naya PIN (4-6 digits)") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("setup_pin_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = confirmPinInput,
                        onValueChange = {
                            confirmPinInput = it.filter { ch -> ch.isDigit() }.take(6)
                            errorText = null
                        },
                        label = { Text("PIN confirm karein") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("setup_pin_confirm_input"),
                        shape = RoundedCornerShape(12.dp),
                        colors = trackerTextFieldColors()
                    )
                }

                if (errorText != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = errorText!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = c.dangerRed
                    )
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onOpenSettings) {
                        Text("Lock Settings", color = c.inkSecondary)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDismiss) {
                            Text("Cancel", color = c.inkSecondary)
                        }
                        Button(
                            onClick = {
                                if (settings.hasPin()) {
                                    if (PrivacyLockHelper.verifyPin(pinInput, settings.pinHash)) {
                                        onUnlocked()
                                    } else {
                                        errorText = "Galat PIN hai. Dobara try karein."
                                    }
                                } else {
                                    when {
                                        pinInput.length < 4 -> errorText = "PIN kam se kam 4 digits ka hona chahiye."
                                        pinInput != confirmPinInput -> errorText = "Dono PIN match nahi kar rahe."
                                        else -> onSetInitialPinAndUnlock(PrivacyLockHelper.hashPin(pinInput))
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = c.orangePrimary,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("unlock_confirm_button")
                        ) {
                            Text(
                                text = if (settings.hasPin()) "Unlock" else "PIN Set & Unlock",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LockSettingsDialog(
    settings: PrivacyLockSettings,
    isSubmitting: Boolean,
    onSaveSettings: (pinHash: String, biometricEnabled: Boolean, autoLockSeconds: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val c = TrackerColors
    val context = LocalContext.current
    val biometricSupported = remember(context) { PrivacyLockHelper.isBiometricAvailable(context) }

    var currentPin by remember { mutableStateOf("") }
    var newPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var biometricEnabled by remember(settings) { mutableStateOf(settings.biometricEnabled) }
    var autoLockSeconds by remember(settings) { mutableIntStateOf(settings.autoLockSeconds.coerceIn(10, 3600)) }
    var removePinRequested by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf<String?>(null) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 460.dp)
                .heightIn(max = 640.dp),
            shape = RoundedCornerShape(18.dp),
            color = c.cardSurface,
            border = BorderStroke(1.dp, c.cardBorder)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = c.orangePrimary,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "Amount Lock Settings",
                        style = MaterialTheme.typography.titleLarge,
                        color = c.inkPrimary
                    )
                }

                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = c.surfaceSoft,
                        border = BorderStroke(1.dp, c.cardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Fingerprint Verification",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = c.inkPrimary
                                )
                                Text(
                                    text = if (biometricSupported) {
                                        "Supported hai — amounts jaldi unlock karein"
                                    } else {
                                        "Is device par fingerprint setup nahi mila"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = c.inkSecondary
                                )
                            }
                            Switch(
                                checked = biometricEnabled && biometricSupported,
                                onCheckedChange = { biometricEnabled = it },
                                enabled = biometricSupported,
                                colors = SwitchDefaults.colors(
                                    checkedThumbColor = Color.White,
                                    checkedTrackColor = c.orangePrimary
                                )
                            )
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Inactivity ke baad auto-hide",
                            style = MaterialTheme.typography.labelLarge,
                            color = c.inkPrimary
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            AutoLockOptions.forEach { (seconds, label) ->
                                val selected = autoLockSeconds == seconds
                                FilterChip(
                                    selected = selected,
                                    onClick = { autoLockSeconds = seconds },
                                    label = {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    },
                                    modifier = Modifier.weight(1f),
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = c.orangeSoftBg,
                                        selectedLabelColor = c.orangePrimary,
                                        containerColor = c.surfaceSoft,
                                        labelColor = c.inkSecondary
                                    ),
                                    border = FilterChipDefaults.filterChipBorder(
                                        enabled = true,
                                        selected = selected,
                                        borderColor = c.cardBorder,
                                        selectedBorderColor = c.orangePrimary
                                    )
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = c.cardBorder)

                    Text(
                        text = if (settings.hasPin()) "PIN Change / Remove" else "PIN Setup (4-6 digits)",
                        style = MaterialTheme.typography.labelLarge,
                        color = c.inkPrimary
                    )

                    if (settings.hasPin()) {
                        OutlinedTextField(
                            value = currentPin,
                            onValueChange = {
                                currentPin = it.filter { ch -> ch.isDigit() }.take(6)
                                errorText = null
                            },
                            label = { Text("Purana PIN (PIN badalne ya hatane ke liye)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )
                    }

                    if (!removePinRequested) {
                        OutlinedTextField(
                            value = newPin,
                            onValueChange = {
                                newPin = it.filter { ch -> ch.isDigit() }.take(6)
                                errorText = null
                            },
                            label = { Text(if (settings.hasPin()) "Naya PIN (optional)" else "Naya PIN (4-6 digits)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_new_pin_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )

                        OutlinedTextField(
                            value = confirmPin,
                            onValueChange = {
                                confirmPin = it.filter { ch -> ch.isDigit() }.take(6)
                                errorText = null
                            },
                            label = { Text("Naya PIN confirm karein") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("settings_confirm_pin_input"),
                            shape = RoundedCornerShape(12.dp),
                            colors = trackerTextFieldColors()
                        )
                    }

                    if (settings.hasPin()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = removePinRequested,
                                onCheckedChange = {
                                    removePinRequested = it
                                    if (it) {
                                        newPin = ""
                                        confirmPin = ""
                                    }
                                    errorText = null
                                },
                                colors = CheckboxDefaults.colors(checkedColor = c.dangerRed)
                            )
                            Text(
                                text = "PIN hata do",
                                style = MaterialTheme.typography.bodySmall,
                                color = c.dangerRed
                            )
                        }
                    }

                    if (errorText != null) {
                        Text(
                            text = errorText!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = c.dangerRed
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss, enabled = !isSubmitting) {
                        Text("Cancel", color = c.inkSecondary)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val wantsPinChange = newPin.isNotEmpty() || confirmPin.isNotEmpty()
                            when {
                                removePinRequested -> {
                                    if (!PrivacyLockHelper.verifyPin(currentPin, settings.pinHash)) {
                                        errorText = "PIN hatane ke liye purana PIN sahi dalein."
                                    } else {
                                        onSaveSettings("", biometricEnabled, autoLockSeconds)
                                    }
                                }
                                wantsPinChange -> {
                                    if (settings.hasPin() && !PrivacyLockHelper.verifyPin(currentPin, settings.pinHash)) {
                                        errorText = "Purana PIN galat hai."
                                    } else if (newPin.length < 4) {
                                        errorText = "PIN kam se kam 4 digits ka hona chahiye."
                                    } else if (newPin != confirmPin) {
                                        errorText = "Dono PIN match nahi kar rahe."
                                    } else {
                                        onSaveSettings(
                                            PrivacyLockHelper.hashPin(newPin),
                                            biometricEnabled,
                                            autoLockSeconds
                                        )
                                    }
                                }
                                else -> {
                                    onSaveSettings(settings.pinHash, biometricEnabled, autoLockSeconds)
                                }
                            }
                        },
                        enabled = !isSubmitting,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = c.orangePrimary,
                            contentColor = Color.White
                        ),
                        modifier = Modifier.testTag("lock_settings_save_button")
                    ) {
                        Text(if (isSubmitting) "Saving..." else "Save Settings", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
