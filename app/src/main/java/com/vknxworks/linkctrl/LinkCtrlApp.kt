package com.vknxworks.linkctrl

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.vknxworks.linkctrl.link.LinkService
import com.vknxworks.linkctrl.link.ShareActivity
import com.vknxworks.linkctrl.ui.lock.AppLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LinkCtrlApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        // LinkCtrl connects while it's open (and all the time with "Run in the background").
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                AppLock.onForeground(container.vault.enabled, container.settings.settings.value.lockTimeout.millis)
                container.hub.setVisible(true)
            }

            override fun onStop(owner: LifecycleOwner) {
                AppLock.onBackground(container.vault.enabled, container.settings.settings.value.lockTimeout.millis)
                container.hub.setVisible(false)
            }
        })
        container.appScope.launch {
            container.settings.loaded.first { it }
            val s = container.settings.settings.value
            withContext(Dispatchers.Main) {
                ShareActivity.setEnabled(this@LinkCtrlApp, s.openWith)
                if (s.background && !LinkService.running) LinkService.start(this@LinkCtrlApp)
            }
        }
    }
}
