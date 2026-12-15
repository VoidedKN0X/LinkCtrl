package com.vknxworks.linkctrl.link.plugins

import android.content.ComponentName
import android.database.ContentObserver
import android.graphics.Bitmap
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.provider.Settings
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.data.Sink
import com.vknxworks.linkctrl.link.LinkHub
import com.vknxworks.linkctrl.net.Packet
import java.io.ByteArrayOutputStream
import java.security.MessageDigest

/**
 * This phone's music and video players for paired computers to control (Android's media sessions, which it
 * shows to apps with notification access), with live updates and album art. The other device's players are
 * on the Remote tab (LinkHub keeps them).
 */
class MediaPlugin(private val hub: LinkHub) {
    private val msm = hub.context.getSystemService(MediaSessionManager::class.java)
    private val listenerName = ComponentName(hub.context, LinkNotificationListener::class.java)
    /** Player name shown to the other side → its controller. */
    private var players: List<Pair<String, MediaController>> = emptyList()
    private val callbacks = HashMap<MediaController, MediaController.Callback>()
    private var watching = false
    private val sessionsChanged = MediaSessionManager.OnActiveSessionsChangedListener { scan(it.orEmpty()) }

    fun start() {
        if (watching || hub.engine == null || !hub.settings.mprisExpose || !hub.notifications.accessGranted()) {
            if (watching && !hub.settings.mprisExpose) stop()
            return
        }
        runCatching {
            msm.addOnActiveSessionsChangedListener(sessionsChanged, listenerName, hub.main)
            watching = true
            scan(msm.getActiveSessions(listenerName))
        }
    }

    fun stop() {
        if (watching) runCatching { msm.removeOnActiveSessionsChangedListener(sessionsChanged) }
        watching = false
        callbacks.forEach { (c, cb) -> c.unregisterCallback(cb) }
        callbacks.clear()
        players = emptyList()
    }

    private fun label(pkg: String) = runCatching {
        hub.context.packageManager.getApplicationLabel(hub.context.packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrNull() ?: hub.notifications.label(pkg)

    private fun scan(list: List<MediaController>) {
        val named = mutableListOf<Pair<String, MediaController>>()
        for (c in list) {
            if (c.packageName == hub.context.packageName) continue
            var name = label(c.packageName)
            var n = 2
            while (named.any { it.first == name }) name = "${label(c.packageName)} ${n++}"
            named += name to c
        }
        callbacks.forEach { (c, cb) -> c.unregisterCallback(cb) }
        callbacks.clear()
        for ((name, c) in named) {
            val cb = object : MediaController.Callback() {
                override fun onPlaybackStateChanged(state: PlaybackState?) = changed(name, c)
                override fun onMetadataChanged(metadata: MediaMetadata?) = changed(name, c)
                override fun onAudioInfoChanged(info: MediaController.PlaybackInfo) = changed(name, c)
            }
            c.registerCallback(cb, hub.main)
            callbacks[c] = cb
        }
        val changed = named.map { it.first } != players.map { it.first }
        players = named
        if (changed) sendPlayerList(null)
    }

    private fun changed(name: String, c: MediaController) {
        if (!hub.settings.mprisExpose) return
        hub.main.removeCallbacksAndMessages(name)
        hub.main.postAtTime({ hub.sendAll(nowPlaying(name, c)) }, name, android.os.SystemClock.uptimeMillis() + 150)
    }

    /** Tells paired devices which players this phone has (to one device, or all). */
    fun sendPlayerList(to: String?) {
        if (!hub.settings.mprisExpose || !watching) return
        val p = Packet.of("kdeconnect.mpris", "playerList" to players.map { it.first }, "supportAlbumArtPayload" to true)
        if (to == null) hub.sendAll(p) else if (hub.device(to)?.can("kdeconnect.mpris") == true) hub.send(to, p)
    }

    private fun art(c: MediaController): Bitmap? = c.metadata?.let { m ->
        m.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: m.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
    }

    /** The album art's key: a file URL (KDE Connect fetches those as a payload from the phone). */
    private fun artUrl(c: MediaController): String {
        val m = c.metadata
        val what = listOf(MediaMetadata.METADATA_KEY_TITLE, MediaMetadata.METADATA_KEY_ARTIST, MediaMetadata.METADATA_KEY_ALBUM).joinToString("|") { m?.getString(it) ?: "" }
        val h = MessageDigest.getInstance("SHA-1").digest("${c.packageName}|$what".toByteArray()).joinToString("") { "%02x".format(it) }
        return "file:///linkctrl/albumart/${h.take(16)}.png"
    }

    private fun nowPlaying(name: String, c: MediaController): Packet {
        val m = c.metadata
        val st = c.playbackState
        val actions = st?.actions ?: 0L
        val info = c.playbackInfo
        val volume = if (info.maxVolume > 0) info.currentVolume * 100L / info.maxVolume else 100L
        val art = art(c)
        val pos = st?.let { s -> if (s.state == PlaybackState.STATE_PLAYING && s.lastPositionUpdateTime > 0) s.position + ((android.os.SystemClock.elapsedRealtime() - s.lastPositionUpdateTime) * s.playbackSpeed).toLong() else s.position } ?: 0L
        return Packet.of(
            "kdeconnect.mpris",
            "player" to name,
            "title" to (m?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: m?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""),
            "artist" to (m?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: m?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""),
            "album" to (m?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""),
            "length" to (m?.getLong(MediaMetadata.METADATA_KEY_DURATION)?.coerceAtLeast(0) ?: 0L),
            "pos" to pos.coerceAtLeast(0),
            "isPlaying" to (st?.state == PlaybackState.STATE_PLAYING),
            "canPause" to (actions and (PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE) != 0L),
            "canPlay" to (actions and (PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE) != 0L),
            "canGoNext" to (actions and PlaybackState.ACTION_SKIP_TO_NEXT != 0L),
            "canGoPrevious" to (actions and PlaybackState.ACTION_SKIP_TO_PREVIOUS != 0L),
            "canSeek" to (actions and PlaybackState.ACTION_SEEK_TO != 0L),
            "volume" to volume,
            *listOfNotNull(art?.let { "albumArtUrl" to artUrl(c) }).toTypedArray(),
        )
    }

    /** A paired device controls this phone's players. */
    fun request(id: String, p: Packet) {
        if (!watching) start()
        val name = p.string("player")
        val c = players.firstOrNull { it.first == name }?.second
        if (p.bool("requestPlayerList") || c == null) sendPlayerList(id)
        c ?: return
        p.str("albumArtUrl")?.let { url ->
            val b = art(c) ?: return
            if (artUrl(c) != url) return
            val png = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.PNG, 90, it) }.toByteArray()
            if (png.size < 8 * 1024 * 1024) hub.engine?.sendWithBytes(id, Packet.of("kdeconnect.mpris", "player" to name, "albumArtUrl" to url, "transferringAlbumArt" to true), png)
            return
        }
        val t = c.transportControls
        when (p.str("action")) {
            "Play" -> t.play()
            "Pause" -> t.pause()
            "PlayPause" -> if (c.playbackState?.state == PlaybackState.STATE_PLAYING) t.pause() else t.play()
            "Stop" -> t.stop()
            "Next" -> t.skipToNext()
            "Previous" -> t.skipToPrevious()
        }
        p.int("setVolume")?.let { v ->
            val info = c.playbackInfo
            c.setVolumeTo((v.coerceIn(0, 100) * info.maxVolume / 100).toInt(), 0)
        }
        p.int("Seek")?.let { us -> c.playbackState?.let { s -> t.seekTo((s.position + us / 1000).coerceAtLeast(0)) } }
        p.int("SetPosition")?.let { ms -> t.seekTo(ms.coerceAtLeast(0)) }
        if (p.bool("requestNowPlaying") || p.bool("requestVolume") || p.has("action")) hub.send(id, nowPlaying(name, c))
    }
}

