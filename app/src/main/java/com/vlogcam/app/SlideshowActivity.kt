package com.vlogcam.app

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.util.Size
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts

class Media(val uri: Uri, val video: Boolean, val dur: Double = 0.0) { var start = 0.0; var len = 12; var slow = false; var rate = .8
    /** Half speed only for high frame rate footage; ordinary 30fps is eased to 0.8x so it stays smooth. */
    val speed: Double get() = if (slow) rate else 1.0
}
class Chapter(var text: String, val options: List<String> = emptyList(), val shot: String = "", val sec: Int = 12, val slow: Boolean = false) { val media = mutableListOf<Media>() }
class Story(val name: String, val top: Int, val bottom: Int, val lines: List<String>, val tease: String, val shots: List<String> = emptyList())

/** 0.5 for clips of about 50fps and up, otherwise 0.8. */
fun slowRate(c: android.content.Context, u: Uri): Double {
    val r = android.media.MediaMetadataRetriever()
    return try {
        r.setDataSource(c, u)
        val frames = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)!!.toDouble()
        val ms = r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toDouble()
        if (frames * 1000 / ms >= 50) .5 else .8
    } catch (e: Exception) { .8 } finally { r.release() }
}

/** Kept outside the screen so picks survive leaving and coming back. */
object Show {
    var story = -1 // -1 menu, 0 free edit, 1+ template
    var chapters = mutableListOf<Chapter>()
    var shape = 0; var music = 4; var size = 0; var song: Uri? = null
    var teaser = 0; var face = 0
    var back = 0; var backPhoto: Uri? = null
    val backs = listOf("Template colors", "Black", "Rose", "Navy", "Forest", "Gold", "Lavender", "My own picture")
    val faces = listOf("Playfair", "Cinzel", "Poppins", "Great Vibes", "Bebas")
    var production = ""; var prodAt = 0
    const val SDE_FROM = 7
    val stories = listOf(
        Story("Debut", 0xFF3B1F3A.toInt(), 0xFFB76E79.toInt(), listOf("Eighteen years ago, a story began|Once upon a time, there was {name}|Before the gown, there was a little girl", "Little steps, big dreams|She grew, and so did her dreams|Scraped knees and brave hearts", "Friends who became family|The people who stayed|Laughter shared, secrets kept", "The woman she is becoming|Stronger, kinder, braver|Her next chapter starts tonight", "Happy 18th, {name}|Cheers to eighteen, {name}|Shine on, {name}"), "{name} turns eighteen"),
        Story("Kids' Birthday", 0xFF1565C0.toInt(), 0xFFFF8A65.toInt(), listOf("Look who's growing up!|Our little star|Where did the time go?", "Tiny moments, big giggles|Messy faces, happy hearts|Every day is an adventure", "Favorite people, favorite things|The ones who love you most|Playtime is the best time", "Happy Birthday, {name}!|One more candle, {name}!|We love you, {name}!"), "Party time for {name}!"),
        Story("Wedding / Anniversary", 0xFF2E3B32.toInt(), 0xFFA8957A.toInt(), listOf("Before there was us|Two roads, two stories|Once, we were strangers", "Then we met|And everything changed|A hello that stayed", "Every day, choosing each other|Through bright days and hard ones|Home is wherever we are", "{name}, here's to forever|Still us, still yes: {name}|The best is yet to come, {name}"), "{name}: a love story"),
        Story("Graduation", 0xFF0D1B2A.toInt(), 0xFFB8860B.toInt(), listOf("It started with a first day|A small bag and a big dream|Where it all began", "Late nights and small wins|Deadlines, coffee and courage|Every setback taught something", "Those who cheered us on|For the ones who believed|We did not walk alone", "Congratulations, {name}!|You made it, {name}!|Onward, {name}!"), "{name} made it"),
        Story("Christening", 0xFF5B7DB1.toInt(), 0xFFD9E4F5.toInt(), listOf("A little blessing arrived|Our answered prayer|Heaven sent us someone small", "Held with so much love|Tiny hands, full hearts|Surrounded by family", "Welcomed in faith|A day of grace|Blessed and cherished", "God bless you, {name}|Welcome, little {name}|May you always be loved, {name}"), "Celebrating baby {name}"),
        Story("Barkada Travel", 0xFF004D40.toInt(), 0xFFFFB300.toInt(), listOf("Bags packed, no regrets|The plan finally happened|Out of the group chat at last", "Somewhere on the road|Wrong turns, good stories|Are we there yet?", "The views and the chaos|Sunburnt and happy|Food trips and photo dumps", "Until the next trip, {name}|Same crew next time, {name}?|Take us back, {name}"), "{name} hits the road"),
        Story("Wedding", 0xFF000000.toInt(), 0xFF111111.toInt(), listOf("The morning of forever", "Getting ready", "Here comes the moment", "Two hearts, one promise", "Let the celebration begin"), "{name}: today we said yes", listOf("Details: rings, dress, shoes, invitation;6", "Bride and groom preparing, parents helping;10;s", "Processional and first look;15;s", "Vows, rings and the kiss;20", "Reception, toasts, first dance, send-off;15")),
        Story("Debut", 0xFF000000.toInt(), 0xFF111111.toInt(), listOf("Tonight, she is eighteen", "Before the lights", "Her grand entrance", "Eighteen roses, eighteen wishes", "Dance into the night"), "{name} turns eighteen", listOf("Gown, shoes, crown and venue details;6", "Hair and makeup, quiet moments;10;s", "Entrance and cotillion;15;s", "Roses, candles and messages;20", "Party floor and group shots;15")),
        Story("Birthday", 0xFF000000.toInt(), 0xFF111111.toInt(), listOf("Today is all about you", "The star arrives", "Games and giggles", "Make a wish", "Thank you for celebrating"), "It's {name}'s day", listOf("Decorations, cake and gifts;6", "Celebrant and guests arriving;10", "Games, performers, reactions;15", "Cake, candles and singing;15;s", "Family photos and goodbyes;10")),
        Story("Christening", 0xFF000000.toInt(), 0xFF111111.toInt(), listOf("A day of blessing", "Little one, big love", "Water and light", "Our chosen guardians", "Gathered in joy"), "Welcome, {name}", listOf("Church, gown and candle details;6", "Baby with parents;10;s", "The baptism rite;20", "Godparents with baby;10", "Reception and family;15")),
        Story("Corporate Event", 0xFF000000.toInt(), 0xFF111111.toInt(), listOf("It starts today", "The room fills", "Ideas on stage", "Moments of recognition", "Until next time"), "{name}: highlights", listOf("Venue, signage, registration;6", "Guests arriving and networking;10", "Speakers and audience reactions;20", "Awards or launch reveal;15;s", "Group photo and closing;10")))
}

