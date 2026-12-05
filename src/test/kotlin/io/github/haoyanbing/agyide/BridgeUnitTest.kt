package io.github.haoyanbing.agyide

import io.github.haoyanbing.agyide.bridge.DiscoveryStore
import io.github.haoyanbing.agyide.bridge.LocalHttpServer
import io.github.haoyanbing.agyide.bridge.SelectionTracker
import io.github.haoyanbing.agyide.model.ActiveEditor
import io.github.haoyanbing.agyide.model.CursorPosition
import io.github.haoyanbing.agyide.model.HealthResponse
import io.github.haoyanbing.agyide.model.InstanceRecord
import io.github.haoyanbing.agyide.model.ProjectInfo
import io.github.haoyanbing.agyide.model.SelectionRange
import io.github.haoyanbing.agyide.model.SelectionResponse
import io.github.haoyanbing.agyide.model.SelectionTruncator
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path

class BridgeUnitTest {

    @Test
    fun `selection truncator enforces line and byte limits without corrupting multibyte UTF-8`() {
        val text = (1..10).joinToString("\n") { "行$it-hello" }
        val byLines = SelectionTruncator.truncate(text, maxLines = 3, maxBytes = 10_000)
        assertTrue(byLines.truncated)
        assertEquals(10, byLines.totalLines)
        assertEquals(3, byLines.text.split('\n').size)

        val longChinese = "你好世界".repeat(50) // 600 UTF-8 bytes
        val byBytes = SelectionTruncator.truncate(longChinese, maxLines = 500, maxBytes = 130)
        assertTrue(byBytes.truncated)
        assertTrue(byBytes.text.toByteArray(Charsets.UTF_8).size <= 130)
        assertFalse(byBytes.text.contains('\uFFFD'))
    }

    @Test
    fun `discovery store writes and removes instance file atomically`(@TempDir tempDir: Path) {
        val store = DiscoveryStore(tempDir)
        val record = InstanceRecord(
            pid = 4242L,
            port = 55123,
            token = "abc123",
            ideName = "IntelliJ IDEA",
            ideVersion = "2026.3.1",
            startedAt = "2026-12-05T12:00:00Z",
            updatedAt = "2026-12-05T12:00:00Z",
            paused = false,
            projects = listOf(ProjectInfo("demo", "/tmp/demo")),
        )
        store.writeInstance(record)
        val file = store.instanceFile(4242L)
        assertTrue(Files.exists(file))
        val content = Files.readString(file)
        assertTrue(content.contains("\"port\": 55123"))

        store.removeInstance(4242L)
        assertFalse(Files.exists(file))
    }

    @Test
    fun `local HTTP server enforces auth token and serves health and selection`() {
        val token = "unit-test-secret-token"
        val project = ProjectInfo("agy-ide", "/tmp/agy-ide")
        val server = LocalHttpServer(
            authToken = token,
            healthProvider = {
                HealthResponse(
                    pid = 999L,
                    ideName = "IntelliJ IDEA",
                    ideVersion = "2026.3.1",
                    paused = false,
                    projects = listOf(project),
                )
            },
            selectionProvider = { requested ->
                SelectionResponse(
                    paused = false,
                    project = project,
                    activeEditor = ActiveEditor(
                        filePath = "/tmp/agy-ide/Main.kt",
                        relativePath = "Main.kt",
                        languageId = "kotlin",
                        isInProject = true,
                        cursor = CursorPosition(12, 4),
                        selection = SelectionRange(
                            startLine = 12,
                            startColumn = 1,
                            endLine = 14,
                            endColumn = 2,
                            text = "requested=$requested",
                            truncated = false,
                            totalLines = 1,
                            totalBytes = 20,
                        ),
                        updatedAt = "2026-12-05T12:00:00Z",
                    ),
                )
            },
        )

        val port = server.start()
        try {
            val client = HttpClient.newHttpClient()

            // Missing token -> 401
            val unauthResp = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(401, unauthResp.statusCode())

            // Valid token -> /health 200
            val healthResp = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/health"))
                    .header("X-Auth-Token", token)
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, healthResp.statusCode())
            assertTrue(healthResp.body().contains("\"ideName\":\"IntelliJ IDEA\""))

            // Valid token -> /selection with encoded query param
            val selResp = client.send(
                HttpRequest.newBuilder(URI.create("http://127.0.0.1:$port/selection?project=%2Ftmp%2Fagy-ide"))
                    .header("X-Auth-Token", token)
                    .GET()
                    .build(),
                HttpResponse.BodyHandlers.ofString(),
            )
            assertEquals(200, selResp.statusCode())
            assertTrue(selResp.body().contains("requested=/tmp/agy-ide"))
        } finally {
            server.stop()
        }
    }

    @Test
    fun `resolveRelativePath enforces project boundary`(@TempDir tempDir: Path) {
        val projectDir = tempDir.resolve("proj")
        val insideFile = projectDir.resolve("src/App.kt")
        val outsideFile = tempDir.resolve("other/Secret.kt")

        val (inside, rel) = SelectionTracker.resolveRelativePath(
            projectDir.toString(),
            insideFile.toString(),
            isLocal = true,
        )
        assertTrue(inside)
        assertEquals("src/App.kt", rel)

        val (outside, _) = SelectionTracker.resolveRelativePath(
            projectDir.toString(),
            outsideFile.toString(),
            isLocal = true,
        )
        assertFalse(outside)
    }
}
