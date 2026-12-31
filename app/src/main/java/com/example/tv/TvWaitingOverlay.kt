package com.example.tv

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import com.example.R
import com.example.remote.TvHostUiState
import com.example.remote.TvPerformanceProfile
import com.example.remote.TvQrCodec
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Waiting & pairing overlay shown over the live idle visualizer on Android TV.
 * Displays a scannable pairing QR code alongside the 6-digit pairing code and IP:port.
 */
@Composable
fun TvWaitingOverlay(
    tvUi: TvHostUiState,
    onOpenSettings: () -> Unit,
    onSetTvProfile: (TvPerformanceProfile) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val qrPayload = TvQrCodec.encode(
        tvId = tvUi.tvId,
        tvName = tvUi.tvName,
        host = tvUi.ipAddress,
        port = tvUi.port,
        pairingCode = tvUi.pairingCode
    )
    val qrBitmap by produceState<Bitmap?>(initialValue = null, key1 = qrPayload) {
        value = if (tvUi.ipAddress != "0.0.0.0") {
            withContext(Dispatchers.Default) {
                TvQrCodec.generateQrBitmap(qrPayload, sizePx = 384)
            }
        } else {
            null
        }
    }

    val isSlowTv = tvUi.tvProfile == TvPerformanceProfile.SLOW
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 48.dp, vertical = 27.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = if (isSlowTv) Color(0xFF090E1A) else Color(0xBD090E1A),
            border = BorderStroke(1.5.dp, if (isSlowTv) Color(0xFF2B3A54) else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
            modifier = Modifier.widthIn(max = 780.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 34.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Tv,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = tvUi.tvName,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }

                // Auto-discovery status pill
                Surface(
                    shape = RoundedCornerShape(50),
                    color = if (isSlowTv) Color(0xFF142033) else MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .background(MaterialTheme.colorScheme.primary, CircleShape)
                        )
                        Icon(
                            imageVector = Icons.Default.Wifi,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.tv_waiting_wifi_ready),
                            fontSize = 14.sp,
                            color = Color.White
                        )
                    }
                }

                Spacer(Modifier.height(2.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(32.dp)
                ) {
                    qrBitmap?.let { bmp ->
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(18.dp),
                                color = Color.White,
                                modifier = Modifier
                                    .size(176.dp)
                                    .testTag("tv_pairing_qr_image")
                            ) {
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(R.string.tv_waiting_qr_label),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(10.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.tv_waiting_qr_label),
                                fontSize = 13.sp,
                                color = Color.White.copy(alpha = 0.72f)
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.tv_waiting_auto_connect_label),
                            fontSize = 14.sp,
                            letterSpacing = 2.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (isSlowTv) Color(0xFF05080F) else Color.Black.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, if (isSlowTv) Color(0xFF2E3848) else Color.White.copy(alpha = 0.18f))
                        ) {
                            Text(
                                text = stringResource(R.string.tv_waiting_no_code),
                                fontFamily = JetBrainsMonoFontFamily,
                                fontWeight = FontWeight.Bold,
                                fontSize = 26.sp,
                                letterSpacing = 1.sp,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp)
                            )
                        }

                        Text(
                            text = "${tvUi.ipAddress}:${tvUi.port}",
                            fontFamily = JetBrainsMonoFontFamily,
                            fontSize = 18.sp,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.tv_waiting_hint),
                    fontSize = 15.sp,
                    color = Color.White.copy(alpha = 0.82f)
                )

                // Visible 3-profile selector so TV users can choose performance tier right away
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "PERFORMANCE PROFILE",
                        fontSize = 12.sp,
                        letterSpacing = 1.6.sp,
                        color = Color.White.copy(alpha = 0.65f)
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        TvPerformanceProfile.entries.forEach { prof ->
                            val selected = tvUi.tvProfile == prof
                            TvFocusableSurface(
                                onClick = { onSetTvProfile(prof) },
                                shape = RoundedCornerShape(14.dp),
                                containerColor = if (selected) {
                                    if (isSlowTv) Color(0xFF1A2D46) else MaterialTheme.colorScheme.primary.copy(alpha = 0.24f)
                                } else {
                                    if (isSlowTv) Color(0xFF141B29) else Color.White.copy(alpha = 0.06f)
                                },
                                unfocusedBorderColor = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    if (isSlowTv) Color(0xFF2B3548) else Color.White.copy(alpha = 0.16f)
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .testTag("tv_waiting_profile_${prof.name.lowercase()}")
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = if (selected) "${prof.label} • Active" else prof.label,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (selected) MaterialTheme.colorScheme.primary else Color.White
                                    )
                                    Text(
                                        text = when (prof) {
                                            TvPerformanceProfile.SLOW -> "30 FPS • Flat"
                                            TvPerformanceProfile.NORMAL -> "60 FPS • Balanced"
                                            TvPerformanceProfile.HIGH_END -> "Max FPS • 4K"
                                        },
                                        fontSize = 11.sp,
                                        color = Color.White.copy(alpha = 0.72f)
                                    )
                                }
                            }
                        }
                    }
                }

                TvFocusableSurface(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(50),
                    containerColor = if (isSlowTv) Color(0xFF161E2E) else Color.White.copy(alpha = 0.08f)
                ) {
                    Text(
                        text = "Press Menu for Settings",
                        fontSize = 14.sp,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}
