"""
Precios de referencia de CABA: lo que un garaje puede cargar en Drivly.

Salen del relevamiento con fotos de noviembre de 2026 (Park Zone, Paseo La Plaza, Eleven Park, Emilio, Estacione y
otros): la hora de auto va de $6.000 a $10.000 (promedio $8.125), la fracción de 5 min promedia $677, la estadía de
12 h va de $16.000 a $40.000 y la de 24 h de $22.000 a $50.000; el abono mensual de auto de Emilio es $220.500.
Los rangos dejan margen para arriba y para abajo, pero frenan un precio loco ($50 la hora o $500.000 la hora).

Con la inflación hay que moverlos: AJUSTE_PRECIOS_CABA (1.0 = noviembre de 2026; 1.25 = todo un 25 % más caro)
los actualiza sin tocar el código. Moto y camioneta usan los de auto con otro factor.
"""
from decimal import ROUND_HALF_UP, Decimal

from django.conf import settings

RELEVAMIENTO = "relevamiento de noviembre de 2026"

# (mínimo, máximo) en pesos para un auto
AUTO = {
    "primera_hora": (4_000, 15_000),
    "cada_5": (300, 1_500),          # precio de 5 minutos (si la fracción es otra, se lleva a 5 min)
    "tope_12h": (12_000, 60_000),
    "tope_24h": (16_000, 75_000),
    "SEMANAL": (40_000, 150_000),
    "MENSUAL": (100_000, 400_000),
    "ANUAL": (1_000_000, 4_500_000),
}
# Una moto paga menos que un auto y una camioneta más: (factor del mínimo, factor del máximo)
FACTOR_CATEGORIA = {"AUTO": (1, 1), "MOTO": (Decimal("0.3"), Decimal("0.8")), "CAMIONETA": (1, Decimal("1.5"))}

NOMBRES = {
    "primera_hora": "La primera hora", "cada_5": "Cada 5 minutos", "tope_12h": "La estadía de 12 h",
    "tope_24h": "La estadía de 24 h", "SEMANAL": "El abono semanal", "MENSUAL": "El abono mensual",
    "ANUAL": "El abono anual",
}
CATEGORIAS = {"AUTO": "auto", "MOTO": "moto", "CAMIONETA": "camioneta"}

# Horario pico: como Paseo La Plaza, que de noche cobra un 8 % más. Más de 20 % ya no es un precio de CABA.
RECARGO_PICO_MAX = Decimal("0.20")


def _redondear(valor) -> int:
    """A cientos: $4.000, no $3.987,50."""
    return int((Decimal(valor) / 100).quantize(Decimal("1"), ROUND_HALF_UP) * 100) or 100


def rango(categoria: str, concepto: str) -> tuple[int, int]:
    ajuste = Decimal(str(getattr(settings, "DRIVLY_AJUSTE_PRECIOS_CABA", 1)))
    minimo, maximo = AUTO[concepto]
    f_min, f_max = FACTOR_CATEGORIA.get(categoria, (1, 1))
    if concepto == "cada_5":  # montos chicos: a decenas
        return int(minimo * f_min * ajuste // 10 * 10) or 10, int(maximo * f_max * ajuste // 10 * 10)
    return _redondear(minimo * f_min * ajuste), _redondear(maximo * f_max * ajuste)


def pesos(valor: int) -> str:
    return "$" + f"{valor:,}".replace(",", ".")


def fuera_de_rango(categoria: str, concepto: str, valor) -> str | None:
    """El mensaje para el admin si el precio no es de CABA; None si está bien."""
    if valor is None:
        return None
    minimo, maximo = rango(categoria, concepto)
    if minimo <= Decimal(valor) <= maximo:
        return None
    return (f"{NOMBRES[concepto]} de {CATEGORIAS.get(categoria, categoria.lower())} en CABA cuesta entre "
            f"{pesos(minimo)} y {pesos(maximo)} ({RELEVAMIENTO}).")


def referencia() -> dict:
    """Todos los rangos, para que el panel los muestre y avise antes de guardar."""
    return {
        "relevamiento": RELEVAMIENTO,
        "recargo_pico_max": float(RECARGO_PICO_MAX),
        "rangos": {c: {k: rango(c, k) for k in AUTO} for c in CATEGORIAS},
    }
