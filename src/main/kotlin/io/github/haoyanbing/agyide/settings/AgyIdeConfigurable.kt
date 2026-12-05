package io.github.haoyanbing.agyide.settings

import com.intellij.openapi.options.Configurable
import com.intellij.ui.JBIntSpinner
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.util.ui.FormBuilder
import io.github.haoyanbing.agyide.bridge.AgyIdeBridgeService
import javax.swing.JComponent
import javax.swing.JPanel

class AgyIdeConfigurable : Configurable {

    private var rootPanel: JPanel? = null
    private lateinit var enabledCheckBox: JBCheckBox
    private lateinit var maxLinesSpinner: JBIntSpinner
    private lateinit var maxKbSpinner: JBIntSpinner
    private lateinit var allowExternalCheckBox: JBCheckBox

    override fun getDisplayName(): String = "AGY IDE"

    override fun createComponent(): JComponent {
        val settings = AgyIdeSettings.getInstance()
        enabledCheckBox = JBCheckBox("Enable local AGY CLI bridge server", settings.enabled)
        maxLinesSpinner = JBIntSpinner(settings.maxSelectionLines, 10, 10000, 50)
        maxKbSpinner = JBIntSpinner((settings.maxSelectionBytes / 1024).coerceAtLeast(1), 1, 512, 4)
        allowExternalCheckBox = JBCheckBox(
            "Allow syncing files outside the open project directory",
            settings.allowExternalFiles,
        )

        rootPanel = FormBuilder.createFormBuilder()
            .addComponent(enabledCheckBox)
            .addLabeledComponent(JBLabel("Max selection lines:"), maxLinesSpinner)
            .addLabeledComponent(JBLabel("Max selection size (KB):"), maxKbSpinner)
            .addComponent(allowExternalCheckBox)
            .addComponentFillVertically(JPanel(), 0)
            .panel

        return rootPanel!!
    }

    override fun isModified(): Boolean {
        val settings = AgyIdeSettings.getInstance()
        return enabledCheckBox.isSelected != settings.enabled ||
            maxLinesSpinner.number != settings.maxSelectionLines ||
            maxKbSpinner.number * 1024 != settings.maxSelectionBytes ||
            allowExternalCheckBox.isSelected != settings.allowExternalFiles
    }

    override fun apply() {
        val settings = AgyIdeSettings.getInstance()
        settings.enabled = enabledCheckBox.isSelected
        settings.maxSelectionLines = maxLinesSpinner.number
        settings.maxSelectionBytes = maxKbSpinner.number * 1024
        settings.allowExternalFiles = allowExternalCheckBox.isSelected
        AgyIdeBridgeService.getInstance().onSettingsChanged()
    }

    override fun reset() {
        val settings = AgyIdeSettings.getInstance()
        enabledCheckBox.isSelected = settings.enabled
        maxLinesSpinner.number = settings.maxSelectionLines
        maxKbSpinner.number = (settings.maxSelectionBytes / 1024).coerceAtLeast(1)
        allowExternalCheckBox.isSelected = settings.allowExternalFiles
    }

    override fun disposeUIResources() {
        rootPanel = null
    }
}
