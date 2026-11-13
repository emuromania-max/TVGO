package android.content

import java.io.File

/** Stub minim de Context pentru testele JVM (nu intră în APK). */
class Context {
    val applicationContext: Context get() = this
    val assets: Assets = Assets()
    val filesDir: File
        get() = File(System.getProperty("tvro.files") ?: "build/selftest-files").apply { mkdirs() }
}

class Assets {
    fun open(name: String): java.io.InputStream =
        File(System.getProperty("tvro.assets")?.let { "$it/$name" } ?: "app/src/main/assets/$name").inputStream()
}
