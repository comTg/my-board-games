import java.security.MessageDigest

// Declared once here so every module shares the same plugin classes.
plugins {
    id("com.android.application") version "9.2.1" apply false
    id("com.android.library") version "9.2.1" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.0" apply false
}

/**
 * Identifies everything a core is compiled against: the :host module and the compiler versions above.
 * A shell only runs cores that carry its own id, so an incompatible pair can never meet.
 */
extra["coreHostId"] = MessageDigest.getInstance("SHA-256").run {
    fun add(name: String, text: String) = update("$name\n${text.replace("\r\n", "\n")}\n".toByteArray())
    add("plugins", file("build.gradle.kts").readLines().filter { it.startsWith("    id(") }.joinToString("\n"))
    val host = file("host")
    (host.resolve("src/main").walk().filter { it.isFile } + host.resolve("build.gradle.kts"))
        .map { it.relativeTo(host).invariantSeparatorsPath to it }.sortedBy { it.first }
        .forEach { (name, part) -> add(name, part.readText()) }
    digest().joinToString("") { "%02x".format(it) }.take(12)
}
