package com.animedub.player

import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import com.google.mlkit.common.model.DownloadConditions
import android.widget.TextView
import android.widget.EditText

class MainActivity : AppCompatActivity() {

    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView

    private val videoPicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            uri?.let {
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

        playerView = PlayerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        layout.addView(selectButton)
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
