package kumahon.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

@Composable
fun AniListSettings(lib: LibraryModel, card: Modifier) {
    val scope = rememberCoroutineScope()
    var pasted by remember { mutableStateOf("") }
    var said by remember { mutableStateOf<String?>(null) }
    var url by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(lib.token) { lib.whoAmI() }
    Column(card, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("AniList", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        if (lib.token != null) {
            Text(lib.user?.let { "Logged in as $it" } ?: "Logged in", fontSize = 16.sp)
            Row { PillButton("Log out") { lib.logout(); pasted = ""; said = null } }
        } else {
            Text("Log in so Home and Library show your AniList list and your progress is saved to it.", color = K.secondary, fontSize = 16.sp, lineHeight = 24.sp)
            Text("1. Press the button and allow the app in your browser. 2. Copy the code AniList shows. 3. Paste it below.", color = K.secondary, fontSize = 15.sp, lineHeight = 22.sp)
            Row {
                PillButton("Log in with AniList", primary = true) {
                    val u = kumahub.anilist.AniListLogin.url()
                    url = if (runCatching { java.awt.Desktop.getDesktop().browse(java.net.URI(u)) }.isSuccess) null else u
                }
            }
            url?.let { u ->
                Text("The browser did not open. Copy this address into it:", color = K.secondary, fontSize = 15.sp)
                SelectionContainer { Text(u, fontSize = 14.sp) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Field(pasted, "Paste the AniList code here", Modifier.weight(1f)) { pasted = it }
                PillButton("Connect", primary = true, enabled = !busy && pasted.isNotBlank()) {
                    busy = true
                    scope.launch { try { said = lib.login(pasted) } finally { busy = false } }
                }
            }
            said?.let { Text(it, color = K.ice, fontSize = 15.sp) }
        }
    }
}
