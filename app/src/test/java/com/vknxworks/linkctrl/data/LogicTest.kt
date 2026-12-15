package com.vknxworks.linkctrl.data

import com.vknxworks.linkctrl.data.settings.AppSettings
import com.vknxworks.linkctrl.data.settings.BackupFormatException
import com.vknxworks.linkctrl.data.settings.LockTimeout
import com.vknxworks.linkctrl.data.settings.SettingsBackups
import com.vknxworks.linkctrl.data.settings.capabilities
import com.vknxworks.linkctrl.net.Packet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class LogicTest {
    @Test
    fun pluginOfPacketTypes() {
        assertEquals("notifications", Plugins.pluginOf("kdeconnect.notification.request"))
        assertEquals("input", Plugins.pluginOf("kdeconnect.mousepad.request"))
        assertEquals("input", Plugins.pluginOf("kdeconnect.presenter"))
        assertEquals("connectivity", Plugins.pluginOf("kdeconnect.connectivity_report.request"))
        assertEquals("volume", Plugins.pluginOf("kdeconnect.systemvolume"))
        assertEquals("", Plugins.pluginOf("kdeconnect.pair"))
    }

    @Test
    fun textOrLink() {
        assertEquals("url" to "https://example.org/a", Plugins.shareBody("  https://example.org/a "))
        assertEquals("text" to "see https://example.org", Plugins.shareBody("see https://example.org"))
        assertNull(Plugins.shareBody("   "))
        assertTrue(Plugins.openableUrl("geo:0,0"))
        assertFalse(Plugins.openableUrl("file:///etc/passwd"))
        assertFalse(Plugins.openableUrl("javascript:alert(1)"))
        assertEquals("https://example.org/x", Plugins.firstLink("Look: https://example.org/x."))
    }

    @Test
    fun mediaFromTheComputer() {
        var m = RemoteMedia()
        val (a, req) = m.apply(Packet.of("kdeconnect.mpris", "playerList" to listOf("VLC", "Spotify")), null, 0)
        m = a
        assertEquals("VLC", m.current)
        assertEquals(2, req.size)
        val (b, req2) = m.apply(Packet.of("kdeconnect.mpris", "player" to "VLC", "title" to "Song", "isPlaying" to true, "pos" to 1000, "length" to 5000, "albumArtUrl" to "file:///a.png", "canGoNext" to true), null, 100)
        m = b
        assertEquals(1, req2.size)
        assertEquals("file:///a.png", req2[0].str("albumArtUrl"))
        assertEquals("Song", m.player!!.title)
        assertEquals(3000, m.player!!.positionNow(2100))
        assertEquals(5000, m.player!!.positionNow(99999))
        assertTrue(m.player!!.canNext)
        m = m.apply(Packet.of("kdeconnect.mpris", "player" to "VLC", "albumArtUrl" to "file:///a.png", "transferringAlbumArt" to true), byteArrayOf(9), 0).first
        assertEquals(1, m.player!!.art!!.size)
        // A player that went away.
        m = m.apply(Packet.of("kdeconnect.mpris", "playerList" to listOf("Spotify")), null, 0).first
        assertEquals("Spotify", m.current)
        assertNull(m.state["VLC"])
    }

    @Test
    fun sinksFromTheComputer() {
        val list = Sink.apply(emptyList(), Packet.of("kdeconnect.systemvolume", "sinkList" to listOf(
            mapOf("name" to "a", "description" to "Speakers", "volume" to 30000, "maxVolume" to 65536, "muted" to false, "enabled" to true),
            mapOf("name" to "b", "description" to "Headphones", "volume" to 10, "enabled" to false),
        )))
        assertEquals(2, list.size)
        val after = Sink.apply(list, Packet.of("kdeconnect.systemvolume", "name" to "b", "volume" to 500, "muted" to true, "enabled" to true))
        assertEquals(500, after[1].volume)
        assertTrue(after[1].muted)
        assertTrue(after[1].enabled)
        assertFalse(after[0].enabled)
        assertEquals(after, Sink.apply(after, Packet.of("kdeconnect.systemvolume", "name" to "zz", "volume" to 1)))
    }

    @Test
    fun commandLists() {
        val p = Packet.of("kdeconnect.runcommand", "commandList" to """{"k2":{"name":"zeta","command":"z"},"k1":{"name":"Alpha","command":"a"}}""")
        val l = Commands.parse(p)!!
        assertEquals(listOf("Alpha", "zeta"), l.map { it.name })
        assertEquals("k1", l[0].key)
        assertNull(Commands.parse(Packet.of("kdeconnect.runcommand", "canAddCommand" to true)))
    }

    @Test
    fun typingDiff() {
        assertEquals(0 to listOf("a", "b"), Typing.diff("", "ab"))
        assertEquals(1 to listOf("x"), Typing.diff("abc", "abx"))
        assertEquals(2 to emptyList<String>(), Typing.diff("abc", "a"))
        assertEquals(0 to listOf("🙂"), Typing.diff("a", "a🙂"))
    }

    @Test
    fun calls() {
        val t = CallTracker()
        assertEquals(listOf(Triple("ringing", "+15550100", false)), t.onState(1, "+15550100"))
        assertEquals(listOf(Triple("ringing", "+15550100", true), Triple("talking", "+15550100", false)), t.onState(2, null))
        assertEquals(listOf(Triple("talking", "+15550100", true)), t.onState(0, null))
        // Rang, never answered: missed.
        t.onState(1, "+15550101")
        assertEquals(listOf(Triple("ringing", "+15550101", true), Triple("missedCall", "+15550101", false)), t.onState(0, null))
        // Outgoing calls aren't reported.
        assertTrue(t.onState(2, null).isEmpty())
        assertTrue(t.onState(0, null).isEmpty())
    }

    @Test
    fun vcardFields() {
        val v = "BEGIN:VCARD\nVERSION:3.0\nFN:Alex Example\nTEL;TYPE=cell:+1 555 0100\nREV:2024-01-02T03:04:05Z\nEND:VCARD"
        assertEquals("Alex Example", Vcard.field(v, "FN"))
        assertEquals(listOf("+1 555 0100"), Vcard.fields(v, "TEL"))
        assertEquals(1704164645000L, Vcard.revMs("2024-01-02T03:04:05Z"))
        assertEquals(1704164645000L, Vcard.revMs("20240102T030405Z"))
        assertEquals(42L, Vcard.revMs("42"))
        assertTrue(Vcard.sameNumber("+1 555 0100", "5550100"))
        assertFalse(Vcard.sameNumber("+1 555 0100", "5550101"))
        val d = Vcard.forDevice(v, "7", 99, "dev")
        assertTrue(d.endsWith("X-KDECONNECT-ID-DEV-dev:7\nREV:99\nEND:VCARD"))
        assertFalse(d.contains("REV:2024"))
    }

    @Test
    fun smsJson() {
        val m = Sms(3, 1, "Hi there", incoming = true, timeMs = 1700000000000, read = true, addresses = listOf("+15550100"))
        val j = m.json()
        assertEquals("1", j["type"].toString())
        assertEquals("1700000000000", j["date"].toString())
        assertEquals("1", j["event"].toString())
        val group = m.copy(addresses = listOf("a", "b")).json()
        assertEquals("3", group["event"].toString())
        val req = Packet.parse("""{"id":1,"type":"kdeconnect.sms.request","body":{"messageBody":"x","addresses":[{"address":"+1"},{"address":"+2"}]}}""")!!
        assertEquals(listOf("+1", "+2"), Sms.recipients(req))
        assertEquals(listOf("+3"), Sms.recipients(Packet.of("kdeconnect.sms.request", "phoneNumber" to "+3")))
    }

    @Test
    fun capabilitiesFollowSettings() {
        val (inc, out) = capabilities(AppSettings())
        assertTrue("kdeconnect.share.request" in inc)
        assertTrue("kdeconnect.mousepad.request" in out)
        assertTrue("kdeconnect.sms.request_conversations" in inc)
        assertFalse(inc.any { it.startsWith("kdeconnect.sftp") })
        val (inc2, out2) = capabilities(AppSettings(shareReceive = false, remoteInput = false, sms = false))
        assertFalse("kdeconnect.share.request" in inc2)
        assertFalse("kdeconnect.mousepad.request" in out2)
        assertFalse("kdeconnect.sms.messages" in out2)
        assertEquals(inc2.sorted(), inc2)
    }

    /** The Linux port's backup test, plus a file written by LinkCtrl for Linux. */
    @Test
    fun backupRoundtripWithoutLosingPrivacy() {
        val p = AppSettings(name = "Test phone", lockTimeout = LockTimeout.MINUTE_1, clipboardSend = false, touchpadSpeed = 1.5, customDevices = listOf("10.0.0.2"))
        val text = SettingsBackups.write(p, wallpaperColour = false, reduceTransparency = true, appVersion = "0.1.0", createdAt = "2026-01-01T00:00:00Z")
        assertFalse(text.contains("notif_apps"))
        assertFalse(text.contains("download"))
        val cur = AppSettings(lockTimeout = LockTimeout.HOUR_1, hideScreenshots = true)
        val after = SettingsBackups.read(text, cur)
        assertEquals("Test phone", after.settings.name)
        assertFalse(after.settings.clipboardSend)
        assertEquals(1.5, after.settings.touchpadSpeed, 0.0)
        assertEquals(LockTimeout.MINUTE_1, after.settings.lockTimeout)
        assertTrue(after.settings.hideScreenshots)
        assertEquals(false, after.wallpaperColour)
        assertEquals(true, after.reduceTransparency)
        // Later, never: a file can't loosen the lock.
        assertEquals(LockTimeout.IMMEDIATELY, SettingsBackups.read(text, AppSettings(lockTimeout = LockTimeout.IMMEDIATELY)).settings.lockTimeout)
        try {
            SettingsBackups.read("{}", cur)
            fail()
        } catch (e: BackupFormatException) {
            assertFalse(e.newer)
        }
        try {
            SettingsBackups.read("""{"format":"linkctrl-settings","version":9,"settings":{}}""", cur)
            fail()
        } catch (e: BackupFormatException) {
            assertTrue(e.newer)
        }
    }

    @Test
    fun linuxSettingsFileRestores() {
        val linux = """
            {"format":"linkctrl-settings","version":1,"appVersion":"1.0.2","createdAt":"2026-12-01T10:00:00+01:00",
             "settings":{"theme":"dark","system_accent":true,"reduce_transparency":false,"name":"Fairphone 6","device_type":"phone",
               "custom_devices":["10.1.2.3","not an ip"],"mdns":false,"battery":true,"clipboard_send":true,"clipboard_receive":false,
               "notif_send":true,"notif_apps":{"Chatty":true},"notif_body":false,"notif_receive":true,"share_receive":true,
               "download_dir":"/home/user/Downloads/LinkCtrl","open_urls":true,"find_my_phone":true,"mpris_control":true,"mpris_expose":true,
               "run_commands":true,"commands":[{"key":"k","name":"Lock","command":"loginctl lock-session"}],"sms":true,"telephony":true,
               "contacts":true,"connectivity":true,"volume_expose":true,"remote_input":true,"sftp":false,"background":true,
               "open_with":false,"touchpad_speed":9.0,"touchpad_scroll_reverse":true}}
        """.trimIndent()
        val r = SettingsBackups.read(linux, AppSettings())
        assertEquals("Fairphone 6", r.settings.name)
        assertEquals(listOf("10.1.2.3"), r.settings.customDevices)
        assertFalse(r.settings.mdns)
        assertFalse(r.settings.clipboardReceive)
        assertFalse(r.settings.notifBody)
        assertTrue(r.settings.openUrls)
        assertTrue(r.settings.background)
        assertEquals(4.0, r.settings.touchpadSpeed, 0.0)
        assertTrue(r.settings.notifApps.isEmpty())
        assertEquals("", r.settings.downloadTree)
        assertEquals(LockTimeout.IMMEDIATELY, r.settings.lockTimeout)
    }
}
