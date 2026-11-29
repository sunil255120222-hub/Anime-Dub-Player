
package com.animedub.player

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private var videoUri: Uri? = null
    private var tts: TextToSpeech? = null
    private var ttsReady = false

    private lateinit var playerView: PlayerView
    private lateinit var resultText: TextView
    private lateinit var selectionOverlay: SelectionOverlay
    private lateinit var saveAreaButton: Button

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var isScanning = false
    private var lastSubtitle = ""
    private var blankCount = 0

    private var selectedCrop = RectF(0f, 0f, 1f, 1f)

    private val recognizer by lazy {
        TextRecognition.getClient(
            TextRecognizerOptions.DEFAULT_OPTIONS
        )
    }

    private val scanTask = object : Runnable {
        override fun run() {
            scanSubtitle()
            handler.postDelayed(this, 650L)
        }
    }

    private val videoPicker =
        registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            uri?.let {
                videoUri = it

                try {
                    contentResolver.takePersistableUriPermission(
                        it,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }

                playVideo(it)
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(12, 12, 12, 12)
        }

        val selectButton = Button(this).apply {
            text = "Select Video"
            setOnClickListener {
                videoPicker.launch(arrayOf("video/*"))
            }
        }

        val areaButton = Button(this).apply {
            text = "Select Subtitle Area"
            setOnClickListener {
                startAreaSelection()
            }
        }

        saveAreaButton = Button(this).apply {
            text = "Save Area"
            visibility = View.GONE
            setOnClickListener {
                saveSelectedArea()
            }
        }

        val stopButton = Button(this).apply {
            text = "Stop Voice"
            setOnClickListener {
                tts?.stop()
                player?.volume = 1f
            }
        }

        resultText = TextView(this).apply {
            text = "Select a video."
            textSize = 16f
            setPadding(8, 8, 8, 8)
        }

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        selectionOverlay = SelectionOverlay(this).apply {
            visibility = View.GONE
        }

        val playerContainer = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
            addView(playerView)
            addView(
                selectionOverlay,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }

        layout.addView(selectButton)
        layout.addView(areaButton)
        layout.addView(saveAreaButton)
        layout.addView(stopButton)
        layout.addView(resultText)
        layout.addView(playerContainer)

        setContentView(layout)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {

                val languageResult =
                    tts?.setLanguage(Locale("hi", "IN"))

                ttsReady =
                    languageResult != TextToSpeech.LANG_MISSING_DATA &&
                    languageResult != TextToSpeech.LANG_NOT_SUPPORTED

                tts?.setOnUtteranceProgressListener(
                    object : UtteranceProgressListener() {

                        override fun onStart(utteranceId: String?) {
                            runOnUiThread {
                                player?.volume = 0.1f
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            runOnUiThread {
                                player?.volume = 1f
                            }
                        }

                        @Deprecated("Deprecated in Java")
                        override fun onError(utteranceId: String?) {
                            runOnUiThread {
                                player?.volume = 1f
                            }
                        }

                        override fun onStop(
                            utteranceId: String?,
                            interrupted: Boolean
                        ) {
                            runOnUiThread {
                                player?.volume = 1f
                            }
                        }
                    }
                )

                runOnUiThread {
                    resultText.text =
                        if (ttsReady) {
                            "Hindi voice ready. Select a video."
                        } else {
                            "Hindi TTS not available."
                        }
                }
            } else {
                runOnUiThread {
                    resultText.text = "TTS initialization failed."
                }
            }
        }
    }

    private fun cleanSubtitleText(rawText: String): String {

        val ignoredWords = listOf(
            "telegram",
            "t.me",
            "telegram.me"
        )

        return rawText.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotEmpty() &&
                !line.startsWith("@") &&
                ignoredWords.none {
                    line.contains(it, ignoreCase = true)
                }
            }
            .joinToString(" ")
            .replace("\\s+".toRegex(), " ")
            .trim()
    }

    private fun playVideo(uri: Uri) {

        handler.removeCallbacks(scanTask)
        tts?.stop()
        player?.volume = 1f
        player?.release()

        lastSubtitle = ""
        blankCount = 0
        isScanning = false
        selectedCrop = RectF(0f, 0f, 1f, 1f)

        selectionOverlay.visibility = View.GONE
        saveAreaButton.visibility = View.GONE

        player = ExoPlayer.Builder(this).build().also { p ->

            playerView.player = p

            p.addListener(object : Player.Listener {

                override fun onIsPlayingChanged(isPlaying: Boolean) {

                    if (isPlaying) {
                        handler.removeCallbacks(scanTask)
                        handler.post(scanTask)
                    } else {
                        handler.removeCallbacks(scanTask)
                    }
                }
            })

            p.volume = 1f
            p.setMediaItem(MediaItem.fromUri(uri))
            p.prepare()
            p.play()
        }

        resultText.text =
            "Video playing. Select Subtitle Area to choose the reading region."
    }

    private fun startAreaSelection() {

        val uri = videoUri

        if (uri == null) {
            Toast.makeText(this, "First select a video.", Toast.LENGTH_SHORT).show()
            return
        }

        player?.pause()
        tts?.stop()
        player?.volume = 1f

        resultText.text = "Preparing area selection..."

        executor.execute {

            val retriever = MediaMetadataRetriever()

            try {
                retriever.setDataSource(this, uri)

                val frame = retriever.getFrameAtTime(
                    (player?.currentPosition ?: 0L) * 1000L,
                    MediaMetadataRetriever.OPTION_CLOSEST
                )

                if (frame == null) {
                    runOnUiThread {
                        resultText.text = "Could not read video frame."
                    }
                    return@execute
                }

                val ratio = frame.width.toFloat() / frame.height.toFloat()
                frame.recycle()

                runOnUiThread {
                    selectionOverlay.videoAspectRatio = ratio
                    selectionOverlay.clearSelection()
                    selectionOverlay.visibility = View.VISIBLE
                    saveAreaButton.visibility = View.VISIBLE

                    resultText.text =
                        "Drag your finger around the subtitles, then tap Save Area."
                }

            } catch (error: Exception) {
                runOnUiThread {
                    resultText.text =
                        "Area selection error: ${error.localizedMessage}"
                }
            } finally {
                retriever.release()
            }
        }
    }

    private fun saveSelectedArea() {

        val area = selectionOverlay.getSelectedNormalizedRect()

        if (area == null ||
            area.width() < 0.03f ||
            area.height() < 0.03f
        ) {
            Toast.makeText(
                this,
                "Please draw a bigger subtitle area.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        selectedCrop = RectF(area)

        selectionOverlay.visibility = View.GONE
        saveAreaButton.visibility = View.GONE

        lastSubtitle = ""
        blankCount = 0

        resultText.text = "Subtitle area saved. Reading subtitles..."

        player?.play()
    }

    private fun scanSubtitle() {

        val currentPlayer = player ?: return
        val uri = videoUri ?: return

        if (!currentPlayer.isPlaying || isScanning) return

        isScanning = true

        val positionUs = currentPlayer.currentPosition * 1000L
        val cropArea = RectF(selectedCrop)

        executor.execute {

            val retriever = MediaMetadataRetriever()

            try {

                retriever.setDataSource(this, uri)

                val frame = retriever.getFrameAtTime(
                    positionUs,
                    MediaMetadataRetriever.OPTION_CLOSEST
                )

                if (frame == null) {
                    runOnUiThread {
                        isScanning = false
                    }
                    return@execute
                }

                val left = (cropArea.left * frame.width)
                    .toInt().coerceIn(0, frame.width - 1)

                val top = (cropArea.top * frame.height)
                    .toInt().coerceIn(0, frame.height - 1)

                val right = (cropArea.right * frame.width)
                    .toInt().coerceIn(left + 1, frame.width)

                val bottom = (cropArea.bottom * frame.height)
                    .toInt().coerceIn(top + 1, frame.height)

                val crop = Bitmap.createBitmap(
                    frame,
                    left,
                    top,
                    right - left,
                    bottom - top
                )

                frame.recycle()

                val inputImage = InputImage.fromBitmap(crop, 0)

                recognizer.process(inputImage)

                    .addOnSuccessListener { visionText ->

                        val detectedText =
                            cleanSubtitleText(visionText.text)

                        val normalized = detectedText
                            .replace("\\s+".toRegex(), " ")
                            .trim()

                        if (normalized.isEmpty()) {

                            blankCount++

                            if (blankCount >= 4) {
                                lastSubtitle = ""
                            }

                        } else {

                            blankCount = 0

                            if (normalized != lastSubtitle) {

                                lastSubtitle = normalized

                                resultText.text =
                                    "Subtitle detected:\n$detectedText\n\nSpeaking..."

                                if (ttsReady) {

                                    val speakResult = tts?.speak(
                                        detectedText,
                                        TextToSpeech.QUEUE_FLUSH,
                                        null,
                                        "automatic_subtitle"
                                    )

                                    if (speakResult == TextToSpeech.ERROR) {
                                        player?.volume = 1f
                                        resultText.append("\nTTS error.")
                                    }

                                } else {
                                    resultText.append(
                                        "\nHindi TTS is not ready."
                                    )
                                }
                            }
                        }

                        crop.recycle()
                        isScanning = false
                    }

                    .addOnFailureListener { error ->

                        crop.recycle()
                        isScanning = false

                        resultText.text =
                            "Subtitle error: ${error.localizedMessage}"
                    }

            } catch (error: Exception) {

                runOnUiThread {
                    isScanning = false
                    resultText.text =
                        "Scan error: ${error.localizedMessage}"
                }

            } finally {
                retriever.release()
            }
        }
    }

    override fun onStop() {

        handler.removeCallbacks(scanTask)
        tts?.stop()
        player?.volume = 1f
        player?.release()
        player = null

        super.onStop()
    }

    override fun onDestroy() {

        handler.removeCallbacksAndMessages(null)
        tts?.shutdown()
        recognizer.close()
        executor.shutdown()

        super.onDestroy()
    }
}

class SelectionOverlay(context: android.content.Context) : View(context) {

    var videoAspectRatio: Float = 16f / 9f
        set(value) {
            field = value
            invalidate()
        }

    private val fillPaint = Paint().apply {
        color = Color.argb(45, 0, 255, 0)
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint().apply {
        color = Color.GREEN
        strokeWidth = 5f
        style = Paint.Style.STROKE
    }

    private val textPaint = Paint().apply {
        color = Color.WHITE
        textSize = 34f
            textAlign = Paint.Align.CENTER
            setShadowLayer(5f, 1f, 1f, Color.BLACK)
    }

    private var startX = 0f
    private var startY = 0f
    private var endX = 0f
    private var endY = 0f
    private var hasSelection = false

    private fun videoRect(): RectF {

        val viewRatio = width.toFloat() / height.toFloat()

        return if (viewRatio > videoAspectRatio) {

            val videoWidth = height * videoAspectRatio
            val left = (width - videoWidth) / 2f

            RectF(left, 0f, left + videoWidth, height.toFloat())

        } else {

            val videoHeight = width / videoAspectRatio
            val top = (height - videoHeight) / 2f

            RectF(0f, top, width.toFloat(), top + videoHeight)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        val bounds = videoRect()

        canvas.drawText(
            "Drag around subtitle area",
            width / 2f,
            45f,
            textPaint
        )

        if (hasSelection) {

            val rect = RectF(
                minOf(startX, endX),
                minOf(startY, endY),
                maxOf(startX, endX),
                maxOf(startY, endY)
            )

            rect.intersect(bounds)

            canvas.drawRect(rect, fillPaint)
            canvas.drawRect(rect, borderPaint)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {

        val bounds = videoRect()

        val x = event.x.coerceIn(bounds.left, bounds.right)
        val y = event.y.coerceIn(bounds.top, bounds.bottom)

        when (event.action) {

            MotionEvent.ACTION_DOWN -> {
                startX = x
                startY = y
                endX = x
                endY = y
                hasSelection = true
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                endX = x
                endY = y
                invalidate()
                return true
            }

            MotionEvent.ACTION_UP -> {
                endX = x
                endY = y
                invalidate()
                return true
            }
        }

        return true
    }

    fun clearSelection() {
        hasSelection = false
        invalidate()
    }

    fun getSelectedNormalizedRect(): RectF? {

        if (!hasSelection) return null

        val bounds = videoRect()

        val left = minOf(startX, endX).coerceIn(bounds.left, bounds.right)
        val top = minOf(startY, endY).coerceIn(bounds.top, bounds.bottom)
        val right = maxOf(startX, endX).coerceIn(bounds.left, bounds.right)
        val bottom = maxOf(startY, endY).coerceIn(bounds.top, bounds.bottom)

        return RectF(
            (left - bounds.left) / bounds.width(),
            (top - bounds.top) / bounds.height(),
            (right - bounds.left) / bounds.width(),
            (bottom - bounds.top) / bounds.height()
        )
    }
}
