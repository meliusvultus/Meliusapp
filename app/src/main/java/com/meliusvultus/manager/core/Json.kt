package com.meliusvultus.manager.core

/* Small JSON reader/writer. It keeps key order and exact numbers, so fields this app does not know about survive a save. */
typealias Obj = LinkedHashMap<String, Any?>

object Json {
    fun parse(s: String): Any? = Reader(s).run { val v = value(); ws(); require(i == s.length) { "Bad JSON" }; v }

    fun write(v: Any?): String = StringBuilder().also { put(it, v) }.toString()

    private fun put(b: StringBuilder, v: Any?) {
        when (v) {
            null -> b.append("null")
            is String -> str(b, v)
            is Boolean, is Number -> b.append(v.toString())
            is Map<*, *> -> { b.append('{'); var first = true
                for ((k, x) in v) { if (!first) b.append(','); first = false; str(b, k as String); b.append(':'); put(b, x) }
                b.append('}') }
            is List<*> -> { b.append('['); v.forEachIndexed { n, x -> if (n > 0) b.append(','); put(b, x) }; b.append(']') }
            else -> error("Cannot write ${v.javaClass}")
        }
    }

    private fun str(b: StringBuilder, s: String) {
        b.append('"')
        var n = 0
        while (n < s.length) {
            val c = s[n]
            when {
                c == '"' -> b.append("\\\"")
                c == '\\' -> b.append("\\\\")
                c == '\n' -> b.append("\\n")
                c == '\r' -> b.append("\\r")
                c == '\t' -> b.append("\\t")
                c.isHighSurrogate() && n + 1 < s.length && s[n + 1].isLowSurrogate() -> { b.append(c).append(s[n + 1]); n++ }
                c < ' ' || c.isSurrogate() -> b.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                else -> b.append(c)
            }
            n++
        }
        b.append('"')
    }

    private class Reader(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun eat(c: Char) { ws(); require(i < s.length && s[i] == c) { "Bad JSON at $i" }; i++ }
        fun peek(c: Char): Boolean { ws(); return i < s.length && s[i] == c }
        fun value(): Any? {
            ws()
            return when (s[i]) {
                '{' -> { i++; val o = Obj()
                    if (!peek('}')) while (true) { ws(); val k = string(); eat(':'); o[k] = value(); if (peek(',')) i++ else break }
                    eat('}'); o }
                '[' -> { i++; val a = ArrayList<Any?>()
                    if (!peek(']')) while (true) { a.add(value()); if (peek(',')) i++ else break }
                    eat(']'); a }
                '"' -> string()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> { val from = i; while (i < s.length && s[i] in "+-.eE0123456789") i++; java.math.BigDecimal(s.substring(from, i)) }
            }
        }
        fun string(): String {
            eat('"')
            val b = StringBuilder()
            while (s[i] != '"') {
                if (s[i] == '\\') {
                    i++
                    when (s[i]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                        'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                        'u' -> { b.append(s.substring(i + 1, i + 5).toInt(16).toChar()); i += 4 }
                        else -> b.append(s[i])
                    }
                } else b.append(s[i])
                i++
            }
            i++
            return b.toString()
        }
    }
}
