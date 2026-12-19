package eu.kanade.tachiyomi.ui.main

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import chimahon.srs.Cards
import chimahon.nearby.NearbyHost
import chimahon.srs.HubHost
import kotlinx.coroutines.delay
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

/** "Allow <device>? Code NNNN": a kumapie device asks to sync with this device as the main server (Settings > Mining). */
@Composable
fun HubPairDialog() {
    val asking by HubHost.asking.collectAsState()
    val nearbyAsking by NearbyHost.asking.collectAsState()
    // the other device re-asks every few seconds while it waits; one that stopped drops out after 20 s
    LaunchedEffect(Unit) { while (true) { delay(3_000); HubHost.refresh(); NearbyHost.refresh() } }
    val hubAsk = asking.firstOrNull()
    val nearbyAsk = if (hubAsk == null) nearbyAsking.firstOrNull() else null
    val ask = hubAsk ?: nearbyAsk?.let { HubHost.Ask(it.device, it.code, it.known) } ?: return
    val nearby = nearbyAsk != null
    val device = ask.device
    // allow / deny write the pairing file: never on the main thread
    val context = androidx.compose.ui.platform.LocalContext.current
    val allow = {
        Cards.later {
            if (nearby) {
                chimahon.nearby.NearbyDevices.pairingByHand(context, device)
                NearbyHost.allow(device)
            } else {
                HubHost.allow(device)
            }
        }
    }
    val deny = { Cards.later { if (nearby) NearbyHost.deny(device) else HubHost.deny(device) } }
    AlertDialog(
        onDismissRequest = { deny() },
        title = { Text("Allow $device?") },
        text = {
            Text(
                (if (ask.known) "$device is already paired: Allow replaces its pairing. " else "") +
                    (if (nearby) stringResource(MR.strings.nearby_allow_text) else "It asks to sync with this device. ") + "Its screen shows the code ${ask.code}: allow only if the two codes match.",
            )
        },
        confirmButton = { TextButton(onClick = { allow() }) { Text("Allow") } },
        dismissButton = { TextButton(onClick = { deny() }) { Text("Deny") } },
    )
}
