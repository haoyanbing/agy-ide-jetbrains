package io.github.haoyanbing.agyide.bridge

import com.intellij.openapi.Disposable
import com.intellij.openapi.util.Disposer
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.editor.Editor
import com.intellij.openapi.editor.EditorFactory
import com.intellij.openapi.editor.event.CaretEvent
import com.intellij.openapi.editor.event.CaretListener
import com.intellij.openapi.editor.event.DocumentEvent
import com.intellij.openapi.editor.event.DocumentListener
import com.intellij.openapi.editor.event.SelectionEvent
import com.intellij.openapi.editor.event.SelectionListener
import com.intellij.openapi.fileEditor.FileDocumentManager
import com.intellij.openapi.fileEditor.FileEditorManager
import com.intellij.openapi.fileEditor.FileEditorManagerEvent
import com.intellij.openapi.fileEditor.FileEditorManagerListener
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.util.Alarm
import io.github.haoyanbing.agyide.model.ActiveEditor
import io.github.haoyanbing.agyide.model.CursorPosition
import io.github.haoyanbing.agyide.model.ProjectInfo
import io.github.haoyanbing.agyide.model.SelectionRange
import io.github.haoyanbing.agyide.model.SelectionResponse
import io.github.haoyanbing.agyide.model.SelectionTruncator
import io.github.haoyanbing.agyide.settings.AgyIdeSettings
import java.nio.file.Path
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

data class CachedProjectSnapshot(
    val projectInfo: ProjectInfo,
    val activeEditor: ActiveEditor?,
    val reason: String?,
)

