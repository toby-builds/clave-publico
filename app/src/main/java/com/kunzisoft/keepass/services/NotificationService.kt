package com.kunzisoft.keepass.services

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
import android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
import android.os.Build
import android.os.IBinder
import android.util.Log
import android.util.TypedValue
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.kunzisoft.keepass.R
import com.kunzisoft.keepass.activities.stylish.Stylish
import com.kunzisoft.keepass.utils.AppUtil.randomRequestCode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.joda.time.Instant


typealias NotificationService = NotificationServiceParam<Unit>

abstract class NotificationServiceParam<T> : Service() {

    protected var notificationManager: NotificationManagerCompat? = null
    private var colorNotificationAccent: Int = 0

    protected var mTimerJob: Job? = null
    private var mReset: Boolean = false

    protected abstract val notificationId: Int

    override fun onBind(intent: Intent): IBinder? {
        return null
    }

    open fun retrieveChannelId(): String {
        return CHANNEL_ID
    }

    /**
     * El canal que se usa de verdad. Lleva version en el nombre a proposito:
     * Android NO deja cambiar el punto del icono (setShowBadge) en un canal que
     * ya existe, asi que los telefonos que ya tenian el canal viejo seguian con
     * el punto verde aunque el codigo pidiera apagarlo. Con un nombre nuevo se
     * crea un canal limpio, y el viejo se borra.
     */
    private fun canalActual(): String = retrieveChannelId() + ".v2"

    open fun retrieveChannelName(): String {
        return CHANNEL_NAME
    }

    /**
     * Si el aviso de este servicio deja o no el punto en el icono de la app.
     * Ningun canal de Clave lo deja (Toby, 15 dic): el punto verde del icono
     * salia de aqui. Los avisos se siguen viendo; lo que no hay es punto ni numero.
     */
    open fun showBadge(): Boolean = false

    override fun onCreate() {
        super.onCreate()

        notificationManager = NotificationManagerCompat.from(this)

        // Create notification channel for Oreo+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Se crea siempre, no solo cuando no existe: asi una instalacion que ya tenia
            // el canal puede recoger el cambio de setShowBadge.
            val channel = NotificationChannel(canalActual(),
                    retrieveChannelName(),
                    NotificationManager.IMPORTANCE_DEFAULT).apply {
                enableVibration(false)
                setSound(null, null)
                // El aviso permanente de Clave no marca el punto del icono (Toby, 15 dic).
                setShowBadge(showBadge())
            }
            notificationManager?.createNotificationChannel(channel)
            // El canal viejo se queda con el punto encendido y ya no se puede
            // cambiar: se borra para que no vuelva a usarse.
            try {
                notificationManager?.deleteNotificationChannel(retrieveChannelId())
            } catch (e: Exception) {
                android.util.Log.w("NotificationService", "No se pudo borrar el canal viejo", e)
            }
        }

        // Get the color
        setTheme(Stylish.getThemeId(this))
        val typedValue = TypedValue()
        val theme = theme
        theme.resolveAttribute(R.attr.colorPrimary, typedValue, true)
        colorNotificationAccent = typedValue.data
    }

    protected fun buildNewNotification(): NotificationCompat.Builder {
        return NotificationCompat.Builder(this, canalActual())
                .setColor(colorNotificationAccent)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setVisibility(NotificationCompat.VISIBILITY_SECRET)
    }

    protected fun startForegroundCompat(notificationId: Int,
                                        builder: NotificationCompat.Builder,
                                        type: NotificationServiceType
    ) {
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val foregroundServiceTimer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            } else {
                FOREGROUND_SERVICE_TYPE_NONE
            }
            val foregroundType = when (type) {
                NotificationServiceType.DATABASE_TASK -> FOREGROUND_SERVICE_TYPE_DATA_SYNC
                NotificationServiceType.ATTACHMENT -> FOREGROUND_SERVICE_TYPE_DATA_SYNC
                NotificationServiceType.CLIPBOARD -> foregroundServiceTimer
                NotificationServiceType.KEYBOARD -> foregroundServiceTimer
                NotificationServiceType.DEVICE_UNLOCK -> foregroundServiceTimer
            }
            startForeground(notificationId, builder.build(), foregroundType)
        } else {
            startForeground(notificationId, builder.build())
        }
    }

    protected open fun stopService() {
        // Stop the service in all cases
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    protected open fun timerContentText(data: T?): String? = null

    protected fun defineTimerJob(
        builder: NotificationCompat.Builder,
        type: NotificationServiceType,
        timeoutMilliseconds: Long,
        timerData: T? = null,
        actionAfterASecond: ((progress: Int) -> Unit)? = null,
        actionEnd: () -> Unit
    ) {
        mTimerJob?.cancel()
        mTimerJob = CoroutineScope(Dispatchers.Main).launch {
            if (timeoutMilliseconds > 0) {
                var startInstant = Instant.now().millis
                var currentTime = timeoutMilliseconds
                while (currentTime >= 0) {
                    // Reset the timer if needed
                    if (mReset) {
                        mReset = false
                        startInstant = Instant.now().millis
                        currentTime = timeoutMilliseconds
                    }
                    // Update every second
                    val progress = (currentTime * 100 / timeoutMilliseconds).toInt()
                    actionAfterASecond?.invoke(progress)
                    builder.apply {
                        setProgress(100,
                            progress,
                            false
                        )
                        timerContentText(timerData)?.let {
                            setContentText(it)
                        }
                    }
                    startForegroundCompat(notificationId, builder, type)
                    delay(1000)
                    currentTime = timeoutMilliseconds - (Instant.now().millis - startInstant)
                    if (currentTime <= 0) {
                        actionEnd()
                    }
                }
            } else {
                // If timeout is 0, run action once
                actionEnd()
            }
            notificationManager?.cancel(notificationId)
            mTimerJob = null
            cancel()
        }
    }

    protected fun resetTimeJob() {
        mReset = true
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        super.onTimeout(startId, fgsType)
        Log.e(javaClass::class.simpleName, "The service took too long to execute")
        cancelNotification()
        stopSelf()
    }

    protected open fun buildServicePendingIntent(
        intent: Intent
    ): PendingIntent {
        return PendingIntent.getService(
            this,
            randomRequestCode(),
            intent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )
    }

    protected open fun buildActivityPendingIntent(
        intent: Intent
    ): PendingIntent {
        return PendingIntent.getActivity(
            this,
            randomRequestCode(),
            intent,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            } else {
                PendingIntent.FLAG_UPDATE_CURRENT
            }
        )
    }

    protected fun cancelNotification() {
        mTimerJob?.cancel()
        mTimerJob = null
        notificationManager?.cancel(notificationId)
    }

    override fun onDestroy() {
        cancelNotification()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL_ID = "com.kunzisoft.keepass.notification.channel"
        private const val CHANNEL_NAME = "KeePassDX notification"

        fun checkNotificationsPermission(
            context: Context,
            showError: Boolean = true,
            action: () -> Unit
        ) {
            if (ContextCompat.checkSelfPermission(context,
                    Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED) {
                action.invoke()
            } else {
                if (showError) {
                    Toast.makeText(
                        context,
                        R.string.warning_permission,
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }
}