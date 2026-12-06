package io.github.haoyanbing.agyide.ui

import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.popup.JBPopupFactory
import com.intellij.openapi.util.IconLoader
import com.intellij.openapi.wm.StatusBar
import com.intellij.openapi.wm.StatusBarWidget
import com.intellij.openapi.wm.StatusBarWidgetFactory
import com.intellij.ui.awt.RelativePoint
import com.intellij.util.Consumer
import io.github.haoyanbing.agyide.bridge.AgyIdeBridgeService
import io.github.haoyanbing.agyide.settings.AgyIdeConfigurable
import io.github.haoyanbing.agyide.settings.AgyIdeSettings
import java.awt.Point
import java.awt.event.MouseEvent
import javax.swing.Icon

class AgyIdeStatusBarWidgetFactory : StatusBarWidgetFactory {

    override fun getId(): String = WIDGET_ID

    override fun getDisplayName(): String = "AGY IDE Bridge"

    override fun isAvailable(project: Project): Boolean = true

    override fun createWidget(project: Project): StatusBarWidget = AgyIdeStatusBarWidget(project)

    override fun canBeEnabledOn(statusBar: StatusBar): Boolean = true

    companion object {
        const val WIDGET_ID: String = "io.github.haoyanbing.agyide.statusBar"

        internal val ICON_RUNNING: Icon =
            IconLoader.getIcon("/icons/agyIdeRunning.svg", AgyIdeStatusBarWidgetFactory::class.java)
        internal val ICON_PAUSED: Icon =
            IconLoader.getIcon("/icons/agyIdePaused.svg", AgyIdeStatusBarWidgetFactory::class.java)
        internal val ICON_OFF: Icon =
            IconLoader.getIcon("/icons/agyIdeOff.svg", AgyIdeStatusBarWidgetFactory::class.java)
    }
}

private class AgyIdeStatusBarWidget(
    private val project: Project,
) : StatusBarWidget, StatusBarWidget.IconPresentation {

    override fun ID(): String = AgyIdeStatusBarWidgetFactory.WIDGET_ID

    override fun getPresentation(): StatusBarWidget.WidgetPresentation = this

    override fun install(statusBar: StatusBar) = Unit

    override fun dispose() = Unit

    override fun getIcon(): Icon {
        val settings = AgyIdeSettings.getInstance()
        val bridge = AgyIdeBridgeService.getInstance()
        return when {
            !settings.enabled || !bridge.isServerRunning -> AgyIdeStatusBarWidgetFactory.ICON_OFF
            bridge.paused -> AgyIdeStatusBarWidgetFactory.ICON_PAUSED
            else -> AgyIdeStatusBarWidgetFactory.ICON_RUNNING
        }
    }

    override fun getTooltipText(): String {
        val settings = AgyIdeSettings.getInstance()
        val bridge = AgyIdeBridgeService.getInstance()
        if (!settings.enabled || !bridge.isServerRunning) {
            return "AGY IDE: Off (click for options)"
        }
        if (bridge.paused) {
            return "AGY IDE: Paused (click to resume)"
        }
        val snapshot = bridge.getSnapshot(project)
        val editor = snapshot?.activeEditor
        val location = when {
            editor == null -> snapshot?.reason ?: "ready"
            editor.selection != null -> "${editor.relativePath}:${editor.selection.startLine}-${editor.selection.endLine}"
            else -> "${editor.relativePath}:${editor.cursor.line}"
        }
        return "AGY IDE: Running (127.0.0.1:${bridge.serverPort}) — $location"
    }

    override fun getClickConsumer(): Consumer<MouseEvent> = Consumer { event ->
        val bridge = AgyIdeBridgeService.getInstance()
        val settings = AgyIdeSettings.getInstance()
        val snapshot = bridge.getSnapshot(project)

        val group = DefaultActionGroup()

        val statusLabel = when {
            !settings.enabled || !bridge.isServerRunning -> "Bridge: Off"
            bridge.paused -> "Bridge: Paused (port ${bridge.serverPort})"
            snapshot?.activeEditor != null -> {
                val ed = snapshot.activeEditor
                val fileName = ed.relativePath.substringAfterLast('/').substringAfterLast('\\')
                val sel = ed.selection
                if (sel != null) {
                    val range = if (sel.startLine == sel.endLine) "${sel.startLine}" else "${sel.startLine}-${sel.endLine}"
                    "Synced: $fileName:$range"
                } else {
                    "Synced: $fileName:${ed.cursor.line} (cursor)"
                }
            }
            else -> "Bridge: Running on 127.0.0.1:${bridge.serverPort}"
        }

        group.add(object : AnAction(statusLabel) {
            override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
            override fun actionPerformed(e: AnActionEvent) = Unit
            override fun update(e: AnActionEvent) {
                e.presentation.isEnabled = false
            }
        })
        group.addSeparator()

        if (settings.enabled && bridge.isServerRunning) {
            val toggleTitle = if (bridge.paused) "Resume Selection Sync" else "Pause Selection Sync"
            group.add(object : AnAction(toggleTitle) {
                override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
                override fun actionPerformed(e: AnActionEvent) {
                    bridge.togglePaused()
                }
            })
        }

        group.add(object : AnAction("AGY IDE Settings...") {
            override fun getActionUpdateThread(): ActionUpdateThread = ActionUpdateThread.BGT
            override fun actionPerformed(e: AnActionEvent) {
                ShowSettingsUtil.getInstance().showSettingsDialog(project, AgyIdeConfigurable::class.java)
            }
        })

        val popup = JBPopupFactory.getInstance().createActionGroupPopup(
            "AGY IDE",
            group,
            DataContext.EMPTY_CONTEXT,
            JBPopupFactory.ActionSelectionAid.SPEEDSEARCH,
            true,
        )
        val component = event.component
        val point = Point(0, -popup.content.preferredSize.height)
        popup.show(RelativePoint(component, point))
    }
}
