package com.sendify

import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import com.sendify.platform.AndroidPlatformBridge
import com.sendify.state.JvmSendifyController
import com.sendify.ui.SendifyApp

class MainActivity : ComponentActivity() {

    private lateinit var bridge: AndroidPlatformBridge
    private lateinit var controller: JvmSendifyController
    private var multicastLock: WifiManager.MulticastLock? = null

    private val openFilesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        bridge.onFilesPicked(uris ?: emptyList())
    }

    private val openFolderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        bridge.onFolderPicked(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )

        acquireMulticastLock()

        bridge = AndroidPlatformBridge(
            context = applicationContext,
            launchFilePicker = { openFilesLauncher.launch(arrayOf("*/*")) },
            launchFolderPicker = { openFolderLauncher.launch(null) }
        )
        controller = JvmSendifyController(bridge)
        controller.start()

        handleShareIntent(intent)

        setContent {
            SendifyApp(controller)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleShareIntent(intent)
    }

    override fun onDestroy() {
        controller.stop()
        releaseMulticastLock()
        super.onDestroy()
    }

    private fun acquireMulticastLock() {
        try {
            val wifiManager = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            multicastLock = wifiManager.createMulticastLock("sendify_multicast").apply {
                setReferenceCounted(true)
                acquire()
            }
        } catch (_: Exception) {
        }
    }

    private fun releaseMulticastLock() {
        try {
            multicastLock?.let { if (it.isHeld) it.release() }
        } catch (_: Exception) {
        }
        multicastLock = null
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT)
                if (!sharedText.isNullOrBlank()) {
                    controller.stageText(sharedText)
                }
                val streamUri = getParcelableUri(intent, Intent.EXTRA_STREAM)
                if (streamUri != null) {
                    bridge.uriToPayload(streamUri)?.let {
                        controller.stageExternalPayloads(listOf(it))
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = getParcelableUriList(intent, Intent.EXTRA_STREAM)
                val payloads = uris.mapNotNull { bridge.uriToPayload(it) }
                if (payloads.isNotEmpty()) {
                    controller.stageExternalPayloads(payloads)
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUri(intent: Intent, key: String): Uri? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(key, Uri::class.java)
        } else {
            intent.getParcelableExtra(key)
        }
    }

    @Suppress("DEPRECATION")
    private fun getParcelableUriList(intent: Intent, key: String): List<Uri> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra(key, Uri::class.java) ?: emptyList()
        } else {
            intent.getParcelableArrayListExtra(key) ?: emptyList()
        }
    }
}
