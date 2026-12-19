package delta2.system.delta2system

import androidx.compose.foundation.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.*

private val teal = Color(0xFF6AEAC0)

@Composable
fun BotButton(bot: BotModel) {
    var open by rememberSaveable { mutableStateOf(false) }
    val problem = bot.status in listOf(R.string.bot_network, R.string.bot_storage, R.string.bot_capture,
        R.string.bot_blocked, R.string.bot_invalid, R.string.bot_conflict, R.string.bot_rate)
    IconButton(onClick = { open = true }) {
        Box(contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.telegram), stringResource(R.string.bot_title),
                Modifier.size(26.dp), tint = if (bot.enabled) teal else Color(0xFFA6B6BC))
            if (problem || bot.pollError != 0) Text("!", color = Color(0xFFFFAD74), fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).offset(5.dp, (-7).dp))
        }
    }
    if (open) {
        val close = {
            if (!bot.linked) bot.cancelPair()
            open = false
        }
        Dialog(onDismissRequest = close, properties = DialogProperties(
            securePolicy = SecureFlagPolicy.SecureOn, usePlatformDefaultWidth = false
        )) {
            Surface(Modifier.padding(16.dp).widthIn(max = 450.dp).fillMaxWidth().imePadding(),
                shape = RoundedCornerShape(24.dp), color = Color(0xFF192429), contentColor = Color.White) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.bot_title), fontSize = 21.sp, fontWeight = FontWeight.Bold)
                    val user = bot.recipient
                    if (bot.username.isNotEmpty()) {
                        SelectionContainer { Text("@${bot.username}", color = teal, fontSize = 18.sp) }
                    }
                    when {
                        bot.busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        user != null -> {
                            var prompt by remember(user.id) { mutableStateOf<Int?>(null) }
                            prompt?.let { title ->
                                val auto = title == R.string.bot_auto
                                ConsentDialog(title, sharingNotice(bot, auto, !auto),
                                    dismiss = { prompt = null },
                                    accept = {
                                        prompt = null
                                        if (auto) bot.configure(true)
                                        else bot.configure(bot.enabled, allowControl = true)
                                    })
                            }
                            Text(stringResource(R.string.bot_user, user.name, user.id.toString()))
                            Text(stringResource(R.string.bot_notice), color = Color(0xFFBECFD2))
                            if (bot.linked) {
                                BotSwitch(R.string.bot_auto, bot.enabled) {
                                    if (it) prompt = R.string.bot_auto else bot.configure(false)
                                }
                                BotSwitch(R.string.remote_control, bot.control) {
                                    if (it) prompt = R.string.remote_control
                                    else bot.configure(bot.enabled, allowControl = false)
                                }
                                Text(stringResource(R.string.remote_note), fontSize = 14.sp, color = Color(0xFFBECFD2))
                                if (bot.control) {
                                    Text(stringResource(R.string.remote_menu), color = teal)
                                    if (bot.pollError != 0) Text(stringResource(bot.pollError))
                                }
                                if (bot.paused) {
                                    TextButton({ bot.pause(0) }) { Text(stringResource(R.string.remote_resume)) }
                                }
                                TextButton({ bot.configure(false, remove = true) }) {
                                    Text(stringResource(R.string.bot_unlink), color = Color(0xFFFFAFAD))
                                }
                            } else {
                                Text(stringResource(R.string.bot_verify))
                                Button({ prompt = R.string.bot_auto }, Modifier.fillMaxWidth()) {
                                    Text(stringResource(R.string.bot_confirm))
                                }
                                TextButton(bot::cancelPair) { Text(stringResource(R.string.bot_cancel)) }
                            }
                        }
                        bot.code.isNotEmpty() -> {
                            Text(stringResource(R.string.bot_steps))
                            SelectionContainer { Text("/start ${bot.code}", color = teal,
                                fontSize = 22.sp, fontWeight = FontWeight.Bold) }
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                            TextButton(bot::cancelPair) { Text(stringResource(R.string.bot_cancel)) }
                        }
                        bot.status == R.string.bot_checking -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        else -> {
                            var token by remember { mutableStateOf("") }
                            val uri = LocalUriHandler.current
                            Text(stringResource(R.string.bot_help))
                            TextButton({ runCatching { uri.openUri("https://t.me/BotFather") } }) {
                                Text("↗  @BotFather")
                            }
                            OutlinedTextField(token, { token = it.trim() }, Modifier.fillMaxWidth(),
                                label = { Text(stringResource(R.string.bot_token)) }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                            Button({ bot.pair(token); token = "" }, Modifier.fillMaxWidth(),
                                enabled = token.isNotBlank()) { Text(stringResource(R.string.bot_pair)) }
                            if (bot.status == R.string.bot_storage) {
                                TextButton({ bot.configure(false, remove = true) }) {
                                    Text(stringResource(R.string.bot_unlink))
                                }
                            }
                        }
                    }
                    if (bot.status != 0) Text(stringResource(bot.status), color = teal)
                    PrivacyLink()
                    TextButton(close, Modifier.align(Alignment.End)) { Text(stringResource(R.string.bot_close)) }
                }
            }
        }
    }
}

@Composable
private fun BotSwitch(label: Int, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(checked, role = Role.Switch, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f))
        Switch(checked, onCheckedChange = null)
    }
}

@Composable
fun PrivacyLink() {
    val uri = LocalUriHandler.current
    val context = androidx.compose.ui.platform.LocalContext.current
    val language = androidx.compose.ui.platform.LocalConfiguration.current.locales[0].language
    val url = "https://2ruslan.github.io/Delta2System-Android/" + if (language == "uk") "" else "en.html"
    TextButton(onClick = {
        runCatching { uri.openUri(url) }.onFailure {
            android.widget.Toast.makeText(context, url, android.widget.Toast.LENGTH_LONG).show()
        }
    }) {
        Text(stringResource(R.string.privacy_policy), color = teal)
    }
}
