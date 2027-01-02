package ai.skydive.agent.ui.arc

import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.service.McpState
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun ArcSettingsSection() {
    val context = LocalContext.current
    val config = rememberArcConfig(context)
    var opacity by remember(config.opacity) { mutableFloatStateOf(config.opacity) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Project A.R.C", style = MaterialTheme.typography.labelLarge, color = ArcCyan)
        ArcToggle(context, "A.R.C enabled", config.enabled, AgentPrefs::setArcEnabled)
        ArcToggle(context, "Dynamic Core", config.dynamicCore, AgentPrefs::setArcDynamicCoreEnabled)
        ArcToggle(context, "Audio Reactive", config.audioReactive, AgentPrefs::setArcAudioReactiveEnabled)
        ArcToggle(context, "Particle Effects", config.particles, AgentPrefs::setArcParticlesEnabled)
        ArcToggle(context, "Reduced Motion", config.reducedMotion, AgentPrefs::setArcReducedMotion)
        ArcToggle(context, "Double-tap Command Deck", config.deckGesture, AgentPrefs::setArcDeckGestureEnabled)
        Text(
            "HUD Opacity · ${(opacity * 100).roundToInt()}%",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Slider(
            value = opacity,
            onValueChange = { opacity = it },
            onValueChangeFinished = {
                AgentPrefs.setArcHudOpacity(context, opacity)
                McpState.notifyPrefsUpdated()
            },
            valueRange = 0.3f..1f
        )
    }
}

@Composable
private fun ArcToggle(context: Context, title: String, checked: Boolean, save: (Context, Boolean) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            title,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = {
                save(context, it)
                McpState.notifyPrefsUpdated()
            }
        )
    }
}
