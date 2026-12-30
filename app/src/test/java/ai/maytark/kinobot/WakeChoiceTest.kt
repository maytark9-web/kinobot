package ai.maytark.kinobot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeChoiceTest {

    @Test
    fun freshInstallFallsBackToThePhoneRecogniser() {
        assertEquals(WakeChoice.DEVICE, WakeChoice.pick(WakeChoice.PORCUPINE, false, false, true))
    }

    @Test
    fun storedChoiceWinsWhenItCanRun() {
        assertEquals(WakeChoice.VOSK, WakeChoice.pick(WakeChoice.VOSK, true, true, true))
        assertEquals(WakeChoice.PORCUPINE, WakeChoice.pick(WakeChoice.PORCUPINE, true, true, true))
    }

    @Test
    fun unusableStoredChoiceFallsThrough() {
        assertEquals(WakeChoice.PORCUPINE, WakeChoice.pick(WakeChoice.VOSK, true, false, true))
        assertEquals(WakeChoice.DEVICE, WakeChoice.pick(WakeChoice.VOSK, false, false, true))
    }

    @Test
    fun nothingAvailableIsReportedInsteadOfPretending() {
        assertNull(WakeChoice.pick(WakeChoice.PORCUPINE, false, false, false))
        assertEquals("مفيش", WakeChoice.label(null))
    }

    @Test
    fun labelsNameTheEngineThatRuns() {
        assertEquals("Porcupine", WakeChoice.label(WakeChoice.PORCUPINE))
        assertEquals("Vosk", WakeChoice.label(WakeChoice.VOSK))
        assertEquals("محرك التليفون", WakeChoice.label(WakeChoice.DEVICE))
    }

    @Test
    fun holdAndContinuousWindowAreTheRequestedTimes() {
        assertEquals(3000L, MicButton.HOLD_MS)
        assertEquals(180000L, WakeService.FOLLOW_UP_MS)
    }

    @Test
    fun threeMinuteFollowUpIsThreeMinutes() {
        assertEquals(180000L, WakeService.FOLLOW_UP_MS)
    }
}
