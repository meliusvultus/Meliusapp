package com.meliusvultus.manager

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.meliusvultus.manager.core.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("session", 0)
    private val cache = File(app.filesDir, "books.json")
    private val client = OkHttpClient()
    private val lock = Mutex()

    private val session = Session(prefs.getString("url", "")!!, prefs.getString("key", "")!!, prefs.getString("refresh", "")!!, prefs.getString("uid", "")!!)
    private val cloud = Cloud({ method, url, headers, body ->
        val req = Request.Builder().url(url).method(method, body?.toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> req.header(k, v) }
        client.newCall(req.build()).execute().use { Reply(it.code, it.body?.string() ?: "") }
    }, session, { s -> prefs.edit().putString("url", s.url).putString("key", s.key).putString("refresh", s.refresh).putString("uid", s.uid).apply() })

    var signedIn by mutableStateOf(session.refresh.isNotEmpty()); private set
    var books by mutableStateOf<Books?>(null); private set
    var version by mutableStateOf(""); private set
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf<String?>(null)
    val savedUrl get() = session.url
    val savedKey get() = session.key

    init {
        if (signedIn) {
            runCatching { Cloud.read(cache.readText()) }.onSuccess { books = it.first; version = it.second }
            refresh()
        }
    }

    private fun work(done: () -> Unit = {}, block: () -> Triple<String, Books, String>) = viewModelScope.launch {
        lock.withLock {
            busy = true
            try {
                val (text, b, stamp) = withContext(Dispatchers.IO) { block().also { cache.writeText(it.first) } }
                books = b; version = stamp; done()
            } catch (e: CloudError) { message = e.message }
            catch (e: java.io.IOException) { message = "No connection. Nothing was changed, or check the order before retrying" }
            catch (e: Exception) { message = "Something went wrong: ${e.message}" }
            busy = false
        }
    }

    fun refresh() { work { cloud.load() } }

    fun change(done: () -> Unit = {}, apply: (Books) -> String?) { if (!busy) work(done) { cloud.change(apply) } }

    fun signIn(url: String, key: String, email: String, password: String) {
        val u = url.trim().trimEnd('/')
        if (!u.startsWith("https://") || key.isBlank() || email.isBlank() || password.isEmpty()) { message = "Fill in all four boxes"; return }
        if (key.trim().startsWith("sb_secret_")) { message = "That is the secret key. Use the publishable key"; return }
        session.url = u; session.key = key.trim()
        viewModelScope.launch {
            busy = true
            try { withContext(Dispatchers.IO) { cloud.signIn(email.trim(), password) }; signedIn = true; refresh() }
            catch (e: Exception) { message = e.message ?: "Sign-in failed" }
            busy = false
        }
    }

    fun signOut() {
        session.refresh = ""; session.uid = ""
        prefs.edit().remove("refresh").remove("uid").apply()
        cache.delete(); books = null; signedIn = false
    }
}
