package com.drivly.app.ui.navegacion

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.drivly.app.BuildConfig
import com.drivly.app.data.tienePermisoDeUbicacion
import com.drivly.app.ui.distancia
import com.mapbox.api.directions.v5.DirectionsCriteria
import com.mapbox.api.directions.v5.models.RouteOptions
import com.mapbox.common.MapboxOptions
import com.mapbox.geojson.Point
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.Style
import com.mapbox.maps.plugin.animation.camera
import com.mapbox.maps.plugin.locationcomponent.createDefault2DPuck
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.scalebar.scalebar
import com.mapbox.navigation.base.extensions.applyDefaultNavigationOptions
import com.mapbox.navigation.base.extensions.applyLanguageAndVoiceUnitOptions
import com.mapbox.navigation.base.formatter.DistanceFormatterOptions
import com.mapbox.navigation.base.options.NavigationOptions
import com.mapbox.navigation.base.route.NavigationRoute
import com.mapbox.navigation.base.route.NavigationRouterCallback
import com.mapbox.navigation.base.route.RouterFailure
import com.mapbox.navigation.base.trip.model.RouteLegProgress
import com.mapbox.navigation.base.trip.model.RouteProgress
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.arrival.ArrivalObserver
import com.mapbox.navigation.core.directions.session.RoutesObserver
import com.mapbox.navigation.core.formatter.MapboxDistanceFormatter
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.trip.session.LocationMatcherResult
import com.mapbox.navigation.core.trip.session.LocationObserver
import com.mapbox.navigation.core.trip.session.RouteProgressObserver
import com.mapbox.navigation.core.trip.session.VoiceInstructionsObserver
import com.mapbox.navigation.tripdata.maneuver.api.MapboxManeuverApi
import com.mapbox.navigation.ui.components.maneuver.view.MapboxManeuverView
import com.mapbox.navigation.ui.maps.camera.NavigationCamera
import com.mapbox.navigation.ui.maps.camera.data.MapboxNavigationViewportDataSource
import com.mapbox.navigation.ui.maps.location.NavigationLocationProvider
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineApi
import com.mapbox.navigation.ui.maps.route.line.api.MapboxRouteLineView
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineApiOptions
import com.mapbox.navigation.ui.maps.route.line.model.MapboxRouteLineViewOptions
import com.mapbox.navigation.voice.api.MapboxSpeechApi
import com.mapbox.navigation.voice.api.MapboxVoiceInstructionsPlayer
import com.mapbox.navigation.voice.model.SpeechAnnouncement
import java.time.LocalTime
import java.util.Locale
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.extension.localization.localizeLabels
import com.mapbox.navigation.base.formatter.UnitType
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val HORA = DateTimeFormatter.ofPattern("HH:mm")
private val CASTELLANO = Locale("es", "AR")

/**
 * "Cómo llegar" dentro de la app, como Waze: la ruta desde donde está el conductor hasta el garaje, con las
 * indicaciones giro a giro, voz en castellano, recálculo si se desvía y la cámara siguiendo al auto.
 * Usa Mapbox Navigation (la misma cuenta y la clave pública de los mapas).
 */
@SuppressLint("MissingPermission") // se pide el permiso antes de arrancar el viaje
@Composable
fun NavegacionScreen(destinoLat: Double, destinoLng: Double, nombre: String, alSalir: () -> Unit) {
    val context = LocalContext.current
    var conPermiso by remember { mutableStateOf(tienePermisoDeUbicacion(context)) }
    val pedirPermiso = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        conPermiso = r.values.any { it }
    }
    LaunchedEffect(Unit) {
        if (!conPermiso) pedirPermiso.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
    }
    BackHandler(onBack = alSalir)

    if (!conPermiso) {
        SinNavegacion("Para guiarte hasta $nombre necesitamos tu ubicación.", destinoLat, destinoLng, alSalir)
        return
    }
    Navegacion(destinoLat, destinoLng, nombre, alSalir)
}

