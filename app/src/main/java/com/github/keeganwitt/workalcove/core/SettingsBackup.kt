package com.github.keeganwitt.workalcove.core

data class SettingsSnapshot(
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val crossProfileFileChooser: Boolean = false,
    val crossProfilePicker: Boolean = false,
    val blockContactsSearching: Boolean = false,
    val paymentStub: Boolean = false,
    val autoFreezeService: Boolean = false,
    val autoFreezeDelay: Int = 0,
    val skipForeground: Boolean = false,
    val appWatcher: Boolean = false,
    val profileWatcher: Boolean = false,
    val adbSecure: Boolean = false,
    val blockUsbFileTransfer: Boolean = false,
    val securityConfirmation: Boolean = false,
    val workProfileName: String = "",
    val imageCaptureProvider: String = "",
    val shortcutPrefix: String = "",
    val dynamicShortcutLabels: Boolean = false,
    val themeMode: String = ThemeMode.SYSTEM,
    val autoFreezePackages: List<String> = emptyList(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1
    }
}

object SettingsBackup {
    fun toJson(snapshot: SettingsSnapshot): String =
        buildString {
            append("{\n")
            append("  \"schemaVersion\": ").append(snapshot.schemaVersion).append(",\n")
            append("  \"crossProfileFileChooser\": ").append(snapshot.crossProfileFileChooser).append(",\n")
            append("  \"crossProfilePicker\": ").append(snapshot.crossProfilePicker).append(",\n")
            append("  \"blockContactsSearching\": ").append(snapshot.blockContactsSearching).append(",\n")
            append("  \"paymentStub\": ").append(snapshot.paymentStub).append(",\n")
            append("  \"autoFreezeService\": ").append(snapshot.autoFreezeService).append(",\n")
            append("  \"autoFreezeDelay\": ").append(snapshot.autoFreezeDelay).append(",\n")
            append("  \"skipForeground\": ").append(snapshot.skipForeground).append(",\n")
            append("  \"appWatcher\": ").append(snapshot.appWatcher).append(",\n")
            append("  \"profileWatcher\": ").append(snapshot.profileWatcher).append(",\n")
            append("  \"adbSecure\": ").append(snapshot.adbSecure).append(",\n")
            append("  \"blockUsbFileTransfer\": ").append(snapshot.blockUsbFileTransfer).append(",\n")
            append("  \"securityConfirmation\": ").append(snapshot.securityConfirmation).append(",\n")
            append("  \"workProfileName\": ").append(quote(snapshot.workProfileName)).append(",\n")
            append("  \"imageCaptureProvider\": ").append(quote(snapshot.imageCaptureProvider)).append(",\n")
            append("  \"shortcutPrefix\": ").append(quote(snapshot.shortcutPrefix)).append(",\n")
            append("  \"dynamicShortcutLabels\": ").append(snapshot.dynamicShortcutLabels).append(",\n")
            append("  \"themeMode\": ").append(quote(ThemeMode.normalize(snapshot.themeMode))).append(",\n")
            append("  \"autoFreezePackages\": [")
            val cleaned =
                snapshot.autoFreezePackages
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                    .distinct()
            cleaned.forEachIndexed { index, pkg ->
                if (index > 0) append(", ")
                append(quote(pkg))
            }
            append("]\n")
            append("}\n")
        }

    fun fromJson(json: String): SettingsSnapshot {
        val root = JsonParser(json).parseObject()
        val version = (root["schemaVersion"] as? Long)?.toInt() ?: throw IllegalArgumentException("Missing schemaVersion")
        if (version !in 1..SettingsSnapshot.CURRENT_SCHEMA_VERSION) {
            throw IllegalArgumentException("Unsupported schemaVersion: $version")
        }
        val pkgs =
            (root["autoFreezePackages"] as? List<*>)
                .orEmpty()
                .mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .distinct()
        return SettingsSnapshot(
            schemaVersion = version,
            crossProfileFileChooser = root["crossProfileFileChooser"] as? Boolean ?: false,
            crossProfilePicker = root["crossProfilePicker"] as? Boolean ?: false,
            blockContactsSearching = root["blockContactsSearching"] as? Boolean ?: false,
            paymentStub = root["paymentStub"] as? Boolean ?: false,
            autoFreezeService = root["autoFreezeService"] as? Boolean ?: false,
            autoFreezeDelay = ((root["autoFreezeDelay"] as? Long) ?: 0L).toInt().coerceAtLeast(0),
            skipForeground = root["skipForeground"] as? Boolean ?: false,
            appWatcher = root["appWatcher"] as? Boolean ?: false,
            profileWatcher = root["profileWatcher"] as? Boolean ?: false,
            adbSecure = root["adbSecure"] as? Boolean ?: false,
            blockUsbFileTransfer = root["blockUsbFileTransfer"] as? Boolean ?: false,
            securityConfirmation = root["securityConfirmation"] as? Boolean ?: false,
            workProfileName = root["workProfileName"] as? String ?: "",
            imageCaptureProvider = root["imageCaptureProvider"] as? String ?: "",
            shortcutPrefix = root["shortcutPrefix"] as? String ?: "",
            dynamicShortcutLabels = root["dynamicShortcutLabels"] as? Boolean ?: false,
            themeMode = ThemeMode.normalize(root["themeMode"] as? String),
            autoFreezePackages = pkgs,
        )
    }

