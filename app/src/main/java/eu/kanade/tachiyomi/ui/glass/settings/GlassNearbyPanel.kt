package eu.kanade.tachiyomi.ui.glass.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import chimahon.nearby.NearbyDevices
import chimahon.nearby.NearbyHost
import chimahon.nearby.NearbyTransfers
import eu.kanade.presentation.glass.Glass
import eu.kanade.presentation.glass.GlassIcon
import eu.kanade.presentation.glass.GlassRoundButton
import eu.kanade.presentation.glass.GlassToggle
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kumahub.srs.PeerSync

private class DeviceRow(val name: String, val address: String?, val paired: Boolean, val here: Boolean)

@Composable
internal fun NearbyRow(rank: Int, on: Boolean, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    val found by remember { NearbyDevices.found(context) }.collectAsState(initial = emptyList())
    val me = remember { NearbyHost.name(context) }
    val transfers = remember { NearbyHost.transfers(context) }
    var recent by remember { mutableStateOf(transfers.recent(2)) }
    DisposableEffect(transfers) {
        transfers.onChange { recent = it.take(2) }
        onDispose { transfers.onChange { } }
    }
    val codes = remember { mutableStateMapOf<String, String>() }
    val failed = remember { mutableStateMapOf<String, String>() }
    val jobs = remember { mutableMapOf<String, Job>() }

    val paired = remember(rev, found) { NearbyDevices.paired(context) }
    val here = found.associateBy { it.name }
    val rows = paired.map { DeviceRow(it, here[it]?.address, true, it in here) } +
        found.filter { !it.paired }.map { DeviceRow(it.name, it.address, false, true) }

    fun pair(d: DeviceRow) {
        val address = d.address ?: return
        failed.remove(d.name)
        jobs[d.name] = scope.launch {
            while (true) {
                when (val state = NearbyDevices.pair(context, NearbyDevices.Device(d.name, address, false))) {
                    is PeerSync.PairState.Waiting -> { codes[d.name] = state.code; delay(2_500) }
                    is PeerSync.PairState.Paired -> { codes.remove(d.name); rev++; break }
                    is PeerSync.PairState.Failed -> { codes.remove(d.name); failed[d.name] = state.why; break }
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().then(if (open) Modifier.background(Glass.panel) else Modifier)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("$rank", Modifier.width(20.dp), color = Glass.secondary, fontSize = Glass.body, fontWeight = FontWeight.Bold)
            Column(Modifier.weight(1f).alpha(if (on) 1f else 0.62f)) {
                Text("Nearby device", color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
                Text(
                    "${paired.size} paired · ${rows.count { it.paired && it.here }} here now · this is $me",
                    color = Glass.secondary,
                    fontSize = Glass.body,
                )
            }
            GlassToggle(on, onCheckedChange = onToggle)
            GlassRoundButton(
                if (open) "chevUp" else "chevDown",
                { open = !open },
                description = "Nearby device",
                iconSize = 20.dp,
            )
        }
        if (open) {
            Column(Modifier.padding(start = 36.dp, end = 16.dp, bottom = 10.dp)) {
                if (rows.isEmpty()) Text("No other device found on this Wi-Fi yet", Modifier.padding(vertical = 10.dp), color = Glass.secondary, fontSize = Glass.body)
                rows.forEach { d ->
                    val code = codes[d.name]
                    val status = when {
                        code != null -> "Code $code · tap Allow on it"
                        failed[d.name] != null -> "Could not pair: ${failed[d.name]}"
                        d.paired && d.here -> "Paired · here now"
                        d.paired -> "Paired · not found now"
                        else -> "Found · not paired"
                    }
                    val lit = code != null || (d.paired && d.here)
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        GlassIcon(deviceIcon(d.name), size = 22.dp, tint = Glass.secondary)
                        Text(
                            buildAnnotatedString {
                                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Glass.ink, fontSize = 15.sp)) { append(d.name) }
                                withStyle(SpanStyle(color = if (lit) Glass.ice else Glass.secondary, fontSize = Glass.body)) { append(" · $status") }
                            },
                            Modifier.weight(1f),
                        )
                        when {
                            code != null -> NearbyAction("Cancel") { jobs.remove(d.name)?.cancel(); codes.remove(d.name) }
                            d.paired -> NearbyAction("Unpair") { NearbyDevices.unpair(context, d.name); rev++ }
                            else -> NearbyAction("Pair", solid = true) { pair(d) }
                        }
                    }
                }
                Text(
                    "LAST TRANSFERS",
                    Modifier.padding(top = 18.dp, bottom = 6.dp),
                    color = Glass.secondary,
                    fontSize = Glass.caption,
                    letterSpacing = 0.12.em,
                )
                if (recent.isEmpty()) Text("None yet", color = Glass.secondary, fontSize = Glass.body)
                recent.forEach { TransferRow(it) }
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp).alpha(0.55f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Send in the background", Modifier.weight(1f, fill = false), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                            Text(
                                "LATER",
                                Modifier.padding(start = 8.dp).background(Glass.soft).padding(horizontal = 6.dp, vertical = 3.dp),
                                color = Glass.secondary,
                                fontSize = 11.sp,
                                letterSpacing = 0.1.em,
                                softWrap = false,
                            )
                        }
                        Text("Paired devices can take volumes from this one while kumahon is closed", color = Glass.secondary, fontSize = Glass.body)
                    }
                    GlassToggle(false, onCheckedChange = {})
                }
            }
        }
    }
}

@Composable
private fun TransferRow(t: NearbyTransfers.Item) {
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        GlassIcon(if (t.incoming) "download" else "upload", size = 22.dp, tint = Glass.secondary)
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("第${t.vol.toString().padStart(2, '0')}巻") }
                    append(" · ${t.title}")
                },
                color = Glass.ink,
                fontSize = 15.sp,
            )
            val who = (if (t.incoming) "from " else "to ") + t.device
            Text(
                if (t.running) "$who · ${t.bytes / 1_000_000} of ${t.total / 1_000_000} MB" else "$who · ${NearbyTransfers.ago(t.at, System.currentTimeMillis())}",
                color = if (t.running) Glass.ice else Glass.secondary,
                fontSize = Glass.body,
            )
            if (t.running) {
                Box(Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).background(Glass.track)) {
                    Box(Modifier.fillMaxWidth(if (t.total > 0) (t.bytes.toFloat() / t.total).coerceIn(0f, 1f) else 0f).height(4.dp).background(Glass.ice))
                }
            }
        }
    }
}

@Composable
private fun NearbyAction(text: String, solid: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier.height(48.dp).then(if (solid) Modifier.background(Glass.soft) else Modifier).clickable(onClick = onClick).padding(horizontal = if (solid) 18.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (solid) Glass.ink else Glass.secondary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

private fun deviceIcon(name: String): String = name.lowercase().let {
    when {
        "tab" in it -> "tablet"
        "pc" in it || "desktop" in it || "windows" in it -> "desktop"
        else -> "phone"
    }
}
