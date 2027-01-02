package ai.skydive.agent.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.core.MicNoiseGateLevel
import ai.skydive.agent.core.MrDomzBrandConfig
import ai.skydive.agent.core.MrDomzCyberSfx
import ai.skydive.agent.core.MrDomzUtilityMacros
import ai.skydive.agent.service.McpState
import ai.skydive.agent.ui.arc.ArcSettingsSection

internal enum class PrefPage(val group:String, val title:String, val hint:String, val icon:ImageVector, val tags:String="") {
    GUIDE("Help","Quick guide","Try a voice command or check access.",Icons.Rounded.HelpOutline,"reels auto scroll notifications phone screen messages permissions"),
    MCP("Connections","AntiGem MCP","Let AntiGem help with research, coding and images.",Icons.Rounded.Devices,"pc mac computer listener server port connect pairing laptop"),
    AI("Voice & AI","Online AI","Connect your API key and choose a voice.",Icons.Rounded.AutoAwesome,"api key google studio groq openrouter"),
    OFFLINE("Voice & AI","On-device AI","Download a model for offline conversations.",Icons.Rounded.CloudDownload,"qwen gemma speed cpu gpu ollama"),
    PHONE("Phone & privacy","Phone controls","Choose what MrDomz can tap, read or do in other apps.",Icons.Rounded.TouchApp,"automation studio whatsapp messages notifications reply reels scroll ads routines macros floating visual robot"),
    ACCESS("Phone & privacy","Permissions",if (ai.skydive.agent.BuildConfig.ENABLE_SCREEN_CONTROL) "Screen Control, Overlay, Microphone & Notifications." else "Microphone & Notifications.",Icons.Rounded.Lock,"microphone accessibility screen control notifications overlay privacy permissions update स्क्रीन अनुमति"),
    TASKS("Personal","History","Review recent requests and phone actions.",Icons.Rounded.History,"logs history pause actions"),
    VOICE("Voice & AI","Voice","Choose how MrDomz sounds and speaks.",Icons.Rounded.Mic,"hindi english deepx jarvis robot friendly noise gate mic shield holo sfx haptics gaming study xray wingman"),
    PROFILE("Personalize","About you","Tell MrDomz what to call you and how you prefer answers.",Icons.Rounded.Person,"name instructions profile"),
    MEMORY("Personalize","Memory","Review saved details or turn off memory and chat history.",Icons.Rounded.Psychology,"remember forget delete"),
    LOOK("Personalize","Appearance","Change the theme, colors and font.",Icons.Rounded.Palette,"light dark mode colour holo hud boot splash"),
    LOCAL("More","Custom voice server","Optional. Use your own speech server instead of a hosted voice.",Icons.Rounded.Dns,"kokoro piper tts chatterbox"),
    CONTACT("Personal","Contacts","Save important numbers and find creator channels.",Icons.Rounded.Forum,"youtube whatsapp deep x DravenFr follow subscribe mom family contact call")
    ;
}

internal fun mcpLabel(running:Boolean, listening:Boolean, paired:Boolean, error:String?) = when {
    !running && !error.isNullOrBlank() -> "Couldn’t start"
    !running -> "Off"
    listening -> "Listening"
    paired -> "Listener idle"
    else -> "Waiting for AntiGem"
}

internal fun searchWords(q:String) = q.lowercase().replace(Regex("""[^\p{L}\p{M}\p{N}]+""")," ").trim()
    .replace("anti gem","antigem").replace("whats app","whatsapp")
    .replace("वाट्सऐप","whatsapp").replace("व्हाट्सएप","whatsapp").replace("व्हाट्सऐप","whatsapp")
    .replace("आवाज","voice").replace("ऑफलाइन","offline").replace("replies","reply")

