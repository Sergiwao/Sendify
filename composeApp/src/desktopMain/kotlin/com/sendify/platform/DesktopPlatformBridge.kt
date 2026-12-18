package com.sendify.platform

import com.sendify.model.DevicePlatform
import com.sendify.model.OutgoingPayload
import com.sendify.model.TransferKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.util.UUID

class DesktopPlatformBridge : PlatformBridge {

    override val platform: DevicePlatform = run {
        val os = System.getProperty("os.name").lowercase()
        when {
            os.contains("win") -> DevicePlatform.WINDOWS
            os.contains("mac") -> DevicePlatform.MACOS
            os.contains("nux") || os.contains("nix") -> DevicePlatform.LINUX
            else -> DevicePlatform.WINDOWS
        }
    }

    override fun defaultDeviceAlias(): String {
        return try {
            InetAddress.getLocalHost().hostName.takeIf { it.isNotBlank() } ?: "PC Sendify"
        } catch (_: Exception) {
            "PC Sendify"
        }
    }

    override fun defaultDownloadDir(): String {
        val home = System.getProperty("user.home")
        val dir = File(home, "Downloads${File.separator}Sendify")
        dir.mkdirs()
        return dir.absolutePath
    }

    override fun configDir(): String {
        val appData = System.getenv("APPDATA")
        val base = if (!appData.isNullOrBlank()) File(appData, "Sendify") else File(System.getProperty("user.home"), ".sendify")
        base.mkdirs()
        return base.absolutePath
    }

    /**
     * Native OS File Explorer dialog (Windows 10/11 Explorer via AWT FileDialog).
     */
    override suspend fun pickFiles(): List<OutgoingPayload> = withContext(Dispatchers.IO) {
        val dialog = FileDialog(null as Frame?, "Sélectionner des fichiers à envoyer", FileDialog.LOAD).apply {
            isMultipleMode = true
            isVisible = true
        }
        val selected = dialog.files?.toList().orEmpty()
        dialog.dispose()
        filesToPayloads(selected)
    }

    /**
     * Native Windows Explorer folder picker via Windows Forms modern FolderBrowserDialog.
     */
    override suspend fun pickFolder(): List<OutgoingPayload> = withContext(Dispatchers.IO) {
        val folder = pickNativeWindowsFolder("Sélectionner un dossier à envoyer", null)
            ?: return@withContext emptyList()
        filesToPayloads(listOf(folder))
    }

    override suspend fun pickDownloadDirectory(): String? = withContext(Dispatchers.IO) {
        val folder = pickNativeWindowsFolder("Choisir le dossier de réception Sendify", defaultDownloadDir())
        folder?.apply { mkdirs() }?.absolutePath
    }

    private fun pickNativeWindowsFolder(title: String, initialPath: String?): File? {
        return try {
            val safeTitle = title.replace("'", "''")
            val safeInitial = (initialPath ?: "").replace("'", "''")
            val script = buildString {
                append("Add-Type -AssemblyName System.Windows.Forms; ")
                append("[System.Windows.Forms.Application]::EnableVisualStyles(); ")
                append("\$d = New-Object System.Windows.Forms.FolderBrowserDialog; ")
                append("\$d.Description = '$safeTitle'; ")
                append("\$d.UseDescriptionForTitle = \$true; ")
                append("\$d.AutoUpgradeEnabled = \$true; ")
                append("\$d.ShowNewFolderButton = \$true; ")
                if (safeInitial.isNotBlank()) {
                    append("if (Test-Path '$safeInitial') { \$d.SelectedPath = '$safeInitial' }; ")
                }
                append("\$owner = New-Object System.Windows.Forms.Form; ")
                append("\$owner.TopMost = \$true; ")
                append("if (\$d.ShowDialog(\$owner) -eq [System.Windows.Forms.DialogResult]::OK) { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8; Write-Output \$d.SelectedPath }")
            }
            val process = ProcessBuilder(
                "powershell.exe",
                "-NoProfile",
                "-STA",
                "-WindowStyle", "Hidden",
                "-Command", script
            ).redirectErrorStream(true).start()

            val output = process.inputStream.bufferedReader(Charsets.UTF_8).readText().trim()
            process.waitFor()
            val pathLine = output.lines().lastOrNull { it.isNotBlank() }?.trim()
            if (!pathLine.isNullOrBlank()) File(pathLine).takeIf { it.exists() } else null
        } catch (_: Exception) {
            null
        }
    }

    fun filesToPayloads(files: List<File>): List<OutgoingPayload> {
        val result = mutableListOf<OutgoingPayload>()
        for (file in files) {
            if (!file.exists()) continue
            if (file.isFile) {
                result.add(
                    OutgoingPayload(
                        id = UUID.randomUUID().toString(),
                        name = file.name,
                        relativePath = file.name,
                        sizeBytes = file.length(),
                        kind = TransferKind.FILE,
                        sourceRef = file.absolutePath
                    )
                )
            } else if (file.isDirectory) {
                val rootName = file.name
                file.walkTopDown().filter { it.isFile }.forEach { child ->
                    val rel = child.relativeTo(file).path.replace('\\', '/')
                    result.add(
                        OutgoingPayload(
                            id = UUID.randomUUID().toString(),
                            name = child.name,
                            relativePath = "$rootName/$rel",
                            sizeBytes = child.length(),
                            kind = TransferKind.FILE,
                            sourceRef = child.absolutePath
                        )
                    )
                }
            }
        }
        return result
    }

    override fun readClipboardText(): String? {
        return try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            if (clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                clipboard.getData(DataFlavor.stringFlavor) as? String
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    override fun writeClipboardText(text: String) {
        try {
            val clipboard = Toolkit.getDefaultToolkit().systemClipboard
            clipboard.setContents(StringSelection(text), null)
        } catch (_: Exception) {
        }
    }

    override fun openFileOrFolder(path: String) {
        try {
            val file = File(path)
            if (file.exists() && Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(file)
            }
        } catch (_: Exception) {
        }
    }

    override fun openUrl(url: String) {
        try {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(java.net.URI(url))
            }
        } catch (_: Exception) {
        }
    }

    override fun triggerHaptic(strong: Boolean) {
        // Desktop has no haptic motor
    }

    override fun openInputStream(sourceRef: String): Any? {
        val f = File(sourceRef)
        return if (f.exists() && f.isFile) FileInputStream(f) else null
    }
}
