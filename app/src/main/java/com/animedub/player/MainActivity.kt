
package com.animedub.player

import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.EditText
import android.text.InputType
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.common.model.DownloadConditions

class MainActivity : AppCompatActivity() {

    companion object {
        init {
            System.loadLibrary("native-lib")
        }
    }

    private external fun stringFromJNI(): String

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView

    private val videoPicker =
        registerForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            uri?.let { playVideo(it) }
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

        val nativeText = TextView(this).apply {
            text = stringFromJNI()
            textSize = 16f
        }

        val japaneseInput = EditText(this).apply {
            hint = "Enter Japanese text"
            setText("こんにちは、元気ですか？")
            inputType = InputType.TYPE_CLASS_TEXT
        }

        val resultText = TextView(this).apply {
            text = "Hindi translation will appear here"
            textSize = 18f
            setPadding(8, 16, 8, 16)
        }

        val translateButton = Button(this).apply {
            text = "Translate to Hindi"
        }

        translateButton.setOnClickListener {
            val input = japaneseInput.text.toString().trim()

            if (input.isEmpty()) {
                resultText.text = "Please enter Japanese text"
                return@setOnClickListener
            }

            translateButton.isEnabled = false
            translateButton.text = "Translating..."

            translateJapaneseToHindi(input) { result ->
                resultText.text = result
                translateButton.isEnabled = true
                translateButton.text = "Translate to Hindi"
            }
        }

        playerView = PlayerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }

        layout.addView(selectButton)
        layout.addView(nativeText)
        layout.addView(japaneseInput)
        layout.addView(translateButton)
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
    }

    private fun translateJapaneseToHindi(
        text: String,
        onResult: (String) -> Unit
    ) {
        val options = TranslatorOptions.Builder()
            .setSourceLanguage(TranslateLanguage.JAPANESE)
            .setTargetLanguage(TranslateLanguage.HINDI)
            .build()

        val translator = Translation.getClient(options)
        val conditions = DownloadConditions.Builder().build()

        translator.downloadModelIfNeeded(conditions)
            .addOnSuccessListener {
                translator.translate(text)
                    .addOnSuccessListener { result ->
                        onResult(result)
                        translator.close()
                    }
                    .addOnFailureListener { error ->
                        onResult("Translation failed: ${error.localizedMessage}")
                        translator.close()
                    }
            }
            .addOnFailureListener { error ->
                onResult("Model download failed: ${error.localizedMessage}")
                translator.close()
            }
    }

    override fun onStop() {
        super.onStop()
        player?.release()
        player = null
    }
}
