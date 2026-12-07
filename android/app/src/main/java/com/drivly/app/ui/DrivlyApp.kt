package com.drivly.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.ConfirmationNumber
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.core.content.ContextCompat
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.drivly.app.DrivlyApplication
import com.drivly.app.data.Push
import com.drivly.app.ui.buscar.BuscarScreen
import com.drivly.app.ui.components.ALTO_BARRA_FLOTANTE
import com.drivly.app.ui.components.BarraFlotante
import com.drivly.app.ui.components.ItemBarra
import com.drivly.app.ui.components.LocalEspacioBarra
import com.drivly.app.ui.components.ScrollDeBarra
import com.drivly.app.ui.login.LoginScreen
import com.drivly.app.ui.pago.PagoDeudaResultadoScreen
import com.drivly.app.ui.pago.PagoResultadoScreen
import com.drivly.app.ui.perfil.PerfilScreen
import com.drivly.app.ui.playero.PlayeroScreen
import com.drivly.app.ui.reservar.ReservarScreen
import com.drivly.app.ui.reservas.MisReservasScreen
import com.drivly.app.ui.theme.DrivlyTheme
import com.drivly.app.ui.navegacion.NavegacionScreen
import com.drivly.app.ui.ticket.TicketScreen
import kotlinx.coroutines.flow.StateFlow
import java.time.OffsetDateTime

private object Rutas {
    const val BUSCAR = "buscar"
    const val RESERVAS = "reservas"
    const val PERFIL = "perfil"
    const val RESERVAR = "reservar/{garajeId}?nombre={nombre}&direccion={direccion}&inicio={inicio}&fin={fin}&vehiculo={vehiculo}&modalidad={modalidad}"
    const val PAGO = "pago/{reservaId}?estado={estado}"
    const val PAGO_DEUDA = "pago-deuda/{reservaId}?estado={estado}"
    const val TICKET = "ticket/{reservaId}"
    const val NAVEGAR = "navegar?lat={lat}&lng={lng}&nombre={nombre}"
    const val PLAYERO = "playero"

    fun reservar(garajeId: String, nombre: String, direccion: String, inicio: OffsetDateTime, fin: OffsetDateTime,
                 vehiculoId: String?, modalidad: String) =
        "reservar/$garajeId?nombre=${Uri.encode(nombre)}&direccion=${Uri.encode(direccion)}" +
            "&inicio=${Uri.encode(inicio.toString())}&fin=${Uri.encode(fin.toString())}&vehiculo=${vehiculoId.orEmpty()}" +
            "&modalidad=$modalidad"

    fun pago(reservaId: String, estado: String?) = "pago/$reservaId?estado=${Uri.encode(estado.orEmpty())}"
    fun pagoDeuda(reservaId: String, estado: String?) = "pago-deuda/$reservaId?estado=${Uri.encode(estado.orEmpty())}"
    fun ticket(reservaId: String) = "ticket/$reservaId"
    fun navegar(lat: String, lng: String, nombre: String) = "navegar?lat=$lat&lng=$lng&nombre=${Uri.encode(nombre)}"
}

private val PESTANIAS = listOf(
    ItemBarra(Rutas.BUSCAR, "Buscar", Icons.Outlined.Map, Icons.Filled.Map),
    ItemBarra(Rutas.RESERVAS, "Mis reservas", Icons.Outlined.ConfirmationNumber, Icons.Filled.ConfirmationNumber),
    ItemBarra(Rutas.PERFIL, "Perfil", Icons.Outlined.Person, Icons.Filled.Person),
)

/**
 * Navegación de la app. `deepLinks` trae drivly://pago-resultado?... cuando Mercado Pago vuelve a la app.
 */
