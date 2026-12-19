package com.aisling.somawatch

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.Text
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Full-screen offline Slippy-Tile GPS map for Galaxy Watch 8.
 * Works 100% phone-free using cached tiles from OfflineMapStore and standalone GNSS from WearGpsTracker.
 */
@Composable
fun OfflineMapScreen(
    bio: BiometricsUiState,
    embeddedInPager: Boolean = false,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val gps by WearGpsTracker.state.collectAsState()
    val meta = remember { OfflineMapStore.loadMeta(context) }

    var zoom by remember { mutableIntStateOf(15) }
    var followGps by remember { mutableStateOf(true) }
    var panEnabled by remember { mutableStateOf(!embeddedInPager) }
    var manualLat by remember { mutableDoubleStateOf(meta?.centerLat ?: 0.0) }
    var manualLon by remember { mutableDoubleStateOf(meta?.centerLon ?: 0.0) }

    DisposableEffect(Unit) {
        WearGpsTracker.start(context)
        onDispose {
            WearGpsTracker.stop()
        }
    }

    val viewLat = when {
        followGps && gps.hasFix -> gps.lat
        manualLat != 0.0 || manualLon != 0.0 -> manualLat
        gps.hasFix -> gps.lat
        meta != null -> meta.centerLat
        else -> 0.0
    }
    val viewLon = when {
        followGps && gps.hasFix -> gps.lon
        manualLat != 0.0 || manualLon != 0.0 -> manualLon
        gps.hasFix -> gps.lon
        meta != null -> meta.centerLon
        else -> 0.0
    }

    val tilePx = 256f
    val isDarkMap = meta?.style == "dark"
    val bgFill = if (isDarkMap) Color(0xFF0A0F18) else Color(0xFF151C28)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgFill)
            .then(
                if (panEnabled) {
                    Modifier.pointerInput(zoom, viewLat, viewLon) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            if (viewLat == 0.0 && viewLon == 0.0) return@detectDragGestures
                            val (curTx, curTy) = OfflineMapStore.latLonToTileFloat(viewLat, viewLon, zoom)
                            val nextTx = curTx - (dragAmount.x / tilePx)
                            val nextTy = curTy - (dragAmount.y / tilePx)
                            val (nLat, nLon) = OfflineMapStore.tileFloatToLatLon(nextTx, nextTy, zoom)
                            followGps = false
                            manualLat = nLat
                            manualLon = nLon
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        // Offline Tile + Breadcrumb Trail + Live GPS Dot Canvas
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cx = w / 2f
            val cy = h / 2f

            if (viewLat == 0.0 && viewLon == 0.0) {
                // Subtle radar grid while waiting for first fix / map sync
                val gridPaintColor = Color(0xFF1E293B)
                drawCircle(gridPaintColor, radius = w * 0.22f, center = Offset(cx, cy), style = Stroke(1.5f))
                drawCircle(gridPaintColor, radius = w * 0.38f, center = Offset(cx, cy), style = Stroke(1.5f))
                return@Canvas
            }

            val (centerTx, centerTy) = OfflineMapStore.latLonToTileFloat(viewLat, viewLon, zoom)
            val baseTx = floor(centerTx).toInt()
            val baseTy = floor(centerTy).toInt()
            val maxTile = (1 shl zoom) - 1

            val tilesHalfX = (w / (2f * tilePx)).toInt() + 1
            val tilesHalfY = (h / (2f * tilePx)).toInt() + 1

            for (dx in -tilesHalfX..tilesHalfX) {
                for (dy in -tilesHalfY..tilesHalfY) {
                    val tx = baseTx + dx
                    val ty = baseTy + dy
                    if (tx !in 0..maxTile || ty !in 0..maxTile) continue

                    val left = cx + ((tx - centerTx) * tilePx).toFloat()
                    val top = cy + ((ty - centerTy) * tilePx).toFloat()

                    val bmp = OfflineMapStore.getTileBitmap(context, zoom, tx, ty)
                    if (bmp != null) {
                        drawImage(
                            image = bmp.asImageBitmap(),
                            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                            dstSize = IntSize(tilePx.roundToInt() + 1, tilePx.roundToInt() + 1)
                        )
                    } else {
                        // Subtle tile placeholder grid outside cached radius
                        drawRect(
                            color = Color(0xFF141B29),
                            topLeft = Offset(left, top),
                            size = androidx.compose.ui.geometry.Size(tilePx, tilePx)
                        )
                        drawRect(
                            color = Color(0xFF1F2A3D),
                            topLeft = Offset(left, top),
                            size = androidx.compose.ui.geometry.Size(tilePx, tilePx),
                            style = Stroke(width = 1f)
                        )
                    }
                }
            }

            // Draw running breadcrumb trail
            if (gps.trail.size >= 2) {
                val trailPath = Path()
                gps.trail.forEachIndexed { idx, (tLat, tLon) ->
                    val (ptx, pty) = OfflineMapStore.latLonToTileFloat(tLat, tLon, zoom)
                    val sx = cx + ((ptx - centerTx) * tilePx).toFloat()
                    val sy = cy + ((pty - centerTy) * tilePx).toFloat()
                    if (idx == 0) trailPath.moveTo(sx, sy) else trailPath.lineTo(sx, sy)
                }
                drawPath(
                    path = trailPath,
                    color = Color(0xFF10B981),
                    style = Stroke(width = 4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            // Draw live GPS position marker + accuracy halo
            if (gps.hasFix) {
                val (gtx, gty) = OfflineMapStore.latLonToTileFloat(gps.lat, gps.lon, zoom)
                val gx = cx + ((gtx - centerTx) * tilePx).toFloat()
                val gy = cy + ((gty - centerTy) * tilePx).toFloat()

                val metersPerPixel = (156543.03392 * cos(Math.toRadians(gps.lat))) / (1 shl zoom).toDouble()
                val accRadiusPx = if (metersPerPixel > 0.0) {
                    (gps.accuracyM / metersPerPixel).toFloat().coerceIn(10f, 70f)
                } else {
                    18f
                }

                drawCircle(
                    color = Color(0xFF38BDF8).copy(alpha = 0.22f),
                    radius = accRadiusPx,
                    center = Offset(gx, gy)
                )
                drawCircle(
                    color = Color.White,
                    radius = 7.5.dp.toPx(),
                    center = Offset(gx, gy)
                )
                drawCircle(
                    color = Color(0xFF0284C7),
                    radius = 5.5.dp.toPx(),
                    center = Offset(gx, gy)
                )
            }
        }

        // Top HUD Pill: Live HR + GPS fix accuracy
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .clip(RoundedCornerShape(50))
                .background(Color(0xD90A0F18))
                .border(1.dp, Color(0xFF263145), RoundedCornerShape(50))
                .padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (bio.currentHr > 0) {
                Text(
                    text = "♥ ${bio.currentHr}",
                    color = Color(0xFFF8FAFC),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
            Text(
                text = when {
                    gps.hasFix -> "GPS ±${gps.accuracyM.roundToInt()}m"
                    else -> "GPS…"
                },
                color = if (gps.hasFix) Color(0xFF34D399) else Color(0xFFF59E0B),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }

        // Helpful hint if user hasn't synced an offline tile pack from Phone yet
        if (meta == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 28.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xDD0F172A))
                    .border(1.dp, Color(0xFF334155), RoundedCornerShape(14.dp))
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            ) {
                Text(
                    text = if (gps.hasFix) {
                        "GPS locked • Sync map tiles in Soma Phone app"
                    } else {
                        "Sync offline map in Soma Phone app"
                    },
                    color = Color(0xFFE2E8F0),
                    fontSize = 12.sp,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Right edge: + / - Zoom controls
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MapRoundButton(
                onClick = { zoom = (zoom + 1).coerceAtMost(16) }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Zoom in",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            MapRoundButton(
                onClick = { zoom = (zoom - 1).coerceAtLeast(13) }
            ) {
                Icon(
                    imageVector = Icons.Rounded.Remove,
                    contentDescription = "Zoom out",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Bottom Controls: Back + Re-center on GPS
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MapRoundButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
            MapRoundButton(
                highlight = followGps,
                onClick = {
                    followGps = true
                    if (gps.hasFix) {
                        manualLat = gps.lat
                        manualLon = gps.lon
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Rounded.MyLocation,
                    contentDescription = "Center on GPS",
                    tint = if (followGps) Color(0xFF38BDF8) else Color.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun MapRoundButton(
    highlight: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(Color(0xD90A0F18))
            .border(
                1.dp,
                if (highlight) Color(0xFF38BDF8) else Color(0xFF334155),
                CircleShape
            )
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
