@file:OptIn(UnstableApi::class)
package dev.brahmkshatriya.kmedianotification

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession as AndroidSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Subclass in the app manifest. Resolve the process/service-owned binding, never an Activity. */
public abstract class MediaNotificationService : MediaLibraryService() {
    protected abstract fun provideMediaSession(): MediaSession
    private val serviceJob = SupervisorJob()
    private val scope = CoroutineScope(serviceJob + Dispatchers.Main.immediate)
    private var statusJob: Job? = null
    private var native: MediaLibrarySession? = null
    private var binding: MediaSession? = null
    private var attached = false
    private var stopping = false
    private var destroyed = false
    private var nativeLease: AndroidMediaControls? = null
    /** False if an older service instance is being destroyed after a newer activation. */
    protected val ownsMediaSession: Boolean get() = binding?.ownsNativeAccess(nativeLease) == true

    /** Called right before `stopSelf` when the session becomes inactive, closed, or unavailable. */
    protected open fun onServiceStopping() {}

    /** Called if Android reuses this service instance after [onServiceStopping] via bind/start. */
    protected open fun onServiceResumed() {}

    override fun onCreate() {
        super.onCreate()
        val session = provideMediaSession()
        binding = session
        attachHostSessionSynchronously()
        startStatusCollection()
    }

    override fun onBind(intent: Intent?): IBinder? {
        resumeIfStopping()
        return super.onBind(intent)
    }

    override fun onRebind(intent: Intent?) {
        resumeIfStopping()
        super.onRebind(intent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        resumeIfStopping()
        return super.onStartCommand(intent, flags, startId)
    }

    final override fun onGetSession(controllerInfo: AndroidSession.ControllerInfo): MediaLibrarySession? {
        if (native == null && !destroyed && !stopping) {
            attachHostSessionSynchronously()
        }
        return native
    }

    private fun startStatusCollection() {
        val session = binding ?: return
        statusJob?.cancel()
        statusJob = scope.launch {
            session.status.collect { status ->
                if (destroyed || stopping) return@collect
                if (status is SessionStatus.Active) {
                    session.withAndroidMediaControls(::attachControls)
                } else if ((attached && status is SessionStatus.Inactive) ||
                    status is SessionStatus.Closed ||
                    status is SessionStatus.Unavailable) {
                    detachNativeSession()
                    if (!session.activationRequested || status is SessionStatus.Unavailable || status is SessionStatus.Closed) {
                        beginStopping()
                    }
                }
            }
        }
    }

    private fun beginStopping() {
        if (stopping || destroyed) return
        stopping = true
        attached = false
        statusJob?.cancel()
        statusJob = null
        onServiceStopping()
        stopSelf()
    }

    private fun resumeIfStopping() {
        if (!stopping || destroyed) return
        stopping = false
        onServiceResumed()
        if (binding?.activationRequested == true) {
            attachHostSessionSynchronously()
        }
        startStatusCollection()
    }

    private fun attachHostSessionSynchronously() {
        if (destroyed || stopping) return
        val session = binding ?: return
        if (session.isClosed) return
        // A backend-created host must not turn an activation failure into a retry loop;
        // activateSynchronouslyForHost preserves failedActivation when active is already true.
        session.activateSynchronouslyForHost()
        (session.peekNativeAccess() as? AndroidMediaControls)?.let(::attachControls)
    }

    private fun attachControls(controls: AndroidMediaControls) {
        if (destroyed || stopping) return
        if (native === controls.librarySession) return
        detachNativeSession()
        val config = controls.notificationConfig
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(config.channelId, config.channelName, NotificationManager.IMPORTANCE_LOW)
            )
        }
        val provider = AndroidNotificationProvider(this@MediaNotificationService, controls.config)
        provider.setSmallIcon(config.smallIcon)
        setMediaNotificationProvider(provider)
        attached = true
        nativeLease = controls
        native = controls.librarySession
        addSession(controls.librarySession)
    }

    private fun detachNativeSession() {
        val previous = native
        native = null
        nativeLease = null
        // Media3 removes a released session itself. A stale lease must also never
        // remove a newer session that happens to have the same ID.
        if (previous != null && sessions.any { it === previous }) removeSession(previous)
    }

    override fun onDestroy() {
        destroyed = true
        stopping = true
        statusJob?.cancel()
        statusJob = null
        val owned = ownsMediaSession
        detachNativeSession()
        if (owned) binding?.deactivate()
        serviceJob.cancel()
        super.onDestroy()
    }
}
