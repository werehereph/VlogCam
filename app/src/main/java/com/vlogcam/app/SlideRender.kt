package com.vlogcam.app

import android.content.Context
import android.graphics.*
import android.media.*
import android.net.Uri
import android.text.*
import android.widget.Toast
import androidx.media3.common.*
import androidx.media3.common.audio.*
import androidx.media3.effect.*
import androidx.media3.transformer.*
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

private const val RATE = 44100
private class Cut(val media: Media?, val text: String, val from: Double, val to: Double)

object SlideRender {
    @Volatile var busy = false

    fun start(c: Context, name: String) {
        busy = true
        // copy the choices so later edits do not change the video being made
        val story = Show.story; val face = Show.face; val textSize = listOf(56f, 72f, 92f)[Show.size]; val production = Show.production; val prodAt = if (production.isEmpty()) 0 else Show.prodAt; val sde = story >= Show.SDE_FROM; val back = Show.back; val backPhoto = Show.backPhoto; val teaser = if (Show.shape == 0) Show.teaser * 30 else 0; val shape = Show.shape; val music = Show.music; val song = Show.song
        val chapters = Show.chapters.map { ch -> ch.text.replace("{name}", name).trim() to ch.media.map { m -> Media(m.uri, m.video, m.dur).also { it.start = m.start; it.len = m.len; it.slow = m.slow; it.rate = m.rate } } }
        fun run(secs: Int) { Thread {
            val dir = File(c.cacheDir, "show").apply { deleteRecursively(); mkdirs() }
            try {
                val wide = shape == 0 && secs == 0
                val w = if (wide) 1920 else 1080; val h = if (wide) 1080 else 1920
                var beat = 60.0 / listOf(80, 120, 70, 120, 120)[music]; var offset = 0.0
                var track = ShortArray(0)
                if (music == 3) {
                    track = decode(c, song!!)
                    val found = beats(track); beat = found.first; offset = found.second
                }
                // every cut lands on a beat
                val cuts = mutableListOf<Cut>(); var count = 0
                fun add(m: Media?, text: String, n: Int) {
                    val a = (count * beat * 30).roundToInt() / 30.0; count += n
                    cuts.add(Cut(m, text, a, (count * beat * 30).roundToInt() / 30.0))
                }
                val still = maxOf(2, (3.5 / beat).roundToInt())
                if (secs == 0 && (prodAt == 1 || prodAt == 3)) add(null, "$production\npresents", still)
                if (secs == 0) chapters.forEach { (text, list) ->
                    if (list.isEmpty()) return@forEach
                    if (story > 0 && text.isNotEmpty()) add(null, text, still)
                    list.forEach { m ->
                        if (!m.video) add(m, "", still) else {
                            val speed = m.speed
                            var n = ceil(minOf(m.len.toDouble(), m.dur / speed) / beat).toInt()
                            while (n > 1 && n * beat > minOf(30.0, (m.dur - m.start) / speed)) n--
                            add(m, "", n)
                        }
                    }
                }
                else {
                    // teaser: opening line, an even spread of the media, closing line
                    val all = chapters.flatMap { it.second }
                    val cardBeats = maxOf(2, (2.5 / beat).roundToInt())
                    val open = if (story > 0) Show.stories[story - 1].tease.replace("{name}", name) else ""
                    val close = if (story > 0) chapters.last().first else ""
                    val room = (secs / beat).toInt() - cardBeats * (listOf(open, close).count { it.isNotBlank() } + if (prodAt >= 2) 1 else 0)
                    val k = minOf(all.size, room / maxOf(1, (2.0 / beat).roundToInt()))
                    val most = maxOf(1, (4.0 / beat).toInt())
                    if (open.isNotBlank()) add(null, open, cardBeats)
                    for (i in 0 until k) {
                        val m = all[i * all.size / k]
                        var n = minOf(most, room / k + if (i < room % k) 1 else 0)
                        if (m.video) n = maxOf(1, minOf(n, ((m.dur - m.start) / m.speed / beat).toInt()))
                        add(m, "", n)
                    }
                    if (close.isNotBlank()) add(null, close, cardBeats)
                }
                if (prodAt >= 2) add(null, "A $production\nproduction", still)
                val total = cuts.last().to
                var photo = 0
                val audio = listOf<AudioProcessor>(
                    ChannelMixingAudioProcessor().apply { putChannelMixingMatrix(ChannelMixingMatrix.create(1, 2)); putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2)) },
                    SonicAudioProcessor().apply { setOutputSampleRateHz(RATE) })
                val items = cuts.mapIndexed { i, cut ->
                    val m = cut.media; val len = cut.to - cut.from
                    var first = -1L
                    fun at(t: Long): Float { if (first < 0 || t < first) first = t; return ((t - first) / 1e6).toFloat() }
                    val fade = RgbMatrix { t, _ ->
                        val s = at(t); val a = minOf(1f, s / .4f, maxOf(0f, len.toFloat() - s) / .4f)
                        floatArrayOf(a, 0f, 0f, 0f, 0f, a, 0f, 0f, 0f, 0f, a, 0f, 0f, 0f, 0f, 1f)
                    }
                    val leak = RgbMatrix { t, _ ->
                        val s = at(t); val k = maxOf(0f, 1f - minOf(s, len.toFloat() - s) / .35f)
                        floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, .9f * k, .5f * k, .15f * k, 1f)
                    }
                    val change = if (sde && m != null) leak else fade
                    val effects = mutableListOf<Effect>(Presentation.createForWidthAndHeight(w, h, if (secs > 0 && m?.video == true) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT))
                    if (m != null && m.video) {
                        val speed = m.speed.toFloat()
                        val sound = mutableListOf<AudioProcessor>()
                        if (m.slow) { effects.add(SpeedChangeEffect(speed)); sound.add(SonicAudioProcessor().apply { setSpeed(speed) }) }
                        sound.addAll(listOf(
                            ChannelMixingAudioProcessor().apply { putChannelMixingMatrix(ChannelMixingMatrix.create(1, 2)); putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2)) },
                            SonicAudioProcessor().apply { setOutputSampleRateHz(RATE) }))
                        effects.add(change)
                        val clip = MediaItem.ClippingConfiguration.Builder().setStartPositionMs((m.start * 1000).toLong()).setEndPositionMs((minOf(m.dur, m.start + len * speed) * 1000).toLong()).build()
                        EditedMediaItem.Builder(MediaItem.Builder().setUri(m.uri).setClippingConfiguration(clip).build()).setEffects(Effects(sound, effects)).build()
                    } else {
                        val file = File(dir, "$i.jpg")
                        val bmp = if (m == null) card(cut.text, w, h, Show.stories[maxOf(0, story - 1)], typeface(c, face), if (story == 0) 1 else back, textSize, if (back == 7) backPhoto else null, c) else frame(c, m.uri, w, h)
                        file.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }; bmp.recycle()
                        if (m != null) {
                            val zoomIn = photo++ % 2 == 0
                            effects.add(MatrixTransformation { t ->
                                val p = (at(t) / len.toFloat()).coerceIn(0f, 1f)
                                val z = 1f + .12f * (if (zoomIn) p else 1f - p)
                                Matrix().apply { setScale(z, z) }
                            })
                        }
                        effects.add(change)
                        EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(file))).setDurationUs((len * 1e6).roundToLong()).setFrameRate(30).setEffects(Effects(emptyList(), effects)).build()
                    }
                }
                val sequences = mutableListOf(EditedMediaItemSequence(items))
                if (music != 4) {
                    if (music != 3) track = synth(music, beat, total)
                    val wav = File(dir, "music.wav")
                    write(wav, track, (offset * RATE).toInt(), total, cuts.filter { it.media?.video == true })
                    sequences.add(EditedMediaItemSequence(listOf(EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(wav))).setEffects(Effects(audio, emptyList())).build())))
                }
                val show = Composition.Builder(sequences).experimentalSetForceAudioTrack(true)
                    .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL).build()
                val out = File(dir, "out.mp4")
                android.os.Handler(c.mainLooper).post {
                    try {
                        Transformer.Builder(c).addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, result: ExportResult) { save(c, out, secs > 0) { if (secs == 0 && teaser > 0) run(teaser) else { busy = false }; Unit } }
                            override fun onError(composition: Composition, result: ExportResult, e: ExportException) { done(c, "Slideshow failed (${e.errorCodeName})") }
                        }).build().start(show, out.path)
                    } catch (e: Exception) { done(c, "Slideshow failed (${e.javaClass.simpleName})") }
                }
            } catch (e: Throwable) { android.os.Handler(c.mainLooper).post { done(c, "Slideshow failed (${e.javaClass.simpleName})") } }
        }.start() }
        run(0)
    }

    private fun done(c: Context, message: String) { busy = false; Toast.makeText(c, message, Toast.LENGTH_LONG).show() }

    private fun save(c: Context, file: File, short: Boolean, next: () -> Unit) = Thread {
        var uri: Uri? = null
        val ok = try {
            uri = Saver.newVideo(c, "VlogCam-${if (short) "Teaser" else "Slideshow"}-${System.currentTimeMillis()}.mp4")!!
            c.contentResolver.openOutputStream(uri!!)!!.use { o -> file.inputStream().use { it.copyTo(o) } }
            Saver.publish(c, uri!!); true
        } catch (e: Exception) { uri?.let { c.contentResolver.delete(it, null, null) }; false }
        android.os.Handler(c.mainLooper).post {
            Toast.makeText(c, if (!ok) "Could not save the video" else if (short) "Teaser saved in Movies/VlogCam" else "Slideshow saved in Movies/VlogCam", Toast.LENGTH_LONG).show()
            if (ok) next() else { busy = false }
            Unit
        }
    }.start()

    /** The whole photo over a blurred, filled copy of itself. */
    private fun frame(c: Context, u: Uri, w: Int, h: Int): Bitmap {
        val src = load(c, u)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val canvas = Canvas(out); val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        fun place(s: Float, cw: Int, ch: Int) = RectF((cw - src.width * s) / 2, (ch - src.height * s) / 2, (cw + src.width * s) / 2, (ch + src.height * s) / 2)
        var soft = src
        // shrink in halves so no detail turns into blocks, then smooth it
        while (soft.width / 2 >= w / 6 && soft.height / 2 >= h / 6) soft = Bitmap.createScaledBitmap(soft, soft.width / 2, soft.height / 2, true)
        val small = Bitmap.createBitmap(w / 6, h / 6, Bitmap.Config.ARGB_8888)
        Canvas(small).drawBitmap(soft, null, place(maxOf(small.width.toFloat() / src.width, small.height.toFloat() / src.height), small.width, small.height), paint)
        blur(small, 8)
        canvas.drawBitmap(small, null, Rect(0, 0, w, h), paint); canvas.drawColor(0x55000000)
        canvas.drawBitmap(src, null, place(minOf(w.toFloat() / src.width, h.toFloat() / src.height), w, h), paint)
        src.recycle(); return out
    }

    private fun load(c: Context, u: Uri): Bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, u)) { d, info, _ ->
        d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val s = minOf(1f, 2200f / maxOf(info.size.width, info.size.height))
        d.setTargetSize((info.size.width * s).toInt(), (info.size.height * s).toInt())
    }

    /** Three box-blur passes each way, which looks like a smooth lens blur. */
    private fun blur(b: Bitmap, r: Int) {
        val w = b.width; val h = b.height
        val p = IntArray(w * h); b.getPixels(p, 0, w, 0, 0, w, h)
        val line = IntArray(maxOf(w, h))
        fun pass(start: Int, step: Int, n: Int) {
            for (i in 0 until n) line[i] = p[start + i * step]
            var red = 0; var green = 0; var blue = 0
            fun add(i: Int, sign: Int) { val x = line[i.coerceIn(0, n - 1)]; red += sign * Color.red(x); green += sign * Color.green(x); blue += sign * Color.blue(x) }
            for (i in -r..r) add(i, 1)
            val d = 2 * r + 1
            for (i in 0 until n) { p[start + i * step] = Color.rgb(red / d, green / d, blue / d); add(i + r + 1, 1); add(i - r, -1) }
        }
        repeat(3) { for (y in 0 until h) pass(y * w, 1, w); for (x in 0 until w) pass(x, w, h) }
        b.setPixels(p, 0, w, 0, 0, w, h)
    }

    private fun card(text: String, w: Int, h: Int, s: Story, font: Typeface, back: Int, size: Float, photo: Uri?, c: Context): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val canvas = Canvas(out)
        val colors = listOf(s.top.toLong() to s.bottom.toLong(), 0xFF000000 to 0xFF222222, 0xFF6D2E46 to 0xFFC98A9A, 0xFF0B132B to 0xFF3A506B,
            0xFF1B3A2F to 0xFF52796F, 0xFF5C4300 to 0xFFC9A227, 0xFF4A3B6B to 0xFFA593C9)
        val pair = colors.getOrElse(back) { colors[0] }
        canvas.drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, w.toFloat(), h.toFloat(), pair.first.toInt(), pair.second.toInt(), Shader.TileMode.CLAMP) })
        if (photo != null) {
            val src = load(c, photo)
            val k = maxOf(w.toFloat() / src.width, h.toFloat() / src.height)
            canvas.drawBitmap(src, null, RectF((w - src.width * k) / 2, (h - src.height * k) / 2, (w + src.width * k) / 2, (h + src.height * k) / 2), Paint(Paint.FILTER_BITMAP_FLAG))
            canvas.drawColor(0x66000000); src.recycle()
        }
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textSize = size; typeface = font; setShadowLayer(8f, 0f, 3f, 0x88000000.toInt())
        }
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, w - 200).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
        canvas.translate(100f, (h - layout.height) / 2f); layout.draw(canvas)
        return out
    }

    /** Fonts ship inside the app, so the chosen one looks the same on every phone. */
    private fun typeface(c: Context, i: Int): Typeface =
        if (i == 2) c.font(true) else Typeface.createFromAsset(c.assets, "fonts/" + listOf("playfair", "cinzel", "", "script", "bebas")[i] + ".ttf")

    /** Original music made on the phone: a chord arpeggio with a soft drum on each beat. */
    private fun synth(style: Int, beat: Double, total: Double): ShortArray {
        val chords = listOf(listOf(0, 4, 7, 12), listOf(7, 11, 14, 19), listOf(9, 12, 16, 21), listOf(5, 9, 12, 17))
        val root = listOf(220.0, 261.6, 196.0)[style]
        return ShortArray((total * RATE).toInt() + 1) { i ->
            val t = i.toDouble() / RATE; val b = t / beat
            val chord = chords[(b / 4).toInt() % 4]
            val half = (b * 2).toInt(); val age = (b * 2 - half) * beat / 2
            val f = root * 2.0.pow(chord[half % 4] / 12.0)
            val note = sin(2 * PI * f * age) * exp(-age * 4) * minOf(1.0, age * 200)
            val pad = chord.take(3).sumOf { sin(2 * PI * root / 2 * 2.0.pow(it / 12.0) * t) } / 3
            val since = (b - b.toInt()) * beat
            val kick = sin(2 * PI * 60 * since) * exp(-since * 18)
            ((note * .4 + pad * .2 + kick * .35) * 22000).toInt().toShort()
        }
    }

    /** Any audio file to mono 44.1 kHz, up to six minutes. */
    private fun decode(c: Context, u: Uri): ShortArray {
        val ex = MediaExtractor().apply { setDataSource(c, u, null) }
        val index = (0 until ex.trackCount).first { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio") }
        var format = ex.getTrackFormat(index); ex.selectTrack(index)
        val codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME)!!)
        codec.configure(format, null, null, 0); codec.start()
        val out = ShortArray(RATE * 360); var size = 0; var pos = 0.0; var ended = false
        val info = MediaCodec.BufferInfo()
        while (size < out.size) {
            if (!ended) {
                val i = codec.dequeueInputBuffer(5000)
                if (i >= 0) {
                    val n = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (n < 0) { codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); ended = true }
                    else { codec.queueInputBuffer(i, 0, n, ex.sampleTime, 0); ex.advance() }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 5000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) format = codec.outputFormat
            if (o < 0) continue
            val data = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
            val channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val step = format.getInteger(MediaFormat.KEY_SAMPLE_RATE).toDouble() / RATE
            val frames = info.size / 2 / channels
            while (pos < frames && size < out.size) { out[size++] = data.get(pos.toInt() * channels); pos += step }
            pos -= frames
            codec.releaseOutputBuffer(o, false)
            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) break
        }
        codec.stop(); codec.release(); ex.release()
        check(size > RATE * 5) { "audio too short" }
        return out.copyOf(size)
    }

    /** Estimates seconds per beat and where the first beat falls, from jumps in loudness. */
    private fun beats(a: ShortArray): Pair<Double, Double> {
        val energy = FloatArray(a.size / 441) { i -> var s = 0f; for (j in 0 until 441) s += abs(a[i * 441 + j].toInt()); s }
        val hit = FloatArray(energy.size) { if (it == 0) 0f else maxOf(0f, energy[it] - energy[it - 1]) }
        fun match(lag: Int): Float { var s = 0f; for (i in 0 until hit.size - lag) s += hit[i] * hit[i + lag]; return s }
        val rough = (40..85).maxByOrNull { match(it) }!!
        // measuring across eight beats gives a finer tempo, so cuts drift less
        val period = (rough * 8 - 4..rough * 8 + 4).maxByOrNull { match(it) }!! / 8.0
        val first = (0 until rough).maxByOrNull { o -> var s = 0f; var x = o.toDouble(); while (x < hit.size) { s += hit[x.toInt()]; x += period }; s }!!
        return period / 100 to first / 100.0
    }

    /** Loops the track to length, lowers it under videos and fades it out. */
    private fun write(file: File, track: ShortArray, from: Int, total: Double, videos: List<Cut>) {
        val n = (total * RATE).toInt()
        val buf = ByteBuffer.allocate(44 + n * 2).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray()).putInt(36 + n * 2).put("WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(1)
            .putInt(RATE).putInt(RATE * 2).putShort(2).putShort(16).put("data".toByteArray()).putInt(n * 2)
        var gain = 1f
        for (i in 0 until n) {
            val t = i.toDouble() / RATE
            val want = if (videos.any { t >= it.from && t < it.to }) .15f else 1f
            gain += (want - gain) * .0002f
            val fade = minOf(1.0, (total - t) / 2).toFloat()
            buf.putShort((track[(from + i) % track.size] * gain * fade).toInt().toShort())
        }
        file.writeBytes(buf.array())
    }
}
