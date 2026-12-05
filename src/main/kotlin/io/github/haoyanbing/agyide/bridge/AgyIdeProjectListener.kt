package io.github.haoyanbing.agyide.bridge

import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManagerListener

class AgyIdeProjectListener : ProjectManagerListener {
    override fun projectClosed(project: Project) {
        AgyIdeBridgeService.getInstance().onProjectClosed(project)
    }
}
