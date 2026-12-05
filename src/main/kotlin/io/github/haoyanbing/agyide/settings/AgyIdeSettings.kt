package io.github.haoyanbing.agyide.settings

import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.components.PersistentStateComponent
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.State
import com.intellij.openapi.components.Storage

@Service(Service.Level.APP)
@State(
    name = "AgyIdeSettings",
    storages = [Storage("agy-ide.xml")],
)
class AgyIdeSettings : PersistentStateComponent<AgyIdeSettings.State> {

    data class State(
        var enabled: Boolean = true,
        var maxSelectionLines: Int = 500,
        var maxSelectionBytes: Int = 20480,
        var allowExternalFiles: Boolean = false,
    )

    private var myState = State()

    override fun getState(): State = myState

    override fun loadState(state: State) {
        myState = state
    }

    var enabled: Boolean
        get() = myState.enabled
        set(value) {
            myState.enabled = value
        }

    var maxSelectionLines: Int
        get() = myState.maxSelectionLines.coerceIn(10, 10000)
        set(value) {
            myState.maxSelectionLines = value.coerceIn(10, 10000)
        }

    var maxSelectionBytes: Int
        get() = myState.maxSelectionBytes.coerceIn(1024, 512 * 1024)
        set(value) {
            myState.maxSelectionBytes = value.coerceIn(1024, 512 * 1024)
        }

    var allowExternalFiles: Boolean
        get() = myState.allowExternalFiles
        set(value) {
            myState.allowExternalFiles = value
        }

    companion object {
        fun getInstance(): AgyIdeSettings =
            ApplicationManager.getApplication().getService(AgyIdeSettings::class.java)
    }
}
