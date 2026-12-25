package com.weenas.miconnect.sample

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var statusView: TextView
    private lateinit var trackView: TextView
    private lateinit var progressView: TextView

    private val stateListener: (ReceiverService.UiState) -> Unit = { s ->
        runOnUiThread {
            statusView.text = s.status
            trackView.text = if (s.title.isNotEmpty()) {
                listOf(s.title, s.artist, s.album).filter { it.isNotEmpty() }.joinToString("\n")
            } else {
                "Waiting for audio cast..."
            }
            progressView.text = if (s.durationMs > 0L) {
                "${formatMs(s.positionMs)} / ${formatMs(s.durationMs)}  (Vol ${s.volume}%)"
            } else {
                "Volume: ${s.volume}%"
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val serviceIntent = Intent(this, ReceiverService::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#111318"))
            setPadding(48, 48, 48, 48)
        }
        statusView = TextView(this).apply {
            setTextColor(Color.parseColor("#93C5FD"))
            textSize = 18f
            gravity = Gravity.CENTER
        }
        trackView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 24f
            gravity = Gravity.CENTER
            setPadding(0, 32, 0, 16)
        }
        progressView = TextView(this).apply {
            setTextColor(Color.parseColor("#CBD5E1"))
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 32)
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        val pauseButton = Button(this).apply {
            text = "Pause"
            setOnClickListener {
                startService(Intent(this@MainActivity, ReceiverService::class.java).apply {
                    action = ReceiverService.ACTION_PAUSE
                })
            }
        }
        val nextButton = Button(this).apply {
            text = "Next"
            setOnClickListener {
                startService(Intent(this@MainActivity, ReceiverService::class.java).apply {
                    action = ReceiverService.ACTION_NEXT
                })
            }
        }
        val stopButton = Button(this).apply {
            text = "Stop Active Session"
            setOnClickListener {
                startService(Intent(this@MainActivity, ReceiverService::class.java).apply {
                    action = ReceiverService.ACTION_STOP_SESSION
                })
            }
        }
        controls.addView(pauseButton)
        controls.addView(nextButton)
        controls.addView(stopButton)
        root.addView(statusView)
        root.addView(trackView)
        root.addView(progressView)
        root.addView(controls)
        setContentView(root)
    }

    override fun onStart() {
        super.onStart()
        ReceiverService.addListener(stateListener)
    }

    override fun onStop() {
        ReceiverService.removeListener(stateListener)
        super.onStop()
    }

    private fun formatMs(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return "%d:%02d".format(sec / 60, sec % 60)
    }
}
