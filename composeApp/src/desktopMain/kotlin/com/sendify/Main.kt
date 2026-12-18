package com.sendify

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sendify.platform.DesktopPlatformBridge
import com.sendify.state.JvmSendifyController
import com.sendify.ui.SendifyApp
import java.awt.BasicStroke
import java.awt.Color
import java.awt.Component
import java.awt.Container
import java.awt.Dimension
import java.awt.RenderingHints
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetAdapter
import java.awt.dnd.DropTargetDragEvent
import java.awt.dnd.DropTargetDropEvent
import java.awt.dnd.DropTargetEvent
import java.awt.event.ContainerAdapter
import java.awt.event.ContainerEvent
import java.awt.geom.Arc2D
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.io.File

private fun createSendifyWindowIcon(): BitmapPainter {
    val size = 128
    val img = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val g = img.createGraphics()
    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)

    g.color = Color(0x0D, 0x0D, 0x10)
    g.fillRoundRect(4, 4, size - 8, size - 8, 30, 30)

    val cx = size / 2.0
    val cy = size / 2.0
    val outerR = size * 0.34
    val innerR = size * 0.22

    g.color = Color(0xFF, 0x9F, 0x0A)
    g.stroke = BasicStroke(10f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.draw(Arc2D.Double(cx - outerR, cy - outerR, outerR * 2, outerR * 2, 55.0, -155.0, Arc2D.OPEN))
    g.draw(Arc2D.Double(cx - outerR, cy - outerR, outerR * 2, outerR * 2, 235.0, -155.0, Arc2D.OPEN))

    g.color = Color(0xF5, 0xF5, 0xF7)
    g.stroke = BasicStroke(6.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
    g.draw(Arc2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2, 150.0, -110.0, Arc2D.OPEN))
    g.draw(Arc2D.Double(cx - innerR, cy - innerR, innerR * 2, innerR * 2, 330.0, -110.0, Arc2D.OPEN))

    g.color = Color(0xFF, 0x9F, 0x0A)
    val dotR = size * 0.065
    g.fill(Ellipse2D.Double(cx - dotR, cy - dotR, dotR * 2, dotR * 2))

    g.dispose()
    return BitmapPainter(img.toComposeImageBitmap())
}

private fun installRecursiveDropTarget(
    component: Component,
    onDragChange: (Boolean) -> Unit,
    onFilesDropped: (List<File>) -> Unit
) {
    val listener = object : DropTargetAdapter() {
        override fun dragEnter(dtde: DropTargetDragEvent) {
            if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                dtde.acceptDrag(DnDConstants.ACTION_COPY)
                onDragChange(true)
            } else {
                dtde.rejectDrag()
            }
        }

        override fun dragOver(dtde: DropTargetDragEvent) {
            if (dtde.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                dtde.acceptDrag(DnDConstants.ACTION_COPY)
            }
        }

        override fun dragExit(dte: DropTargetEvent) {
            onDragChange(false)
        }

        override fun drop(evt: DropTargetDropEvent) {
            onDragChange(false)
            try {
                if (evt.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                    evt.acceptDrop(DnDConstants.ACTION_COPY)
                    @Suppress("UNCHECKED_CAST")
                    val dropped = evt.transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
                    if (!dropped.isNullOrEmpty()) {
                        onFilesDropped(dropped)
                    }
                    evt.dropComplete(true)
                } else {
                    evt.rejectDrop()
                }
            } catch (_: Exception) {
                evt.dropComplete(false)
            }
        }
    }

    component.dropTarget = DropTarget(component, DnDConstants.ACTION_COPY, listener, true)

    if (component is Container) {
        component.components.forEach { child ->
            installRecursiveDropTarget(child, onDragChange, onFilesDropped)
        }
        component.addContainerListener(object : ContainerAdapter() {
            override fun componentAdded(e: ContainerEvent) {
                installRecursiveDropTarget(e.child, onDragChange, onFilesDropped)
            }
        })
    }
}

fun main() = application {
    val bridge = remember { DesktopPlatformBridge() }
    val controller = remember { JvmSendifyController(bridge) }
    val windowIcon = remember { createSendifyWindowIcon() }

    DisposableEffect(Unit) {
        controller.start()
        onDispose {
            controller.stop()
        }
    }

    val windowState = rememberWindowState(width = 460.dp, height = 760.dp)

    Window(
        onCloseRequest = {
            controller.stop()
            exitApplication()
        },
        state = windowState,
        title = "Sendify",
        icon = windowIcon
    ) {
        DisposableEffect(window) {
            window.minimumSize = Dimension(380, 560)
            installRecursiveDropTarget(
                component = window,
                onDragChange = { dragging -> controller.setDraggingFiles(dragging) },
                onFilesDropped = { files ->
                    val payloads = bridge.filesToPayloads(files)
                    controller.stageExternalPayloads(payloads)
                }
            )
            onDispose {
                window.dropTarget = null
            }
        }

        SendifyApp(controller)
    }
}
