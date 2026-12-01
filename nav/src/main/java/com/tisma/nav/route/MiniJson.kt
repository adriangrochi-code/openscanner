package com.tisma.nav.route

/**
 * Lector de JSON mínimo (objetos, listas, cadenas, números, true/false/null). Existe para que
 * [RouteParse] corra en las pruebas de la JVM, donde org.json de Android no está implementado.
 * Objetos → Map<String, Any?>, listas → List<Any?>, números → Double.
 */
internal object MiniJson {
    fun parse(text: String): Any? {
        val p = Parser(text)
        p.ws()
        val v = p.value()
        p.ws()
        if (p.i != text.length) throw IllegalArgumentException("texto de más en ${p.i}")
        return v
    }

    private class Parser(val s: String) {
        var i = 0

        fun ws() {
            while (i < s.length && s[i].isWhitespace()) i++
        }

        fun value(): Any? {
            if (i >= s.length) throw IllegalArgumentException("fin inesperado")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else throw IllegalArgumentException("carácter '$c' en $i")
            }
        }

        private fun lit(word: String, v: Any?): Any? {
            if (!s.startsWith(word, i)) throw IllegalArgumentException("se esperaba $word en $i")
            i += word.length
            return v
        }

        private fun num(): Double {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            return s.substring(start, i).toDouble()
        }

        private fun str(): String {
            i++ // comilla
            val sb = StringBuilder()
            while (true) {
                if (i >= s.length) throw IllegalArgumentException("cadena sin cerrar")
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                sb.append(s.substring(i, i + 4).toInt(16).toChar())
                                i += 4
                            }
                            else -> throw IllegalArgumentException("escape \\$e")
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }

        private fun arr(): List<Any?> {
            i++
            val out = ArrayList<Any?>()
            ws()
            if (s.getOrNull(i) == ']') { i++; return out }
            while (true) {
                ws(); out.add(value()); ws()
                when (s.getOrNull(i++)) {
                    ',' -> continue
                    ']' -> return out
                    else -> throw IllegalArgumentException("lista mal formada en $i")
                }
            }
        }

        private fun obj(): Map<String, Any?> {
            i++
            val out = LinkedHashMap<String, Any?>()
            ws()
            if (s.getOrNull(i) == '}') { i++; return out }
            while (true) {
                ws()
                if (s.getOrNull(i) != '"') throw IllegalArgumentException("clave esperada en $i")
                val k = str()
                ws()
                if (s.getOrNull(i++) != ':') throw IllegalArgumentException("':' esperado en $i")
                ws(); out[k] = value(); ws()
                when (s.getOrNull(i++)) {
                    ',' -> continue
                    '}' -> return out
                    else -> throw IllegalArgumentException("objeto mal formado en $i")
                }
            }
        }
    }
}
