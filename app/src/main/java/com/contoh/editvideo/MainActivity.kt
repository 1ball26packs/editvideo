package com.contoh.editvideo

import android.content.ContentValues
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.Composition
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.slider.RangeSlider
import java.io.File

class MainActivity : AppCompatActivity() {
    private lateinit var player: ExoPlayer
    private lateinit var slider: RangeSlider
    private lateinit var info: TextView
    private lateinit var pickButton: MaterialButton
    private lateinit var saveButton: MaterialButton
    private var source: MediaItem? = null
    private var ready = false

    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        ready = false
        slider.isEnabled = false
        saveButton.isEnabled = false
        source = MediaItem.fromUri(uri).also { player.setMediaItem(it) }
        player.prepare()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        player = ExoPlayer.Builder(this).build()
        val view = PlayerView(this).also { it.player = player }
        info = TextView(this).apply { text = "Pilih video dulu" }
        slider = RangeSlider(this).apply { isEnabled = false }
        pickButton = MaterialButton(this).apply { text = "Pilih Video" }
        saveButton = MaterialButton(this).apply { text = "Potong & Simpan"; isEnabled = false }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(info)
            addView(slider)
            addView(pickButton, LinearLayout.LayoutParams(-1, -2))
            addView(saveButton, LinearLayout.LayoutParams(-1, -2))
        }
        setContentView(root)

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                if (state != Player.STATE_READY || ready) return
                val seconds = player.duration / 1000f
                if (seconds <= 0f) return
                ready = true
                slider.valueFrom = 0f
                slider.valueTo = seconds
                slider.values = listOf(0f, seconds)
                slider.isEnabled = true
                saveButton.isEnabled = true
                showRange()
            }
        })
        slider.addOnChangeListener { s, _, fromUser ->
            if (fromUser) {
                player.seekTo((s.values[s.focusedThumbIndex.coerceAtLeast(0)] * 1000).toLong())
                showRange()
            }
        }
        pickButton.setOnClickListener {
            picker.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly))
        }
        saveButton.setOnClickListener { export() }
    }

    private fun showRange() {
        val (a, b) = slider.values
        info.text = "Mulai %.1f dtk, selesai %.1f dtk".format(a, b)
    }

    private fun export() {
        val item = source ?: return
        val (a, b) = slider.values
        if (b - a < 0.5f) return toast("Potongan terlalu pendek")
        val clipped = item.buildUpon().setClippingConfiguration(
            MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs((a * 1000).toLong())
                .setEndPositionMs((b * 1000).toLong())
                .build()
        ).build()
        val output = File(cacheDir, "hasil.mp4")
        output.delete()
        busy(true)
        player.pause()
        Transformer.Builder(this)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, result: ExportResult) {
                    saveToGallery(output)
                    busy(false)
                }

                override fun onError(composition: Composition, result: ExportResult, e: ExportException) {
                    busy(false)
                    toast("Gagal: ${e.errorCodeName}")
                }
            })
            .build()
            .start(clipped, output.absolutePath)
    }

    private fun saveToGallery(file: File) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, "edit_${System.currentTimeMillis()}.mp4")
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/EditVideo")
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
            contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            toast("Tersimpan di Movies/EditVideo")
        } catch (e: Exception) {
            toast("Gagal menyimpan: ${e.message}")
        }
    }

    private fun busy(on: Boolean) {
        pickButton.isEnabled = !on
        saveButton.isEnabled = !on
        slider.isEnabled = !on
        if (on) {
            info.text = "Memproses..."
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            showRange()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}
