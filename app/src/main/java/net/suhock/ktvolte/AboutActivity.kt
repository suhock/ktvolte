package net.suhock.ktvolte

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/** Credits, adapted code, and the full text of every licence that covers the app (shipped in assets/). */
class AboutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.about_title)
        val version = packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
        val text =
            buildString {
                append(reflow(asset("about/credits.txt").replace("{version}", version)))
                for ((name, file) in LICENSES) {
                    append("\n\n\n").append(name.uppercase()).append("\n\n")
                    append(reflow(asset("licenses/$file")))
                }
            }
        val padding = (20 * resources.displayMetrics.density).toInt()
        val view =
            TextView(this).apply {
                this.text = text
                textSize = 14f
                setTextIsSelectable(true)
                setPadding(padding, padding, padding, padding)
            }
        setContentView(
            ScrollView(this).apply {
                fitsSystemWindows = true
                addView(view)
            },
        )
    }

    private fun asset(path: String) = assets.open(path).bufferedReader().use { it.readText() }

    /**
     * The texts are hard-wrapped at about 80 columns; joins each paragraph's lines so the screen wraps them.
     * A link sits on its own line, and a bullet starts a new line.
     */
    private fun reflow(text: String): String = text.split(Regex("\n\\s*\n")).joinToString("\n\n") { paragraph ->
        val lines = paragraph.lines().map { it.trim() }.filter { it.isNotEmpty() }
        buildString {
            lines.forEachIndexed { i, line ->
                if (i > 0) {
                    val ownLine = line.startsWith("•") || line.startsWith("http") || lines[i - 1].startsWith("http")
                    append(if (ownLine) "\n" else " ")
                }
                append(line)
            }
        }
    }

    private companion object {
        val LICENSES =
            listOf(
                "GNU General Public License v3.0 (this app, spake2-java, Pixel IMS code)" to "GPL-3.0.txt",
                "GNU Affero General Public License v3.0 (code adapted from KeepADB)" to "AGPL-3.0.txt",
                "Apache License 2.0 (Kadb, HiddenApiBypass, Okio, Kotlin, AndroidX, AOSP)" to "Apache-2.0.txt",
                "MIT License: curve25519-elisabeth (with BSD-3-Clause and CC0 parts)" to
                    "MIT-curve25519-elisabeth.txt",
                "MIT License: ed25519-elisabeth" to "MIT-ed25519-elisabeth.txt",
                "MIT License: Bouncy Castle" to "MIT-bouncycastle.txt",
            )
    }
}
