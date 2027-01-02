package ai.skydive.agent

import ai.skydive.agent.ui.arc.ArcSignals
import ai.skydive.agent.ui.arc.ArcState
import ai.skydive.agent.ui.arc.arcAudioLevel
import ai.skydive.agent.ui.arc.isAudioMeasured
import ai.skydive.agent.ui.arc.resolveArcState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArcStateEngineTest {
    @Test
    fun eachSignalMapsToItsState() {
        assertEquals(ArcState.IDLE, resolveArcState(ArcSignals()))
        assertEquals(ArcState.LISTENING, resolveArcState(ArcSignals(listening = true)))
        assertEquals(ArcState.PROCESSING, resolveArcState(ArcSignals(thinking = true)))
        assertEquals(ArcState.SPEAKING, resolveArcState(ArcSignals(speaking = true)))
        assertEquals(ArcState.EXECUTING, resolveArcState(ArcSignals(executing = true)))
        assertEquals(ArcState.ALERT, resolveArcState(ArcSignals(alert = true)))
    }

    @Test
    fun interruptionsFollowPriorityAndClearCleanly() {
        val busy = ArcSignals(listening = true, speaking = true, executing = true)
        assertEquals(ArcState.SPEAKING, resolveArcState(busy))
        assertEquals(ArcState.ALERT, resolveArcState(busy.copy(alert = true)))
        assertEquals(ArcState.EXECUTING, resolveArcState(busy.copy(speaking = false)))
        assertEquals(ArcState.IDLE, resolveArcState(ArcSignals()))
    }

    @Test
    fun audioStopsWhenTheSessionEnds() {
        assertEquals(0f, arcAudioLevel(ArcState.IDLE, 0.9f, 0.9f, true), 0f)
        assertEquals(0.4f, arcAudioLevel(ArcState.LISTENING, 0.4f, 0.9f, true), 0f)
        assertEquals(0.9f, arcAudioLevel(ArcState.SPEAKING, 0.4f, 0.9f, true), 0f)
        assertEquals(0f, arcAudioLevel(ArcState.LISTENING, 0.4f, 0.9f, false), 0f)
    }

    @Test
    fun speakingWithoutAmplitudeIsNotReportedAsMeasured() {
        assertFalse(isAudioMeasured(ArcState.SPEAKING, 0f, true))
        assertTrue(isAudioMeasured(ArcState.SPEAKING, 0.5f, true))
    }
}
