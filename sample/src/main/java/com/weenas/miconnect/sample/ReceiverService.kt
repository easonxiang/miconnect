package com.weenas.miconnect.sample

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import com.weenas.miconnect.MiPlayReceiver
import java.util.concurrent.CopyOnWriteArraySet

class ReceiverService : Service() {

    data class UiState(
        val advertisedName: String = "",
        val status: String = "Starting...",
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val positionMs: Long = 0L,
        val durationMs: Long = 0L,
        val volume: Int = 80
    )

    private var receiver: MiPlayReceiver? = null
    private var multicastLock: WifiManager.MulticastLock? = null
    private var audioTrack: AudioTrack? = null
    private val audioLock = Any()

    override fun onCreate() {
        super.onCreate()
        startForegroundCompat()
        val wifi = applicationContext.getSystemService(WIFI_SERVICE) as? WifiManager
        multicastLock = wifi?.createMulticastLock("miconnect-sample")?.apply {
            setReferenceCounted(false)
            runCatching { acquire() }
        }
        val deviceName = "MiConnect (${Build.MODEL})"
        updateState { copy(advertisedName = deviceName, status = "Discoverable as $deviceName") }

        val instance = MiPlayReceiver(this, object : MiPlayReceiver.Listener {
            override fun admit(peerIp: String, phoneName: String): Boolean = true

            override fun onConnecting(peerIp: String, phoneName: String) {
                updateState { copy(status = "Connecting: $phoneName ($peerIp)") }
            }

            override fun onFirstMedia(peerIp: String, phoneName: String) {
                updateState { copy(status = "Playing from $phoneName") }
            }

            override fun onPcm(pcm: ByteArray, sampleRate: Int) {
                playPcm(pcm, sampleRate)
            }

            override fun onPause() {
                updateState { copy(status = "Paused") }
            }

            override fun onResume() {
                updateState { copy(status = "Playing") }
            }

            override fun isPlaying(): Boolean = true

            override fun onMetadata(
                title: String?,
                artist: String?,
                album: String?,
                coverArt: ByteArray?,
                durationMs: Long
            ) {
                updateState {
                    copy(
                        title = title.orEmpty(),
                        artist = artist.orEmpty(),
                        album = album.orEmpty(),
                        durationMs = durationMs
                    )
                }
            }

            override fun onPosition(positionMs: Long) {
                updateState { copy(positionMs = positionMs) }
            }

            override fun onRemoteControlsReady() {}

            override fun onVolume(percent: Int) {
                synchronized(audioLock) {
                    val gain = (percent.coerceIn(0, 100) / 100f)
                    audioTrack?.setVolume(gain)
                }
                updateState { copy(volume = percent) }
            }

            override fun currentVolume(): Int = state.volume

            override fun onEnded(peerIp: String, reason: String?) {
                stopAudio()
                updateState {
                    copy(
                        status = "Discoverable as $deviceName",
                        title = "",
                        artist = "",
                        album = "",
                        positionMs = 0L,
                        durationMs = 0L
                    )
                }
            }
        })
        receiver = instance
        activeService = this
        if (!instance.start(deviceName)) {
            updateState { copy(status = "Failed to start MiPlayReceiver") }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_SESSION -> receiver?.stopActiveSession("stopped by sample")
            ACTION_NEXT -> receiver?.remoteControl(MiPlayReceiver.RemoteCommand.NEXT)
            ACTION_PAUSE -> receiver?.remoteControl(MiPlayReceiver.RemoteCommand.PAUSE)
        }
        return START_STICKY
    }

    override fun onDestroy() {
        activeService = null
        receiver?.stop()
        receiver = null
        stopAudio()
        runCatching { multicastLock?.release() }
        multicastLock = null
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun playPcm(pcm: ByteArray, sampleRate: Int) {
        synchronized(audioLock) {
            val track = audioTrack ?: createAudioTrack(sampleRate).also {
                audioTrack = it
                it.setVolume(state.volume.coerceIn(0, 100) / 100f)
                it.play()
            }
            track.write(pcm, 0, pcm.size)
        }
    }

    private fun createAudioTrack(sampleRate: Int): AudioTrack {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(16 * 1024)
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .build()
            )
            .setBufferSizeInBytes(minBuf * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
    }

    private fun stopAudio() {
        synchronized(audioLock) {
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.release() }
            audioTrack = null
        }
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "miconnect_receiver"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(channelId, "MiConnect Receiver", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("MiConnect Sample")
            .setContentText("Audio receiver running")
            .setSmallIcon(android.R.drawable.stat_sys_headset)
            .build()
        startForeground(1, notification)
    }

    companion object {
        const val ACTION_STOP_SESSION = "com.weenas.miconnect.sample.STOP"
        const val ACTION_NEXT = "com.weenas.miconnect.sample.NEXT"
        const val ACTION_PAUSE = "com.weenas.miconnect.sample.PAUSE"

        @Volatile var state: UiState = UiState()
            private set
        @Volatile var activeService: ReceiverService? = null
            private set
        private val listeners = CopyOnWriteArraySet<(UiState) -> Unit>()

        fun addListener(listener: (UiState) -> Unit) {
            listeners += listener
            listener(state)
        }

        fun removeListener(listener: (UiState) -> Unit) {
            listeners -= listener
        }

        private fun updateState(transform: UiState.() -> UiState) {
            val next = state.transform()
            state = next
            listeners.forEach { it(next) }
        }
    }
}
