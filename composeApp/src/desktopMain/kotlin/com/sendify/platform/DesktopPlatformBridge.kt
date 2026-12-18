package com.sendify.platform

import com.sendify.model.DevicePlatform
import com.sendify.model.OutgoingPayload
import com.sendify.model.TransferKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.FileInputStream
import java.net.InetAddress
import java.util.UUID
import javax.swing.JFileChooser
import javax.swing.SwingUtilities
import javax.swing.UIManager

class DesktopPlatformBridge : PlatformBridge {
    init {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName())
        } catch (_: Exception) {
        }
    }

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

    override suspend fun pickFiles(): List<OutgoingPayload> = withContext(Dispatchers.IO) {
        var selected: Array<File> = emptyArray()
        SwingUtilities.invokeAndWait {
            val chooser = JFileChooser().apply {
                dialogTitle = "Sélectionner des fichiers à envoyer"
                isMultiSelectionEnabled = true
                fileSelectionMode = JFileChooser.FILES_ONLY
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                selected = chooser.selectedFiles
            }
        }
        filesToPayloads(selected.toList())
    }

    override suspend fun pickFolder(): List<OutgoingPayload> = withContext(Dispatchers.IO) {
        var folder: File? = null
        SwingUtilities.invokeAndWait {
            val chooser = JFileChooser().apply {
                dialogTitle = "Sélectionner un dossier à envoyer"
                isMultiSelectionEnabled = false
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                folder = chooser.selectedFile
            }
        }
        val dir = folder ?: return@withContext emptyList()
        filesToPayloads(listOf(dir))
    }

    override suspend fun pickDownloadDirectory(): String? = withContext(Dispatchers.IO) {
        var folder: File? = null
        SwingUtilities.invokeAndWait {
            val chooser = JFileChooser(File(defaultDownloadDir())).apply {
                dialogTitle = "Choisir le dossier de réception Sendify"
                isMultiSelectionEnabled = false
                fileSelectionMode = JFileChooser.DIRECTORIES_ONLY
            }
            if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                folder = chooser.selectedFile
            }
        }
        folder?.apply { mkdirs() }?.absolutePath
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
