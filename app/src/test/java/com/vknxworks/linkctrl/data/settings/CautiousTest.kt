package com.vknxworks.linkctrl.data.settings

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CautiousTest {
    @Test fun nothingGoesOutOrComesInWhileTheSettingsCantBeRead() {
        val (inc, out) = capabilities(SettingsRepository.CAUTIOUS)
        val private = Regex("clipboard|notification|sms|contacts|telephony|connectivity")
        assertEquals(emptyList<String>(), (inc + out).filter { private in it })
        assertFalse("kdeconnect.share.request" in inc || "kdeconnect.findmyphone.request" in inc || "kdeconnect.mousepad.request" in inc)
        assertFalse(SettingsRepository.CAUTIOUS.own)
    }

    @Test fun ownIsNeverSavedAndDamagedTextIsNotTheDefaults() {
        assertFalse("own" in Regex("\"(\\w+)\"").findAll(SettingsRepository.encode(SettingsRepository.CAUTIOUS)).map { it.groupValues[1] })
        assertTrue(SettingsRepository.read(SettingsRepository.encode(SettingsRepository.CAUTIOUS))!!.own)
        assertNull(SettingsRepository.read("{\"name\":\"Test"))
        assertEquals("Test", SettingsRepository.read("{\"name\":\"Test\",\"later\":1}")!!.name)
    }
}
