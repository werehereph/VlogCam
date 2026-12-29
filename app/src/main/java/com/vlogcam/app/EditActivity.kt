package com.vlogcam.app

import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import org.json.JSONObject

/** Edit one video, edit 2 to 15 clips, or record a reaction. */
class EditActivity : Screen() {
    private val prefs by lazy { getSharedPreferences("vlog", MODE_PRIVATE) }
    private val styles = listOf("classic", "alternate", "buildup", "burst", "full")
    private var working = false
    private var picked: List<Uri> = emptyList()
    private var status: TextView? = null

    private val one = registerForActivityResult(ActivityResultContracts.GetContent()) { if (it != null) keep(listOf(it)) }
    private val many = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        if (it.size in 2..15) keep(it) else if (it.isNotEmpty()) say("Pick 2 to 15 videos.")
    }
    private val react = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val screen = if (wide()) ReactionLandscapeActivity::class.java else ReactionActivity::class.java
            startActivity(Intent(this, screen).setData(uri).putExtra("cfg", reactCfg()))
        }
    }

    private fun keep(uris: List<Uri>) { picked = uris; showPicked() }
    private fun showPicked() {
        status?.text = when (picked.size) { 0 -> "Nothing picked yet"; 1 -> "1 video picked"; else -> "${picked.size} videos picked" }
    }
    override fun onSaveInstanceState(out: Bundle) { super.onSaveInstanceState(out); out.putParcelableArrayList("picked", ArrayList(picked)) }

    private fun say(t: String) = Toast.makeText(this, t, Toast.LENGTH_LONG).show()
    private fun wide() = prefs.getInt("reactShape", 0) == 1

    private fun reactCfg(): String {
        fun hex(i: Int) = "#%06X".format(inks[i].second and 0xFFFFFF)
        val handle = prefs.getString("handle", "")!!.trim()
        return JSONObject().put("text", prefs.getString("text-react", ""))
            .put("footer", if (handle.startsWith("@")) "Follow $handle" else handle)
            .put("textColor", hex(prefs.getInt("ink", 0))).put("bgColor", hex(prefs.getInt("bar", 1)))
            .put("bgOpacity", prefs.getInt("opacity", 40))
            .put("layout", if (wide()) "w" else "p").put("react", if (prefs.getInt("reactLook", 0) == 1) "pip" else "split").toString()
    }

    private fun info(u: Uri, key: Int): Long {
        val r = MediaMetadataRetriever()
        return try { r.setDataSource(this, u); r.extractMetadata(key)?.toLong() ?: 0L } catch (e: Exception) { 0L } finally { r.release() }
    }

    private fun make(uris: List<Uri>, cut: Boolean) {
        if (working) return say("Still making the last video")
        val lengths = uris.map { info(it, MediaMetadataRetriever.METADATA_KEY_DURATION) }
        if (lengths.any { it < 500L }) return say("One of those videos can't be read. Pick another.")
        var sideways = info(uris[0], MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH) > info(uris[0], MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        if (info(uris[0], MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L) sideways = !sideways
        val shape = if (cut) prefs.getInt("editShape", 0) else if (sideways) 1 else 0
        val style = styles[prefs.getInt("style", 0)]
        val target = listOf(15, 30, 60)[prefs.getInt("editLength", 1)] * 1000L
        val n = uris.size
        val clips = ArrayList<Clip>()
        if (!cut || style == "full") uris.forEachIndexed { i, u -> clips.add(Clip(u, lengths[i], false, 0L, lengths[i])) }
        else {
            val count = when (style) {
                "alternate" -> maxOf(n, (target / 2500L).toInt())
                "buildup" -> maxOf(n * 2, (target / 2500L).toInt())
                "burst" -> maxOf(n, (target / 800L).toInt())
                else -> n
            }
            val rounds = (count + n - 1) / n
            for (k in 0 until count) {
                val i = k % n
                val weight = if (style == "buildup") 1.5 - k.toDouble() / (count - 1) else 1.0
                val len = minOf((target * weight / count).toLong(), lengths[i])
                clips.add(Clip(uris[i], lengths[i], false, (lengths[i] - len) * (k / n + 1) / (rounds + 1), len))
            }
        }
        working = true
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        say("Making your video. Keep the app open.")
        val cfg = JSONObject().put("layout", if (shape == 1) "w" else "p").put("out", "edit.mp4").put("text", prefs.getString(if (cut) "text-many" else "text-one", ""))
        StoryJoiner(applicationContext, cfg).join(clips) { out ->
            working = false
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            say(if (out != null) "Saved in Movies/VlogCam" else "The video could not be made. Try other videos.")
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        @Suppress("DEPRECATION")
        picked = state?.getParcelableArrayList<Uri>("picked") ?: emptyList()
        val ink = getColor(R.color.ink); val card = getColor(R.color.card); val bg = getColor(R.color.bg)
        val which = intent.getStringExtra("page")
        val title = when (which) { "many" -> "Edit multiple clips"; "react" -> "Reaction video"; else -> "Edit one video" }
        val help = if (which == "react") "Type your text, then pick your video. Your handle is added for you."
            else "Pick your video first, add your text, then tap Proceed. Your handle is added for you."
        page(title, help) {
            fun choose(key: String, name: String, names: List<String>, def: Int = 0) =
                put(drop(name, names, prefs.getInt(key, def)) { prefs.edit().putInt(key, it).apply() })
            fun words(step: Int) {
                heading("$step. Text on the video")
                put(field("text-$which", "Type your text").clearable(), 0)
            }
            fun files(button: String, open: () -> Unit) {
                put(pill(button, card, ink) { open() })
                status = label("", 13f, ink).also { put(it, 4) }
                showPicked()
            }
            fun proceed(cut: Boolean) = put(pill("Proceed", getColor(R.color.accent), getColor(R.color.on)) {
                if (picked.isEmpty()) say(if (cut) "Pick your videos first." else "Pick your video first.") else make(picked, cut)
            }, 24)
            when (which) {
                "many" -> {
                    heading("1. Pick your clips")
                    files("Pick 2 to 15 videos") { many.launch("video/*") }
                    words(2)
                    heading("3. Choose the style")
                    choose("style", "Clip style", listOf("Classic", "Alternate", "Build up", "Burst", "Full"))
                    choose("editLength", "Length", listOf("15 seconds", "30 seconds", "60 seconds"), 1)
                    choose("editShape", "Video shape", listOf("Portrait", "Landscape"))
                    proceed(true)
                }
                "react" -> {
                    words(1)
                    heading("2. Choose the layout")
                    choose("reactShape", "Phone position", listOf("Upright", "Sideways"))
                    choose("reactLook", "Layout", listOf("Stacked or side by side", "Face in a circle"))
                    heading("3. Pick what to react to")
                    put(pill("Pick a video", getColor(R.color.accent), getColor(R.color.on)) { react.launch("video/*") })
                    val link = field("reactUrl", "Or paste a YouTube or web link")
                    put(link.clearable())
                    put(pill("React to this link", card, ink) {
                        val url = link.text.toString().trim()
                        if (url.startsWith("https://")) startActivity(Intent(context, LinkReactionActivity::class.java).putExtra("url", url).putExtra("cfg", reactCfg()))
                        else say("Paste a link that starts with https://")
                    })
                }
                else -> {
                    heading("1. Pick your video")
                    files("Pick a video") { one.launch("video/*") }
                    words(2)
                    proceed(false)
                }
            }
        }
    }
}