class SlideshowActivity : Screen() {
    private var target: Chapter? = null
    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        uris.forEach { u ->
            val video = contentResolver.getType(u)?.startsWith("video") == true
            var dur = 0.0
            if (video) android.media.MediaMetadataRetriever().apply {
                try { setDataSource(this@SlideshowActivity, u); dur = (extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong() ?: 0L) / 1000.0 }
                catch (e: Exception) {} finally { release() }
            }
            if (!video || dur >= 1) target?.let { c -> c.media.add(Media(u, video, dur).also {
                if (video) { it.rate = slowRate(this, u); it.len = c.sec; it.slow = c.slow; it.start = maxOf(0.0, (dur - c.sec * it.speed) / 2) } }) }
        }
        draw()
    }
    private val pickSong = registerForActivityResult(ActivityResultContracts.OpenDocument()) { Show.song = it; draw() }

    private val pickBack = registerForActivityResult(ActivityResultContracts.OpenDocument()) { if (it != null) Show.backPhoto = it; draw() }

    override fun onRestart() { super.onRestart(); draw() }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (Show.story < 0) finish() else { Show.story = -1; draw() } }
        })
        draw()
    }

    private fun open(n: Int) {
        Show.story = n
        Show.chapters = if (n == 0) mutableListOf(Chapter("")) else Show.stories[n - 1].let { s -> s.lines.mapIndexed { i, l ->
            val o = l.split("|"); val p = s.shots.getOrNull(i)?.split(";")
            Chapter(o[0], o, p?.get(0) ?: "", p?.get(1)?.toInt() ?: 12, p != null && p.size > 2)
        } }.toMutableList()
        Show.back = if (n >= Show.SDE_FROM) 1 else 0
        if (n >= Show.SDE_FROM) Show.face = 1
        draw()
    }

    private fun draw() {
        val root = findViewById<android.view.ViewGroup>(android.R.id.content)
        val y = (root.getChildAt(0) as? ScrollView)?.scrollY ?: 0
        val ink = getColor(R.color.ink); val card = getColor(R.color.card)
        if (Show.story < 0) page("Slideshow", "Free edit or a guided story") {
            put(pill("Free Edit", getColor(R.color.accent), getColor(R.color.on)) { open(0) })
            heading("Templates")
            Show.stories.forEachIndexed { i, s ->
                if (i == Show.SDE_FROM - 1) heading("Same Day Edit")
                put(pill(s.name, card, ink) { open(i + 1) })
            }
        } else page(if (Show.story == 0) "Free Edit" else Show.stories[Show.story - 1].name, "Add photos and videos. Tap a video to trim it.") {
            if (Show.story > 0) put(field("show-name", "Name (celebrant, couple or group)"))
            Show.chapters.forEach { c ->
                if (Show.story > 0) heading("Part ${Show.chapters.indexOf(c) + 1}")
                if (c.shot.isNotEmpty()) put(label("Shot: ${c.shot}. About ${c.sec}s per video" + if (c.slow) ", slow motion" else "", 13f, ink))
                if (c.shot.isNotEmpty()) put(pill("\u25CF Film with shot guide", getColor(R.color.accent), getColor(R.color.on)) {
                    startActivity(android.content.Intent(context, GuideCameraActivity::class.java).putExtra("chapter", Show.chapters.indexOf(c)))
                })
                c.media.forEachIndexed { i, m -> put(row(c, i, m), 6) }
                put(pill("+ Add photos / videos", card, ink) { target = c; pickMedia.launch(androidx.activity.result.PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)) })
                if (Show.story > 0) {
                    val box = EditText(context)
                    put(drop("Story text", c.options + "My own words", c.options.indexOf(c.text).let { if (it < 0) c.options.size else it }) {
                        if (it < c.options.size && c.options[it] != c.text) box.setText(c.options[it])
                    }, 12)
                    put(box.apply {
                    setText(c.text); setTextColor(ink); typeface = font(); textSize = 15f
                    addTextChangedListener(object : android.text.TextWatcher {
                        override fun afterTextChanged(s: android.text.Editable) { c.text = s.toString() }
                        override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, n: Int) {}
                        override fun onTextChanged(s: CharSequence, a: Int, b: Int, n: Int) {}
                    })
                    }, 2)
                }
            }
            heading("Finish")
            put(EditText(context).apply {
                hint = "Production name"; setText(Show.production); setTextColor(ink); setHintTextColor(ink and 0x88FFFFFF.toInt())
                addTextChangedListener(object : android.text.TextWatcher {
                    override fun afterTextChanged(s: android.text.Editable) { Show.production = s.toString().trim() }
                    override fun beforeTextChanged(s: CharSequence, a: Int, b: Int, n: Int) {}
                    override fun onTextChanged(s: CharSequence, a: Int, b: Int, n: Int) {}
                })
            })
            put(drop("Show production name", listOf("Don't show", "At the start", "At the end", "Both"), Show.prodAt) { Show.prodAt = it })
            put(drop("Text font", Show.faces, Show.face) { Show.face = it })
            put(drop("Text size", listOf("Small", "Medium", "Large"), Show.size) { Show.size = it })
            put(drop("Video shape", listOf("Landscape 16:9", "Portrait 9:16"), Show.shape) { if (Show.shape != it) { Show.shape = it; draw() } })
            if (Show.shape == 0) put(drop("Also make a portrait teaser", listOf("No teaser", "30 seconds", "60 seconds"), Show.teaser) { Show.teaser = it })
            if (Show.story > 0) {
                put(drop("Text background", Show.backs, Show.back) { if (Show.back != it) { Show.back = it; draw() } })
                if (Show.back == 7) put(pill(if (Show.backPhoto == null) "Choose picture" else "Picture chosen. Tap to change", card, ink) { pickBack.launch(arrayOf("image/*")) })
            }
            put(drop("Music", listOf("Warm", "Joyful", "Tender", "My own audio file", "No music"), Show.music) {
                if (Show.music != it) { Show.music = it; draw() }
            })
            if (Show.music == 3) put(pill(if (Show.song == null) "Choose audio file" else "Audio chosen. Tap to change", card, ink) { pickSong.launch(arrayOf("audio/*")) })
            put(pill("Make slideshow", getColor(R.color.accent), getColor(R.color.on)) {
                val why = when {
                    Show.chapters.all { it.media.isEmpty() } -> "Add at least one photo or video"
                    Show.music == 3 && Show.song == null -> "Choose your audio file"
                    Show.story > 0 && Show.back == 7 && Show.backPhoto == null -> "Choose your background picture"
                    SlideRender.busy -> "A slideshow is still being made"
                    else -> null
                }
                if (why == null) SlideRender.start(applicationContext, getSharedPreferences("vlog", MODE_PRIVATE).getString("show-name", "")!!)
                Toast.makeText(context, why ?: "Making your slideshow. Keep Vlog Cam open or recent.", Toast.LENGTH_LONG).show()
            }, 20)
        }
        root.post { (root.getChildAt(0) as? ScrollView)?.scrollTo(0, y) }
    }

    private fun row(c: Chapter, i: Int, m: Media) = LinearLayout(this).apply {
        val ink = getColor(R.color.ink); val card = getColor(R.color.card)
        addView(ImageView(context).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            try { setImageBitmap(contentResolver.loadThumbnail(m.uri, Size(200, 200), null)) } catch (e: Exception) {}
        }, LinearLayout.LayoutParams(dp(56), dp(56)))
        addView(pill(if (m.video) "Video ${minOf(m.len.toDouble(), m.dur / m.speed).toInt()}s${if (m.slow) " slow" else ""} \u2702" else "Photo", card, ink) { if (m.video) trim(m) }, LinearLayout.LayoutParams(0, -2, 1f))
        addView(pill("\u2191", card, ink) { if (i > 0) { java.util.Collections.swap(c.media, i, i - 1); draw() } }, LinearLayout.LayoutParams(dp(48), -2))
        addView(pill("\u2715", card, ink) { c.media.removeAt(i); draw() }, LinearLayout.LayoutParams(dp(48), -2))
    }

    private fun trim(m: Media) {
        val video = VideoView(this).apply { setVideoURI(m.uri); setOnPreparedListener { seekTo((m.start * 1000).toInt()) } }
        val from = TextView(this)
        val bar = SeekBar(this)
        fun refresh() {
            bar.max = maxOf(0, (m.dur - m.len * m.speed).toInt()); m.start = minOf(m.start, bar.max.toDouble())
            bar.progress = m.start.toInt(); from.text = "Starts at ${m.start.toInt()}s"
        }
        val length = NumberPicker(this).apply { minValue = 3; maxValue = 30; value = m.len; setOnValueChangedListener { _, _, v -> m.len = v; refresh() } }
        bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar, p: Int, user: Boolean) { if (user) { m.start = p.toDouble(); from.text = "Starts at ${p}s"; video.seekTo(p * 1000) } }
            override fun onStartTrackingTouch(s: SeekBar) {}
            override fun onStopTrackingTouch(s: SeekBar) {}
        })
        refresh()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(8), dp(16), 0)
            addView(CheckBox(context).apply { text = "Slow motion"; isChecked = m.slow; setOnCheckedChangeListener { _, on -> m.slow = on; refresh() } })
            addView(video, LinearLayout.LayoutParams(-1, dp(220))); addView(from); addView(bar)
            addView(label("Seconds to keep", 12f, getColor(R.color.ink))); addView(length, LinearLayout.LayoutParams(-1, dp(110)))
        }
        AlertDialog.Builder(this).setTitle("Trim video").setView(box).setPositiveButton("Done", null).setOnDismissListener { draw() }.show()
    }
}
