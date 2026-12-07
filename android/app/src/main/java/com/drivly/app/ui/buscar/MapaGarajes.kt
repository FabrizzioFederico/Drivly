package com.drivly.app.ui.buscar

import android.graphics.Color
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.drivly.app.BuildConfig
import com.drivly.app.data.Posicion
import com.drivly.app.data.api.GarajeDisponible
import com.drivly.app.data.api.Lugar
import com.mapbox.common.MapboxOptions
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapView
import com.mapbox.maps.RenderedQueryGeometry
import com.mapbox.maps.RenderedQueryOptions
import com.mapbox.maps.ScreenBox
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.dsl.generated.get
import com.mapbox.maps.extension.style.expressions.dsl.generated.switchCase
import com.mapbox.maps.extension.localization.localizeLabels
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.circleLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.mapbox.maps.plugin.animation.MapAnimationOptions.Companion.mapAnimationOptions
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.gestures.addOnMapClickListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar

/**
 * Estilos de Mapbox: "light" en modo claro y "dark" en modo oscuro, neutros para que se destaquen los puntos de Drivly.
 * El logo y la atribución de Mapbox quedan visibles: lo piden sus condiciones de uso.
 */
private val ESTILO_CLARO = Style.LIGHT
private val ESTILO_OSCURO = Style.DARK
private const val ZOOM = 14.5
private const val GARAJES_ENCUADRADOS = 5

private const val FUENTE_GARAJES = "garajes"
private const val CAPA_GARAJES = "garajes-capa"
private const val FUENTE_YO = "yo"
private const val FUENTE_LUGAR = "lugar"

// Mismos colores que el tema (Brand, Debt, Action)
private const val AZUL = "#0066FF"
private const val ROJO = "#FF5252"
private const val VERDE = "#00E6A7"
private const val AMBAR = "#FFB020"

/** Mapa con los garajes (azul con lugar, rojo lleno) y la posición del conductor (verde). */
@Composable
fun MapaGarajes(
    posicion: Posicion,
    /** Lugar de "Explorá la ciudad" que se está mirando: se marca con su nombre. */
    lugar: Lugar? = null,
    garajes: List<GarajeDisponible>,
    elegido: String?,
    alElegir: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Lo que tapan otros elementos sobre el mapa (tarjeta de horario arriba, hoja de garajes abajo). */
    margenSuperior: Dp = 0.dp,
    margenInferior: Dp = 0.dp,
    margenDerecho: Dp = 0.dp,
) {
    val context = LocalContext.current
    // La clave se carga recién acá (y no al abrir la app): el mapa sólo existe en la pantalla de búsqueda
    val vista = remember {
        MapboxOptions.accessToken = BuildConfig.MAPBOX_TOKEN
        MapView(context).apply {
            gestures.rotateEnabled = false
            gestures.pitchEnabled = false
            scalebar.enabled = false
            mapboxMap.setCamera(
                CameraOptions.Builder().center(Point.fromLngLat(posicion.lng, posicion.lat)).zoom(ZOOM).build(),
            )
        }
    }
    var estiloListo by remember { mutableStateOf<Style?>(null) }
    val alElegirActual by rememberUpdatedState(alElegir)
    // Sigue el modo oscuro del teléfono, igual que el resto de la app
    val oscuro = isSystemInDarkTheme()
    val urlEstilo = if (oscuro) ESTILO_OSCURO else ESTILO_CLARO

    // El MapView de Mapbox sigue solo el ciclo de vida de la pantalla; al salir de la composición se libera
    DisposableEffect(vista) {
        val mapa = vista.mapboxMap
        mapa.addOnMapClickListener { punto ->
            // Zona táctil de 48 dp alrededor del dedo: los puntos del mapa son chicos
            val p = mapa.pixelForCoordinate(punto)
            val radio = 24 * vista.resources.displayMetrics.density
            mapa.queryRenderedFeatures(
                RenderedQueryGeometry(ScreenBox(ScreenCoordinate(p.x - radio, p.y - radio), ScreenCoordinate(p.x + radio, p.y + radio))),
                RenderedQueryOptions(listOf(CAPA_GARAJES), null),
            ) { resultado ->
                resultado.value?.firstOrNull()?.queriedFeature?.feature?.getStringProperty("id")?.let(alElegirActual)
            }
            false
        }
        onDispose { vista.onDestroy() }
    }

    AndroidView(modifier = modifier, factory = { vista })

    // El logo y la atribución de Mapbox tienen que verse: van arriba de la hoja de garajes, no debajo
    LaunchedEffect(margenInferior) {
        val abajo = (margenInferior.value + 8) * context.resources.displayMetrics.density
        vista.logo.marginBottom = abajo
        vista.attribution.marginBottom = abajo
    }

    // Estilo según el tema; al cambiarlo se vuelven a crear las capas y el efecto de abajo recarga los datos
    LaunchedEffect(urlEstilo) {
        estiloListo = null
        vista.mapboxMap.loadStyle(urlEstilo) { s ->
            s.localizeLabels(java.util.Locale("es", "AR")) // nombres de calles y lugares en castellano
            agregarCapas(s, oscuro)
            estiloListo = s
        }
    }

    // Datos -> fuentes GeoJSON del estilo
    LaunchedEffect(estiloListo, garajes, elegido, posicion, lugar) {
        val s = estiloListo ?: return@LaunchedEffect
        s.getSourceAs<GeoJsonSource>(FUENTE_GARAJES)?.featureCollection(FeatureCollection.fromFeatures(garajes.map { g ->
            Feature.fromGeometry(Point.fromLngLat(g.lng.toDouble(), g.lat.toDouble())).apply {
                addStringProperty("id", g.id)
                addBooleanProperty("lleno", g.lugaresLibres <= 0)
                addBooleanProperty("elegido", g.id == elegido)
            }
        }))
        // El punto verde sólo aparece con la ubicación real, no con la de respaldo (Palermo)
        val yo = if (posicion.esReal) listOf(Feature.fromGeometry(Point.fromLngLat(posicion.lng, posicion.lat))) else emptyList()
        s.getSourceAs<GeoJsonSource>(FUENTE_YO)?.featureCollection(FeatureCollection.fromFeatures(yo))
        val marcado = lugar?.let {
            listOf(Feature.fromGeometry(Point.fromLngLat(it.lng, it.lat)).apply { addStringProperty("nombre", it.nombre) })
        } ?: emptyList()
        s.getSourceAs<GeoJsonSource>(FUENTE_LUGAR)?.featureCollection(FeatureCollection.fromFeatures(marcado))
    }

    // Al cambiar la búsqueda, la cámara encuadra al conductor y a los garajes más cercanos. La búsqueda cubre toda
    // CABA: encuadrar todos alejaría el mapa hasta ver la ciudad entera. Los demás se ven deslizando el mapa.
    LaunchedEffect(posicion, garajes) {
        val mapa = vista.mapboxMap
        val yo = Point.fromLngLat(posicion.lng, posicion.lat)
        if (garajes.isEmpty()) {
            mapa.easeTo(CameraOptions.Builder().center(yo).zoom(ZOOM).build(), mapAnimationOptions { duration(600) })
        } else {
            val d = context.resources.displayMetrics.density
            val margen = 48.0 * d
            val bordes = EdgeInsets(
                margen + margenSuperior.value * d, margen, margen + margenInferior.value * d, margen + margenDerecho.value * d,
            )
            val puntos = listOf(yo) + garajes.sortedBy { it.distanciaM }.take(GARAJES_ENCUADRADOS)
                .map { Point.fromLngLat(it.lng.toDouble(), it.lat.toDouble()) }
            mapa.cameraForCoordinates(puntos, CameraOptions.Builder().build(), bordes, ZOOM + 2, null) { camara ->
                mapa.easeTo(camara, mapAnimationOptions { duration(600) })
            }
        }
    }
    LaunchedEffect(elegido) {
        val g = garajes.firstOrNull { it.id == elegido } ?: return@LaunchedEffect
        vista.mapboxMap.easeTo(
            CameraOptions.Builder().center(Point.fromLngLat(g.lng.toDouble(), g.lat.toDouble())).build(),
            mapAnimationOptions { duration(400) },
        )
    }
}

