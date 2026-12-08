package io.github.romanvht.byedpi.lab

import kotlin.random.Random

/** GNU options in the pinned ByeDPI main.c. Value semantics remain native-authoritative. */
internal data class StrategyArguments(
    val original: String,
    val options: List<Option>,
) {
    internal data class Option(val flag: Char, val value: String? = null)

    val blockedFlags: List<Char> get() = options.map { it.flag }.filter { it in isolatedBlocked }

    fun isolatedArgv(port: Int, sni: String, resolveList: (String) -> List<String> = { emptyList() }): List<String> {
        require(port in 1..65535)
        require(blockedFlags.isEmpty()) { "Unsupported in isolated test: ${blockedFlags.joinToString()}" }
        val args = mutableListOf("ciadpi", "-i127.0.0.1", "-p$port")
        for (option in options) {
            if (option.flag == 'i' || option.flag == 'p') continue
            val value = option.value?.replace("{sni}", sni)?.let { original ->
                listReference.replace(original) {
                    val options = resolveList(it.groupValues[1].trim())
                    require(options.isNotEmpty()) { "Resource list not found: ${it.groupValues[1]}" }
                    options.joinToString(" ")
                }
            }
            args.add("-${option.flag}")
            if (value != null) args.add(value)
        }
        return args
    }

    /** Normalized key compares semantics of aliases without rewriting the user's source. */
    fun key(): String = options.filterNot { it.flag in "ip#" }.joinToString(" ") { it.asToken() }

    fun formatted(): String {
        if (isExecutable(tokenize(original).firstOrNull())) return original
        val candidate = options.joinToString(" ") { it.asToken() }
        return candidate.takeIf { runCatching { parse(it).options }.getOrNull() == options } ?: original
    }

    fun variations(
        random: Random,
        action: Int = random.nextInt(5),
        fixedFlags: String = "",
        legacySerialization: Boolean = false,
    ): List<StrategyArguments> {
        val mutablePositions = options.indices.filter { index ->
            val option = options[index]
            option.flag in MUTABLE_POSITIONS && option.flag !in fixedFlags && option.value?.let(position::matches) == true
        }.shuffled(random)
        if (mutablePositions.isEmpty()) return emptyList()
        return mutablePositions.take(12).mapNotNull { index ->
            val old = options[index]
            val match = position.matchEntire(checkNotNull(old.value)) ?: return@mapNotNull null
            val numeric = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val next = options.toMutableList()
            when (action) {
                1 -> {
                    val alternatives = when (old.flag) {
                        's', 'd', 'o', 'q' -> "sdoq".filter { it != old.flag && it !in fixedFlags }
                        else -> ""
                    }
                    if (alternatives.isEmpty()) return@mapNotNull null
                    next[index] = old.copy(flag = alternatives.random(random))
                }

                2 -> {
                    if (mutablePositions.size < 2 || old.flag !in "sdoqf") return@mapNotNull null
                    next.removeAt(index)
                }

                else -> {
                    val change = if (action == 3) random.nextInt(-16, 17) else random.nextInt(-4, 5)
                    val adjusted = numeric.toLong() + change
                    if (change == 0 || adjusted !in -8192..8192) return@mapNotNull null
                    next[index] = old.copy(value = "$adjusted${match.groupValues[2]}")
                }
            }
            fromOptions(next, legacySerialization)
        }
    }

    companion object {
        const val LANGUAGE_VERSION = 1
        const val MUTABLE_POSITIONS = "sdoqfrO"
        private const val isolatedBlocked = "DwyEhvP/C"
        private const val noValue = "DNXUEhvFSZYP"
        private const val needsValue = "wipIbcxALuTByKHV Rsdoqfnt lOQeMrm agWjC#/P"
        private val valueFlags = needsValue.filterNot(Char::isWhitespace).toSet()
        private val switches = noValue.filter { it !in valueFlags }.toSet()
        private val longOptions = mapOf(
            "daemon" to 'D', "pidfile" to 'w', "no-domain" to 'N', "no-ipv6" to 'X',
            "no-udp" to 'U', "help" to 'h', "version" to 'v', "ip" to 'i', "port" to 'p',
            "transparent" to 'E', "conn-ip" to 'I', "buf-size" to 'b', "max-conn" to 'c',
            "debug" to 'x', "tfo" to 'F', "auto" to 'A', "auto-mode" to 'L', "cache-ttl" to 'u',
            "timeout" to 'T', "copy" to 'B', "cache-file" to 'y', "proto" to 'K', "hosts" to 'H',
            "pf" to 'V', "round" to 'R', "split" to 's', "disorder" to 'd', "oob" to 'o',
            "disoob" to 'q', "fake" to 'f', "md5sig" to 'S', "fake-sni" to 'n', "ttl" to 't',
            "fake-data" to 'l', "fake-offset" to 'O', "fake-tls-mod" to 'Q', "oob-data" to 'e',
            "mod-http" to 'M', "tlsrec" to 'r', "tlsminor" to 'm', "udp-fake" to 'a',
            "def-ttl" to 'g', "wait-send" to 'Z', "await-int" to 'W', "drop-sack" to 'Y',
            "protect-path" to 'P', "ipset" to 'j', "connect-to" to 'C', "comment" to '#',
            "cache-merge" to '/',
        )
        private val position = Regex("([+-]?(?:0|[1-9][0-9]*))((?::[0-9]+){0,2}(?:\\+[shn][emrs]?)?)")
        private val listReference = Regex("\\{list:([^}]+)\\}")

        data class LanguageOption(val option: String, val flag: Char, val takesValue: Boolean, val isolated: Boolean)

        fun languageOptions(): List<LanguageOption> = longOptions.map { (name, flag) ->
            LanguageOption(name, flag, flag in valueFlags, flag !in isolatedBlocked)
        }

        private fun isExecutable(token: String?): Boolean = token?.substringAfterLast('/') in setOf("ciadpi", "byedpi")

        fun parse(source: String): StrategyArguments {
            val tokens = tokenize(source)
            var cursor = if (isExecutable(tokens.firstOrNull())) 1 else 0
            val options = mutableListOf<Option>()
            fun nextValue(token: String): String {
                require(cursor < tokens.size) { "Missing value: $token" }
                return tokens[cursor++]
            }
            while (cursor < tokens.size) {
                val token = tokens[cursor++]
                if (token == "--" && cursor == tokens.size) break
                require(token.startsWith('-') && token.length > 1) { "Unexpected operand: $token" }
                if (token.startsWith("--")) {
                    val name = token.substring(2).substringBefore('=')
                    val flag = longOptions[name] ?: longOptions.filterKeys { it.startsWith(name) }
                        .values.singleOrNull()
                    requireNotNull(flag) { "Unknown or ambiguous option: $token" }
                    val inline = token.substringAfter('=', "").takeIf { '=' in token }
                    require(inline == null || flag in valueFlags) { "Unexpected value: $token" }
                    options.add(Option(flag, if (flag in valueFlags) inline ?: nextValue(token) else null))
                } else {
                    for (offset in 1 until token.length) {
                        val flag = token[offset]
                        require(flag in switches || flag in valueFlags) { "Unknown option: -$flag" }
                        if (flag in valueFlags) {
                            options.add(Option(flag, token.substring(offset + 1).ifEmpty { nextValue(token) }))
                            break
                        }
                        options.add(Option(flag))
                    }
                }
            }
            return StrategyArguments(source, options)
        }

        private fun tokenize(source: String): List<String> {
            require(source.length <= 24_000 && '\u0000' !in source) { "Invalid command length or NUL" }
            val tokens = mutableListOf<String>()
            val token = StringBuilder()
            var quote: Char? = null
            var started = false
            var index = 0
            while (index < source.length) {
                val next = source[index++]
                when {
                    next == quote -> quote = null
                    quote == null && (next == '"' || next == '\'') -> { quote = next; started = true }
                    next == '\\' && index < source.length &&
                        (source[index] == quote || quote == '"' && source[index] == '\\' || quote == null && (source[index].isWhitespace() || source[index] in "\\\"'")) -> {
                        token.append(source[index++])
                        started = true
                    }
                    next.isWhitespace() && quote == null -> if (started) {
                        tokens.add(token.toString())
                        token.clear()
                        started = false
                    }
                    else -> { token.append(next); started = true }
                }
            }
            require(quote == null) { "Unclosed quote" }
            if (started) tokens.add(token.toString())
            require(tokens.size <= 1024) { "Too many arguments" }
            return tokens
        }

        private fun fromOptions(options: List<Option>, legacySerialization: Boolean) =
            StrategyArguments(options.joinToString(" ") { it.asToken(legacySerialization) }, options)

        private fun Option.asToken(legacySerialization: Boolean = false): String {
            val argument = value ?: return "-$flag"
            if (argument.isNotEmpty() && argument.none { it.isWhitespace() || (!legacySerialization && it.code == 92) || it == '\'' || it == '"' }) {
                return "-$flag$argument"
            }
            return "-$flag\"${argument.replace("\\", "\\\\").replace("\"", "\\\"")}\""
        }
    }
}
