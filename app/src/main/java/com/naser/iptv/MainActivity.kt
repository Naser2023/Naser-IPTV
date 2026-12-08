package com.naser.iptv

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.ui.PlayerView
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val client = OkHttpClient()
    private val executor = Executors.newSingleThreadExecutor()
    private var baseUrl: HttpUrl? = null
    private var user = ""
    private var pass = ""
    private var player: ExoPlayer? = null
    private var currentType = "live"
    private var selectedCategory = "all"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        findViewById<Button>(R.id.connectButton).setOnClickListener { connect() }
        findViewById<Button>(R.id.liveTab).setOnClickListener { loadSection("live") }
        findViewById<Button>(R.id.moviesTab).setOnClickListener { loadSection("movie") }
        findViewById<Button>(R.id.seriesTab).setOnClickListener { loadSection("series") }
    }

    private fun connect() {
        val raw = findViewById<EditText>(R.id.serverUrl).text.toString().trim().trimEnd('/')
        user = findViewById<EditText>(R.id.username).text.toString().trim()
        pass = findViewById<EditText>(R.id.password).text.toString()
        val parsed = raw.toHttpUrlOrNull()
        val status = findViewById<TextView>(R.id.statusText)

        if (parsed == null || user.isBlank() || pass.isBlank()) {
            status.text = "Enter a valid server URL, username and password."
            return
        }
        baseUrl = parsed
        status.text = "Checking account..."
        findViewById<Button>(R.id.connectButton).isEnabled = false

        requestJson("",
            onSuccess = { json ->
                val info = json.optJSONObject("user_info")
                if (info == null || info.optInt("auth", 0) != 1) {
                    showStatus("Login rejected by provider.")
                } else {
                    runOnUiThread {
                        findViewById<LinearLayout>(R.id.loginPanel).visibility = View.GONE
                        findViewById<LinearLayout>(R.id.contentPanel).visibility = View.VISIBLE
                        status.text = "Connected · ${info.optString("status", "Active")}"
                    }
                    loadSection("live")
                }
            },
            onError = { showStatus("Connection failed: $it") }
        )
    }

    private fun requestJson(action: String, onSuccess: (JSONObject) -> Unit, onError: (String) -> Unit) {
        val base = baseUrl ?: return onError("Missing server URL")
        executor.execute {
            try {
                val builder = base.newBuilder().addPathSegment("player_api.php")
                    .addQueryParameter("username", user).addQueryParameter("password", pass)
                if (action.isNotBlank()) builder.addQueryParameter("action", action)
                val request = Request.Builder().url(builder.build()).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    onSuccess(JSONObject(response.body?.string().orEmpty()))
                }
            } catch (e: Exception) {
                onError(e.message ?: "Network error")
            }
        }
    }

    private fun loadSection(type: String) {
        currentType = type
        selectedCategory = "all"
        val title = when (type) { "live" -> "Live TV"; "movie" -> "Movies"; else -> "Series" }
        runOnUiThread {
            findViewById<TextView>(R.id.sectionTitle).text = title
            findViewById<LinearLayout>(R.id.categoryContainer).removeAllViews()
            findViewById<LinearLayout>(R.id.itemContainer).removeAllViews()
            findViewById<TextView>(R.id.statusText).text = "Loading $title..."
        }
        val categoryAction = when (type) {
            "live" -> "get_live_categories"
            "movie" -> "get_vod_categories"
            else -> "get_series_categories"
        }
        val listAction = when (type) {
            "live" -> "get_live_streams"
            "movie" -> "get_vod_streams"
            else -> "get_series"
        }
        requestArray(categoryAction, { categories ->
            runOnUiThread {
                addCategoryButton("All", "all")
                for (i in 0 until categories.length()) {
                    val item = categories.optJSONObject(i) ?: continue
                    addCategoryButton(item.optString("category_name", "Category"), item.optString("category_id"))
                }
            }
            requestArray(listAction, { items -> showItems(items, type) }, { showStatus(it) })
        }, { showStatus(it) })
    }

    private fun addCategoryButton(label: String, id: String) {
        val button = Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener {
                selectedCategory = id
                val action = when (currentType) {
                    "live" -> "get_live_streams"
                    "movie" -> "get_vod_streams"
                    else -> "get_series"
                }
                requestArray(action, { showItems(it, currentType) }, { showStatus(it) })
            }
        }
        findViewById<LinearLayout>(R.id.categoryContainer).addView(button)
    }

    private fun requestArray(action: String, onSuccess: (JSONArray) -> Unit, onError: (String) -> Unit) {
        val base = baseUrl ?: return onError("Missing server URL")
        executor.execute {
            try {
                val url = base.newBuilder().addPathSegment("player_api.php")
                    .addQueryParameter("username", user).addQueryParameter("password", pass)
                    .addQueryParameter("action", action).build()
                val request = Request.Builder().url(url).get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) error("HTTP ${response.code}")
                    onSuccess(JSONArray(response.body?.string().orEmpty()))
                }
            } catch (e: Exception) { onError(e.message ?: "Network error") }
        }
    }

    private fun showItems(items: JSONArray, type: String) {
        runOnUiThread {
            val container = findViewById<LinearLayout>(R.id.itemContainer)
            container.removeAllViews()
            var count = 0
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i) ?: continue
                val categoryId = item.optString("category_id")
                if (selectedCategory != "all" && categoryId != selectedCategory) continue
                val name = item.optString("name", "Untitled")
                val id = item.optString(if (type == "live") "stream_id" else if (type == "movie") "stream_id" else "series_id")
                val row = TextView(this).apply {
                    text = name
                    textSize = 16f
                    setTextColor(Color.WHITE)
                    setPadding(14, 18, 14, 18)
                    setOnClickListener {
                        if (type == "series") {
                            Toast.makeText(this@MainActivity, "Series details will be added in the next build.", Toast.LENGTH_SHORT).show()
                        } else playStream(id, type, item.optString("container_extension", "m3u8"))
                    }
                }
                container.addView(row)
                count++
            }
            findViewById<TextView>(R.id.statusText).text = "$count items"
        }
    }

    private fun playStream(id: String, type: String, extension: String) {
        val base = baseUrl ?: return
        val segment = if (type == "live") "live" else "movie"
        val ext = if (type == "live") "m3u8" else extension.ifBlank { "mp4" }
        val url = base.newBuilder().addPathSegment(segment).addPathSegment(user)
            .addPathSegment(pass).addPathSegment("$id.$ext").build()
        runOnUiThread {
            val view = findViewById<PlayerView>(R.id.playerView)
            view.visibility = View.VISIBLE
            if (player == null) {
                player = ExoPlayer.Builder(this).build()
                view.player = player
            }
            player?.setMediaItem(MediaItem.fromUri(url))
            player?.prepare()
            player?.play()
        }
    }

    private fun showStatus(message: String) {
        runOnUiThread { findViewById<TextView>(R.id.statusText).text = message }
    }

    override fun onStop() {
        player?.pause()
        super.onStop()
    }

    override fun onDestroy() {
        player?.release()
        player = null
        executor.shutdown()
        super.onDestroy()
    }
}
