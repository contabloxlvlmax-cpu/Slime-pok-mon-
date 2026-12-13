package com.swordfish.lemuroid.app.mobile.feature.settings.inputdevices

import android.content.Context
import android.content.Intent
import android.view.InputDevice
import android.view.KeyEvent
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.swordfish.lemuroid.R
import com.swordfish.lemuroid.app.mobile.feature.input.GamePadBindingActivity
import com.swordfish.lemuroid.app.mobile.feature.input.GamePadShortcutBindingActivity
import com.swordfish.lemuroid.app.shared.input.InputBindingUpdater
import com.swordfish.lemuroid.app.shared.input.InputKey
import com.swordfish.lemuroid.app.shared.input.ShortcutBindingUpdater
import com.swordfish.lemuroid.app.shared.input.lemuroiddevice.getLemuroidInputDevice
import com.swordfish.lemuroid.app.shared.settings.GameShortcut
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidCardSettingsGroup
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsMenuLink
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsPage
import com.swordfish.lemuroid.app.utils.android.settings.LemuroidSettingsSwitch
import com.swordfish.lemuroid.app.utils.android.settings.booleanPreferenceState

@Composable
fun InputDevicesSettingsScreen(
    modifier: Modifier = Modifier,
    viewModel: InputDevicesSettingsViewModel,
) {
    val state =
        viewModel.uiState
            .collectAsState(InputDevicesSettingsViewModel.State())
            .value

    var wizardDevice by remember { mutableStateOf<InputDevice?>(null) }

    LemuroidSettingsPage(modifier = modifier.fillMaxSize()) {
        SlimeGamepadHelp(noDevices = state.devices.isEmpty())
        EnabledDeviceCategory(state)
        state.bindings.forEach { (device, bindings) ->
            SlimeAutoMapCategory(
                device = device,
                onWizard = { wizardDevice = device },
                onByPosition = { viewModel.autoMapByPosition(device) },
                onByLabel = { viewModel.autoMapByLabel(device) },
            )
            DeviceBindingCategory(device, bindings)
        }
        GeneralOptionsCategory(viewModel)
    }

    wizardDevice?.let { device ->
        com.swordfish.lemuroid.app.mobile.shared.compose.ui.SlimeMappingWizard(
            device = device,
            onDone = { mapping ->
                viewModel.applyWizard(device, mapping)
                wizardDevice = null
            },
            onCancel = { wizardDevice = null },
        )
    }
}

// -------------------------------------------------------------------------------------------------
// Slime droid: mapeamento automático e assistente
// -------------------------------------------------------------------------------------------------

@Composable
private fun SlimeGamepadHelp(noDevices: Boolean) {
    LemuroidCardSettingsGroup(title = { Text(text = "🎮 Controle físico") }) {
        Text(
            text =
                (if (noDevices) "Nenhum controle conectado. Ligue o controle por Bluetooth ou cabo e ele aparece aqui.\n\n" else "") +
                    "Ao conectar, o controle é ligado e mapeado sozinho: botão da direita = A, de baixo = B.\n" +
                    "Atalhos no jogo: L2 = LOAD · R2 = SAVE · L3 = acelerar · R3 = AUTO.\n" +
                    "Os botões SAVE, LOAD, AUTO, COPIAR e CHEATS continuam na tela.",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun SlimeAutoMapCategory(
    device: InputDevice,
    onWizard: () -> Unit,
    onByPosition: () -> Unit,
    onByLabel: () -> Unit,
) {
    val context = LocalContext.current
    LemuroidCardSettingsGroup(title = { Text(text = "Mapear: ${device.name}") }) {
        LemuroidSettingsMenuLink(
            title = { Text(text = "Mapear tudo de uma vez") },
            subtitle = { Text(text = "Aperte no controle cada botão que o app pedir (A, B, L, R, START, SELECT)") },
            onClick = onWizard,
        )
        LemuroidSettingsMenuLink(
            title = { Text(text = "Automático pela posição (recomendado)") },
            subtitle = { Text(text = "Botão da direita = A, de baixo = B, como no GBA. Bom para Xbox, PlayStation e genéricos") },
            onClick = {
                onByPosition()
                android.widget.Toast.makeText(context, "Mapeado pela posição", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
        LemuroidSettingsMenuLink(
            title = { Text(text = "Automático pelo nome do botão") },
            subtitle = { Text(text = "Botão escrito A = A, escrito B = B. Bom para controles estilo Nintendo") },
            onClick = {
                onByLabel()
                android.widget.Toast.makeText(context, "Mapeado pelo nome dos botões", android.widget.Toast.LENGTH_SHORT).show()
            },
        )
    }
}



@Composable
private fun DeviceBindingCategory(
    device: InputDevice,
    bindings: InputDevicesSettingsViewModel.BindingsView,
) {
    val context = LocalContext.current
    val customizableKeys = device.getLemuroidInputDevice().getCustomizableKeys()

    LemuroidCardSettingsGroup(title = { Text(text = device.name) }) {
        customizableKeys.forEach { retroKey ->
            val inputKey = bindings.keys[retroKey] ?: InputKey(KeyEvent.KEYCODE_UNKNOWN)

            LemuroidSettingsMenuLink(
                title = { Text(text = retroKey.displayName(LocalContext.current)) },
                subtitle = { Text(text = inputKey.displayName()) },
                onClick = {
                    val intent =
                        Intent(context, GamePadBindingActivity::class.java).apply {
                            putExtra(InputBindingUpdater.REQUEST_DEVICE, device)
                            putExtra(InputBindingUpdater.REQUEST_RETRO_KEY, retroKey.keyCode)
                        }
                    context.startActivity(intent)
                },
            )
        }

        bindings.shortcuts.forEach {
            DeviceShortcutBinding(context, device, it)
        }
    }
}

@Composable
private fun DeviceShortcutBinding(
    context: Context,
    device: InputDevice,
    shortcut: GameShortcut,
) {
    LemuroidSettingsMenuLink(
        title = { Text(text = shortcut.type.displayName()) },
        subtitle = { Text(text = shortcut.name) },
        onClick = {
            val intent =
                Intent(context, GamePadShortcutBindingActivity::class.java).apply {
                    putExtra(ShortcutBindingUpdater.REQUEST_DEVICE, device)
                    putExtra(ShortcutBindingUpdater.REQUEST_SHORTCUT_TYPE, shortcut.type.name)
                }
            context.startActivity(intent)
        },
    )
}

@Composable
private fun EnabledDeviceCategory(state: InputDevicesSettingsViewModel.State) {
    LemuroidCardSettingsGroup(title = { Text(text = stringResource(R.string.settings_gamepad_category_enabled)) }) {
        state.devices.forEach { device ->
            LemuroidSettingsSwitch(
                state = booleanPreferenceState(key = device.key, default = device.enabledByDefault),
                title = { Text(text = device.name) },
            )
        }
    }
}

@Composable
private fun GeneralOptionsCategory(viewModel: InputDevicesSettingsViewModel) {
    LemuroidCardSettingsGroup(title = { Text(text = stringResource(R.string.settings_gamepad_category_general)) }) {
        LemuroidSettingsMenuLink(
            title = { Text(text = stringResource(R.string.settings_gamepad_title_reset_bindings)) },
            onClick = { viewModel.resetAllBindings() },
        )
    }
}
