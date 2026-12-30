package com.meliusvultus.manager.core

/* Talks to the same Supabase "books" table as the web app. It never creates or replaces the books:
   every change is applied to the newest copy and written only if nobody saved in between. */

data class Reply(val code: Int, val body: String)
fun interface Http { fun send(method: String, url: String, headers: Map<String, String>, body: String?): Reply }

class Session(var url: String, var key: String, var refresh: String = "", var uid: String = "")

class CloudError(message: String) : Exception(message)

class Cloud(private val http: Http, val session: Session, private val onSession: (Session) -> Unit, private val clock: () -> Long = System::currentTimeMillis) {
    private var token = ""
    private var until = 0L

    fun signIn(email: String, password: String) = auth("password", obj("email" to email, "password" to password))

    private fun auth(grant: String, body: Obj) {
        val r = http.send("POST", "${session.url}/auth/v1/token?grant_type=$grant", mapOf("apikey" to session.key), Json.write(body))
        val j = runCatching { Json.parse(r.body) }.getOrNull() as? LinkedHashMap<*, *>
        if (r.code !in 200..299 || j == null) throw CloudError((j?.get("error_description") ?: j?.get("msg") ?: "Sign-in failed (${r.code})").toString())
        token = j["access_token"].toString()
        until = clock() + ((j["expires_in"] as? Number)?.toLong() ?: 3600L) * 1000 - 60_000
        session.refresh = j["refresh_token"].toString()
        session.uid = (j["user"] as LinkedHashMap<*, *>)["id"].toString()
        onSession(session)
    }

    private fun rest(method: String, query: String, body: String? = null): String {
        if (clock() >= until) auth("refresh_token", obj("refresh_token" to session.refresh))
        val r = http.send(method, "${session.url}/rest/v1/books?owner=eq.${session.uid}$query",
            mapOf("apikey" to session.key, "Authorization" to "Bearer $token", "Prefer" to "return=representation"), body)
        if (r.code !in 200..299) throw CloudError("Server error ${r.code}")
        return r.body
    }

    /* returns the raw row text (for the offline copy), the books and the save stamp */
    fun load(): Triple<String, Books, String> {
        val text = rest("GET", "&select=data,saved_at")
        val (books, stamp) = read(text)
        return Triple(text, books, stamp)
    }

    fun change(apply: (Books) -> String?): Triple<String, Books, String> {
        repeat(4) {
            val (_, books, stamp) = load()
            apply(books)?.let { throw CloudError(it) }
            val at = clock()
            books.root["savedAt"] = java.math.BigDecimal.valueOf(at)
            val data = Json.write(books.root)
            val wrote = Json.parse(rest("PATCH", "&saved_at=eq.$stamp", Json.write(obj("data" to data, "saved_at" to java.math.BigDecimal.valueOf(at))))) as List<*>
            if (wrote.isNotEmpty()) return Triple(Json.write(listOf(obj("data" to data, "saved_at" to java.math.BigDecimal.valueOf(at)))), books, at.toString())
        }
        throw CloudError("Another device keeps saving. Try again")
    }

    companion object {
        @Suppress("UNCHECKED_CAST")
        fun read(rowText: String): Pair<Books, String> {
            val row = (Json.parse(rowText) as List<*>).firstOrNull() as? LinkedHashMap<String, Any?>
                ?: throw CloudError("No books in the cloud yet. Open the web app and tap Sync now first")
            val data = row["data"].let { if (it is String) Json.parse(it) else it } as LinkedHashMap<String, Any?>
            return Books(data) to row.str("saved_at")
        }
    }
}
