package com.example.remote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.remote.ConnectionPhase
import com.example.remote.RemoteUiState

@Composable
fun TvStatusChip(
    state: RemoteUiState,
    onClick: () -> Unit,
    onCancelTransfer: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (state.phase == ConnectionPhase.DISCONNECTED) return

    val tvName = state.connectedTvName ?: state.rememberedTv?.name ?: "TV"
    val (label, icon, tint) = when (state.phase) {
        ConnectionPhase.CONNECTED -> Triple(
            stringResource(R.string.tv_card_connected, tvName),
            Icons.Default.Tv,
            MaterialTheme.colorScheme.primary
        )
        ConnectionPhase.RECONNECTING,
        ConnectionPhase.CONNECTING,
        ConnectionPhase.AWAITING_APPROVAL -> Triple(
            stringResource(R.string.tv_card_reconnecting, tvName),
            Icons.Default.Sync,
            MaterialTheme.colorScheme.tertiary
        )
        ConnectionPhase.OFFLINE -> Triple(
            stringResource(R.string.tv_card_offline),
            Icons.Default.CloudOff,
            MaterialTheme.colorScheme.error
        )
        else -> Triple(
            stringResource(R.string.tv_card_title),
            Icons.Default.Tv,
            MaterialTheme.colorScheme.primary
        )
    }

    val transfer = state.transferProgress

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
        tonalElevation = 4.dp,
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clickable(onClick = onClick)
            .testTag("tv_status_chip")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (transfer != null) {
                    Text(
                        text = "${(transfer.fraction * 100f).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    IconButton(
                        onClick = onCancelTransfer,
                        modifier = Modifier.testTag("tv_status_chip_cancel_transfer")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.tv_button_cancel),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            if (transfer != null) {
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = transfer.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { transfer.fraction },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
