package com.contoh.editvideo

import android.content.ContentValues
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.Typeface
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.TextureView
import android.view.View
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ProgressBar
import androidx.media3.common.VideoSize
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
    private lateinit var musicPlayer: ExoPlayer
    private lateinit var area: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var texture: TextureView
    private lateinit var overlay: TextView
    private lateinit var info: TextView
    private lateinit var slider: RangeSlider
    private lateinit var caption: EditText
    private lateinit var panel: FrameLayout
    private lateinit var tools: LinearLayout
    private lateinit var progress: ProgressBar
    private lateinit var playButton: MaterialButton
    private lateinit var pickButton: MaterialButton
    private lateinit var saveButton: MaterialButton

    private var source: MediaItem? = null
    private var music: Uri? = null
    private var ready = false
    private var exporting = false
    private var videoRatio = 9f / 16f
    private var ratio = 0
    private var speed = 0
    private var gray = false
    private var replaceAudio = false
    private val accent = Color.parseColor("#7C5CFF")
    private val surface = Color.parseColor("#1C1C24")
    private val handler = Handler(Looper.getMainLooper())

    private val loop = object : Runnable {
        override fun run() {
            if (ready && player.isPlaying) {
                val (a, b) = slider.values
                if (player.currentPosition >= b * 1000) restart()
            }
            handler.postDelayed(this, 50)
        }
    }

    private val picker = registerForActivityResult(PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        ready = false
        saveButton.isEnabled = false
        slider.isEnabled = false
        source = MediaItem.fromUri(uri).also { player.setMediaItem(it) }
        player.prepare()
    }

    private val musicPicker = registerForActivityResult(GetContent()) { uri ->
        if (uri == null) return@registerForActivityResult
        music = uri
        musicPlayer.setMediaItem(MediaItem.fromUri(uri))
        musicPlayer.prepare()
        applyAudio()
        showPanel(3)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(com.google.android.material.R.style.Theme_Material3_Dark_NoActionBar)
        super.onCreate(savedInstanceState)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = surface
        player = ExoPlayer.Builder(this).build()
        musicPlayer = ExoPlayer.Builder(this).build()
        musicPlayer.repeatMode = Player.REPEAT_MODE_ONE

        val title = TextView(this).apply {
            text = "Edit Video"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        }
        pickButton = button("Buka", surface) { picker.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }
        saveButton = button("Simpan", accent) { export() }.apply { isEnabled = false }
        val top = row().apply {
            addView(title, LinearLayout.LayoutParams(0, -2, 1f))
            addView(pickButton)
            addView(saveButton, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(8) })
        }

        texture = TextureView(this)
        overlay = TextView(this).apply {
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            includeFontPadding = false
            maxLines = 1
        }
        stage = FrameLayout(this).apply {
            clipChildren = true
            addView(texture)
            addView(overlay)
            setOnClickListener { togglePlay() }
        }
        area = FrameLayout(this).apply {
            addView(stage)
            addOnLayoutChangeListener { _, l, t, r, b, ol, ot, orr, ob ->
                if (r - l != orr - ol || b - t != ob - ot) post { layoutStage() }
            }
        }
        player.setVideoTextureView(texture)

        progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
        }
        playButton = button("Putar", surface) { togglePlay() }
        info = TextView(this).apply { text = "Tekan Buka untuk memilih video"; setTextColor(Color.LTGRAY) }
        val control = row().apply {
            addView(playButton)
            addView(info, LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(12) })
        }
        slider = RangeSlider(this).apply {
            isEnabled = false
            trackActiveTintList = ColorStateList.valueOf(accent)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
        }
        caption = EditText(this).apply {
            hint = "Ketik teks di sini"
            setSingleLine()
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { overlay.text = s?.toString()?.trim() }
            })
        }
        panel = FrameLayout(this).apply { setPadding(dp(12), 0, dp(12), 0) }
        tools = row().apply { setBackgroundColor(surface) }
        listOf("Potong", "Rasio", "Teks", "Musik", "Laju", "Filter").forEachIndexed { i, name ->
            tools.addView(button(name, surface) { showPanel(i) }.apply {
                textSize = 11f
                setPadding(0, 0, 0, 0)
                minWidth = 0
                minimumWidth = 0
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }

        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.BLACK)
            addView(top)
            addView(area, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(progress, LinearLayout.LayoutParams(-1, dp(8)))
            addView(control)
            addView(panel, LinearLayout.LayoutParams(-1, dp(72)))
            addView(tools)
        })
        showPanel(0)

        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(size: VideoSize) {
                if (size.width == 0 || size.height == 0) return
                videoRatio = size.width * size.pixelWidthHeightRatio / size.height
                layoutStage()
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playButton.text = if (isPlaying) "Jeda" else "Putar"
                if (isPlaying && music != null) {
                    val factor = floatArrayOf(1f, 0.5f, 1.5f, 2f)[speed]
                    var at = ((player.currentPosition - slider.values[0] * 1000) / factor).toLong().coerceAtLeast(0)
                    if (musicPlayer.duration > 0) at %= musicPlayer.duration
                    musicPlayer.seekTo(at)
                    musicPlayer.play()
                } else musicPlayer.pause()
            }

            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED && ready) restart()
                if (state != Player.STATE_READY || ready || player.duration <= 0) return
                ready = true
                val seconds = player.duration / 1000f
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
                player.pause()
                player.seekTo((s.values[s.focusedThumbIndex.coerceAtLeast(0)] * 1000).toLong())
                showRange()
            }
        }
        handler.post(loop)
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun row() = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(8), dp(4))
    }

    private fun button(label: String, color: Int, action: () -> Unit) = MaterialButton(this).apply {
        text = label
        isAllCaps = false
        setTextColor(Color.WHITE)
        backgroundTintList = ColorStateList.valueOf(color)
        setOnClickListener { action() }
    }

    private fun choices(labels: List<String>, selected: Int, pick: (Int) -> Unit): View {
        val list = row()
        labels.forEachIndexed { i, label ->
            list.addView(button(label, if (i == selected) accent else surface) { pick(i) },
                LinearLayout.LayoutParams(-2, -2).apply { marginEnd = dp(8) })
        }
        return HorizontalScrollView(this).apply { addView(list) }
    }

    private fun showPanel(index: Int) {
        if (exporting) return
        panel.removeAllViews()
        (slider.parent as? FrameLayout)?.removeView(slider)
        for (i in 0 until tools.childCount) {
            tools.getChildAt(i).backgroundTintList = ColorStateList.valueOf(if (i == index) accent else surface)
        }
        panel.addView(when (index) {
            0 -> slider
            1 -> choices(listOf("Asli", "9:16", "1:1", "16:9"), ratio) { ratio = it; layoutStage(); showPanel(1) }
            2 -> caption
            3 -> {
                val labels = if (music == null) listOf("Pilih musik")
                    else listOf("Ganti lagu", if (replaceAudio) "Suara asli: mati" else "Suara asli: nyala", "Hapus")
                choices(labels, -1) {
                    when (it) {
                        0 -> musicPicker.launch("audio/*")
                        1 -> replaceAudio = !replaceAudio
                        else -> { music = null; musicPlayer.stop() }
                    }
                    applyAudio()
                    showPanel(3)
                }
            }
            4 -> choices(listOf("1x", "0,5x", "1,5x", "2x"), speed) {
                speed = it
                player.setPlaybackSpeed(floatArrayOf(1f, 0.5f, 1.5f, 2f)[it])
                showPanel(4)
            }
            else -> choices(listOf("Normal", "Hitam putih"), if (gray) 1 else 0) {
                gray = it == 1
                val paint = Paint()
                if (gray) paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
                texture.setLayerType(View.LAYER_TYPE_HARDWARE, paint)
                showPanel(5)
            }
        })
    }

    private fun applyAudio() {
        player.volume = if (music != null && replaceAudio) 0f else 1f
    }

    private fun layoutStage() {
        if (area.width == 0 || area.height == 0) return
        val target = when (ratio) { 1 -> 9f / 16f; 2 -> 1f; 3 -> 16f / 9f; else -> videoRatio }
        var w = area.width
        var h = (w / target).toInt()
        if (h > area.height) { h = area.height; w = (h * target).toInt() }
        stage.layoutParams = FrameLayout.LayoutParams(w, h, Gravity.CENTER)
        var vw = w
        var vh = (w / videoRatio).toInt()
        if (vh < h) { vh = h; vw = (h * videoRatio).toInt() }
        texture.layoutParams = FrameLayout.LayoutParams(vw, vh, Gravity.CENTER)
        val outputHeight = if (ratio == 1) 1280f else 720f
        overlay.setTextSize(TypedValue.COMPLEX_UNIT_PX, 48f * h / outputHeight)
        overlay.layoutParams = FrameLayout.LayoutParams(w, (h * 0.3f).toInt()).apply { topMargin = (h * 0.7f).toInt() }
    }

    private fun togglePlay() {
        if (!ready || exporting) return
        if (player.isPlaying) player.pause() else {
            val (a, b) = slider.values
            if (player.currentPosition < a * 1000 || player.currentPosition >= b * 1000 - 100) {
                player.seekTo((a * 1000).toLong())
            }
            player.play()
        }
    }

    private fun restart() {
        player.seekTo((slider.values[0] * 1000).toLong())
        if (music != null) musicPlayer.seekTo(0)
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

    private fun buildComposition(clipped: MediaItem): Composition {
        val video = mutableListOf<Effect>()
        val audio = mutableListOf<AudioProcessor>()

        val crop = Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP
        video += when (ratio) {
            1 -> Presentation.createForWidthAndHeight(720, 1280, crop)
            2 -> Presentation.createForWidthAndHeight(720, 720, crop)
            3 -> Presentation.createForWidthAndHeight(1280, 720, crop)
            else -> Presentation.createForHeight(720)
        }
        if (gray) video += RgbFilter.createGrayscaleFilter()

        val text = caption.text.toString().trim()
        if (text.isNotEmpty()) {
            val styled = SpannableString(text)
            styled.setSpan(AbsoluteSizeSpan(48), 0, text.length, Spanned.SPAN_INCLUSIVE_EXCLUSIVE)
            val position = OverlaySettings.Builder().setBackgroundFrameAnchor(0f, -0.7f).build()
            val overlay: TextureOverlay = TextOverlay.createStaticTextOverlay(styled, position)
            video += OverlayEffect(ImmutableList.of(overlay))
        }

        if (music != null && replaceAudio) {
            val mute = ChannelMixingAudioProcessor()
            mute.putChannelMixingMatrix(ChannelMixingMatrix(1, 1, floatArrayOf(0f)))
            mute.putChannelMixingMatrix(ChannelMixingMatrix(2, 2, FloatArray(4)))
            audio += mute
        }

        val factor = floatArrayOf(1f, 0.5f, 1.5f, 2f)[speed]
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
        info.text = "%.1f - %.1f dtk (%.1f dtk)".format(a, b, b - a)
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
        exporting = on
        progress.visibility = if (on) View.VISIBLE else View.GONE
        listOf(pickButton, saveButton, playButton).forEach { it.isEnabled = !on }
        for (i in 0 until tools.childCount) tools.getChildAt(i).isEnabled = !on
        panel.visibility = if (on) View.INVISIBLE else View.VISIBLE
        if (on) {
            info.text = "Menyimpan video..."
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            showRange()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun toast(message: String): Unit = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onStop() {
        super.onStop()
        player.pause()
    }

    override fun onDestroy() {
        handler.removeCallbacks(loop)
        player.release()
        musicPlayer.release()
        super.onDestroy()
    }
}