internal val mainPages = listOf(
    PrefPage.ACCESS,
    PrefPage.PHONE,
    PrefPage.VOICE,
    PrefPage.AI,
    PrefPage.OFFLINE,
    PrefPage.LOCAL,
    PrefPage.PROFILE,
    PrefPage.MEMORY,
    PrefPage.LOOK,
    PrefPage.CONTACT,
    PrefPage.TASKS,
    PrefPage.MCP,
    PrefPage.GUIDE
)

internal fun searchPages(input:String):List<PrefPage> {
    val q=searchWords(input)
    if(q.isEmpty()) return mainPages
    return mainPages.filter { p ->
        val haystack=searchWords("${p.title} ${p.tags} ${p.hint} ${p.group}")
        q.split(' ').all { it in haystack }
    }.sortedWith(
        compareBy<PrefPage> { p ->
            val title = searchWords(p.title)
            when {
                title.startsWith(q) -> 0
                q in title -> 1
                q in p.tags -> 2
                else -> 3
            }
        }.thenBy { p ->
            val idx = searchWords(p.tags).indexOf(q)
            if (idx < 0) Int.MAX_VALUE else idx
        }
    )
}

@Composable
internal fun MrDomzAudioControlCard() {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var selectedDomzVoice by remember { mutableStateOf(AgentPrefs.getGeminiVoiceName(context)) }
    var selectedGate by remember { mutableStateOf(AgentPrefs.getMicNoiseGateLevel(context)) }
    var holoHudOn by remember { mutableStateOf(AgentPrefs.isAutoHoloHudEnabled(context)) }
    var cyberSfxOn by remember { mutableStateOf(AgentPrefs.isCyberSfxEnabled(context)) }
    var hapticsOn by remember { mutableStateOf(AgentPrefs.isCyberHapticsEnabled(context)) }
    var bootSplashOn by remember { mutableStateOf(AgentPrefs.isCyberBootSplashEnabled(context)) }

    val matrixGreen = Color(0xFF39FF14)
    val holoCyan = Color(0xFF00F0FF)
    val devAmber = Color(0xFFFFB000)

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = colors.surfaceContainerLow,
        border = BorderStroke(1.2.dp, matrixGreen.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "${MrDomzBrandConfig.APP_NAME.uppercase()} v5.0 · COMMAND DECK",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = matrixGreen
                    )
                    Text(
                        text = MrDomzBrandConfig.HUD_SUBTITLE,
                        style = MaterialTheme.typography.labelSmall,
                        letterSpacing = 1.1.sp,
                        color = colors.onSurfaceVariant
                    )
                }
                OutlinedButton(
                    onClick = {
                        MrDomzCyberSfx.playCommandExec(context)
                        McpState.speakOnly("MrDomz version 5 online. Neural core by DravenFr is locked and loaded.")
                    },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    border = BorderStroke(1.dp, matrixGreen.copy(alpha = 0.65f))
                ) {
                    Icon(Icons.Rounded.VolumeUp, null, Modifier.size(16.dp), tint = matrixGreen)
                    Spacer(Modifier.width(6.dp))
                    Text("Test", style = MaterialTheme.typography.labelMedium, color = matrixGreen)
                }
            }

            // Holo + SFX + Haptics + Boot Splash Quick Toggles
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SettingsCompactToggle("Live Cyber-Holo HUD", "Corner brackets, scanline & top bar", holoHudOn, holoCyan) {
                    holoHudOn = it
                    AgentPrefs.setAutoHoloHudEnabled(context, it)
                    McpState.notifyPrefsUpdated()
                    MrDomzCyberSfx.playHoloToggle(context, it)
                }
                SettingsCompactToggle("Cyber SFX Pack", "Sci-fi sounds on boot, mic & macros", cyberSfxOn, matrixGreen) {
                    cyberSfxOn = it
                    AgentPrefs.setCyberSfxEnabled(context, it)
                    McpState.notifyPrefsUpdated()
                    if (it) MrDomzCyberSfx.playCommandExec(context)
                }
                SettingsCompactToggle("Cyber Haptics", "Crisp vibration feedback on actions", hapticsOn, matrixGreen) {
                    hapticsOn = it
                    AgentPrefs.setCyberHapticsEnabled(context, it)
                    McpState.notifyPrefsUpdated()
                    if (it) MrDomzCyberSfx.playMicOn(context)
                }
                SettingsCompactToggle("DravenFr Boot Splash", "Cyber boot animation on app launch", bootSplashOn, holoCyan) {
                    bootSplashOn = it
                    AgentPrefs.setCyberBootSplashEnabled(context, it)
                    McpState.notifyPrefsUpdated()
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))

            ArcSettingsSection()

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))

            // Crazy Utility Macros 1-Tap Deck
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Utility Macros (Voice or 1-Tap)",
                    style = MaterialTheme.typography.labelLarge,
                    color = holoCyan
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    MacroLaunchChip("GAMING", matrixGreen, Modifier.weight(1f)) {
                        MrDomzUtilityMacros.activateGamingMode(context)
                    }
                    MacroLaunchChip("STUDY", holoCyan, Modifier.weight(1f)) {
                        MrDomzUtilityMacros.activateStudyMode(context)
                    }
                    MacroLaunchChip("X-RAY", matrixGreen, Modifier.weight(1f)) {
                        MrDomzUtilityMacros.triggerScreenXRay(context)
                    }
                    MacroLaunchChip("WINGMAN", devAmber, Modifier.weight(1f)) {
                        MrDomzUtilityMacros.triggerSmartReplyWingman(context)
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))

            // Domz Active Voice Picker
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "MrDomz Active Voice ($selectedDomzVoice)",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MrDomzBrandConfig.DOMZ_GEMINI_VOICES.forEach { voice ->
                        val active = voice.equals(selectedDomzVoice, ignoreCase = true)
                        Surface(
                            onClick = {
                                selectedDomzVoice = voice
                                AgentPrefs.setGeminiVoiceName(context, voice)
                                AgentPrefs.setSettingsVoiceOverrideEnabled(context, true)
                                McpState.notifyPrefsUpdated()
                                MrDomzCyberSfx.playMicOn(context)
                            },
                            shape = CircleShape,
                            color = if (active) matrixGreen.copy(alpha = 0.22f) else colors.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (active) matrixGreen else colors.outlineVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Text(
                                text = voice,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) matrixGreen else colors.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))

            // Mic Noise Shield
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, Modifier.size(16.dp), tint = matrixGreen)
                    Text(
                        text = "Mic Noise Shield · ${selectedGate.label}",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.onSurface
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MicNoiseGateLevel.entries.forEach { level ->
                        val active = level == selectedGate
                        Surface(
                            onClick = {
                                selectedGate = level
                                AgentPrefs.setMicNoiseGateLevel(context, level)
                                McpState.notifyPrefsUpdated()
                                MrDomzCyberSfx.playMicOn(context)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(12.dp),
                            color = if (active) matrixGreen.copy(alpha = 0.22f) else colors.surfaceContainerHigh,
                            border = BorderStroke(
                                1.dp,
                                if (active) matrixGreen else colors.outlineVariant.copy(alpha = 0.5f)
                            )
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = level.label.uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    color = if (active) matrixGreen else colors.onSurface
                                )
                            }
                        }
                    }
                }
                Text(
                    text = selectedGate.hint,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }

            HorizontalDivider(color = colors.outlineVariant.copy(alpha = 0.35f))

            // Siri & Couple Mode — Coming in Update V2
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = colors.surfaceContainerHigh.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, devAmber.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Lock, null, Modifier.size(18.dp), tint = devAmber)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Siri & Couple Mode",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onSurface
                        )
                        Text(
                            text = "Under development — unlocking in Update V2",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(99.dp),
                        color = devAmber.copy(alpha = 0.18f),
                        border = BorderStroke(1.dp, devAmber.copy(alpha = 0.7f))
                    ) {
                        Text(
                            text = "UPDATE V2",
                            color = devAmber,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCompactToggle(
    title: String,
    subtitle: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = accent)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun MacroLaunchChip(
    label: String,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = accent.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.75f))
    ) {
        Box(
            modifier = Modifier.padding(vertical = 8.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = accent,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.ExtraBold
            )
        }
    }
}

