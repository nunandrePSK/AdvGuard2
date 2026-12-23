package com.advguard.app.ui

import android.annotation.SuppressLint
import android.graphics.Color
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.advguard.app.data.TrackPoint
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.location.LocationComponentActivationOptions
import org.maplibre.android.location.LocationComponentOptions
import org.maplibre.android.location.OnCameraTrackingChangedListener
import org.maplibre.android.location.modes.CameraMode
import org.maplibre.android.location.modes.RenderMode
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import com.advguard.app.cloud.Friend
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point

private const val SRC_RECORDING = "recording-src"
private const val SRC_VIEWED = "viewed-src"
private const val ZOOM_FOLLOW_ROUTE = 17.0
private const val SRC_FRIENDS = "friends-src"
private const val SRC_IMPACTS = "impacts-src"
private const val SRC_MARKER = "marker-src"

/**
 * O mapa MapLibre embrulhado para o Compose.
 * - [recording]: percurso a ser gravado agora (laranja).
 * - [viewed]: percurso guardado que se escolheu ver (azul).
 * - [impacts]: sítios das pancadas mais fortes (bolas vermelhas), na análise da volta.
 * - [marker]: ponto escolhido nos gráficos da análise (bola branca).
 * - [follow]: se o mapa acompanha a posição atual.
 */
