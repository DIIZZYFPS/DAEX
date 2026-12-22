package com.daex.android.assistant

import android.app.assist.AssistContent
import android.app.assist.AssistStructure
import android.content.Context
import android.graphics.Bitmap
import android.text.InputType

private const val MAX_CONTEXT_CHARS = 2000
private const val MAX_SNIPPET_COUNT = 80
private const val MIN_SNIPPET_LEN = 2

/**
 * Snapshot of what is currently visible behind the DAEX Digital Assistant overlay.
 * Text comes from Android's [AssistStructure] + [AssistContent]; [screenshot] respects
 * `FLAG_SECURE` automatically so banking/password apps remain private.
 */
data class AssistScreenContext(
    val appLabel: String,
    val packageName: String,
    val webUri: String? = null,
    val visibleText: String = "",
    val screenshot: Bitmap? = null
) {
    val hasContent: Boolean
        get() = visibleText.isNotBlank() || !webUri.isNullOrBlank() || screenshot != null

    val shortSource: String
        get() = webUri?.let(::hostOf)?.takeIf { it.isNotBlank() }
            ?: appLabel.ifBlank { packageName.substringAfterLast('.').ifBlank { "current screen" } }

    fun toPromptContext(): String = buildString {
        appendLine("[ON_SCREEN_CONTEXT]")
        appendLine(
            "The user summoned you while looking at this screen. When they refer to " +
                "'this', 'here', or 'there', use the details below instead of older memory. " +
                "A screenshot of this screen may be attached — inspect the image directly for visual questions. " +
                "The user is already in this app; do not call open_app for it."
        )
        if (appLabel.isNotBlank()) appendLine("Active app: $appLabel")
        if (!webUri.isNullOrBlank()) appendLine("URL: $webUri")
        if (visibleText.isNotBlank()) {
            appendLine("Visible text on screen:")
            appendLine(visibleText)
        }
        append("[/ON_SCREEN_CONTEXT]")
    }

    companion object {
        fun extract(
            context: Context,
            structure: AssistStructure?,
            content: AssistContent?,
            screenshot: Bitmap? = null
        ): AssistScreenContext? {
            val pkg = structure?.activityComponent?.packageName.orEmpty()
            if (pkg.startsWith("com.daex.android")) return null

            val label = resolveAppLabel(context, pkg)
            val snippets = LinkedHashSet<String>()
            if (structure != null) {
                var i = 0
                while (i < structure.windowNodeCount && snippets.size < MAX_SNIPPET_COUNT) {
                    structure.getWindowNodeAt(i).rootViewNode?.let { collectText(it, snippets) }
                    i++
                }
            }
            val text = buildText(snippets)
            val uri = content?.webUri?.toString()?.takeIf { it.isNotBlank() }
            val result = AssistScreenContext(
                appLabel = label,
                packageName = pkg,
                webUri = uri,
                visibleText = text,
                screenshot = screenshot
            )
            return result.takeIf { it.hasContent }
        }

        private fun resolveAppLabel(context: Context, pkg: String): String {
            if (pkg.isBlank()) return ""
            return runCatching {
                val info = context.packageManager.getApplicationInfo(pkg, 0)
                context.packageManager.getApplicationLabel(info).toString()
            }.getOrDefault("")
        }

        private fun collectText(node: AssistStructure.ViewNode, out: MutableSet<String>) {
            val skip = out.size >= MAX_SNIPPET_COUNT ||
                node.visibility != android.view.View.VISIBLE ||
                isPasswordField(node)
            if (skip) return
            val raw = node.text?.toString()?.trim()
                ?.takeIf { it.length >= MIN_SNIPPET_LEN }
                ?: node.contentDescription?.toString()?.trim()?.takeIf { it.length >= MIN_SNIPPET_LEN }
            if (raw != null) {
                out.add(raw.replace(Regex("\\s+"), " "))
            }
            var i = 0
            while (i < node.childCount && out.size < MAX_SNIPPET_COUNT) {
                collectText(node.getChildAt(i), out)
                i++
            }
        }

        private fun isPasswordField(node: AssistStructure.ViewNode): Boolean {
            val variation = node.inputType and InputType.TYPE_MASK_VARIATION
            return variation == InputType.TYPE_TEXT_VARIATION_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD ||
                variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD ||
                variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }

        private fun buildText(snippets: Set<String>): String {
            val sb = StringBuilder()
            for (line in snippets) {
                if (sb.length + line.length + 1 > MAX_CONTEXT_CHARS) break
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(line)
            }
            return sb.toString()
        }

        private fun hostOf(url: String): String =
            url.removePrefix("https://").removePrefix("http://").substringBefore('/').removePrefix("www.")
    }
}
