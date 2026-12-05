package io.github.haoyanbing.agyide.bridge

import com.intellij.openapi.Disposable
import com.intellij.openapi.application.ApplicationInfo
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.Service
import com.intellij.openapi.diagnostic.Logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.wm.WindowManager
import io.github.haoyanbing.agyide.model.HealthResponse
import io.github.haoyanbing.agyide.model.InstanceRecord
import io.github.haoyanbing.agyide.model.ProjectInfo
import io.github.haoyanbing.agyide.settings.AgyIdeSettings
import io.github.haoyanbing.agyide.ui.AgyIdeStatusBarWidgetFactory
import java.security.SecureRandom
import java.time.Instant

@Service(Service.Level.APP)
class AgyIdeBridgeService : Disposable {

    private val logger = Logger.getInstance(AgyIdeBridgeService::class.java)
    private val pid: Long = ProcessHandle.current().pid()
    private val authToken: String = generateAuthToken()
    private val startedAt: String = Instant.now().toString()
    private val discoveryStore = DiscoveryStore()
    private val tracker = SelectionTracker(this) { notifyStatusBars() }

    private val httpServer = LocalHttpServer(
        authToken = authToken,
        healthProvider = { buildHealthResponse() },
        selectionProvider = { projectPath -> tracker.getSelectionResponse(projectPath, paused) },
    )

    @Volatile
    var paused: Boolean = false
        private set

    val isServerRunning: Boolean
        get() = httpServer.isRunning

    val serverPort: Int
        get() = httpServer.port

    init {
        if (AgyIdeSettings.getInstance().enabled) {
            startServer()
        }
    }

    fun onProjectOpened(project: Project) {
        if (project.isDefault) return
        tracker.attachProject(project)
        if (AgyIdeSettings.getInstance().enabled && !httpServer.isRunning) {
            startServer()
        } else {
            syncDiscoveryFile()
        }
        notifyStatusBars()
    }

    fun onProjectClosed(project: Project) {
        if (project.isDefault) return
        tracker.detachProject(project)
        syncDiscoveryFile()
        notifyStatusBars()
    }

    fun onSettingsChanged() {
        val enabled = AgyIdeSettings.getInstance().enabled
        if (enabled) {
            if (!httpServer.isRunning) {
                startServer()
            }
            tracker.refreshAllProjects()
            syncDiscoveryFile()
        } else {
            stopServer()
        }
        notifyStatusBars()
    }

    fun togglePaused() {
        paused = !paused
        syncDiscoveryFile()
        notifyStatusBars()
    }

    fun getSnapshot(project: Project): CachedProjectSnapshot? = tracker.getSnapshotForProject(project)

    private fun startServer() {
        runCatching {
            val port = httpServer.start()
            logger.info("AGY IDE bridge started on 127.0.0.1:$port (pid=$pid)")
            syncDiscoveryFile()
        }.onFailure { err ->
            logger.warn("Failed to start AGY IDE local HTTP bridge", err)
        }
    }

    private fun stopServer() {
        httpServer.stop()
        discoveryStore.removeInstance(pid)
        logger.info("AGY IDE bridge stopped (pid=$pid)")
    }

    private fun syncDiscoveryFile() {
        if (!httpServer.isRunning) {
            discoveryStore.removeInstance(pid)
            return
        }
        val appInfo = ApplicationInfo.getInstance()
        val record = InstanceRecord(
            pid = pid,
            port = httpServer.port,
            token = authToken,
            ideName = appInfo.versionName,
            ideVersion = appInfo.fullVersion,
            startedAt = startedAt,
            updatedAt = Instant.now().toString(),
            paused = paused,
            projects = collectOpenProjects(),
        )
        runCatching {
            discoveryStore.writeInstance(record)
        }.onFailure { err ->
            logger.warn("Failed to update AGY IDE discovery file", err)
        }
    }

    private fun buildHealthResponse(): HealthResponse {
        val appInfo = ApplicationInfo.getInstance()
        return HealthResponse(
            pid = pid,
            ideName = appInfo.versionName,
            ideVersion = appInfo.fullVersion,
            paused = paused,
            projects = collectOpenProjects(),
        )
    }

    private fun collectOpenProjects(): List<ProjectInfo> {
        return ProjectManager.getInstance().openProjects
            .filter { !it.isDisposed && !it.isDefault && !it.basePath.isNullOrBlank() }
            .map { project ->
                ProjectInfo(
                    name = project.name,
                    basePath = SelectionTracker.normalizedPathString(project.basePath!!),
                )
            }
    }

    private fun notifyStatusBars() {
        ApplicationManager.getApplication().invokeLater {
            for (project in ProjectManager.getInstance().openProjects) {
                if (project.isDisposed || project.isDefault) continue
                WindowManager.getInstance().getStatusBar(project)
                    ?.updateWidget(AgyIdeStatusBarWidgetFactory.WIDGET_ID)
            }
        }
    }

    override fun dispose() {
        stopServer()
    }

    companion object {
        fun getInstance(): AgyIdeBridgeService =
            ApplicationManager.getApplication().getService(AgyIdeBridgeService::class.java)

        private fun generateAuthToken(): String {
            val bytes = ByteArray(32)
            SecureRandom().nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }
    }
}
