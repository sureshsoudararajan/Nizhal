package com.nizhal.gallery.core.common.update

data class GitHubReleaseInfo(
    val tagName: String,
    val releaseName: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val publishedAt: String? = null,
    val isPrerelease: Boolean = false,
    val isDraft: Boolean = false
)

/**
 * Strict, dependency-free parser for GitHub's `/releases/latest` JSON payload.
 * Enforces HTTPS release URLs and valid semantic version tags.
 */
object GitHubReleaseParser {

    fun parseLatestReleaseJson(jsonText: String): GitHubReleaseInfo? {
        val root = StrictJsonParser.parseObject(jsonText) ?: return null
        val tagName = (root["tag_name"] as? String)?.trim().orEmpty()
        if (tagName.isEmpty() || SemanticVersion.parse(tagName) == null) {
            return null
        }

        val htmlUrl = (root["html_url"] as? String)?.trim().orEmpty()
        if (!isValidHttpsReleaseUrl(htmlUrl)) {
            return null
        }

        val rawName = (root["name"] as? String)?.trim().orEmpty()
        val releaseName = rawName.ifEmpty { tagName }
        val releaseNotes = (root["body"] as? String)?.trim().orEmpty()
        val publishedAt = (root["published_at"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val isPrerelease = (root["prerelease"] as? Boolean) ?: false
        val isDraft = (root["draft"] as? Boolean) ?: false

        return GitHubReleaseInfo(
            tagName = tagName,
            releaseName = releaseName,
            releaseNotes = releaseNotes,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
            isPrerelease = isPrerelease,
            isDraft = isDraft
        )
    }

    fun isValidHttpsReleaseUrl(url: String): Boolean {
        return url.startsWith("https://", ignoreCase = true) && !url.any { it.isWhitespace() }
    }
}

private class StrictJsonParser(private val input: String) {
    private var pos = 0

    fun parseRootObject(): Map<String, Any?>? {
        skipWhitespace()
        if (peek() != '{') return null
        val obj = parseObjectInternal() ?: return null
        skipWhitespace()
        return if (pos == input.length) obj else null
    }

    private fun parseValue(): Any? {
        skipWhitespace()
        val ch = peek() ?: return INVALID
        return when (ch) {
            '{' -> parseObjectInternal() ?: INVALID
            '[' -> parseArrayInternal() ?: INVALID
            '"' -> parseString() ?: INVALID
            't' -> if (consumeLiteral("true")) true else INVALID
            'f' -> if (consumeLiteral("false")) false else INVALID
            'n' -> if (consumeLiteral("null")) null else INVALID
            '-', in '0'..'9' -> parseNumber() ?: INVALID
            else -> INVALID
        }
    }

    private fun parseObjectInternal(): Map<String, Any?>? {
        if (consume() != '{') return null
        val map = LinkedHashMap<String, Any?>()
        skipWhitespace()
        if (peek() == '}') {
            pos++
            return map
        }
        while (true) {
            skipWhitespace()
            if (peek() != '"') return null
            val key = parseString() ?: return null
            skipWhitespace()
            if (consume() != ':') return null
            val value = parseValue()
            if (value === INVALID) return null
            map[key] = value
            skipWhitespace()
            when (consume()) {
                ',' -> continue
                '}' -> return map
                else -> return null
            }
        }
    }

    private fun parseArrayInternal(): List<Any?>? {
        if (consume() != '[') return null
        val list = ArrayList<Any?>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            return list
        }
        while (true) {
            val value = parseValue()
            if (value === INVALID) return null
            list.add(value)
            skipWhitespace()
            when (consume()) {
                ',' -> continue
                ']' -> return list
                else -> return null
            }
        }
    }

    private fun parseString(): String? {
        if (consume() != '"') return null
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when {
                ch == '"' -> return sb.toString()
                ch == '\\' -> {
                    if (pos >= input.length) return null
                    val esc = input[pos++]
                    when (esc) {
                        '"', '\\', '/' -> sb.append(esc)
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> {
                            if (pos + 4 > input.length) return null
                            val hex = input.substring(pos, pos + 4)
                            val code = hex.toIntOrNull(16) ?: return null
                            sb.append(code.toChar())
                            pos += 4
                        }
                        else -> return null
                    }
                }
                ch.code < 0x20 -> return null
                else -> sb.append(ch)
            }
        }
        return null
    }

    private fun parseNumber(): Number? {
        val start = pos
        if (peek() == '-') pos++
        when (peek()) {
            '0' -> pos++
            in '1'..'9' -> while (peek() in '0'..'9') pos++
            else -> return null
        }
        var isFloat = false
        if (peek() == '.') {
            isFloat = true
            pos++
            if (peek() !in '0'..'9') return null
            while (peek() in '0'..'9') pos++
        }
        if (peek() == 'e' || peek() == 'E') {
            isFloat = true
            pos++
            if (peek() == '+' || peek() == '-') pos++
            if (peek() !in '0'..'9') return null
            while (peek() in '0'..'9') pos++
        }
        val token = input.substring(start, pos)
        return if (isFloat) {
            token.toDoubleOrNull()?.takeIf { it.isFinite() }
        } else {
            token.toLongOrNull() ?: token.toDoubleOrNull()?.takeIf { it.isFinite() }
        }
    }

    private fun consumeLiteral(literal: String): Boolean {
        if (!input.startsWith(literal, startIndex = pos)) return false
        pos += literal.length
        return true
    }

    private fun skipWhitespace() {
        while (pos < input.length) {
            when (input[pos]) {
                ' ', '\t', '\r', '\n' -> pos++
                else -> return
            }
        }
    }

    private fun peek(): Char? = if (pos < input.length) input[pos] else null

    private fun consume(): Char? = if (pos < input.length) input[pos++] else null

    companion object {
        private val INVALID = Any()

        fun parseObject(jsonText: String): Map<String, Any?>? {
            if (jsonText.isBlank()) return null
            return StrictJsonParser(jsonText).parseRootObject()
        }
    }
}
