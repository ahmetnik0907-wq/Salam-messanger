package com.example.nearby

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.SalamApplication
import com.example.util.PermissionHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class SalamForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observationJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.createChannels(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!PermissionHelper.hasCoreNearbyPermissions(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val app = application as SalamApplication
        val nearbyManager = app.container.nearbyManager
        val prefsRepo = app.container.preferencesRepository

        val initialNotification = NotificationHelper.buildServiceNotification(
            this,
            nearbyManager.connectedCount.value
        )

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceCompat.startForeground(
                    this,
                    NotificationHelper.SERVICE_NOTIFICATION_ID,
                    initialNotification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NotificationHelper.SERVICE_NOTIFICATION_ID, initialNotification)
            }
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }

        if (observationJob == null) {
            observationJob = serviceScope.launch {
                launch {
                    prefsRepo.userProfileFlow.collectLatest { profile ->
                        if (profile.isOnboarded) {
                            nearbyManager.startNearby(profile)
                            nearbyManager.updateLocalProfile(profile)
                        }
                    }
                }
                launch {
                    nearbyManager.connectedCount.collectLatest { count ->
                        val notif = NotificationHelper.buildServiceNotification(
                            this@SalamForegroundService,
                            count
                        )
                        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
                        nm.notify(NotificationHelper.SERVICE_NOTIFICATION_ID, notif)
                    }
                }
            }
        }

        return START_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        observationJob?.cancel()
        serviceScope.cancel()
        (application as? SalamApplication)?.container?.nearbyManager?.stopNearby()
    }

    companion object {
        fun startIfPermitted(context: Context) {
            if (!PermissionHelper.hasCoreNearbyPermissions(context)) return
            val intent = Intent(context, SalamForegroundService::class.java)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, SalamForegroundService::class.java))
        }
    }
}
