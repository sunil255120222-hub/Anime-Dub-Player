
package com.animedub.player

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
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
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private var videoUri: Uri? = null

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
            text = "Read Subtitles"

            setOnClickListener {
                readSubtitles()
            }
        }

        resultText = TextView(this).apply {
            text = "Hinglish subtitles will appear here"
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
        layout.addView(resultText)
        layout.addView(playerView)

        setContentView(layout)
    }

    private fun playVideo(uri: Uri) {

        player?.release()

        player = ExoPlayer.Builder(this).build().also {
            playerView.player = it
            it.setMediaItem(MediaItem.fromUri(uri))
            it.prepare()
            it.play()
        }

        resultText.text =
            "Video playing. Wait for a subtitle and press Read Subtitles."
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

            var frame: Bitmap? = null
            var crop: Bitmap? = null
            val retriever = MediaMetadataRetriever()

            try {
                retriever.setDataSource(this, uri)

                frame = retriever.getFrameAtTime(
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

                // Read only the lower 45% of the video.
                val top = (frame.height * 0.55f).toInt()
                val height = frame.height - top

                crop = Bitmap.createBitmap(
                    frame,
                    0,
                    top,
                    frame.width,
                    height
                )

                val inputImage = InputImage.fromBitmap(crop, 0)

                recognizer.process(inputImage)
                    .addOnSuccessListener { visionText ->

                        val text = visionText.text.trim()

                        resultText.text =
                            if (text.isEmpty()) {
                                "No subtitles detected. Try again when text is visible."
                            } else {
                                "Detected subtitles:\n\n$text"
                            }

                        ocrButton.isEnabled = true
                    }
                    .addOnFailureListener { error ->

                        resultText.text =
                            "OCR failed: ${error.localizedMessage}"

                        ocrButton.isEnabled = true
                    }

            } catch (error: Exception) {

                runOnUiThread {
                    resultText.text =
                        "Error: ${error.localizedMessage}"
                    ocrButton.isEnabled = true
                }

            } finally {
                retriever.release()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }

    override fun onDestroy() {
        super.onDestroy()
        recognizer.close()
        executor.shutdown()
    }
}