@Composable
fun DrivlyApp(deepLinks: StateFlow<Uri?>, alConsumirDeepLink: () -> Unit) {
    val app = LocalContext.current.applicationContext as DrivlyApplication
    val logueado by app.sesion.logueado.collectAsStateWithLifecycle(initialValue = null)
    val rol by app.sesion.rol.collectAsStateWithLifecycle(initialValue = null)

    val contexto = LocalContext.current
    // Android 13+ pide permiso para mostrar notificaciones; si lo niega, la app sigue igual (los comprobantes van por email)
    val pedirPermiso = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    LaunchedEffect(logueado) {
        if (logueado == true) {
            // El rol guardado puede estar viejo si el admin pasó la cuenta a playero o la quitó del equipo
            runCatching { app.api.yo() }.getOrNull()?.rol
                ?.takeIf { it == "CONDUCTOR" || it == "PLAYERO" }
                ?.let { app.sesion.guardarRol(it) }
            if (Push.configurado && Build.VERSION.SDK_INT >= 33 &&
                ContextCompat.checkSelfPermission(contexto, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                pedirPermiso.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            Push.registrar(app.api)
        }
    }

    when {
        logueado == null || rol == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        logueado == false -> LoginScreen()
        rol == "PLAYERO" -> AppPlayero()
        else -> AppLogueada(deepLinks, alConsumirDeepLink)
    }
}

/** El playero opera sólo desde la app, siempre en oscuro (suele trabajar en subsuelos). */
@Composable
private fun AppPlayero() {
    val nav = rememberNavController()
    DrivlyTheme(darkTheme = true) {
        IconosClarosEnBarraDeEstado()
        NavHost(nav, startDestination = Rutas.PLAYERO) {
            composable(Rutas.PLAYERO) { PlayeroScreen(alAbrirPerfil = { nav.navigate(Rutas.PERFIL) }) }
            composable(Rutas.PERFIL) { PerfilScreen(alVolver = { nav.popBackStack() }) }
        }
    }
}

/** El teléfono puede estar en modo claro: sin esto los íconos de la barra de estado no se verían sobre negro. */
@Composable
private fun IconosClarosEnBarraDeEstado() {
    val ventana = LocalActivity.current?.window ?: return
    val vista = LocalView.current
    DisposableEffect(ventana) {
        val barras = WindowCompat.getInsetsController(ventana, vista)
        val anterior = barras.isAppearanceLightStatusBars
        barras.isAppearanceLightStatusBars = false
        onDispose { barras.isAppearanceLightStatusBars = anterior }
    }
}

@Composable
private fun AppLogueada(deepLinks: StateFlow<Uri?>, alConsumirDeepLink: () -> Unit) {
    val nav = rememberNavController()
    val deepLink by deepLinks.collectAsStateWithLifecycle()
    var mensaje by remember { mutableStateOf<String?>(null) }
    // Push "¿Cómo te fue?" tocado: la reserva cuyo diálogo de estrellas se abre en Mis reservas
    var calificarReserva by remember { mutableStateOf<String?>(null) }
    val actual by nav.currentBackStackEntryAsState()
    val rutaActual = actual?.destination?.route
    // Sólo en las pestañas principales; reservar, pagar y el ticket usan toda la pantalla
    val conBarra = PESTANIAS.any { it.ruta == rutaActual }
    val scrollDeBarra = remember { ScrollDeBarra() }
    // Al cambiar de pantalla la barra vuelve a mostrarse aunque se haya escondido bajando
    LaunchedEffect(rutaActual) { scrollDeBarra.visible = true }

    Box(Modifier.fillMaxSize().nestedScroll(scrollDeBarra)) {
        CompositionLocalProvider(LocalEspacioBarra provides if (conBarra) ALTO_BARRA_FLOTANTE else 0.dp) {
        NavHost(nav, startDestination = Rutas.BUSCAR) {
            composable(Rutas.BUSCAR) {
                BuscarScreen(
                    alElegir = { g, h, v -> nav.navigate(Rutas.reservar(g.id, g.nombre, g.direccion, h.inicio, h.fin, v?.id, h.modalidad)) },
                    mensaje = mensaje,
                    alMostrarMensaje = { mensaje = null },
                )
            }
            composable(Rutas.RESERVAS) {
                MisReservasScreen(
                    alAbrirTicket = { id -> nav.navigate(Rutas.ticket(id)) },
                    calificar = calificarReserva,
                    alAbrirCalificacion = { calificarReserva = null },
                )
            }
            composable(Rutas.PERFIL) { PerfilScreen() }
            composable(Rutas.RESERVAR) { e ->
                val a = e.arguments!!
                val inicio = OffsetDateTime.parse(a.getString("inicio"))
                val fin = OffsetDateTime.parse(a.getString("fin"))
                val vehiculo = a.getString("vehiculo")?.ifBlank { null }
                val modalidad = a.getString("modalidad") ?: "HORA"
                ReservarScreen(
                    garajeId = a.getString("garajeId")!!,
                    nombre = a.getString("nombre").orEmpty(),
                    direccion = a.getString("direccion").orEmpty(),
                    inicio = inicio,
                    fin = fin,
                    vehiculoId = vehiculo,
                    modalidad = modalidad,
                    alVolver = { nav.popBackStack() },
                    alConfirmarSinPago = { id -> nav.irAlTicket(id) },
                    alCambiarGaraje = { g ->
                        nav.popBackStack()
                        nav.navigate(Rutas.reservar(g.id, g.nombre, g.direccion, inicio, fin, vehiculo, modalidad))
                    },
                )
            }
            composable(Rutas.PAGO) { e ->
                PagoResultadoScreen(
                    reservaId = e.arguments!!.getString("reservaId")!!,
                    estadoMp = e.arguments!!.getString("estado")?.ifBlank { null },
                    alConfirmar = { id -> nav.irAlTicket(id) },
                    alVolver = { nav.popBackStack() },
                )
            }
            composable(Rutas.PAGO_DEUDA) { e ->
                PagoDeudaResultadoScreen(
                    reservaId = e.arguments!!.getString("reservaId")!!,
                    estadoMp = e.arguments!!.getString("estado")?.ifBlank { null },
                    alVolver = { nav.popBackStack() },
                )
            }
            // "Cómo llegar" dentro de la app: navegación giro a giro hasta el garaje
            composable(Rutas.NAVEGAR) { e ->
                NavegacionScreen(
                    destinoLat = e.arguments?.getString("lat")?.toDoubleOrNull() ?: 0.0,
                    destinoLng = e.arguments?.getString("lng")?.toDoubleOrNull() ?: 0.0,
                    nombre = e.arguments?.getString("nombre").orEmpty().ifBlank { "el garaje" },
                    alSalir = { nav.popBackStack() },
                )
            }
            composable(Rutas.TICKET) { e ->
                TicketScreen(
                    reservaId = e.arguments!!.getString("reservaId")!!,
                    alComoLlegar = { g -> nav.navigate(Rutas.navegar(g.lat, g.lng, g.nombre)) },
                    alVolver = { aviso ->
                        if (aviso != null) {
                            // Cancelada: se vuelve a Buscar con el aviso del reembolso
                            mensaje = aviso
                            nav.popBackStack(Rutas.BUSCAR, inclusive = false)
                        } else {
                            nav.popBackStack()
                        }
                    },
                )
            }
        }
        }
        BarraFlotante(
            items = PESTANIAS,
            rutaActual = rutaActual,
            visible = conBarra && scrollDeBarra.visible,
            alElegir = { nav.irAPestania(it) },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    // Mercado Pago volvió a la app: drivly://pago-resultado?collection_status=approved&external_reference=<id>
    // (el de una deuda es deuda:<id>)
    LaunchedEffect(deepLink) {
        val uri = deepLink ?: return@LaunchedEffect
        // Notificación push tocada: el ticket de la reserva, o Mis reservas si es una deuda
        if (uri.host == "aviso") {
            val id = uri.getQueryParameter("reserva_id")
            when {
                uri.getQueryParameter("tipo") == "reserva" && id != null -> nav.navigate(Rutas.ticket(id))
                // "¿Cómo te fue?": Mis reservas con el diálogo de estrellas de esa reserva
                uri.getQueryParameter("tipo") == "calificar" && id != null -> {
                    calificarReserva = id
                    nav.irAPestania(Rutas.RESERVAS)
                }
                else -> nav.irAPestania(Rutas.RESERVAS)
            }
            alConsumirDeepLink()
            return@LaunchedEffect
        }
        val referencia = uri.getQueryParameter("external_reference")
        if (referencia != null) {
            val estado = uri.getQueryParameter("collection_status") ?: uri.getQueryParameter("mp_status")
            val reservaId = referencia.removePrefix("deuda:")
            nav.navigate(if (reservaId != referencia) Rutas.pagoDeuda(reservaId, estado) else Rutas.pago(reservaId, estado))
        }
        alConsumirDeepLink()
    }
}

/** Patrón estándar de NavigationBar: una sola copia de cada pestaña y se conserva su estado. */
private fun NavHostController.irAPestania(ruta: String) = navigate(ruta) {
    popUpTo(graph.findStartDestination().id) { saveState = true }
    launchSingleTop = true
    restoreState = true
}

/** Al confirmarse la reserva se muestra el ticket y se saca del historial la pantalla de reservar/pago. */
private fun NavHostController.irAlTicket(reservaId: String) = navigate(Rutas.ticket(reservaId)) {
    popUpTo(Rutas.BUSCAR) { inclusive = false }
}