private fun agregarCapas(s: Style, oscuro: Boolean) {
    // El lugar explorado va debajo de los garajes: un círculo ámbar con su nombre
    s.addSource(geoJsonSource(FUENTE_LUGAR) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    s.addLayer(circleLayer("lugar-punto", FUENTE_LUGAR) {
        circleRadius(10.0); circleColor(AMBAR); circleStrokeColor("#FFFFFF"); circleStrokeWidth(3.0)
    })
    s.addLayer(symbolLayer("lugar-nombre", FUENTE_LUGAR) {
        textField(get("nombre"))
        textSize(14.0)
        textOffset(listOf(0.0, 1.5))
        textAnchor(TextAnchor.TOP)
        textColor(if (oscuro) "#FFFFFF" else "#1A1A1A")
        textHaloColor(if (oscuro) "#000000" else "#FFFFFF")
        textHaloWidth(1.5)
    })
    s.addSource(geoJsonSource(FUENTE_YO) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    s.addLayer(circleLayer("yo-halo", FUENTE_YO) {
        circleRadius(18.0); circleColor(VERDE); circleOpacity(0.25)
    })
    s.addLayer(circleLayer("yo-punto", FUENTE_YO) {
        circleRadius(7.0); circleColor(VERDE); circleStrokeColor("#FFFFFF"); circleStrokeWidth(3.0)
    })
    s.addSource(geoJsonSource(FUENTE_GARAJES) { featureCollection(FeatureCollection.fromFeatures(emptyList())) })
    s.addLayer(circleLayer(CAPA_GARAJES, FUENTE_GARAJES) {
        circleRadius(switchCase { get("elegido"); literal(12.0); literal(8.0) })
        circleColor(switchCase { get("lleno"); color(Color.parseColor(ROJO)); color(Color.parseColor(AZUL)) })
        circleStrokeColor("#FFFFFF")
        circleStrokeWidth(switchCase { get("elegido"); literal(4.0); literal(2.0) })
    })
}
