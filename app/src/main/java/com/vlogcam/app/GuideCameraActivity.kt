package com.vlogcam.app

import android.Manifest
import android.content.ContentValues
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.*
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat

/** Shot-by-shot camera guide for Same Day Edit. Each take goes straight into its section. */
class GuideCameraActivity : ComponentActivity() {
    private val angles = listOf(
        "WIDE SHOT\nShow the whole place and everyone in it. Hold still.",
        "MEDIUM SHOT\nWaist up. Keep faces on the top grid line. Walk in slowly.",
        "CLOSE-UP\nHands, eyes, details or reactions. Tap nothing, just hold steady.")
    private lateinit var view: PreviewView
    private lateinit var info: TextView
    private lateinit var button: Button
    private var video: VideoCapture<Recorder>? = null
    private var recording: Recording? = null
    private var step = 0
    private var fast = false
    private var paused = false
    private lateinit var pause: Button
    private lateinit var resume: Button
    private var left = 0
    private lateinit var count: TextView
    private val timer = android.os.Handler(android.os.Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (left == 0) { count.text = ""; record(); return }
            count.text = "${left--}"; timer.postDelayed(this, 1000)
        }
    }

    private fun countdown() { left = 3; button.text = "Cancel"; tick.run() }
    private fun cancel() { timer.removeCallbacks(tick); left = 0; count.text = ""; button.text = "Record" }
    private fun counting() = count.text.isNotEmpty()

    private fun togglePause() {
        val r = recording ?: return
        paused = !paused
        if (paused) r.pause() else r.resume()
        buttons()
    }

    /** Same Pause and Resume behaviour as free filming: dimmed until something is recording. */
    private fun buttons() {
        pause.text = if (recording != null && paused) "Resume" else "Pause"
        pause.alpha = if (recording != null) 1f else .45f
        resume.visibility = if (recording != null && paused) View.VISIBLE else View.GONE
    }

    override fun onStop() { super.onStop(); if (::count.isInitialized) cancel() }
    private val ask = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) bind() else finish()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        fullScreen()
        if (Show.chapters.isEmpty()) { finish(); return }
        requestedOrientation = if (Show.shape == 0) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        step = state?.getInt("step") ?: (intent.getIntExtra("chapter", 0) * angles.size)
        view = PreviewView(this)
        val grid = object : View(this) {
            val line = Paint().apply { color = 0x66FFFFFF; strokeWidth = 2f }
            override fun onDraw(c: Canvas) {
                for (i in 1..2) {
                    c.drawLine(width * i / 3f, 0f, width * i / 3f, height.toFloat(), line)
                    c.drawLine(0f, height * i / 3f, width.toFloat(), height * i / 3f, line)
                }
            }
        }
        info = TextView(this).apply { setTextColor(-1); setBackgroundColor(0x99000000.toInt()); setPadding(32, 32, 32, 24) }
        // small by default, tap the guide text to make it bigger
        val prefs = getSharedPreferences("vlog", MODE_PRIVATE)
        info.textSize = prefs.getFloat("guide-size", 12f)
        info.setOnClickListener {
            val size = if (info.textSize / resources.displayMetrics.scaledDensity >= 19f) 12f else info.textSize / resources.displayMetrics.scaledDensity + 4f
            info.textSize = size; prefs.edit().putFloat("guide-size", size).apply()
        }
        count = TextView(this).apply { setTextColor(-1); textSize = 96f; setShadowLayer(12f, 0f, 0f, -16777216) }
        view.setOnClickListener { togglePause() }
        grid.setOnClickListener { togglePause() }
        val glass = 0x66000000; val white = -1
        button = pill("Record", white, -16777216) { if (recording != null) recording?.stop() else if (counting()) cancel() else countdown() }
        pause = pill("Pause", glass, white) { if (recording != null) togglePause() else Toast.makeText(this, "Tap Record first", Toast.LENGTH_SHORT).show() }
        pause.alpha = .45f
        resume = pill("Tap to resume", glass, white) { togglePause() }.apply { visibility = View.GONE }
        val back = pill("Back", glass, white) { move(-1) }
        val next = pill("Next", glass, white) { move(1) }
        val done = pill("Done", glass, white) { finish() }
        val bar = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            val size = minOf(dp(68), resources.displayMetrics.widthPixels / 5 - dp(6))
            for (b in listOf(back, pause, button, next, done))
                addView(b.apply { elevation = dp(8).toFloat(); setPadding(0, 0, 0, 0); textSize = 12f; maxLines = 1 },
                    LinearLayout.LayoutParams(size, dp(52)).apply { setMargins(dp(3), 0, dp(3), 0) })
        }
        setContentView(FrameLayout(this).apply {
            addView(view); addView(grid)
            addView(count, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(info, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))
            addView(resume, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
            addView(bar, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM).apply { bottomMargin = 64 })
        })
        show()
        val need = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        if (need.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) bind() else ask.launch(need)
    }

    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putInt("step", step) }

    private fun chapter() = Show.chapters[step / angles.size]

    private fun show() {
        val c = chapter()
        // slow motion sections are filmed at 60fps where the phone supports it
        if (video != null && c.slow != fast) bind()
        info.text = "Shot ${step + 1} of ${Show.chapters.size * angles.size}: ${c.shot}\n${angles[step % angles.size]}\nStops by itself after ${c.sec + 2}s. Takes in this section: ${c.media.size}\nTap the screen or Pause to pause. Tap this text to resize."
    }

    private fun move(by: Int) {
        if (recording != null || counting()) return
        step = (step + by).coerceIn(0, Show.chapters.size * angles.size - 1); show()
    }

    private fun bind() {
        video = null
        fast = chapter().slow
        val rate = if (fast) android.util.Range(60, 60) else android.util.Range(30, 30)
        val provider = ProcessCameraProvider.getInstance(this)
        provider.addListener({
            val preview = Preview.Builder().setTargetFrameRate(rate).build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val capture = VideoCapture.Builder(Recorder.Builder().setQualitySelector(
                QualitySelector.from(Quality.FHD, FallbackStrategy.higherQualityOrLowerThan(Quality.FHD))).build())
                .setTargetFrameRate(rate).build()
            try {
                provider.get().unbindAll()
                provider.get().bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, preview, capture)
                video = capture
            } catch (e: Exception) { Toast.makeText(this, "Camera unavailable", Toast.LENGTH_LONG).show(); finish() }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun record() {
        val capture = video ?: return
        val c = chapter()
        view.display?.let { capture.targetRotation = it.rotation }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "SDE-${System.currentTimeMillis()}.mp4")
            put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Movies/VlogCam")
        }
        val options = MediaStoreOutputOptions.Builder(contentResolver, MediaStore.Video.Media.EXTERNAL_CONTENT_URI)
            .setContentValues(values).setDurationLimitMillis((c.sec + 2) * 1000L).build()
        button.text = "Stop"; paused = false
        recording = capture.output.prepareRecording(this, options).withAudioEnabled().start(ContextCompat.getMainExecutor(this)) { event ->
            if (event is VideoRecordEvent.Status && !paused) button.text = "Stop ${event.recordingStats.recordedDurationNanos / 1_000_000_000}s"
            if (event is VideoRecordEvent.Finalize) {
                recording = null; button.text = "Record"; paused = false; count.text = ""; buttons()
                val seconds = event.recordingStats.recordedDurationNanos / 1e9
                // reaching the time limit reports an "error" but the file is good
                if ((!event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED) && seconds >= 1) {
                    c.media.add(Media(event.outputResults.outputUri, true, seconds).also {
                        it.rate = slowRate(this, event.outputResults.outputUri); it.len = c.sec; it.slow = c.slow; it.start = maxOf(0.0, (seconds - c.sec * it.speed) / 2)
                    })
                    Toast.makeText(this, "Take added", Toast.LENGTH_SHORT).show()
                    move(1); show()
                } else Toast.makeText(this, "Take not saved, try again", Toast.LENGTH_SHORT).show()
            }
        }
        buttons()
    }
}
