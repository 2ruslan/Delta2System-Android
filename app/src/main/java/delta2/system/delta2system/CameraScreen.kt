package delta2.system.delta2system

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView

private val mint = Color(0xFF6AEAC0)
private val ink = Color(0xFF0C1316)
private val panel = Color(0xFF192429)
private val subtle = Color(0xFFA6B6BC)

@Composable
fun CameraScreen(
    session: PreviewSession, allowed: Boolean, settings: Boolean, running: Boolean,
    front: Boolean, grid: Boolean, switchLens: () -> Unit, toggleGrid: () -> Unit,
    preview: androidx.camera.view.PreviewView, background: Boolean, changeBackground: (Boolean) -> Unit,
    boot: Boolean, changeBoot: (Boolean) -> Unit,
    action: () -> Unit
) {
    val live = allowed && running && session.streaming && !session.failed
    val status = when {
        !allowed -> R.string.locked
        !running -> R.string.paused
        session.failed -> R.string.unavailable
        live && session.bot.paused -> R.string.remote_paused
        live -> R.string.live
        else -> R.string.starting
    }
    val label = when {
        settings -> R.string.settings
        !allowed -> R.string.grant
        session.failed -> R.string.retry
        running -> R.string.stop
        else -> R.string.start
    }
    MaterialTheme(colorScheme = darkColorScheme(primary = mint, background = ink)) {
        BoxWithConstraints(Modifier.fillMaxSize().background(ink).safeDrawingPadding().padding(16.dp)) {
            val wide = maxWidth > maxHeight
            val viewer: @Composable (Modifier) -> Unit = { modifier ->
                Box(modifier.clip(RoundedCornerShape(24.dp)).background(Color(0xFF131D21)),
                    contentAlignment = Alignment.Center) {
                    if (allowed && running && !session.failed) {
                        AndroidView(factory = { preview }, modifier = Modifier.fillMaxSize())
                        if (live) session.sample?.let { MotionOverlay(it, grid) }
                        if (!live) CircularProgressIndicator(Modifier.size(30.dp), strokeWidth = 3.dp)
                    } else {
                        Column(Modifier.padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(painterResource(R.drawable.camera), null, Modifier.size(48.dp), tint = mint)
                            Spacer(Modifier.height(18.dp))
                            Text(stringResource(when {
                                !allowed -> R.string.access_title
                                session.failed -> R.string.unavailable
                                else -> R.string.paused
                            }), color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, textAlign = TextAlign.Center)
                            Spacer(Modifier.height(10.dp))
                            Text(stringResource(when {
                                settings -> R.string.settings_help
                                !allowed -> R.string.access
                                session.failed -> R.string.error_help
                                else -> R.string.resume_help
                            }), color = subtle, textAlign = TextAlign.Center, fontSize = 15.sp, lineHeight = 21.sp)
                        }
                    }
                    if (live) Text(stringResource(if (front) R.string.front else R.string.back),
                        color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.BottomStart)
                            .padding(14.dp).background(Color.Black.copy(.64f), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 7.dp))
                }
            }
            val controls: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (!allowed || !running) Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        PrivacyLink()
                    }
                    if (allowed && running && !session.failed) MotionPanel(session)
                    if (allowed) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Tool(R.drawable.flash, R.string.flash, live && session.hasFlash, session.torch, session::toggleTorch)
                        Tool(R.drawable.switch_lens, R.string.flip, live && session.canSwitch, false, switchLens)
                        Tool(R.drawable.grid, R.string.grid, live, grid, toggleGrid)
                    }
                    if (allowed && running) Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.background_mode), Modifier.weight(1f),
                            color = if (background) mint else Color.White, fontSize = 15.sp)
                        Switch(background, onCheckedChange = changeBackground, enabled = live || background)
                    }
                    if (allowed || boot) Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.boot_setting), Modifier.weight(1f),
                            color = if (boot) mint else Color.White, fontSize = 15.sp)
                        Switch(boot, onCheckedChange = changeBoot)
                    }
                    Button(action, modifier = Modifier.fillMaxWidth().heightIn(min = 50.dp),
                        shape = RoundedCornerShape(18.dp), colors = ButtonDefaults.buttonColors(
                            containerColor = if (live) Color(0xFF38262B) else mint,
                            contentColor = if (live) Color(0xFFFFAFAD) else ink)) {
                        if (live) Box(Modifier.padding(end = 10.dp).size(13.dp)
                            .background(Color(0xFFFFAFAD), RoundedCornerShape(3.dp)))
                        Text(stringResource(label), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_delta), null, Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)))
                    val uri = androidx.compose.ui.platform.LocalUriHandler.current
                    val context = androidx.compose.ui.platform.LocalContext.current
                    val credit = stringResource(R.string.library_credit)
                    Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = credit) {
                        runCatching { uri.openUri("https://github.com/2ruslan/DeltaMotion") }
                            .onFailure { android.widget.Toast.makeText(context,
                                "github.com/2ruslan/DeltaMotion", android.widget.Toast.LENGTH_LONG).show() }
                    }.padding(start = 6.dp)) {
                        Text("Delta2System", maxLines = 1, color = Color.White,
                            fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(credit, color = mint, fontSize = 12.sp, lineHeight = 15.sp)
                    }
                    BotButton(session.bot)
                    val accent = if (live) mint else subtle
                    Row(Modifier.background(accent.copy(.10f), CircleShape).padding(11.dp,7.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(7.dp).background(accent, CircleShape))
                        Spacer(Modifier.width(7.dp))
                        Text(stringResource(status), color = accent, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (wide) Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    viewer(Modifier.weight(1f).fillMaxHeight())
                    controls(Modifier.widthIn(max = 300.dp).verticalScroll(rememberScrollState()))
                } else {
                    viewer(Modifier.fillMaxWidth().weight(1f))
                    controls(Modifier.fillMaxWidth())
                }
            }
        }
    }
}

@Composable
private fun RowScope.Tool(icon: Int, label: Int, enabled: Boolean, active: Boolean, click: () -> Unit) {
    val tint = if (!enabled) Color(0xFF829198) else if (active) mint else Color.White
    Column(Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
        .background(if (enabled && active) Color(0xFF183E36) else panel)
        .semantics { if (active) selected = true }
        .clickable(enabled = enabled, role = Role.Button, onClick = click)
        .padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(painterResource(icon), null, Modifier.size(24.dp), tint = tint)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(label), color = tint, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun ConsentDialog(title: Int, body: String, dismiss: () -> Unit, accept: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        properties = androidx.compose.ui.window.DialogProperties(
            securePolicy = androidx.compose.ui.window.SecureFlagPolicy.SecureOn),
        title = { Text(stringResource(title)) },
        text = { Text(body, Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = { TextButton(accept) { Text(stringResource(R.string.boot_enable)) } },
        dismissButton = { TextButton(dismiss) { Text(stringResource(android.R.string.cancel)) } }
    )
}

@Composable
fun sharingNotice(bot: BotModel, auto: Boolean, control: Boolean): String = buildString {
    val user = bot.recipient
    if (user != null && (auto || control)) {
        append(stringResource(R.string.bot_user, user.name, user.id.toString()))
        if (auto) append("\n\n" + stringResource(R.string.consent_auto))
        if (control) append("\n\n" + stringResource(R.string.consent_remote))
        append("\n\n" + stringResource(R.string.consent_retention))
    }
}
