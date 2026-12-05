package io.github.haoyanbing.agyide.model

import java.nio.charset.StandardCharsets

const val PROTOCOL_VERSION: Int = 1

data class ProjectInfo(
    val name: String,
    val basePath: String,
)

data class InstanceRecord(
    val protocolVersion: Int = PROTOCOL_VERSION,
    val pid: Long,
    val port: Int,
    val token: String,
    val ideName: String,
    val ideVersion: String,
    val startedAt: String,
    val updatedAt: String,
    val paused: Boolean,
    val projects: List<ProjectInfo>,
)

data class HealthResponse(
    val protocolVersion: Int = PROTOCOL_VERSION,
    val pid: Long,
    val ideName: String,
    val ideVersion: String,
    val paused: Boolean,
    val projects: List<ProjectInfo>,
)

data class CursorPosition(
    val line: Int,
    val column: Int,
)

data class SelectionRange(
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
    val text: String,
    val truncated: Boolean,
    val totalLines: Int,
    val totalBytes: Int,
)

data class ActiveEditor(
    val filePath: String,
    val relativePath: String,
    val languageId: String,
    val isInProject: Boolean,
    val cursor: CursorPosition,
    val selection: SelectionRange?,
    val updatedAt: String,
)

data class SelectionResponse(
    val protocolVersion: Int = PROTOCOL_VERSION,
    val paused: Boolean,
    val project: ProjectInfo?,
    val activeEditor: ActiveEditor?,
    val reason: String? = null,
)

data class TruncatedText(
    val text: String,
    val truncated: Boolean,
    val totalLines: Int,
    val totalBytes: Int,
)

object SelectionTruncator {
    fun truncate(rawText: String, maxLines: Int, maxBytes: Int): TruncatedText {
        val safeMaxLines = maxLines.coerceAtLeast(1)
        val safeMaxBytes = maxBytes.coerceAtLeast(128)
        val totalBytes = rawText.toByteArray(StandardCharsets.UTF_8).size
        val lines = rawText.split('\n')
        val totalLines = lines.size

        var candidate = if (totalLines > safeMaxLines) {
            lines.take(safeMaxLines).joinToString("\n")
        } else {
            rawText
        }

        var truncated = totalLines > safeMaxLines

        val candidateBytes = candidate.toByteArray(StandardCharsets.UTF_8)
        if (candidateBytes.size > safeMaxBytes) {
            truncated = true
            candidate = truncateUtf8ByBytes(candidate, safeMaxBytes)
        }

        return TruncatedText(
            text = candidate,
            truncated = truncated,
            totalLines = totalLines,
            totalBytes = totalBytes,
        )
    }

    private fun truncateUtf8ByBytes(text: String, maxBytes: Int): String {
        val sb = StringBuilder()
        var usedBytes = 0
        var i = 0
        while (i < text.length) {
            val codePoint = text.codePointAt(i)
            val charCount = Character.charCount(codePoint)
            val cpBytes = when {
                codePoint <= 0x7F -> 1
                codePoint <= 0x7FF -> 2
                codePoint <= 0xFFFF -> 3
                else -> 4
            }
            if (usedBytes + cpBytes > maxBytes) {
                break
            }
            sb.appendCodePoint(codePoint)
            usedBytes += cpBytes
            i += charCount
        }
        return sb.toString()
    }
}
