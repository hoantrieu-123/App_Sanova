package com.sanova.wms

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import com.sanova.wms.core.presence.PresenceHeartbeat
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class SanovaApp : Application(), Configuration.Provider {
    @Inject lateinit var workerFactory: HiltWorkerFactory
    @Inject lateinit var presence: PresenceHeartbeat

    override fun onCreate() {
        super.onCreate()
        // Báo máy chủ app đang mở (chỉ khi ở tiền cảnh): web quản trị hiện thiết bị Trực tuyến.
        ProcessLifecycleOwner.get().lifecycle.addObserver(presence)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setWorkerFactory(workerFactory).build()
}
