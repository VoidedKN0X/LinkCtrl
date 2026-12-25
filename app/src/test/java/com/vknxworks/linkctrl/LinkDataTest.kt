package com.vknxworks.linkctrl

import com.vknxworks.linkctrl.data.LinkData
import com.vknxworks.linkctrl.data.crypto.DataKeyStore
import com.vknxworks.linkctrl.data.crypto.KeyWrapper
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/** The identity and the paired devices when the phone's secure storage doesn't give the key. */
class LinkDataTest {
    private class Hardware : KeyWrapper {
        var made = 0
        val dead = HashSet<Int>()
        var busy = false
        override fun wrap(plain: ByteArray): ByteArray = if (busy) error("busy") else byteArrayOf((++made).toByte()) + plain
        override fun unwrap(wrapped: ByteArray): ByteArray = if (busy || wrapped[0].toInt() in dead) error("no") else wrapped.drop(1).toByteArray()
        override fun isBusy(error: Throwable) = busy
        fun allDead() { dead += 1..made }
    }

    private lateinit var dir: File
    private val hw = Hardware()

    @Before fun setUp() { dir = Files.createTempDirectory("link").toFile() }
    @After fun tearDown() { dir.deleteRecursively() }

    /** As at every start of the app. */
    private fun start() = LinkData(dir, DataKeyStore(dir, hw))
    private fun files() = dir.listFiles()!!.filter { it.isFile }.associate { it.name to it.readBytes().toList() }

    private fun paired(name: String): String {
        val d = start()
        val id = d.open()!!.first.deviceId
        d.devices.update(name) { it.copy(name = name, cert = "AAAA") }
        return id
    }

    @Test fun aLostOrBusyKeyChangesNothing() {
        val id = paired("laptop")
        val before = files()
        for (busy in listOf(true, false)) {
            hw.busy = busy
            if (!busy) hw.allDead()
            repeat(3) { assertNull(start().open()) }
            assertEquals(before, files())
        }
        hw.dead.clear()
        val back = start()
        assertEquals(id, back.open()!!.first.deviceId)
        assertEquals(listOf("laptop"), back.devices.list.value.map { it.name })
    }

    @Test fun startingAgainTwiceKeepsBothAndTheLastComesBack() {
        paired("one")
        hw.allDead()
        assertTrue(start().run { assertNull(open()); startAgain() })
        val second = paired("two")
        hw.allDead()
        val d = start()
        assertNull(d.open())
        assertTrue(d.startAgain())
        val third = d.open()!!
        assertTrue(third.second)
        assertNotEquals(second, third.first.deviceId)
        assertEquals("both are kept", 2, dir.list()!!.count { it.startsWith("devices.json.unreadable-") })
        assertEquals("the same after a restart", third.first.deviceId, start().open()!!.first.deviceId)
        hw.dead.clear()
        val back = start()
        assertEquals(second, back.open()!!.first.deviceId)
        assertEquals(listOf("two"), back.devices.list.value.map { it.name })
        assertEquals("the first stays aside", 1, dir.list()!!.count { it.startsWith("devices.json.unreadable-") })
        assertEquals(second, start().open()!!.first.deviceId)
    }

    @Test fun devicesPairedSinceAreNotReplaced() {
        paired("old")
        hw.allDead()
        start().run { open(); startAgain() }
        val new = paired("new")
        hw.dead.clear()
        val d = start()
        assertEquals(new, d.open()!!.first.deviceId)
        assertEquals(listOf("new"), d.devices.list.value.map { it.name })
        assertEquals(1, dir.list()!!.count { it.startsWith("identity.json.unreadable-") })
    }

    @Test fun whatAnEarlierVersionMovedAsideComesBack() {
        val id = paired("laptop")
        for (f in listOf("identity.json", "devices.json")) assertTrue(File(dir, f).renameTo(File(dir, "$f.unreadable")))
        hw.busy = true
        assertNull("still not opened: said, not started anew", start().open())
        hw.busy = false
        val d = start()
        assertEquals(id, d.open()!!.first.deviceId)
        assertEquals(1, d.devices.list.value.size)
    }

    @Test fun aChangeThatCantBeSavedIsSaid() {
        val d = start()
        assertTrue(d.open()!!.second)
        var said = 0
        d.devices.onNotSaved = { said++ }
        val before = files()
        assertTrue(File(dir, "devices.json.tmp").mkdir())
        d.devices.update("x") { it }
        assertEquals(1, said)
        assertEquals(before, files().filterKeys { it != "devices.json.tmp" })
    }

    @Test fun forgettingEverythingAlsoRemovesWhatWasKeptAside() {
        paired("one")
        hw.allDead()
        start().run { open(); startAgain() }
        paired("two")
        hw.allDead()
        val d = start()
        assertNull(d.open())
        d.forget()
        assertFalse(dir.list()!!.any { it.startsWith("identity") || it.startsWith("devices") })
        assertNotNull(d.open())
        assertTrue(start().open()!!.second)
    }

    @Test fun nothingIsWrittenUnencrypted() {
        paired("laptop")
        for (f in listOf("identity.json", "devices.json")) assertEquals("LINKCTRL-REST1", String(File(dir, f).readBytes().copyOf(14)))
    }
}