@SuppressLint("MissingPermission")
@Composable
private fun Navegacion(destinoLat: Double, destinoLng: Double, nombre: String, alSalir: () -> Unit) {
    val context = LocalContext.current
    val ciclo = LocalLifecycleOwner.current
    val oscuro = isSystemInDarkTheme()
    val destino = remember { Point.fromLngLat(destinoLng, destinoLat) }

    var estado by remember { mutableStateOf<Estado>(Estado.Calculando) }
    var restante by remember { mutableStateOf<Pair<Float, Double>?>(null) } // metros, segundos
    var conVoz by remember { mutableStateOf(true) }
    var siguiendo by remember { mutableStateOf(true) }
    val conVozActual by rememberUpdatedState(conVoz)

    // Todo lo de Mapbox se crea una sola vez por pantalla
    val piezas = remember {
        MapboxOptions.accessToken = BuildConfig.MAPBOX_TOKEN
        if (!MapboxNavigationApp.isSetup()) MapboxNavigationApp.setup(NavigationOptions.Builder(context.applicationContext).build())
        Piezas(context, oscuro)
    }

    DisposableEffect(ciclo) {
        MapboxNavigationApp.attach(ciclo)
        val observador = object : MapboxNavigationObserver {
            private var pedida = false

            private val ubicacion = object : LocationObserver {
                override fun onNewRawLocation(rawLocation: com.mapbox.common.location.Location) = Unit
                override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) {
                    val actual = locationMatcherResult.enhancedLocation
                    piezas.proveedorUbicacion.changePosition(actual, locationMatcherResult.keyPoints)
                    piezas.viewport.onLocationChanged(actual)
                    piezas.viewport.evaluate()
                    if (!pedida) {
                        pedida = true
                        pedirRuta(MapboxNavigationApp.current() ?: return, Point.fromLngLat(actual.longitude, actual.latitude))
                        piezas.camara.requestNavigationCameraToFollowing()
                    }
                }
            }

            private val rutas = RoutesObserver { resultado ->
                val lista = resultado.navigationRoutes
                piezas.lineaApi.setNavigationRoutes(lista) { valor ->
                    piezas.mapa.mapboxMap.style?.let { piezas.lineaVista.renderRouteDrawData(it, valor) }
                }
                if (lista.isNotEmpty()) {
                    piezas.viewport.onRouteChanged(lista.first())
                    estado = Estado.Navegando
                } else {
                    piezas.viewport.clearRouteData()
                }
                piezas.viewport.evaluate()
            }

            private val progreso = RouteProgressObserver { p: RouteProgress ->
                piezas.viewport.onRouteProgressChanged(p)
                piezas.viewport.evaluate()
                piezas.mapa.mapboxMap.style?.let { estilo ->
                    piezas.lineaApi.updateWithRouteProgress(p) { piezas.lineaVista.renderRouteLineUpdate(estilo, it) }
                }
                piezas.maniobras.renderManeuvers(piezas.maniobrasApi.getManeuvers(p))
                restante = p.distanceRemaining to p.durationRemaining
            }

            private val voz = VoiceInstructionsObserver { instrucciones ->
                if (!conVozActual) return@VoiceInstructionsObserver
                piezas.vozApi.generate(instrucciones) { resultado ->
                    resultado.fold(
                        { error -> piezas.reproductor.play(error.fallback, piezas.alTerminarAnuncio) },
                        { valor -> piezas.reproductor.play(valor.announcement, piezas.alTerminarAnuncio) },
                    )
                }
            }

            private val llegada = object : ArrivalObserver {
                override fun onWaypointArrival(routeProgress: RouteProgress) = Unit
                override fun onNextRouteLegStart(routeLegProgress: RouteLegProgress) = Unit
                override fun onFinalDestinationArrival(routeProgress: RouteProgress) {
                    estado = Estado.Llegaste
                }
            }

            private fun pedirRuta(navegacion: MapboxNavigation, origen: Point) {
                val opciones = RouteOptions.builder()
                    .applyDefaultNavigationOptions()
                    .applyLanguageAndVoiceUnitOptions(context)
                    .language("es") // indicaciones y voz en castellano aunque el teléfono esté en otro idioma
                    .voiceUnits(DirectionsCriteria.METRIC)
                    .coordinatesList(listOf(origen, destino))
                    .build()
                navegacion.requestRoutes(opciones, object : NavigationRouterCallback {
                    override fun onRoutesReady(routes: List<NavigationRoute>, routerOrigin: String) {
                        navegacion.setNavigationRoutes(routes)
                    }

                    override fun onFailure(reasons: List<RouterFailure>, routeOptions: RouteOptions) {
                        estado = Estado.Error("No pudimos calcular la ruta. Revisá tu conexión e intentá de nuevo.")
                    }

                    override fun onCanceled(routeOptions: RouteOptions, routerOrigin: String) = Unit
                })
            }

            override fun onAttached(mapboxNavigation: MapboxNavigation) {
                mapboxNavigation.registerLocationObserver(ubicacion)
                mapboxNavigation.registerRoutesObserver(rutas)
                mapboxNavigation.registerRouteProgressObserver(progreso)
                mapboxNavigation.registerVoiceInstructionsObserver(voz)
                mapboxNavigation.registerArrivalObserver(llegada)
                // Sin servicio en primer plano: guía mientras la pantalla está abierta (no queda una notificación fija)
                mapboxNavigation.startTripSession(false)
            }

            override fun onDetached(mapboxNavigation: MapboxNavigation) {
                mapboxNavigation.unregisterLocationObserver(ubicacion)
                mapboxNavigation.unregisterRoutesObserver(rutas)
                mapboxNavigation.unregisterRouteProgressObserver(progreso)
                mapboxNavigation.unregisterVoiceInstructionsObserver(voz)
                mapboxNavigation.unregisterArrivalObserver(llegada)
            }
        }
        MapboxNavigationApp.registerObserver(observador)
        onDispose {
            MapboxNavigationApp.current()?.let {
                it.setNavigationRoutes(emptyList())
                it.stopTripSession()
            }
            MapboxNavigationApp.unregisterObserver(observador)
            MapboxNavigationApp.detach(ciclo)
            piezas.liberar()
        }
    }

    LaunchedEffect(siguiendo) {
        if (siguiendo) piezas.camara.requestNavigationCameraToFollowing() else piezas.camara.requestNavigationCameraToOverview()
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(factory = { piezas.mapa }, modifier = Modifier.fillMaxSize())

        // Arriba: la próxima maniobra ("En 200 m doblá a la derecha en Av. Córdoba")
        if (estado == Estado.Navegando) {
            AndroidView(
                factory = { piezas.maniobras },
                modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        // Abajo: tiempo, distancia, hora de llegada y controles
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(12.dp),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surface,
            shadowElevation = 8.dp,
        ) {
            when (val e = estado) {
                Estado.Calculando -> Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    CircularProgressIndicator(Modifier.padding(4.dp))
                    Text("Buscando tu ubicación y la mejor ruta hasta $nombre…", style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f))
                    FilledTonalIconButton(onClick = alSalir) { Icon(Icons.Filled.Close, contentDescription = "Salir") }
                }
                is Estado.Error -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(e.mensaje, style = MaterialTheme.typography.bodyLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { abrirOtraApp(context, destinoLat, destinoLng) }) { Text("Abrir en otra app") }
                        Button(onClick = alSalir) { Text("Cerrar") }
                    }
                }
                Estado.Llegaste -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Llegaste a $nombre", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("Mostrale tu QR al playero en la entrada.", style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(onClick = alSalir, modifier = Modifier.fillMaxWidth()) { Text("Ver mi QR") }
                }
                Estado.Navegando -> Row(Modifier.padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Column(Modifier.weight(1f)) {
                        val (metros, segundos) = restante ?: (0f to 0.0)
                        val minutos = (segundos / 60).roundToInt().coerceAtLeast(1)
                        Text("$minutos min", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary)
                        Text("${distancia(metros.roundToInt())} · llegás ${LocalTime.now().plusSeconds(segundos.toLong()).format(HORA)}",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    FilledTonalIconButton(onClick = { conVoz = !conVoz; if (!conVoz) piezas.reproductor.clear() }) {
                        Icon(if (conVoz) Icons.AutoMirrored.Filled.VolumeUp else Icons.AutoMirrored.Filled.VolumeOff,
                            contentDescription = if (conVoz) "Silenciar indicaciones" else "Activar indicaciones por voz")
                    }
                    FilledTonalIconButton(onClick = { siguiendo = !siguiendo }) {
                        Icon(if (siguiendo) Icons.Outlined.Map else Icons.Filled.Navigation,
                            contentDescription = if (siguiendo) "Ver todo el recorrido" else "Volver a seguirme")
                    }
                    FilledTonalIconButton(onClick = alSalir) { Icon(Icons.Filled.Close, contentDescription = "Terminar navegación") }
                }
            }
        }
    }
}