@Composable
internal fun SearchSettingsField(query:String, change:(String)->Unit) {
    val c=MaterialTheme.colorScheme
    val focus=LocalFocusManager.current
    TextField(value=query,onValueChange=change,modifier=Modifier.fillMaxWidth().padding(horizontal=18.dp,vertical=6.dp),
        singleLine=true,shape=CircleShape,placeholder={Text("Search settings")},
        leadingIcon={Icon(Icons.Rounded.Search,"Search settings")},
        trailingIcon={if(query.isNotEmpty()) IconButton({change("")}) { Icon(Icons.Rounded.Close,"Clear search") }},
        keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
        keyboardActions=KeyboardActions(onSearch={focus.clearFocus()}),
        colors=TextFieldDefaults.colors(focusedContainerColor=c.surfaceContainerHigh,
            unfocusedContainerColor=c.surfaceContainerLow,focusedIndicatorColor=Color.Transparent,
            unfocusedIndicatorColor=Color.Transparent,focusedLeadingIconColor=c.primary))
}

@Composable
internal fun SettingsIndex(query:String, change:(String)->Unit, status:String, open:(PrefPage)->Unit) {
    val colors=MaterialTheme.colorScheme
    val qClean = searchWords(query)
    val showAudioCard = qClean.isEmpty() || listOf("voice", "mic", "noise", "siri", "domz", "shield", "gate", "sound", "holo", "hud", "sfx", "haptic", "gaming", "study", "xray", "wingman", "splash").any { it in qClean }
    if (showAudioCard) {
        MrDomzAudioControlCard()
    }
    val pages=remember(query){searchPages(query)}
    if (pages.isEmpty() && !showAudioCard) {
        Text("No matching settings", style = MaterialTheme.typography.titleMedium)
        TextButton(onClick = { change("") }) { Text("Clear search") }
        return
    }
    val focus = LocalFocusManager.current
    pages.groupBy { it.group }.forEach { (group, entries) ->
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(group, style = MaterialTheme.typography.labelLarge, color = colors.primary,
                modifier = Modifier.padding(start = 4.dp))
            Surface(shape = RoundedCornerShape(18.dp), color = colors.surfaceContainerLow) {
                Column {
                    entries.forEachIndexed { i, page ->
                        if (i > 0) HorizontalDivider(Modifier.padding(start = 52.dp),
                            color = colors.outlineVariant.copy(alpha = .45f))
                        Row(Modifier.fillMaxWidth().clickable {
                            focus.clearFocus()
                            open(page)
                        }.padding(horizontal = 14.dp, vertical = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(page.icon, null, Modifier.size(22.dp), tint = colors.primary)
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(page.title, style = MaterialTheme.typography.titleSmall)
                                Text(if (page == PrefPage.MCP) "Optional desktop connection · $status" else page.hint,
                                    style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                            }
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp), tint = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun JarvisQuickGuide(link:()->Unit,access:()->Unit,memory:()->Unit) {
    val colors=MaterialTheme.colorScheme
    listOf(
        "Talk while you work" to "Start a call and tap Float. Say “Stop” to interrupt scrolling, or “Good night MrDomz” to end the session and disconnect.",
        "Crazy Utility Macros" to "Say “Gaming mode”, “Study mode”, “Screen X-ray”, or “Smart reply” — or tap them from the floating MrDomz quick-bar.",
        "Read and reply" to "Say “Read messages from Sandeep on WhatsApp”, then “What should I reply?” Check the chat before saying “Send that reply”.",
        "Watch a reel" to "Open Reels and say “Auto scroll after each reel”. MrDomz waits for playback timing. If the app hides it, say “Next reel”.",
        "Call someone" to "Add Mom in Contacts. Say “Call Mom” and check the number before you confirm."
    ).forEach { (title,body) ->
        Text(title,style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold)
        Text(body,Modifier.padding(top=3.dp,bottom=16.dp),style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
    }
    TextButton(onClick=link) { Text("Read more about AntiGem  →") }
    TextButton(onClick=access) { Text("Permissions and privacy  →") }
    TextButton(onClick=memory) { Text("Review saved memories  →") }
}

@Composable
internal fun LinkGuide(running:Boolean, live:Boolean, status:String, error:String?, copied:Boolean,
                       toggle:()->Unit, copy:()->Unit) {
    val colors=MaterialTheme.colorScheme
    val ready=running && live
    val statusColor = if (ready) Color(0xFF16A34A) else Color(0xFFDC2626)
    val cardBg = if (ready) Color(0xFF16A34A).copy(alpha = 0.10f) else Color(0xFFDC2626).copy(alpha = 0.08f)
    val cardBorder = if (ready) Color(0xFF16A34A).copy(alpha = 0.45f) else Color(0xFFDC2626).copy(alpha = 0.42f)
    Surface(color=cardBg, border=BorderStroke(1.2.dp, cardBorder), shape=RoundedCornerShape(20.dp), modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(10.dp).background(statusColor, CircleShape))
                Text(if (ready) "Connected" else "Disconnected", style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold, color = statusColor)
            }
            if (!ready && status != "Off") {
                Text(status, style = MaterialTheme.typography.labelLarge, color = colors.onSurface)
            }
            Text(when {
                ready -> "AntiGem recently checked in. Try asking MrDomz to research a topic. Keep the listener running for follow-up tasks."
                !running -> "MCP is the link between MrDomz and AntiGem. You can skip this if you only want phone or Gemini features."
                else -> "Your phone is ready. AntiGem needs to start checking for tasks before it can help."
            },style=MaterialTheme.typography.bodyMedium)
            if(!error.isNullOrBlank() && !ready) Text("Connection issue — $error",style=MaterialTheme.typography.bodySmall)
        }
    }
    if(!ready) {
        val steps=listOf("Start the connection on this phone","Copy the private setup message","Paste it into your trusted AntiGem chat and send it. Keep the listener running.")
        val active=if(!running) 0 else if(!copied) 1 else 2
        steps.forEachIndexed { i,step ->
            Row(Modifier.padding(top=16.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(28.dp).background(if(i<=active) colors.primary else colors.surfaceVariant,CircleShape),
                    contentAlignment=Alignment.Center) {
                    if(i<active) Icon(Icons.Rounded.Check,"Done",Modifier.size(18.dp),tint=colors.onPrimary)
                    else Text("${i+1}",color=if(i==active) colors.onPrimary else colors.onSurfaceVariant,style=MaterialTheme.typography.labelLarge)
                }
                Text(step,Modifier.weight(1f).padding(top=3.dp),style=MaterialTheme.typography.bodyMedium,
                    fontWeight=if(i==active) FontWeight.SemiBold else FontWeight.Normal)
            }
        }
        Text("The message includes an access key for phone tools. Keep it private.",Modifier.padding(vertical=14.dp),
            color=colors.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
        Button(if(running) copy else toggle,Modifier.fillMaxWidth().heightIn(min=50.dp)) {
            Text(if(!running) "Start connection" else if(copied) "Copy again" else "Copy setup message")
        }
        if(copied && running) Text("Copied. Waiting for AntiGem to check in.",style=MaterialTheme.typography.bodySmall)
    }
    if(running) OutlinedButton(toggle,Modifier.fillMaxWidth().padding(top=8.dp)) { Text("Stop connection") }
}
