package com.naser.iptv

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {
    private val client = OkHttpClient()
    private val executor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val server = findViewById<EditText>(R.id.serverUrl)
        val username = findViewById<EditText>(R.id.username)
        val password = findViewById<EditText>(R.id.password)
        val connect = findViewById<Button>(R.id.connectButton)
        val status = findViewById<TextView>(R.id.statusText)

        connect.setOnClickListener {
            val rawServer = server.text.toString().trim().trimEnd('/')
            val user = username.text.toString().trim()
            val pass = password.text.toString()

            if (rawServer.isBlank() || user.isBlank() || pass.isBlank()) {
                status.text = "Enter server URL, username and password."
                return@setOnClickListener
            }

            val base = rawServer.toHttpUrlOrNull()
            if (base == null || (base.scheme != "https" && base.scheme != "http")) {
                status.text = "Enter a valid server URL beginning with http:// or https://"
                return@setOnClickListener
            }

            status.text = "Connecting..."
            connect.isEnabled = false

            executor.execute {
                val result = runCatching {
                    val url = base.newBuilder()
                        .addPathSegment("player_api.php")
                        .addQueryParameter("username", user)
                        .addQueryParameter("password", pass)
                        .build()
                    val request = Request.Builder().url(url).get().build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) error("Server returned HTTP ${response.code}")
                        val json = org.json.JSONObject(response.body?.string().orEmpty())
                        val info = json.optJSONObject("user_info") ?: error("Invalid Xtream response")
                        if (info.optInt("auth", 0) != 1) error("Login rejected by provider")
                        "Connected. Account status: ${info.optString("status", "unknown")}"
                    }
                }.getOrElse { "Connection failed: ${it.message ?: "Unknown error"}" }

                runOnUiThread {
                    status.text = result
                    connect.isEnabled = true
                }
            }
        }
    }

    override fun onDestroy() {
        executor.shutdown()
        super.onDestroy()
    }
}