@SuppressLint("MissingPermission")
@Composable
fun TrackMap(
    style: MapStyle,
    recording: List<TrackPoint>,
    viewed: List<TrackPoint>,
    friends: List<Friend> = emptyList(),
    impacts: List<TrackPoint> = emptyList(),
    marker: TrackPoint? = null,
    fitToRoute: Boolean = true,
    follow: Boolean,
    followZoom: Double,
    zoomKick: Int = 0,
    hasLocationPermission: Boolean,
    onFollowChanged: (Boolean) -> Unit,
    onUserGesture: () -> Unit = {},
    savedCamera: CameraPosition? = null,
    onCameraSaved: (CameraPosition) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var loadedStyle by remember { mutableStateOf<Style?>(null) }
    val onFollow by rememberUpdatedState(onFollowChanged)
    val onGesture by rememberUpdatedState(onUserGesture)
    val onSaveCamera by rememberUpdatedState(onCameraSaved)
    // Posição guardada no momento em que este mapa foi criado (por exemplo, depois de rodar o ecrã).
    val initialCamera = remember { savedCamera }

    // O MapView tem de acompanhar o ciclo de vida do ecrã.
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            mapView.onDestroy()
        }
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { m ->
            m.uiSettings.isCompassEnabled = true
            m.uiSettings.isRotateGesturesEnabled = false
            m.cameraPosition = initialCamera ?: CameraPosition.Builder()
                .target(LatLng(39.5, -8.0)).zoom(6.0).build()
            // Guarda a posição e o zoom sempre que o mapa pára, para os repor se for recriado.
            m.addOnCameraIdleListener { onSaveCamera(m.cameraPosition) }
            // Avisa sempre que a pessoa mexe no mapa com os dedos.
            m.addOnCameraMoveStartedListener { reason ->
                if (reason == MapLibreMap.OnCameraMoveStartedListener.REASON_API_GESTURE) onGesture()
            }
            map = m
        }
    }

    // Muda de estilo (Mapa / Topo / Satélite).
    LaunchedEffect(map, style) {
        val m = map ?: return@LaunchedEffect
        loadedStyle = null
        val builder = when (style) {
            MapStyle.STREETS -> Style.Builder().fromUri(MapStyleSources.STREETS_URL)
            MapStyle.TOPO -> Style.Builder().fromJson(MapStyleSources.TOPO_JSON)
            MapStyle.SATELLITE -> Style.Builder().fromJson(MapStyleSources.SATELLITE_JSON)
        }
        m.setStyle(builder) { s ->
            s.addSource(GeoJsonSource(SRC_VIEWED))
            s.addLayer(lineLayer("viewed-line", SRC_VIEWED, "#2979FF", 6f))
            s.addSource(GeoJsonSource(SRC_RECORDING))
            s.addLayer(lineLayer("recording-line", SRC_RECORDING, "#FF6D00", 5f))
            // Amigos do grupo: bola verde com o nome por baixo.
            s.addSource(GeoJsonSource(SRC_FRIENDS))
            s.addLayer(
                CircleLayer("friends-dot", SRC_FRIENDS).withProperties(
                    PropertyFactory.circleRadius(8f),
                    PropertyFactory.circleColor(Color.parseColor("#00C853")),
                    PropertyFactory.circleStrokeColor(Color.WHITE),
                    PropertyFactory.circleStrokeWidth(2f),
                )
            )
            s.addLayer(
                SymbolLayer("friends-name", SRC_FRIENDS).withProperties(
                    PropertyFactory.textField(Expression.get("name")),
                    PropertyFactory.textFont(arrayOf("Noto Sans Regular")),
                    PropertyFactory.textSize(13f),
                    PropertyFactory.textOffset(arrayOf(0f, 1.4f)),
                    PropertyFactory.textColor(Color.WHITE),
                    PropertyFactory.textHaloColor(Color.BLACK),
                    PropertyFactory.textHaloWidth(1.5f),
                    PropertyFactory.textAllowOverlap(true),
                )
            )
            s.addSource(GeoJsonSource(SRC_IMPACTS))
            s.addLayer(dotLayer("impacts-dot", SRC_IMPACTS, "#EF5350", 5f))
            s.addSource(GeoJsonSource(SRC_MARKER))
            s.addLayer(dotLayer("marker-dot", SRC_MARKER, "#FFFFFF", 8f, stroke = "#000000"))
            loadedStyle = s
        }
    }

    // Liga o ponto azul da posição atual quando há permissão e o estilo está pronto.
    LaunchedEffect(loadedStyle, hasLocationPermission) {
        val m = map ?: return@LaunchedEffect
        val s = loadedStyle ?: return@LaunchedEffect
        if (!hasLocationPermission) return@LaunchedEffect
        val lc = m.locationComponent
        lc.activateLocationComponent(
            LocationComponentActivationOptions.builder(context, s)
                .useDefaultLocationEngine(true)
                .locationComponentOptions(
                    // Seta mais pequena e sem círculo de precisão, para não tapar o percurso.
                    LocationComponentOptions.builder(context)
                        .accuracyAlpha(0f)
                        .minZoomIconScale(0.45f)
                        .maxZoomIconScale(0.6f)
                        .build()
                )
                .build()
        )
        lc.isLocationComponentEnabled = true
        lc.renderMode = RenderMode.GPS
        lc.addOnCameraTrackingChangedListener(object : OnCameraTrackingChangedListener {
            override fun onCameraTrackingDismissed() = onFollow(false)
            override fun onCameraTrackingChanged(currentMode: Int) {}
        })
        if (follow) {
            lc.cameraMode = CameraMode.TRACKING_GPS
            // Se o mapa já estava aproximado (depois de rodar ou mudar de mapa), mantém esse zoom.
            val current = m.cameraPosition.zoom
            lc.zoomWhileTracking(if (current >= 10.0) current else followZoom)
        }
    }

    // Seguir / não seguir a posição.
    LaunchedEffect(follow, loadedStyle) {
        val m = map ?: return@LaunchedEffect
        if (loadedStyle == null) return@LaunchedEffect
        val lc = m.locationComponent
        if (!lc.isLocationComponentActivated) return@LaunchedEffect
        lc.cameraMode = if (follow) CameraMode.TRACKING_GPS else CameraMode.NONE
    }

    // Aproxima quando começa a gravar (e volta ao zoom normal quando pára).
    // Fora disso, o zoom que escolheres com os dedos mantém-se, mesmo ao voltar a seguir.
    LaunchedEffect(followZoom) {
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (lc.isLocationComponentActivated && lc.cameraMode != CameraMode.NONE) {
            lc.zoomWhileTracking(followZoom)
        }
    }

    // Pedido explícito para centrar em mim e aproximar (ex.: ao começar a seguir um percurso).
    var appliedKick by remember { mutableIntStateOf(0) }
    LaunchedEffect(zoomKick, loadedStyle) {
        if (zoomKick == 0 || zoomKick == appliedKick) return@LaunchedEffect
        val lc = map?.locationComponent ?: return@LaunchedEffect
        if (!lc.isLocationComponentActivated) return@LaunchedEffect
        appliedKick = zoomKick
        lc.cameraMode = CameraMode.TRACKING_GPS
        lc.zoomWhileTracking(ZOOM_FOLLOW_ROUTE)
    }

    // Posição dos amigos.
    LaunchedEffect(friends, loadedStyle) {
        val features = friends.map { f ->
            Feature.fromGeometry(Point.fromLngLat(f.lon, f.lat)).apply { addStringProperty("name", f.name) }
        }
        loadedStyle?.getSourceAs<GeoJsonSource>(SRC_FRIENDS)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    // Desenha o percurso em gravação.
    LaunchedEffect(recording, loadedStyle) {
        loadedStyle?.getSourceAs<GeoJsonSource>(SRC_RECORDING)?.setGeoJson(toFeatures(recording))
    }

    // Desenha o percurso escolhido e enquadra-o no ecrã.
    LaunchedEffect(viewed, loadedStyle) {
        val s = loadedStyle ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(SRC_VIEWED)?.setGeoJson(toFeatures(viewed))
        if (fitToRoute && viewed.size >= 2) {
            val bounds = LatLngBounds.Builder()
                .includes(viewed.map { LatLng(it.lat, it.lon) })
                .build()
            map?.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, 80))
        }
    }

    // Sítios dos impactos e o ponto escolhido nos gráficos.
    LaunchedEffect(impacts, loadedStyle) {
        loadedStyle?.getSourceAs<GeoJsonSource>(SRC_IMPACTS)?.setGeoJson(toDots(impacts))
    }
    LaunchedEffect(marker, loadedStyle) {
        loadedStyle?.getSourceAs<GeoJsonSource>(SRC_MARKER)?.setGeoJson(toDots(listOfNotNull(marker)))
        val m = map ?: return@LaunchedEffect
        val at = marker?.let { LatLng(it.lat, it.lon) } ?: return@LaunchedEffect
        // Só mexe no mapa se o ponto ficar fora do que se está a ver.
        if (!m.projection.visibleRegion.latLngBounds.contains(at)) m.animateCamera(CameraUpdateFactory.newLatLng(at))
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}

private fun lineLayer(id: String, source: String, color: String, width: Float) =
    LineLayer(id, source).withProperties(
        PropertyFactory.lineColor(Color.parseColor(color)),
        PropertyFactory.lineWidth(width),
        PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
        PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
    )

private fun dotLayer(id: String, source: String, color: String, radius: Float, stroke: String = "#FFFFFF") =
    CircleLayer(id, source).withProperties(
        PropertyFactory.circleRadius(radius),
        PropertyFactory.circleColor(Color.parseColor(color)),
        PropertyFactory.circleStrokeColor(Color.parseColor(stroke)),
        PropertyFactory.circleStrokeWidth(2f),
    )

private fun toDots(points: List<TrackPoint>): FeatureCollection =
    FeatureCollection.fromFeatures(points.map { Feature.fromGeometry(Point.fromLngLat(it.lon, it.lat)) })

private fun toFeatures(points: List<TrackPoint>): FeatureCollection =
    if (points.size < 2) FeatureCollection.fromFeatures(emptyList<Feature>())
    else FeatureCollection.fromFeature(
        Feature.fromGeometry(LineString.fromLngLats(points.map { Point.fromLngLat(it.lon, it.lat) }))
    )
