package com.sendify.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sendify.model.ActivePortalTransfer
import com.sendify.model.PortalDirection
import com.sendify.model.PortalPhase
import com.sendify.model.TransferKind
import com.sendify.model.formatBytes
import com.sendify.model.formatSpeed
import com.sendify.ui.portal.DoctorStrangePortal
import com.sendify.ui.theme.LocalAccentPalette
import com.sendify.ui.theme.SendifyColors

@Composable
fun TransferOverlay(
    transfer: ActivePortalTransfer,
    onCancel: () -> Unit,
    onDismiss: () -> Unit,
    onCopyText: (String) -> Unit,
    onOpenPath: (String) -> Unit
) {
    val palette = LocalAccentPalette.current
    val isFinished = transfer.phase == PortalPhase.COMPLETED ||
        transfer.phase == PortalPhase.FAILED ||
        transfer.phase == PortalPhase.CANCELLED

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFA050507))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 420.dp)
                .fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(100))
                    .background(Color(0xFF1C1C1E))
                    .border(0.75.dp, Color(0x1EFFFFFF), RoundedCornerShape(100))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = if (transfer.direction == PortalDirection.SENDING) {
                        Icons.Rounded.ArrowUpward
                    } else {
                        Icons.Rounded.ArrowDownward
                    },
                    contentDescription = null,
                    tint = palette.primaryDark,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = if (transfer.direction == PortalDirection.SENDING) {
                        "Envoi vers ${transfer.peerAlias}"
                    } else {
                        "Réception de ${transfer.peerAlias}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = Color(0xFFE5E5EA),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(Modifier.height(12.dp))

            Text(
                text = when (transfer.phase) {
                    PortalPhase.OPENING -> if (transfer.direction == PortalDirection.SENDING) {
                        "En attente d'acceptation..."
                    } else {
                        "Ouverture du portail..."
                    }
                    PortalPhase.TRANSFERRING -> transfer.currentItemName
                    PortalPhase.COMPLETED -> if (transfer.direction == PortalDirection.SENDING) {
                        "Transfert envoyé"
                    } else if (transfer.currentItemKind == TransferKind.TEXT) {
                        "Texte reçu"
                    } else {
                        "Reçu avec succès"
                    }
                    PortalPhase.FAILED -> transfer.errorMessage ?: "Échec du transfert"
                    PortalPhase.CANCELLED -> transfer.errorMessage ?: "Transfert annulé"
                },
                style = MaterialTheme.typography.titleLarge,
                color = Color.White,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(8.dp))

            DoctorStrangePortal(
                direction = transfer.direction,
                phase = transfer.phase,
                progress = transfer.progress,
                speedBytesPerSec = transfer.speedBytesPerSec,
                itemName = transfer.currentItemName,
                itemKind = transfer.currentItemKind,
                previewText = transfer.previewText,
                modifier = Modifier.size(290.dp)
            )

            // If received text is ready, show clean preview box
            if (transfer.phase == PortalPhase.COMPLETED &&
                transfer.direction == PortalDirection.RECEIVING &&
                !transfer.receivedText.isNullOrBlank()
            ) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xFF1C1C1E))
                        .border(0.75.dp, Color(0x22FFFFFF), RoundedCornerShape(14.dp))
                        .padding(14.dp)
                ) {
                    Text(
                        text = transfer.receivedText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Apple-style metric strip
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1C1C1E))
                    .border(0.75.dp, Color(0x18FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                MetricColumn(
                    label = "PROGRESSION",
                    value = "${(transfer.progress * 100).toInt()}%",
                    accentColor = palette.primaryDark,
                    highlight = true
                )
                MetricColumn(
                    label = "DÉBIT",
                    value = if (transfer.phase == PortalPhase.TRANSFERRING) {
                        formatSpeed(transfer.speedBytesPerSec)
                    } else {
                        "—"
                    },
                    accentColor = palette.primaryDark
                )
                MetricColumn(
                    label = "TAILLE",
                    value = formatBytes(transfer.totalBytes),
                    accentColor = palette.primaryDark
                )
            }

            if (transfer.items.size > 1) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Élément ${transfer.currentItemIndex + 1} sur ${transfer.items.size}",
                    style = MaterialTheme.typography.labelSmall,
                    color = SendifyColors.DarkLabelSecondary
                )
            }

            Spacer(Modifier.height(22.dp))

            if (isFinished) {
                val receivedText = transfer.receivedText
                val receivedPath = transfer.receivedPath
                val showCopy = transfer.phase == PortalPhase.COMPLETED &&
                    transfer.direction == PortalDirection.RECEIVING &&
                    !receivedText.isNullOrBlank()
                val showOpen = transfer.phase == PortalPhase.COMPLETED &&
                    transfer.direction == PortalDirection.RECEIVING &&
                    !receivedPath.isNullOrBlank()

                if (showCopy || showOpen) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF2C2C2E),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1f).height(50.dp)
                        ) {
                            Text("Fermer", fontWeight = FontWeight.Medium)
                        }
                        Button(
                            onClick = {
                                if (showCopy && receivedText != null) {
                                    onCopyText(receivedText)
                                } else if (showOpen && receivedPath != null) {
                                    onOpenPath(receivedPath)
                                }
                                onDismiss()
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.primaryDark,
                                contentColor = palette.onPrimaryDark
                            ),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.weight(1.35f).height(50.dp)
                        ) {
                            Icon(
                                imageVector = if (showCopy) Icons.Rounded.ContentCopy else Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (showCopy) "Copier" else "Ouvrir",
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 15.sp
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = onDismiss,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.primaryDark,
                            contentColor = palette.onPrimaryDark
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth().height(50.dp)
                    ) {
                        Text(
                            text = "Terminer",
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 15.sp
                        )
                    }
                }
            } else {
                Button(
                    onClick = onCancel,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF2C2C2E),
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Text("Annuler", fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun MetricColumn(
    label: String,
    value: String,
    accentColor: Color,
    highlight: Boolean = false
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SendifyColors.DarkLabelSecondary,
            fontSize = 10.sp
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            color = if (highlight) accentColor else Color.White,
            fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp
        )
    }
}
