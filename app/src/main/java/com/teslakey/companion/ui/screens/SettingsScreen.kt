package com.teslakey.companion.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.teslakey.companion.BuildConfig
import com.teslakey.companion.R
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.data.LocaleHelper
import com.teslakey.companion.ui.theme.EmeraldNominal
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.SurfaceElevated
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    config: BridgeConfig,
    currentLanguage: String,
    authError: String?,
    publicKeyPem: String?,
    onChangeLanguage: (String) -> Unit,
    onGoogleSignIn: () -> Unit,
    onClearWebCache: () -> Unit,
    onResetBleKey: () -> Unit,
    onSaveConfig: (BridgeConfig) -> Unit,
    onSignOut: () -> Unit
) {
    val clipboardManager = LocalClipboardManager.current
    var serverUrl by remember(config) { mutableStateOf(config.serverBaseUrl) }
    var googleTokenInput by remember(config) { mutableStateOf(config.googleAccessToken) }
    var vehicleId by remember(config) { mutableStateOf(config.vehicleId) }
    var vin by remember(config) { mutableStateOf(config.vin) }
    var requireBiometric by remember(config) { mutableStateOf(config.requireBiometricConfirmation) }
    var shareLocationWeb by remember(config) { mutableStateOf(config.shareLocationWithWebShell) }
    var cacheCleared by remember { mutableStateOf(false) }
    var keyCopied by remember { mutableStateOf(false) }
    val hasGoogleSession = config.googleAccessToken.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = TextPrimary
        )

        Surface(
            color = SurfaceCard,
            shape = RoundedCornerShape(16.dp),
            border = BorderStroke(1.dp, HairlineBorder)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.language_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = currentLanguage == LocaleHelper.LANG_KA,
                        onClick = { onChangeLanguage(LocaleHelper.LANG_KA) },
                        label = { Text("ქართული (KA)") }
                    )
                    FilterChip(
                        selected = currentLanguage == LocaleHelper.LANG_EN,
                        onClick = { onChangeLanguage(LocaleHelper.LANG_EN) },
                        label = { Text("English (EN)") }
                    )
                }

                Surface(
                    color = SurfaceElevated,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, HairlineBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(
                                if (hasGoogleSession) R.string.google_session_connected
                                else R.string.google_session_missing
                            ),
                            color = if (hasGoogleSession) EmeraldNominal else TextSecondary,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (config.googleUserEmail.isNotBlank()) {
                            Text(
                                text = listOf(config.googleUserName, config.googleUserEmail)
                                    .filter { it.isNotBlank() }
                                    .joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = TextPrimary
                            )
                        }
                        Button(
                            onClick = onGoogleSignIn,
                            colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(stringResource(R.string.google_sign_in_button), fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                if (!authError.isNullOrBlank()) {
                    Surface(
                        color = TeslaCrimson.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, TeslaCrimson.copy(alpha = 0.5f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = authError,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    label = { Text(stringResource(R.string.server_api_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Text(
                    text = stringResource(R.string.server_proxy_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )

                OutlinedTextField(
                    value = googleTokenInput,
                    onValueChange = { googleTokenInput = it },
                    label = { Text(stringResource(R.string.google_token_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = vehicleId,
                    onValueChange = { vehicleId = it },
                    label = { Text(stringResource(R.string.vehicle_id_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                OutlinedTextField(
                    value = vin,
                    onValueChange = { vin = it.uppercase().take(17) },
                    label = { Text(stringResource(R.string.vin_label)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                        Text(
                            text = stringResource(R.string.share_location_web_title),
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextPrimary
                        )
                        Text(
                            text = stringResource(R.string.share_location_web_desc),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = shareLocationWeb,
                        onCheckedChange = { shareLocationWeb = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.require_biometric_title),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextPrimary,
                        modifier = Modifier.weight(1f).padding(end = 12.dp)
                    )
                    Switch(
                        checked = requireBiometric,
                        onCheckedChange = { requireBiometric = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = TeslaCrimson)
                    )
                }

                Button(
                    onClick = {
                        onSaveConfig(
                            config.copy(
                                serverBaseUrl = serverUrl.trim().ifBlank { BridgeConfig.DEFAULT_SERVER_URL },
                                googleAccessToken = googleTokenInput.trim(),
                                vehicleId = vehicleId.trim(),
                                vin = vin.trim().uppercase(),
                                requireBiometricConfirmation = requireBiometric,
                                shareLocationWithWebShell = shareLocationWeb
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(stringResource(R.string.save_settings), fontWeight = FontWeight.SemiBold)
                }

                if (!publicKeyPem.isNullOrBlank()) {
                    OutlinedButton(
                        onClick = {
                            clipboardManager.setText(AnnotatedString(publicKeyPem))
                            keyCopied = true
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().height(44.dp)
                    ) {
                        Text(
                            text = if (keyCopied) stringResource(R.string.public_key_copied)
                            else stringResource(R.string.copy_public_key_pem),
                            color = TextPrimary
                        )
                    }
                }

                OutlinedButton(
                    onClick = onResetBleKey,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text(stringResource(R.string.reset_ble_key), color = TextPrimary)
                }

                OutlinedButton(
                    onClick = {
                        onClearWebCache()
                        cacheCleared = true
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Text(
                        text = if (cacheCleared) stringResource(R.string.cache_cleared_notice)
                        else stringResource(R.string.clear_cache_button),
                        color = TextPrimary
                    )
                }

                Text(
                    text = stringResource(R.string.app_version_label, BuildConfig.VERSION_NAME),
                    fontFamily = FontFamily.Monospace,
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            }
        }

        OutlinedButton(
            onClick = onSignOut,
            border = BorderStroke(1.dp, TeslaCrimson),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text(stringResource(R.string.sign_out), color = TeslaCrimson, fontWeight = FontWeight.SemiBold)
        }
    }
}
