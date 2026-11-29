
package com.animedub.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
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

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())

    private var isScanning = false
    private var lastSubtitle = ""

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
            setPadding(16, 16, 16, 16)
        }

        val selectButton = Button(this).apply {
            text = "Select Video"
            setOnClickListener {
                videoPicker.launch(arrayOf("video/*"))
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
            text = "Select a video. Subtitles will be read automatically."
            textSize = 18f
            setPadding(8, 16, 8, 16)
        }

        playerView = PlayerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        layout.addView(selectButton)
        layout.addView(stopButton)
        layout.addView(resultText)
        layout.addView(playerView)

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
                            "Hindi voice not available."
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
        isScanning = false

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
            "Video playing. Automatically detecting subtitles..."
    }

    private fun scanSubtitle() {

        val currentPlayer = player ?: return
        val uri = videoUri ?: return

        if (!currentPlayer.isPlaying || isScanning) return

        isScanning = true

        val positionUs = currentPlayer.currentPosition * 1000L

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

                val top = (frame.height * 0.55f).toInt()
                val bottom = (frame.height * 0.88f).toInt()

                val crop = Bitmap.createBitmap(
                    frame,
                    0,
                    top,
                    frame.width,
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

                        if (
                            normalized.isNotEmpty() &&
                            normalized != lastSubtitle
                        ) {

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
