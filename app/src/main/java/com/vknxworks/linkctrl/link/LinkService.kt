package com.vknxworks.linkctrl.link

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.IBinder
import com.vknxworks.linkctrl.R
import com.vknxworks.linkctrl.container
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Keeps LinkCtrl connected while it's closed: with "Run in the background" on, and for as long as files are
 * being sent or received. A foreground service of the connected-device type with a quiet notification; it does
 * nothing on a timer: the engine only wakes for what arrives on its sockets and for network changes.
 */
class LinkService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        running = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = container
        try {
            startForeground(ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        } catch (e: Exception) {
            // Android refused (started from the background without an exemption): nothing to keep running.
            stopSelf()
            return START_NOT_STICKY
        }
        c.hub.setServiceRunning(true)
        if (!keep(this)) stopSelf()
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        container.hub.setServiceRunning(false)
        super.onDestroy()
    }

    private fun notification(): Notification {
        val hub = container.hub
        val b = hub.notifier.builder(Notifier.CH_BACKGROUND)
            .setContentTitle(getString(R.string.bg_title))
            .setContentText(getString(R.string.bg_text))
            .setContentIntent(hub.notifier.openApp())
            .setOngoing(true)
            .setShowWhen(false)
        if (hub.settings.clipboardSend) {
            b.addAction(Notification.Action.Builder(null, getString(R.string.send_clipboard), ClipboardActivity.pending(this)).build())
        }
        b.addAction(Notification.Action.Builder(null, getString(R.string.stop_linkctrl), hub.notifier.action(ActionReceiver.STOP)).build())
        return b.build()
    }

    companion object {
        private const val ID = 7
        @Volatile var running = false
            private set

        /** Whether the service is still needed. */
        fun keep(context: Context): Boolean {
            val hub = context.container.hub
            return hub.settings.background || hub.engine?.transfersRunning() == true
        }

        /** "Run in the background" turned on or off. */
        fun update(context: Context, on: Boolean) {
            if (on) start(context) else if (running && !keep(context)) context.stopService(Intent(context, LinkService::class.java))
        }

        /** Files started going out or coming in: stay alive until they're done (started while LinkCtrl is open). */
        fun transferStarted(context: Context) {
            if (!running) start(context)
        }

        /** A transfer ended: the service goes when nothing needs it. */
        fun transferEnded(context: Context) {
            if (running && !keep(context)) context.stopService(Intent(context, LinkService::class.java))
        }

        fun start(context: Context) {
            runCatching { context.startForegroundService(Intent(context, LinkService::class.java)) }
        }
    }
}

/** Starts the background connection after the phone starts or LinkCtrl was updated, when it's turned on. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val c = context.container
        c.appScope.launch {
            c.settings.loaded.first { it }
            if (c.settings.settings.value.background) LinkService.start(context)
            pending.finish()
        }
    }
}

/** Announces this phone again when it joins a network (event-driven; no polling). */
class NetworkWatch(private val hub: LinkHub) {
    private val cm = hub.context.getSystemService(ConnectivityManager::class.java)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var last: Network? = null

    fun start() {
        if (callback != null) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = changed(network)
            override fun onLinkPropertiesChanged(network: Network, lp: android.net.LinkProperties) = changed(network)
            override fun onLost(network: Network) = changed(network)
        }
        val req = android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        runCatching { cm.registerNetworkCallback(req, cb) }.onSuccess { callback = cb }
    }

    private fun changed(n: Network) {
        hub.main.removeCallbacks(announce)
        last = n
        hub.main.postDelayed(announce, 1500)
    }

    private val announce = Runnable {
        hub.networkTick.value++
        hub.announce()
    }

    fun stop() {
        callback?.let { runCatching { cm.unregisterNetworkCallback(it) } }
        callback = null
        hub.main.removeCallbacks(announce)
    }
}
