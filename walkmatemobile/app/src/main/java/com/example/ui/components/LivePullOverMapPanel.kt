package com.example.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.LocalGasStation
import androidx.compose.material.icons.rounded.LocalParking
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Navigation
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Park
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.alerts.SosDispatcher
import com.example.domain.model.GeoPoint
import com.example.domain.model.PullOverSpot
import com.example.domain.model.PullOverTier
import com.example.ui.theme.AmberWarning
import com.example.ui.theme.AmberWarningDim
import com.example.ui.theme.AmoledBlack
import com.example.ui.theme.CockpitObsidian
import com.example.ui.theme.CyanTelemetry
import com.example.ui.theme.CyanTelemetryDim
import com.example.ui.theme.EmeraldNormal
import com.example.ui.theme.EmeraldNormalDim
import com.example.ui.theme.HairlineBorder
import com.example.ui.theme.InkMuted
import com.example.ui.theme.InkPrimary
import com.example.ui.theme.InkSecondary
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TelemetrySurface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sinh
import kotlin.math.tan

private object OsmTileLoader {
    private val cache = LruCache<String, ImageBitmap>(120)
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val downloadSemaphore = Semaphore(6)
    private val subdomains = arrayOf("a", "b", "c", "d")

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun getCached(z: Int, x: Int, y: Int): ImageBitmap? = cache.get("$z/$x/$y")

    suspend fun loadTile(z: Int, x: Int, y: Int): ImageBitmap? {
        val key = "$z/$x/$y"
        cache.get(key)?.let { return it }
        if (!inFlight.add(key)) return null

        return try {
            downloadSemaphore.withPermit {
                withContext(Dispatchers.IO) {
                    val sub = subdomains[(x + y).and(3)]
                    val urls = listOf(
                        "https://tile.openstreetmap.org/$z/$x/$y.png"
                    )
                    for (url in urls) {
                        val req = Request.Builder()
                            .url(url)
                            .header("User-Agent", "WakeMateAndroid/1.0 (+https://wakemate.app)")
                            .header("Accept", "image/png,image/*;q=0.9")
                            .build()
                        val bmp = runCatching {
                            client.newCall(req).execute().use { resp ->
                                if (!resp.isSuccessful) return@use null
                                val bytes = resp.body?.bytes() ?: return@use null
                                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                            }
                        }.getOrNull()
                        if (bmp != null) {
                            cache.put(key, bmp)
                            return@withContext bmp
                        }
                    }
                    null
                }
            }
        } finally {
            inFlight.remove(key)
        }
    }
}

private const val LOGICAL_TILE_DP = 256.0

private fun latLngToWorldPx(lat: Double, lng: Double, zoom: Int, tilePx: Double): Pair<Double, Double> {
    val scale = tilePx * 2.0.pow(zoom)
    val clampedLat = lat.coerceIn(-85.0511, 85.0511)
    val x = (lng + 180.0) / 360.0 * scale
    val rad = Math.toRadians(clampedLat)
    val y = (1.0 - ln(tan(rad) + 1.0 / cos(rad)) / PI) / 2.0 * scale
    return x to y
}

private fun worldPxToLatLng(wx: Double, wy: Double, zoom: Int, tilePx: Double): Pair<Double, Double> {
    val scale = tilePx * 2.0.pow(zoom)
    val lng = (wx / scale) * 360.0 - 180.0
    val n = PI - (2.0 * PI * wy) / scale
    val lat = Math.toDegrees(atan(sinh(n)))
    return lat.coerceIn(-85.0511, 85.0511) to ((lng + 540.0) % 360.0 - 180.0)
}

private fun metersPerScreenPixel(lat: Double, zoom: Int, density: Float): Double {
    return (156543.03392 * cos(Math.toRadians(lat))) / (2.0.pow(zoom) * density.toDouble())
}