private sealed interface Estado {
    data object Calculando : Estado
    data object Navegando : Estado
    data object Llegaste : Estado
    data class Error(val mensaje: String) : Estado
}

/** Mapa, línea de la ruta, cámara, maniobras y voz de Mapbox, con su limpieza al salir. */
private class Piezas(context: Context, oscuro: Boolean) {
    val proveedorUbicacion = NavigationLocationProvider()
    val mapa = MapView(context).apply {
        scalebar.enabled = false
        compass.enabled = false
        // Calles y lugares en castellano aunque el teléfono esté en otro idioma
        mapboxMap.loadStyle(if (oscuro) Style.DARK else Style.LIGHT) { it.localizeLabels(CASTELLANO) }
        location.apply {
            setLocationProvider(proveedorUbicacion)
            locationPuck = createDefault2DPuck(withBearing = true)
            puckBearingEnabled = true
            enabled = true
        }
    }
    val viewport = MapboxNavigationViewportDataSource(mapa.mapboxMap).apply {
        val d = context.resources.displayMetrics.density.toDouble()
        followingPadding = EdgeInsets(180 * d, 40 * d, 200 * d, 40 * d) // deja ver la maniobra arriba y la tarjeta abajo
    }
    val camara = NavigationCamera(mapa.mapboxMap, mapa.camera, viewport)
    val lineaApi = MapboxRouteLineApi(MapboxRouteLineApiOptions.Builder().vanishingRouteLineEnabled(true).build())
    val lineaVista = MapboxRouteLineView(MapboxRouteLineViewOptions.Builder(context).build())
    // Siempre en metros y kilómetros ("En 200 m"), aunque el teléfono esté configurado en millas
    val maniobrasApi = MapboxManeuverApi(MapboxDistanceFormatter(
        DistanceFormatterOptions.Builder(context).unitType(UnitType.METRIC).locale(CASTELLANO).build(),
    ))
    val maniobras = MapboxManeuverView(context)
    val vozApi = MapboxSpeechApi(context, "es")
    val reproductor = MapboxVoiceInstructionsPlayer(context, "es")
    val alTerminarAnuncio: (SpeechAnnouncement) -> Unit = { vozApi.clean(it) }

    fun liberar() {
        lineaApi.cancel()
        lineaVista.cancel()
        maniobrasApi.cancel()
        vozApi.cancel()
        reproductor.shutdown()
        mapa.onDestroy()
    }
}

@Composable
private fun SinNavegacion(mensaje: String, lat: Double, lng: Double, alSalir: () -> Unit) {
    val context = LocalContext.current
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(mensaje, style = MaterialTheme.typography.bodyLarge)
            OutlinedButton(onClick = { abrirOtraApp(context, lat, lng) }) { Text("Abrir en otra app de mapas") }
            Button(onClick = alSalir) { Text("Volver") }
        }
    }
}

/** Plan B: Google Maps, Waze o la app de mapas que tenga el conductor. */
private fun abrirOtraApp(context: Context, lat: Double, lng: Double) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=$lat,$lng")))
    } catch (e: ActivityNotFoundException) {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$lat,$lng")))
    }
}