/**
 * System volume for paired computers: this phone's media volume as one output, followed as it changes
 * (Android tells apps through its settings; nothing polls). The computer's outputs are on the Volume screen.
 */
class VolumePlugin(private val hub: LinkHub) {
    private val am = hub.context.getSystemService(AudioManager::class.java)
    private var last: Sink? = null
    private var observer: ContentObserver? = null

    private fun sink(): Sink = Sink(
        name = "linkctrl-media",
        description = hub.context.getString(R.string.volume_phone_media),
        volume = am.getStreamVolume(AudioManager.STREAM_MUSIC).toLong(),
        max = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toLong(),
        muted = am.isStreamMute(AudioManager.STREAM_MUSIC),
        enabled = true,
    )

    private fun listPacket(s: Sink) = Packet.of("kdeconnect.systemvolume", "sinkList" to listOf(s.json()))

    fun start() {}

    fun stop() {
        observer?.let { hub.context.contentResolver.unregisterContentObserver(it) }
        observer = null
    }

    /** Follows the phone's volume while a paired device watches it. */
    private fun watch() {
        if (observer != null) return
        val o = object : ContentObserver(hub.main) {
            override fun onChange(selfChange: Boolean) {
                if (!hub.settings.volumeExpose) return
                val now = sink()
                if (now != last) {
                    last = now
                    hub.sendAll(listPacket(now))
                }
            }
        }
        observer = o
        hub.context.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, o)
    }

    /** A paired device connected: tell it this phone's output, as KDE Connect's provider does. */
    fun connected(id: String) {
        if (!hub.settings.volumeExpose || hub.device(id)?.can("kdeconnect.systemvolume") != true) return
        last = sink()
        hub.send(id, listPacket(last!!))
        watch()
    }

    /** A paired device asks for or changes this phone's volume. */
    fun request(id: String, p: Packet) {
        if (p.bool("requestSinks")) {
            last = sink()
            hub.send(id, listPacket(last!!))
            watch()
            return
        }
        if (p.str("name") != "linkctrl-media") return
        runCatching {
            p.int("volume")?.let { am.setStreamVolume(AudioManager.STREAM_MUSIC, it.toInt().coerceIn(0, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)), 0) }
            if (p.has("muted")) am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (p.bool("muted")) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE, 0)
        }
        val now = sink()
        last = now
        hub.sendAll(listPacket(now))
    }
}
