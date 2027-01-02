package ai.skydive.agent

import ai.skydive.agent.core.AgentPrefs
import ai.skydive.agent.core.MicNoiseGateLevel
import ai.skydive.agent.core.MrDomzUtilityMacros
import ai.skydive.agent.ui.arc.ArcConfig
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ArcPrefsTest {
    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(AgentPrefs.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun defaultsAndPersistence() {
        val defaults = ArcConfig.read(context)
        assertTrue(defaults.enabled && defaults.deckGesture && defaults.particles)
        assertFalse(defaults.reducedMotion)
        AgentPrefs.setArcReducedMotion(context, true)
        AgentPrefs.setArcDeckGestureEnabled(context, false)
        AgentPrefs.setArcHudOpacity(context, 5f)
        val saved = ArcConfig.read(context)
        assertTrue(saved.reducedMotion)
        assertFalse(saved.deckGesture)
        assertEquals(1f, saved.opacity, 0f)
    }

    @Test
    fun macrosRestoreTheMicShield() {
        AgentPrefs.setMicNoiseGateLevel(context, MicNoiseGateLevel.LOW)
        MrDomzUtilityMacros.activateGamingMode(context, announce = false)
        MrDomzUtilityMacros.activateStudyMode(context, announce = false)
        MrDomzUtilityMacros.stopMacroMode(context)
        assertEquals(MicNoiseGateLevel.LOW, AgentPrefs.getMicNoiseGateLevel(context))
    }
}
