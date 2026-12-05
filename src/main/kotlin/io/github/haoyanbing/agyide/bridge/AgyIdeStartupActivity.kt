package io.github.haoyanbing.agyide.bridge

import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity

class AgyIdeStartupActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        AgyIdeBridgeService.getInstance().onProjectOpened(project)
    }
}
