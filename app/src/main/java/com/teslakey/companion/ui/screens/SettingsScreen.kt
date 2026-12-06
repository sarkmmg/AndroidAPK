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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.teslakey.companion.R
import com.teslakey.companion.data.BridgeConfig
import com.teslakey.companion.telemetry.TelemetryProvider
import com.teslakey.companion.ui.theme.HairlineBorder
import com.teslakey.companion.ui.theme.SurfaceCard
import com.teslakey.companion.ui.theme.TeslaCrimson
import com.teslakey.companion.ui.theme.TextPrimary
import com.teslakey.companion.ui.theme.TextSecondary

@Composable
fun SettingsScreen(
    config: BridgeConfig,
    onSaveConfig: (BridgeConfig) -> Unit,
    onSignOut: () -> Unit
) {
    var provider by remember(config) { mutableStateOf(config.provider) }
    var apiToken by remember(config) { mutableStateOf(config.apiToken) }
    var vehicleId by remember(config) { mutableStateOf(config.vehicleId) }
    var firebaseUrl by remember(config) { mutableStateOf(config.firebaseDatabaseUrl) }
    var vin by remember(config) { mutableStateOf(config.vin) }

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
                    text = stringResource(R.string.provider_label),
                    style = MaterialTheme.typography.labelLarge,
                    color = TextSecondary
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TelemetryProvider.entries.forEach { entry ->
                        FilterChip(
                            selected = provider == entry,
                            onClick = { provider = entry },
                            label = { Text(entry.name) }
                        )
                    }
                }

                OutlinedTextField(
                    value = apiToken,
                    onValueChange = { apiToken = it },
                    label = { Text(stringResource(R.string.api_token_label)) },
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
                    value = firebaseUrl,
                    onValueChange = { firebaseUrl = it },
                    label = { Text(stringResource(R.string.firebase_url_label)) },
                    placeholder = { Text("https://your-project-default-rtdb.firebaseio.com") },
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

                Button(
                    onClick = {
                        onSaveConfig(
                            config.copy(
                                provider = provider,
                                apiToken = apiToken,
                                vehicleId = vehicleId,
                                firebaseDatabaseUrl = firebaseUrl,
                                vin = vin
                            )
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = TeslaCrimson),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text(stringResource(R.string.save_settings), fontWeight = FontWeight.SemiBold)
                }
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