class SelectionTracker(
    private val parentDisposable: Disposable,
    private val onStateChanged: (projectBasePath: String?) -> Unit,
) {
    private val snapshots = ConcurrentHashMap<String, CachedProjectSnapshot>()
    private val projectDisposables = ConcurrentHashMap<String, Disposable>()
    private val documentAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, parentDisposable)

    @Volatile
    private var lastFocusedProjectKey: String? = null

    init {
        val multicaster = EditorFactory.getInstance().eventMulticaster

        multicaster.addSelectionListener(
            object : SelectionListener {
                override fun selectionChanged(e: SelectionEvent) {
                    handleEditorEvent(e.editor)
                }
            },
            parentDisposable,
        )

        multicaster.addCaretListener(
            object : CaretListener {
                override fun caretPositionChanged(event: CaretEvent) {
                    handleEditorEvent(event.editor)
                }
            },
            parentDisposable,
        )

        multicaster.addDocumentListener(
            object : DocumentListener {
                override fun documentChanged(event: DocumentEvent) {
                    documentAlarm.cancelAllRequests()
                    documentAlarm.addRequest({
                        for (editor in EditorFactory.getInstance().getEditors(event.document)) {
                            handleEditorEvent(editor)
                        }
                    }, 100)
                }
            },
            parentDisposable,
        )
    }

    fun attachProject(project: Project) {
        if (project.isDisposed || project.isDefault) return
        val key = normalizedProjectKey(project.basePath) ?: return
        val existing = projectDisposables.remove(key)
        if (existing != null) {
            Disposer.dispose(existing)
        }
        val projectDisposable = Disposer.newDisposable(parentDisposable, "agy-ide-project-$key")
        projectDisposables[key] = projectDisposable

        val connection = project.messageBus.connect(projectDisposable)
        connection.subscribe(
            FileEditorManagerListener.FILE_EDITOR_MANAGER,
            object : FileEditorManagerListener {
                override fun selectionChanged(event: FileEditorManagerEvent) {
                    refreshProjectOnEdt(project)
                }

                override fun fileClosed(source: FileEditorManager, file: VirtualFile) {
                    refreshProjectOnEdt(project)
                }
            },
        )
        ApplicationManager.getApplication().invokeLater {
            if (!project.isDisposed) {
                refreshProjectOnEdt(project)
            }
        }
    }

    fun detachProject(project: Project) {
        val key = normalizedProjectKey(project.basePath) ?: return
        projectDisposables.remove(key)?.let { Disposer.dispose(it) }
        snapshots.remove(key)
        if (lastFocusedProjectKey == key) {
            lastFocusedProjectKey = snapshots.keys.firstOrNull()
        }
        onStateChanged(key)
    }

    fun refreshAllProjects() {
        ApplicationManager.getApplication().invokeLater {
            for (project in ProjectManager.getInstance().openProjects) {
                if (!project.isDisposed && !project.isDefault) {
                    refreshProjectOnEdt(project)
                }
            }
        }
    }

    fun getSelectionResponse(requestedProjectPath: String?, paused: Boolean): SelectionResponse {
        val key = if (!requestedProjectPath.isNullOrBlank()) {
            normalizedPathString(requestedProjectPath)
        } else {
            lastFocusedProjectKey ?: snapshots.keys.firstOrNull()
        }

        val cached = key?.let { snapshots[it] }
            ?: return SelectionResponse(
                paused = paused,
                project = null,
                activeEditor = null,
                reason = if (paused) "paused" else "project_not_found",
            )

        if (paused) {
            return SelectionResponse(
                paused = true,
                project = cached.projectInfo,
                activeEditor = null,
                reason = "paused",
            )
        }

        return SelectionResponse(
            paused = false,
            project = cached.projectInfo,
            activeEditor = cached.activeEditor,
            reason = cached.reason,
        )
    }

    fun getSnapshotForProject(project: Project): CachedProjectSnapshot? {
        val key = normalizedProjectKey(project.basePath) ?: return null
        return snapshots[key]
    }

    private fun handleEditorEvent(editor: Editor) {
        val project = editor.project ?: return
        if (project.isDisposed || project.isDefault) return
        val activeEditor = FileEditorManager.getInstance(project).selectedTextEditor
        if (activeEditor != null && activeEditor != editor) {
            return
        }
        captureEditorOnEdt(project, editor)
    }

    private fun refreshProjectOnEdt(project: Project) {
        if (project.isDisposed || project.isDefault) return
        val editor = FileEditorManager.getInstance(project).selectedTextEditor
        captureEditorOnEdt(project, editor)
    }

    private fun captureEditorOnEdt(project: Project, editor: Editor?) {
        val rawBasePath = project.basePath ?: return
        val projectKey = normalizedPathString(rawBasePath)
        val projectInfo = ProjectInfo(name = project.name, basePath = projectKey)
        lastFocusedProjectKey = projectKey

        if (editor == null || editor.isDisposed) {
            snapshots[projectKey] = CachedProjectSnapshot(projectInfo, null, "no_editor")
            onStateChanged(projectKey)
            return
        }

        val virtualFile = FileDocumentManager.getInstance().getFile(editor.document)
        if (virtualFile == null) {
            snapshots[projectKey] = CachedProjectSnapshot(projectInfo, null, "no_editor")
            onStateChanged(projectKey)
            return
        }

        val settings = AgyIdeSettings.getInstance()
        val isLocal = virtualFile.isInLocalFileSystem
        val filePath = if (isLocal) normalizedPathString(virtualFile.path) else virtualFile.url
        val (isInProject, relativePath) = resolveRelativePath(projectKey, filePath, isLocal)

        if (!isInProject && !settings.allowExternalFiles) {
            snapshots[projectKey] = CachedProjectSnapshot(projectInfo, null, "external_file_blocked")
            onStateChanged(projectKey)
            return
        }

        val caret = editor.caretModel.primaryCaret
        val caretPos = caret.logicalPosition
        val cursor = CursorPosition(line = caretPos.line + 1, column = caretPos.column + 1)

        val selectionModel = editor.selectionModel
        val selectionRange = if (selectionModel.hasSelection()) {
            val startOffset = selectionModel.selectionStart
            val endOffset = selectionModel.selectionEnd
            val rawSelected = selectionModel.selectedText ?: ""
            val startPos = editor.offsetToLogicalPosition(startOffset)
            val endPos = editor.offsetToLogicalPosition(endOffset)
            val adjustedEndLine = if (endPos.column == 0 && endPos.line > startPos.line) {
                endPos.line
            } else {
                endPos.line + 1
            }
            val truncated = SelectionTruncator.truncate(
                rawText = rawSelected,
                maxLines = settings.maxSelectionLines,
                maxBytes = settings.maxSelectionBytes,
            )
            SelectionRange(
                startLine = startPos.line + 1,
                startColumn = startPos.column + 1,
                endLine = adjustedEndLine,
                endColumn = endPos.column + 1,
                text = truncated.text,
                truncated = truncated.truncated,
                totalLines = truncated.totalLines,
                totalBytes = truncated.totalBytes,
            )
        } else {
            null
        }

        val languageId = virtualFile.fileType.name.lowercase().replace(' ', '-')
        val activeEditor = ActiveEditor(
            filePath = filePath,
            relativePath = relativePath,
            languageId = languageId,
            isInProject = isInProject,
            cursor = cursor,
            selection = selectionRange,
            updatedAt = Instant.now().toString(),
        )

        snapshots[projectKey] = CachedProjectSnapshot(projectInfo, activeEditor, null)
        onStateChanged(projectKey)
    }

    companion object {
        fun normalizedProjectKey(basePath: String?): String? {
            if (basePath.isNullOrBlank()) return null
            return normalizedPathString(basePath)
        }

        fun normalizedPathString(rawPath: String): String {
            return runCatching {
                val p = Path.of(rawPath).toAbsolutePath().normalize()
                runCatching { p.toRealPath() }.getOrDefault(p).toString()
            }.getOrDefault(rawPath)
        }

        fun resolveRelativePath(
            projectBasePath: String,
            filePath: String,
            isLocal: Boolean,
        ): Pair<Boolean, String> {
            if (!isLocal) {
                return false to filePath
            }
            return runCatching {
                val projPath = Path.of(projectBasePath).toAbsolutePath().normalize()
                val fPath = Path.of(filePath).toAbsolutePath().normalize()
                if (fPath.startsWith(projPath)) {
                    val rel = projPath.relativize(fPath).toString().replace('\\', '/')
                    true to rel
                } else {
                    false to filePath
                }
            }.getOrDefault(false to filePath)
        }
    }
}
