
package com.animedub.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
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
    private lateinit var ocrButton: Button

    private val executor = Executors.newSingleThreadExecutor()

    private val recognizer by lazy {
        TextRecognition.getClient(
            TextRecognizerOptions.DEFAULT_OPTIONS
        )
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

        ocrButton = Button(this).apply {
            text = "Read Subtitles & Speak"
            setOnClickListener {
                readSubtitles()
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
            text = "Select a video to begin."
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
        layout.addView(ocrButton)
        layout.addView(stopButton)
        layout.addView(resultText)
        layout.addView(playerView)

        setContentView(layout)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {

                val result = tts?.setLanguage(Locale("hi", "IN"))

                ttsReady =
                    result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED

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
                            "Hindi speech is ready."
                        } else {
                            "Hindi voice not available. Install Hindi voice data."
                        }
                }
            } else {
                runOnUiThread {
                    resultText.text = "TTS initialization failed."
                }
            }
        }
    }

    private fun playVideo(uri: Uri) {
        player?.release()

        player = ExoPlayer.Builder(this).build().also {
            playerView.player = it
            it.volume = 1f
            it.setMediaItem(MediaItem.fromUri(uri))
            it.prepare()
            it.play()
        }

        resultText.text =
            "Wait for a subtitle, then press Read Subtitles & Speak."
    }

    private fun readSubtitles() {
        val uri = videoUri

        if (uri == null) {
            resultText.text = "Please select a video first."
            return
        }

        val currentPlayer = player ?: return

        ocrButton.isEnabled = false
        resultText.text = "Reading subtitles..."

        val positionUs = currentPlayer.currentPosition * 1000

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
                        resultText.text = "Could not capture video frame."
                        ocrButton.isEnabled = true
                    }
                    return@execute
                }

                val top = (frame.height * 0.55f).toInt()

                val crop = Bitmap.createBitmap(
                    frame,
                    0,
                    top,
                    frame.width,
                    frame.height - top
                )

                val inputImage = InputImage.fromBitmap(crop, 0)

                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->

                        val text = visionText.text.trim()

                        if (text.isEmpty()) {
                            resultText.text = "No subtitle detected."
                        } else {
                            resultText.text =
                                "Detected:\n\n$text\n\nSpeaking..."

                            if (ttsReady) {
                                val speakResult = tts?.speak(
                                    text,
                                    TextToSpeech.QUEUE_FLUSH,
                                    null,
                                    "subtitle_voice"
                                )

                                if (speakResult == TextToSpeech.ERROR) {
                                    player?.volume = 1f
                                    resultText.append("\nTTS error.")
                                }
                            } else {
                                resultText.append(
                                    "\nHindi TTS voice is not ready."
                                )
                            }
                        }

                        ocrButton.isEnabled = true
                    }
                    .addOnFailureListener { error ->
                        resultText.text =
                            "OCR failed: ${error.localizedMessage}"
                        player?.volume = 1f
                        ocrButton.isEnabled = true
                    }

            } catch (error: Exception) {
                runOnUiThread {
                    resultText.text =
                        "Error: ${error.localizedMessage}"
                    player?.volume = 1f
                    ocrButton.isEnabled = true
                }
            } finally {
                retriever.release()
            }
        }
    }

    override fun onStop() {
        tts?.stop()
        player?.volume = 1f
        player?.release()
        player = null
        super.onStop()
    }

    override fun onDestroy() {
        tts?.shutdown()
        recognizer.close()
        executor.shutdown()
        super.onDestroy()
    }
}
