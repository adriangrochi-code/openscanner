package com.tisma.kart.session

/** JSON mínimo para `meta.json` (objeto plano con cadenas, números y listas de cadenas). Sin android.*. */
internal object MetaJson {
    fun write(m: SessionMeta): String = buildString {
        append("{\n")
        append("  \"format\": ${SessionFormat.VERSION},\n")
        append("  \"app_version\": ${str(m.appVersion)},\n")
        append("  \"device\": ${str(m.device)},\n")
        append("  \"sensors\": ${list(m.sensors)},\n")
        append("  \"missing\": ${list(m.missing)},\n")
        append("  \"started_ns\": ${m.startedNs},\n")
        append("  \"wall_clock_iso\": ${str(m.wallClockIso)}\n")
        append("}\n")
    }

    fun read(text: String): SessionMeta? = try {
        val o = Parser(text).parseObject()
        SessionMeta(
            appVersion = o["app_version"] as String,
            device = o["device"] as String,
            sensors = (o["sensors"] as List<*>).map { it as String },
            missing = (o["missing"] as List<*>).map { it as String },
            startedNs = (o["started_ns"] as String).toLong(),
            wallClockIso = o["wall_clock_iso"] as String,
        )
    } catch (e: Exception) {
        null
    }

    private fun list(l: List<String>) = l.joinToString(",", "[", "]") { str(it) }

    private fun str(s: String) = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u%04x".format(java.util.Locale.ROOT, c.code))
            else -> append(c)
        }
        append('"')
    }

    /** Números (y null) como cadena, para no perder precisión de Long; cadenas, listas y objetos. También lo usa `laps.TrackStore`. */
    internal class Parser(val t: String) {
        var i = 0
        fun parseObject(): Map<String, Any> {
            val m = HashMap<String, Any>()
            ws(); expect('{'); ws()
            if (peek() == '}') { i++; return m }
            while (true) {
                ws(); val k = string(); ws(); expect(':'); ws()
                m[k] = value(); ws()
                if (peek() == ',') { i++; continue }
                expect('}'); return m
            }
        }
        fun value(): Any = when (peek()) {
            '"' -> string()
            '{' -> parseObject()
            '[' -> {
                i++; val l = ArrayList<Any>(); ws()
                if (peek() == ']') { i++ } else while (true) {
                    ws(); l += value(); ws()
                    if (peek() == ',') { i++; continue }
                    expect(']'); break
                }
                l
            }
            else -> { val s = i; while (i < t.length && t[i] !in ",}] \n\r\t") i++; t.substring(s, i) }
        }
        fun string(): String {
            expect('"'); val sb = StringBuilder()
            while (true) {
                val c = t[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> when (val e = t[i++]) {
                        'n' -> sb.append('\n'); 'r' -> sb.append('\r'); 't' -> sb.append('\t')
                        'u' -> { sb.append(t.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> sb.append(e)
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun peek() = t[i]
        fun ws() { while (i < t.length && t[i].isWhitespace()) i++ }
        fun expect(c: Char) { if (t[i] != c) error("se esperaba '$c' en $i"); i++ }
    }
}