@Composable
fun LivePullOverMapPanel(
    currentLocation: GeoPoint?,
    pullOverSpots: List<PullOverSpot>,
    selectedSpotId: String?,
    isLoading: Boolean,
    statusMessage: String,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    onSelectSpot: (String) -> Unit,
    onRefreshSpots: (lat: Double, lng: Double) -> Unit,
    onPermissionGrantedStartGps: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val tilePx = LOGICAL_TILE_DP * density.toDouble()
    val tileScope = rememberCoroutineScope()

    var hasLocationPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val locationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val granted = results.values.any { it }
        hasLocationPermission = granted
        if (granted) onPermissionGrantedStartGps()
    }

    // Ensure GPS tracking starts automatically if permission is already granted
    LaunchedEffect(hasLocationPermission) {
        if (hasLocationPermission) {
            onPermissionGrantedStartGps()
        }
    }

    var mapZoom by remember { mutableIntStateOf(15) }
    var followVehicle by remember { mutableStateOf(true) }
    var centerLat by remember { mutableDoubleStateOf(currentLocation?.lat ?: 12.9716) }
    var centerLng by remember { mutableDoubleStateOf(currentLocation?.lng ?: 77.5946) }
    var canvasSize by remember { mutableStateOf(IntSize(0, 0)) }
    var tileVersion by remember { mutableIntStateOf(0) }

    LaunchedEffect(currentLocation, followVehicle) {
        if (followVehicle && currentLocation != null) {
            centerLat = currentLocation.lat
            centerLng = currentLocation.lng
        }
    }

    val selectedSpot = remember(pullOverSpots, selectedSpotId) {
        pullOverSpots.firstOrNull { it.id == selectedSpotId } ?: pullOverSpots.firstOrNull()
    }

    // Compute visible tile center indices so LaunchedEffect only fires on tile-boundary crossings
    val (centerWxState, centerWyState) = latLngToWorldPx(centerLat, centerLng, mapZoom, tilePx)
    val centerTileX = floor(centerWxState / tilePx).toInt()
    val centerTileY = floor(centerWyState / tilePx).toInt()
    val tilesXRadius = (ceil(canvasSize.width / (2.0 * tilePx)).toInt() + 1).coerceIn(1, 4)
    val tilesYRadius = (ceil(canvasSize.height / (2.0 * tilePx)).toInt() + 1).coerceIn(1, 4)

    LaunchedEffect(centerTileX, centerTileY, mapZoom, tilesXRadius, tilesYRadius) {
        val maxTile = (1 shl mapZoom) - 1
        for (dx in -tilesXRadius..tilesXRadius) {
            for (dy in -tilesYRadius..tilesYRadius) {
                val tx = centerTileX + dx
                val ty = centerTileY + dy
                if (tx !in 0..maxTile || ty !in 0..maxTile) continue
                if (OsmTileLoader.getCached(mapZoom, tx, ty) == null) {
                    tileScope.launch {
                        if (OsmTileLoader.loadTile(mapZoom, tx, ty) != null) {
                            tileVersion++
                        }
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(CockpitObsidian)
            .border(1.dp, HairlineBorder, RoundedCornerShape(18.dp))
            .testTag("pullover_map_panel")
    ) {
        // Header strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(TelemetrySurface)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "3-TIER PULL-OVER RADAR (1 KM)",
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = CyanTelemetry
                )
                Text(
                    text = statusMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .padding(end = 6.dp)
                            .size(16.dp),
                        strokeWidth = 2.dp,
                        color = CyanTelemetry
                    )
                }
                IconButton(
                    onClick = { onRefreshSpots(centerLat, centerLng) },
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("refresh_pullover_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh pull-over spots",
                        tint = InkSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(
                    onClick = onToggleExpanded,
                    modifier = Modifier
                        .size(36.dp)
                        .testTag("toggle_expand_map_button")
                ) {
                    Icon(
                        imageVector = if (isExpanded) Icons.Rounded.CloseFullscreen else Icons.Rounded.OpenInFull,
                        contentDescription = if (isExpanded) {
                            stringResource(R.string.collapse_map)
                        } else {
                            stringResource(R.string.expand_map)
                        },
                        tint = InkPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        // Interactive OSM Dark Tile Map Canvas (always renders real map tiles even while GPS acquires!)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF0A0F19))
                .onSizeChanged { canvasSize = it }
                .pointerInput(mapZoom, tilePx) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        followVehicle = false
                        val (cx, cy) = latLngToWorldPx(centerLat, centerLng, mapZoom, tilePx)
                        val (newLat, newLng) = worldPxToLatLng(
                            cx - dragAmount.x.toDouble(),
                            cy - dragAmount.y.toDouble(),
                            mapZoom,
                            tilePx
                        )
                        centerLat = newLat
                        centerLng = newLng
                    }
                }
                .pointerInput(pullOverSpots, mapZoom, centerLat, centerLng, canvasSize) {
                    detectTapGestures { tapOffset ->
                        val halfW = canvasSize.width / 2f
                        val halfH = canvasSize.height / 2f
                        val (cwx, cwy) = latLngToWorldPx(centerLat, centerLng, mapZoom, tilePx)
                        val hitRadiusPx = 28f * density
                        val hit = pullOverSpots.minByOrNull { spot ->
                            val (swx, swy) = latLngToWorldPx(spot.lat, spot.lng, mapZoom, tilePx)
                            val sx = (swx - cwx + halfW).toFloat()
                            val sy = (swy - cwy + halfH).toFloat()
                            hypot(tapOffset.x - sx, tapOffset.y - sy)
                        }
                        if (hit != null) {
                            val (swx, swy) = latLngToWorldPx(hit.lat, hit.lng, mapZoom, tilePx)
                            val sx = (swx - cwx + halfW).toFloat()
                            val sy = (swy - cwy + halfH).toFloat()
                            if (hypot(tapOffset.x - sx, tapOffset.y - sy) <= hitRadiusPx) {
                                onSelectSpot(hit.id)
                            }
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                // Observe tileVersion so Canvas redraws as tiles finish downloading
                @Suppress("UNUSED_VARIABLE")
                val tv = tileVersion

                val width = size.width
                val height = size.height
                val halfW = width / 2f
                val halfH = height / 2f

                val (centerWx, centerWy) = latLngToWorldPx(centerLat, centerLng, mapZoom, tilePx)
                val cTileX = floor(centerWx / tilePx).toInt()
                val cTileY = floor(centerWy / tilePx).toInt()
                val maxTile = (1 shl mapZoom) - 1
                val rx = (ceil(width / (2.0 * tilePx)).toInt() + 1).coerceIn(1, 4)
                val ry = (ceil(height / (2.0 * tilePx)).toInt() + 1).coerceIn(1, 4)
                val tileIntSize = ceil(tilePx).toInt() + 1

                // 1. Subtle cockpit radar grid underlay
                val gridStep = 44.dp.toPx()
                var gx = 0f
                while (gx < width) {
                    drawLine(Color(0xFF131D2E), Offset(gx, 0f), Offset(gx, height), 1f)
                    gx += gridStep
                }
                var gy = 0f
                while (gy < height) {
                    drawLine(Color(0xFF131D2E), Offset(0f, gy), Offset(width, gy), 1f)
                    gy += gridStep
                }

                // 2. Crisp density-scaled OpenStreetMap / CARTO Dark Matter tiles
                for (dx in -rx..rx) {
                    for (dy in -ry..ry) {
                        val tx = cTileX + dx
                        val ty = cTileY + dy
                        if (tx !in 0..maxTile || ty !in 0..maxTile) continue
                        val tileBitmap = OsmTileLoader.getCached(mapZoom, tx, ty) ?: continue
                        val tileLeft = (tx * tilePx - centerWx + halfW).roundToInt()
                        val tileTop = (ty * tilePx - centerWy + halfH).roundToInt()
                        drawImage(
                            image = tileBitmap,
                            dstOffset = IntOffset(tileLeft, tileTop),
                            dstSize = IntSize(tileIntSize, tileIntSize)
                        )
                    }
                }

                fun toScreen(lat: Double, lng: Double): Offset {
                    val (wx, wy) = latLngToWorldPx(lat, lng, mapZoom, tilePx)
                    return Offset(
                        x = (wx - centerWx + halfW).toFloat(),
                        y = (wy - centerWy + halfH).toFloat()
                    )
                }

                // Reference origin: real live GPS location if locked, otherwise current map anchor
                val originLat = currentLocation?.lat ?: centerLat
                val originLng = currentLocation?.lng ?: centerLng
                val originScreen = toScreen(originLat, originLng)

                // 3. Geographically accurate 1 km pull-over search radius ring
                val radiusPx = (1000.0 / metersPerScreenPixel(originLat, mapZoom, density)).toFloat()
                drawCircle(
                    color = CyanTelemetry.copy(alpha = 0.06f),
                    radius = radiusPx,
                    center = originScreen
                )
                drawCircle(
                    color = CyanTelemetry.copy(alpha = 0.40f),
                    radius = radiusPx,
                    center = originScreen,
                    style = Stroke(
                        width = 1.5.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                    )
                )

                // 4. Real-time dashed route polyline to selected/nearest pull-over spot
                val routeTarget = selectedSpot ?: pullOverSpots.firstOrNull()
                if (routeTarget != null) {
                    val targetScreen = toScreen(routeTarget.lat, routeTarget.lng)
                    val routeColor = tierColor(routeTarget.tier)
                    drawLine(
                        color = routeColor.copy(alpha = 0.28f),
                        start = originScreen,
                        end = targetScreen,
                        strokeWidth = 7.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                    drawLine(
                        color = routeColor,
                        start = originScreen,
                        end = targetScreen,
                        strokeWidth = 3.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
                    )
                }

                // 5. 3 color-coded pull-over spot pins (Green Near, Amber Medium, Blue Up to 1 km)
                pullOverSpots.forEach { spot ->
                    val pos = toScreen(spot.lat, spot.lng)
                    val color = tierColor(spot.tier)
                    val isSelected = spot.id == selectedSpot?.id
                    if (isSelected) {
                        drawCircle(
                            color = color.copy(alpha = 0.30f),
                            radius = 17.dp.toPx(),
                            center = pos
                        )
                    }
                    drawCircle(
                        color = AmoledBlack,
                        radius = if (isSelected) 9.5.dp.toPx() else 8.dp.toPx(),
                        center = pos
                    )
                    drawCircle(
                        color = color,
                        radius = if (isSelected) 7.2.dp.toPx() else 5.8.dp.toPx(),
                        center = pos
                    )
                }

                // 6. Live vehicle marker (green when live GPS locked, cyan pulse when awaiting GPS)
                val markerColor = if (currentLocation != null) EmeraldNormal else CyanTelemetry
                drawCircle(
                    color = markerColor.copy(alpha = 0.25f),
                    radius = 15.dp.toPx(),
                    center = originScreen
                )
                drawCircle(
                    color = InkPrimary,
                    radius = 7.5.dp.toPx(),
                    center = originScreen
                )
                drawCircle(
                    color = markerColor,
                    radius = 5.dp.toPx(),
                    center = originScreen
                )
            }

            // Right-side map controls: Relocate & Zoom +/-
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MapControlFab(
                    icon = Icons.Rounded.MyLocation,
                    contentDescription = stringResource(R.string.relocate_map),
                    tint = if (followVehicle && currentLocation != null) EmeraldNormal else InkPrimary,
                    testTag = "map_relocate_button",
                    onClick = {
                        if (!hasLocationPermission) {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        } else {
                            followVehicle = true
                            onPermissionGrantedStartGps()
                            currentLocation?.let {
                                centerLat = it.lat
                                centerLng = it.lng
                            }
                        }
                    }
                )
                MapControlFab(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Zoom in",
                    tint = InkPrimary,
                    testTag = "map_zoom_in_button",
                    onClick = { mapZoom = (mapZoom + 1).coerceAtMost(18) }
                )
                MapControlFab(
                    icon = Icons.Rounded.Remove,
                    contentDescription = "Zoom out",
                    tint = InkPrimary,
                    testTag = "map_zoom_out_button",
                    onClick = { mapZoom = (mapZoom - 1).coerceAtLeast(12) }
                )
            }

            // Top-left live GPS / distance badge OR GPS permission prompt pill
            if (!hasLocationPermission) {
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(CyanTelemetry)
                        .clickable {
                            locationLauncher.launch(
                                arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                            )
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("grant_location_button"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MyLocation,
                        contentDescription = null,
                        tint = AmoledBlack,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = stringResource(R.string.grant_location_permission),
                        style = MaterialTheme.typography.labelLarge,
                        color = AmoledBlack
                    )
                }
            } else if (selectedSpot != null) {
                val badgeColor = tierColor(selectedSpot.tier)
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .clip(RoundedCornerShape(99.dp))
                        .background(AmoledBlack.copy(alpha = 0.84f))
                        .border(1.dp, badgeColor.copy(alpha = 0.7f), RoundedCornerShape(99.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(badgeColor)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${selectedSpot.tier.label.uppercase()} · ${selectedSpot.distanceMeters} m",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = InkPrimary
                    )
                }
            }

            // Subtle OSM / CARTO attribution
            Text(
                text = "© OpenStreetMap · CARTO",
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 8.sp,
                color = InkMuted.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            )
        }

        // Bottom 3-Tier Pull-Over Selector + Turn-by-Turn Navigate Action
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(TelemetrySurface)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (pullOverSpots.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    pullOverSpots.forEach { spot ->
                        val color = tierColor(spot.tier)
                        val isSelected = spot.id == selectedSpot?.id
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .background(
                                    if (isSelected) tierDimColor(spot.tier) else CockpitObsidian
                                )
                                .border(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) color else HairlineBorder,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable {
                                    onSelectSpot(spot.id)
                                    followVehicle = false
                                    centerLat = spot.lat
                                    centerLng = spot.lng
                                }
                                .padding(horizontal = 10.dp, vertical = 7.dp)
                                .testTag("pullover_spot_${spot.tier.name.lowercase()}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = categoryIcon(spot.category),
                                contentDescription = null,
                                tint = color,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = spot.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${spot.tier.label} · ${spot.distanceMeters} m · ${spot.category}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontSize = 9.sp,
                                    color = color
                                )
                            }
                        }
                    }
                }
            }

            if (selectedSpot != null) {
                Button(
                    onClick = {
                        SosDispatcher.launchTurnByTurnNavigation(
                            context = context,
                            lat = selectedSpot.lat,
                            lng = selectedSpot.lng,
                            label = selectedSpot.name
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(42.dp)
                        .testTag("navigate_pullover_button"),
                    shape = RoundedCornerShape(11.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tierColor(selectedSpot.tier),
                        contentColor = AmoledBlack
                    )
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Navigation,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "${stringResource(R.string.navigate_to_spot)} · ${selectedSpot.name} (${selectedSpot.distanceMeters} m)",
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun MapControlFab(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color,
    testTag: String,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(AmoledBlack.copy(alpha = 0.82f))
            .border(1.dp, HairlineBorder, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun tierColor(tier: PullOverTier): Color = when (tier) {
    PullOverTier.NEAR -> EmeraldNormal
    PullOverTier.MEDIUM -> AmberWarning
    PullOverTier.FAR -> CyanTelemetry
}

private fun tierDimColor(tier: PullOverTier): Color = when (tier) {
    PullOverTier.NEAR -> EmeraldNormalDim
    PullOverTier.MEDIUM -> AmberWarningDim
    PullOverTier.FAR -> CyanTelemetryDim
}

private fun categoryIcon(category: String) = when {
    category.contains("Fuel", ignoreCase = true) -> Icons.Rounded.LocalGasStation
    category.contains("Park", ignoreCase = true) && !category.contains("Parking", ignoreCase = true) ->
        Icons.Rounded.Park
    else -> Icons.Rounded.LocalParking
}
