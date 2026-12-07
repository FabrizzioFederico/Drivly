package com.drivly.app.ui.buscar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Park
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.Stadium
import androidx.compose.material.icons.outlined.TheaterComedy
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.drivly.app.data.api.Lugar

private fun icono(categoria: String): ImageVector = when (categoria) {
    "ESTADIO" -> Icons.Outlined.Stadium
    "MONUMENTO" -> Icons.Outlined.AccountBalance
    "CULTURA" -> Icons.Outlined.TheaterComedy
    "PASEO" -> Icons.Outlined.Park
    "COMPRAS" -> Icons.Outlined.ShoppingBag
    "TRANSPORTE" -> Icons.Outlined.Flight
    else -> Icons.Outlined.Place
}

/**
 * "Explorá la ciudad": lugares conocidos de CABA. Al tocar uno se buscan los garajes más cercanos a ese lugar;
 * tocándolo de nuevo se vuelve a la ubicación del conductor.
 */
@Composable
fun ExplorarCiudad(lugares: List<Lugar>, explorando: Lugar?, alTocar: (Lugar) -> Unit, modifier: Modifier = Modifier) {
    if (lugares.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("Explorá la ciudad", style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 16.dp))
        LazyRow(
            Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(lugares, key = { it.id }) { l ->
                val elegido = l.id == explorando?.id
                FilterChip(
                    selected = elegido,
                    onClick = { alTocar(l) },
                    label = { Text(l.nombre) },
                    leadingIcon = { Icon(icono(l.categoria), contentDescription = null, Modifier.size(18.dp)) },
                    modifier = Modifier.semantics {
                        contentDescription = if (elegido) "${l.nombre}, ${l.barrio}. Tocá para volver a tu ubicación"
                        else "Garajes cerca de ${l.nombre}, ${l.barrio}"
                    },
                )
            }
        }
    }
}
