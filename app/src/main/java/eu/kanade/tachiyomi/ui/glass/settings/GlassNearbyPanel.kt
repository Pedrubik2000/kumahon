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
import kotlinx.coroutines.Dispatchers
import kumahub.srs.PeerSync
import tachiyomi.i18n.MR
import tachiyomi.presentation.core.i18n.stringResource

private class DeviceRow(val name: String, val address: String?, val paired: Boolean, val here: Boolean)

@Composable
internal fun NearbyRow(rank: Int, on: Boolean, onToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var open by rememberSaveable { mutableStateOf(false) }
    var rev by remember { mutableIntStateOf(0) }
    val found by remember(open) { NearbyDevices.found(context, loop = open) }.collectAsState(initial = emptyList())
    val broken by NearbyHost.broken.collectAsState()
    val me = remember { NearbyHost.name(context) }
    val transfers = remember { NearbyHost.transfers(context) }
    var recent by remember { mutableStateOf(transfers.recent(2)) }
    DisposableEffect(transfers) {
        transfers.onChange { recent = it.take(2) }
        onDispose { transfers.onChange { } }
    }
    val codes = remember { mutableStateMapOf<String, String>() }
    val failed = remember { mutableStateMapOf<String, String>() }
    val jobs = remember { mutableStateMapOf<String, Job>() }

    val paired = remember(rev, found) { NearbyDevices.paired(context) }
    val here = found.associateBy { it.name }
    val rows = paired.map { DeviceRow(it, here[it]?.address, true, it in here) } +
        found.filter { !it.paired }.map { DeviceRow(it.name, it.address, false, true) }

    fun pair(d: DeviceRow) {
        val address = d.address ?: return
        failed.remove(d.name)
        jobs[d.name] = scope.launch {
            try {
                while (true) {
                    when (val state = NearbyDevices.pair(context, NearbyDevices.Device(d.name, address, false))) {
                        is PeerSync.PairState.Waiting -> { codes[d.name] = state.code; delay(2_500) }
                        is PeerSync.PairState.Paired -> { codes.remove(d.name); rev++; break }
                        is PeerSync.PairState.Failed -> { codes.remove(d.name); failed[d.name] = state.why; break }
                    }
                }
            } finally {
                jobs.remove(d.name)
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
            Column(Modifier.weight(1f).alpha(if (on) 1f else 0.62f).clickable { open = !open }) {
                Text(stringResource(MR.strings.nearby_title), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.SemiBold)
                Text(
                    stringResource(MR.strings.nearby_summary, paired.size, rows.count { it.paired && it.here }, me),
                    color = Glass.secondary,
                    fontSize = Glass.body,
                )
            }
            GlassToggle(on, onCheckedChange = onToggle)
            GlassRoundButton(
                if (open) "minus" else "plus",
                { open = !open },
                description = stringResource(if (open) MR.strings.nearby_close else MR.strings.nearby_open),
                iconSize = 20.dp,
            )
        }
        if (open) {
            Column(Modifier.padding(start = 36.dp, end = 16.dp, bottom = 10.dp)) {
                if (rows.isEmpty()) Text(stringResource(MR.strings.nearby_none), Modifier.padding(vertical = 10.dp), color = Glass.secondary, fontSize = Glass.body)
                val viaHub = remember(rev, rows) { NearbyDevices.viaHub(context) }
                rows.forEach { d ->
                    val code = codes[d.name]
                    val isBroken = d.paired && d.name in broken
                    val status = when {
                        code != null -> stringResource(MR.strings.nearby_status_code, code)
                        failed[d.name] != null -> stringResource(MR.strings.nearby_status_failed, failed[d.name].orEmpty())
                        isBroken -> stringResource(MR.strings.nearby_status_broken)
                        d.paired && d.here -> stringResource(MR.strings.nearby_status_here)
                        d.paired -> stringResource(MR.strings.nearby_status_gone)
                        else -> stringResource(MR.strings.nearby_status_found)
                    } + if (d.paired && d.name in viaHub) " · " + stringResource(MR.strings.nearby_via_hub) else ""
                    val lit = code != null || (d.paired && d.here && !isBroken)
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
                            code != null -> NearbyAction(stringResource(MR.strings.nearby_cancel)) { jobs.remove(d.name)?.cancel(); codes.remove(d.name) }
                            isBroken -> NearbyAction(stringResource(MR.strings.nearby_pair), solid = true, enabled = d.name !in jobs) { pair(d) }
                            d.paired -> NearbyAction(stringResource(MR.strings.nearby_unpair)) {
                                scope.launch(Dispatchers.IO) { NearbyDevices.unpair(context, d.name); rev++ }
                            }
                            else -> NearbyAction(stringResource(MR.strings.nearby_pair), solid = true, enabled = d.name !in jobs) { pair(d) }
                        }
                    }
                }
                Text(
                    stringResource(MR.strings.nearby_last).uppercase(),
                    Modifier.padding(top = 18.dp, bottom = 6.dp),
                    color = Glass.secondary,
                    fontSize = Glass.caption,
                    letterSpacing = 0.12.em,
                )
                if (recent.isEmpty()) Text(stringResource(MR.strings.nearby_none_yet), color = Glass.secondary, fontSize = Glass.body)
                recent.forEach { TransferRow(it) }
                Row(
                    Modifier.fillMaxWidth().padding(top = 14.dp).alpha(0.55f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(stringResource(MR.strings.nearby_background), Modifier.weight(1f, fill = false), color = Glass.ink, fontSize = Glass.label, fontWeight = FontWeight.Bold)
                            Text(
                                stringResource(MR.strings.nearby_later).uppercase(),
                                Modifier.padding(start = 8.dp).background(Glass.soft).padding(horizontal = 6.dp, vertical = 3.dp),
                                color = Glass.secondary,
                                fontSize = 11.sp,
                                letterSpacing = 0.1.em,
                                softWrap = false,
                            )
                        }
                        Text(stringResource(MR.strings.nearby_background_sub), color = Glass.secondary, fontSize = Glass.body)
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
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(stringResource(MR.strings.nearby_volume, t.vol.toString().padStart(2, '0'))) }
                    append(" · ${t.title}")
                },
                color = Glass.ink,
                fontSize = 15.sp,
            )
            val who = stringResource(if (t.incoming) MR.strings.nearby_from else MR.strings.nearby_to, t.device)
            val min = NearbyTransfers.minutesAgo(t.at, System.currentTimeMillis())
            val ago = when {
                min < 1 -> stringResource(MR.strings.nearby_ago_now)
                min < 60 -> stringResource(MR.strings.nearby_ago_min, min.toInt())
                min < 24 * 60 -> stringResource(MR.strings.nearby_ago_hour, (min / 60).toInt())
                else -> stringResource(MR.strings.nearby_ago_day, (min / (24 * 60)).toInt())
            }
            Text(
                if (t.running) "$who · " + stringResource(MR.strings.nearby_progress, (t.bytes / 1_000_000).toInt(), (t.total / 1_000_000).toInt()) else "$who · $ago",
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
private fun NearbyAction(text: String, solid: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier.height(48.dp).alpha(if (enabled) 1f else 0.4f).then(if (solid) Modifier.background(Glass.soft) else Modifier).clickable(enabled = enabled, onClick = onClick).padding(horizontal = if (solid) 18.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = if (solid) Glass.ink else Glass.secondary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
    }
}

internal fun deviceIcon(name: String): String = name.lowercase().let {
    when {
        "tab" in it -> "tablet"
        "pc" in it || "desktop" in it || "windows" in it -> "desktop"
        else -> "phone"
    }
}
