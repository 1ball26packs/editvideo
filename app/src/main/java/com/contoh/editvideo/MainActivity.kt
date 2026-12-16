package com.contoh.editvideo

import android.content.ContentValues
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.style.AbsoluteSizeSpan
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ScrollView
import android.widget.Spinner
import androidx.activity.result.contract.ActivityResultContracts.GetContent
import androidx.media3.common.Effect
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import com.google.common.collect.ImmutableList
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
    private var music: Uri? = null
    private lateinit var ratio: Spinner
    private lateinit var speed: Spinner
    private lateinit var caption: EditText
    private lateinit var gray: CheckBox
    private lateinit var replaceAudio: CheckBox
    private lateinit var musicButton: MaterialButton

    private val musicPicker = registerForActivityResult(GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        music = uri
        musicButton.text = "Musik dipilih (tekan untuk hapus)"
    }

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
        saveButton = MaterialButton(this).apply { text = "Simpan Video"; isEnabled = false }

        ratio = spinner("Rasio asli", "9:16 (Status/Reels)", "1:1", "16:9")
        speed = spinner("Kecepatan normal", "Lambat 0,5x", "Cepat 1,5x", "Cepat 2x")
        caption = EditText(this).apply { hint = "Teks di video (opsional)" }
        gray = CheckBox(this).apply { text = "Hitam putih" }
        replaceAudio = CheckBox(this).apply { text = "Musik mengganti suara asli" }
        musicButton = MaterialButton(this).apply { text = "Pilih Musik" }
        musicButton.setOnClickListener {
            if (music == null) musicPicker.launch("audio/*")
            else { music = null; musicButton.text = "Pilih Musik" }
        }
        val options = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            listOf(ratio, speed, caption, gray, musicButton, replaceAudio).forEach { addView(it) }
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 32, 32, 32)
            addView(view, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(info)
            addView(slider)
            addView(ScrollView(context).apply { addView(options) }, LinearLayout.LayoutParams(-1, 0, 1f))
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

    private fun spinner(vararg items: String) = Spinner(this).also {
        it.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, items)
        it.minimumHeight = 120
    }

    private fun buildComposition(clipped: MediaItem): Composition {
        val video = mutableListOf<Effect>()
        val audio = mutableListOf<AudioProcessor>()

        val crop = Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        video += when (ratio.selectedItemPosition) {
            1 -> Presentation.createForWidthAndHeight(720, 1280, crop)
            2 -> Presentation.createForWidthAndHeight(720, 720, crop)
            3 -> Presentation.createForWidthAndHeight(1280, 720, crop)
            else -> Presentation.createForHeight(720)
        }
        if (gray.isChecked) video += RgbFilter.createGrayscaleFilter()

        val text = caption.text.toString().trim()
        if (text.isNotEmpty()) {
            val styled = SpannableString(text)
            styled.setSpan(AbsoluteSizeSpan(48), 0, text.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            val position = OverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.7f).build()
            val overlay: TextureOverlay = TextOverlay.createStaticTextOverlay(styled, position)
            video += OverlayEffect(ImmutableList.of(overlay))
        }

        if (music != null && replaceAudio.isChecked) {
            val mute = ChannelMixingAudioProcessor()
            mute.putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(0f)))
            mute.putChannelMixingMatrix(ChannelMixingMatrix(2, 2, FloatArray(4)))
            audio += mute
        }

        val factor = floatArrayOf(1f, 0.5f, 1.5f, 2f)[speed.selectedItemPosition]
        if (factor != 1f) {
            video += SpeedChangeEffect(factor)
            audio += SonicAudioProcessor().apply { setSpeed(factor) }
        }

        val main = EditedMediaItem.Builder(clipped).setEffects(Effects(audio, video)).build()
        val sequences = mutableListOf(EditedMediaItemSequence(ImmutableList.of(main)))
        music?.let {
            val track = EditedMediaItem.Builder(MediaItem.fromUri(it)).setRemoveVideo(true).build()
            sequences += EditedMediaItemSequence(ImmutableList.of(track), true)
        }
        val composition = Composition.Builder(sequences)
        if (music != null) composition.experimentalSetForceAudioTrack(true)
        return composition.build()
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
            .start(buildComposition(clipped), output.absolutePath)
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
        musicButton.isEnabled = !on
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
