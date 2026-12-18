package com.sendify.storage

import com.sendify.model.AppSettings
import com.sendify.model.ReceivedHistoryItem
import com.sendify.platform.PlatformBridge
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

class SettingsStore(private val platformBridge: PlatformBridge) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val configDirFile: File by lazy {
        File(platformBridge.configDir()).apply { mkdirs() }
    }

    private val settingsFile: File get() = File(configDirFile, "settings.json")
    private val historyFile: File get() = File(configDirFile, "history.json")

    fun loadSettings(): AppSettings {
        return try {
            if (settingsFile.exists()) {
                val parsed = json.decodeFromString<AppSettings>(settingsFile.readText())
                if (parsed.downloadDir.isBlank()) {
                    parsed.copy(downloadDir = platformBridge.defaultDownloadDir())
                } else {
                    parsed
                }
            } else {
                createDefaultSettings().also { saveSettings(it) }
            }
        } catch (_: Exception) {
            createDefaultSettings().also { saveSettings(it) }
        }
    }

    fun saveSettings(settings: AppSettings) {
        try {
            configDirFile.mkdirs()
            settingsFile.writeText(json.encodeToString(settings))
        } catch (_: Exception) {
        }
    }

    fun loadHistory(): List<ReceivedHistoryItem> {
        return try {
            if (historyFile.exists()) {
                json.decodeFromString<List<ReceivedHistoryItem>>(historyFile.readText())
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveHistory(items: List<ReceivedHistoryItem>) {
        try {
            configDirFile.mkdirs()
            historyFile.writeText(json.encodeToString(items.take(100)))
        } catch (_: Exception) {
        }
    }

    private fun createDefaultSettings(): AppSettings {
        return AppSettings(
            deviceId = UUID.randomUUID().toString(),
            deviceAlias = com.sendify.model.FunNicknames.random(),
            trustedDeviceIds = emptySet(),
            darkTheme = true,
            downloadDir = platformBridge.defaultDownloadDir(),
            port = 53318,
            requirePin = false,
            pinCode = "1234"
        )
    }
}