    private fun quote(value: String): String =
        buildString(value.length + 2) {
            append('"')
            for (ch in value) {
                when (ch) {
                    '"' -> {
                        append("\\\"")
                    }

                    '\\' -> {
                        append("\\\\")
                    }

                    '\b' -> {
                        append("\\b")
                    }

                    '\u000C' -> {
                        append("\\f")
                    }

                    '\n' -> {
                        append("\\n")
                    }

                    '\r' -> {
                        append("\\r")
                    }

                    '\t' -> {
                        append("\\t")
                    }

                    else -> {
                        if (ch.code < 0x20) {
                            append(String.format("\\u%04x", ch.code))
                        } else {
                            append(ch)
                        }
                    }
                }
            }
            append('"')
        }

    private class JsonParser(
        private val text: String,
    ) {
        private var pos = 0

        fun parseObject(): Map<String, Any?> {
            skipWhitespace()
            expect('{')
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (peek() == '}') {
                pos++
                skipWhitespace()
                if (pos != text.length) throw IllegalArgumentException("Trailing content")
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                expect(':')
                skipWhitespace()
                map[key] = parseValue()
                skipWhitespace()
                when (peek()) {
                    ',' -> {
                        pos++
                    }

                    '}' -> {
                        pos++
                        break
                    }

                    else -> {
                        throw IllegalArgumentException("Expected ',' or '}' at $pos")
                    }
                }
            }
            skipWhitespace()
            if (pos != text.length) throw IllegalArgumentException("Trailing content")
            return map
        }

        private fun parseValue(): Any? =
            when (peek()) {
                '"' -> {
                    parseString()
                }

                '[' -> {
                    parseArray()
                }

                't' -> {
                    expectWord("true")
                    true
                }

                'f' -> {
                    expectWord("false")
                    false
                }

                'n' -> {
                    expectWord("null")
                    null
                }

                '-', in '0'..'9' -> {
                    parseLong()
                }

                else -> {
                    throw IllegalArgumentException("Unexpected token at $pos")
                }
            }

        private fun parseArray(): List<Any?> {
            expect('[')
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (peek() == ']') {
                pos++
                return list
            }
            while (true) {
                skipWhitespace()
                list.add(parseValue())
                skipWhitespace()
                when (peek()) {
                    ',' -> {
                        pos++
                    }

                    ']' -> {
                        pos++
                        return list
                    }

                    else -> {
                        throw IllegalArgumentException("Expected ',' or ']' at $pos")
                    }
                }
            }
        }

        private fun parseString(): String {
            expect('"')
            val sb = StringBuilder()
            while (pos < text.length) {
                when (val ch = text[pos++]) {
                    '"' -> {
                        return sb.toString()
                    }

                    '\\' -> {
                        if (pos >= text.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = text[pos++]) {
                            '"' -> {
                                sb.append('"')
                            }

                            '\\' -> {
                                sb.append('\\')
                            }

                            '/' -> {
                                sb.append('/')
                            }

                            'b' -> {
                                sb.append('\b')
                            }

                            'f' -> {
                                sb.append('\u000C')
                            }

                            'n' -> {
                                sb.append('\n')
                            }

                            'r' -> {
                                sb.append('\r')
                            }

                            't' -> {
                                sb.append('\t')
                            }

                            'u' -> {
                                if (pos + 4 > text.length) throw IllegalArgumentException("Invalid unicode escape")
                                val hex = text.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }

                            else -> {
                                throw IllegalArgumentException("Invalid escape \\$esc")
                            }
                        }
                    }

                    else -> {
                        sb.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseLong(): Long {
            val start = pos
            if (peek() == '-') pos++
            while (pos < text.length && text[pos] in '0'..'9') pos++
            return text.substring(start, pos).toLong()
        }

        private fun expect(ch: Char) {
            if (pos >= text.length || text[pos] != ch) {
                throw IllegalArgumentException("Expected '$ch' at $pos")
            }
            pos++
        }

        private fun expectWord(word: String) {
            if (!text.startsWith(word, pos)) {
                throw IllegalArgumentException("Expected '$word' at $pos")
            }
            pos += word.length
        }

        private fun peek(): Char = if (pos < text.length) text[pos] else '\u0000'

        private fun skipWhitespace() {
            while (pos < text.length && text[pos].isWhitespace()) pos++
        }
    }
}
