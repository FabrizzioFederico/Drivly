"""Búsqueda de garajes con lugar (regla 6: si un garaje está lleno, se ofrecen los cercanos)."""
from datetime import timedelta
from decimal import Decimal

from django.conf import settings
from django.db.models import Avg, Count, Min, OuterRef, Subquery

from garajes.geo import caja_alrededor, distancia_m
from garajes.models import Garaje, Resena, Tarifa

from .models import Modalidad
from .ocupacion import lugares_libres

UNIDAD = {Modalidad.HORA: "/ hora", Modalidad.SEMANAL: "/ semana", Modalidad.MENSUAL: "/ mes", Modalidad.ANUAL: "/ año"}


def que_pueden_cobrar(garajes):
    """
    Con pagos reales sólo se ofrecen los garajes con su cuenta de Mercado Pago conectada (el pago se acredita ahí).
    Con pagos simulados (desarrollo sin MP) se ofrecen todos.
    """
    if settings.DRIVLY_PAGOS_SIMULADOS:
        return garajes
    return garajes.filter(conexion_mp__isnull=False, conexion_mp__requiere_reautorizar=False)


def garajes_con_disponibilidad(lat, lng, ini, fin, modalidad=Modalidad.HORA, radio=None, excluir_id=None,
                               solo_con_lugar=False, categoria=None):
    """
    Garajes activos que ofrecen la modalidad, dentro del radio, ordenados por distancia,
    con `lugares_libres` en todo el intervalo y el precio más bajo de esa modalidad.
    Con `categoria` (la del vehículo del conductor) sólo entran los garajes con tarifa para ella y el precio
    es el de esa categoría: sin ella, "desde" puede ser el de otra categoría más barata.
    """
    radio = radio or settings.DRIVLY_RADIO_CERCANOS_M
    lat, lng = Decimal(str(lat)), Decimal(str(lng))
    lat_min, lat_max, lng_min, lng_max = caja_alrededor(lat, lng, radio)
    tarifas = Tarifa.objects.filter(modalidad=modalidad)
    if categoria:
        tarifas = tarifas.filter(categoria=categoria)
    if modalidad == Modalidad.HORA:
        # El "desde" es lo que cuesta una hora (primera hora o fracciones mínimas), no el precio de una fracción
        precios = {}
        for t in tarifas.select_related("garaje"):
            hora = t.cotizar(ini, ini + timedelta(hours=1))  # con el recargo si a esa hora es horario pico
            precios[t.garaje_id] = min(precios.get(t.garaje_id, hora), hora)
    else:
        precios = dict(tarifas.values_list("garaje_id").annotate(p=Min("precio_periodo")))
    candidatos = que_pueden_cobrar(Garaje.objects.filter(
        activo=True, id__in=precios.keys(), lat__range=(lat_min, lat_max), lng__range=(lng_min, lng_max)
    ))
    if excluir_id:
        candidatos = candidatos.exclude(id=excluir_id)
    # El último comentario escrito: la tarjeta de la búsqueda lo muestra como adelanto de las opiniones
    ultimo = (Resena.objects.filter(garaje=OuterRef("pk")).exclude(comentario="")
              .order_by("-creada_en").values("comentario")[:1])
    candidatos = candidatos.annotate(estrellas_promedio=Avg("resenas__estrellas"), cantidad_resenas=Count("resenas"),
                                     ultimo_comentario=Subquery(ultimo))

    resultado = []
    for g in candidatos:
        distancia = distancia_m(lat, lng, g.lat, g.lng)
        if distancia > radio:
            continue
        libres = lugares_libres(g, ini, fin, modalidad)
        if solo_con_lugar and libres <= 0:
            continue
        resultado.append({
            "id": g.id, "nombre": g.nombre, "direccion": g.direccion, "lat": g.lat, "lng": g.lng,
            "foto": g.foto.url if g.foto else None,
            "estrellas": round(float(g.estrellas_promedio), 1) if g.estrellas_promedio is not None else None,
            "cantidad_resenas": g.cantidad_resenas,
            "ultimo_comentario": (g.ultimo_comentario or "")[:120] or None,
            "distancia_m": round(distancia), "lugares_libres": libres,
            "precio_desde": precios[g.id], "precio_unidad": UNIDAD[modalidad],
        })
    return sorted(resultado, key=lambda x: x["distancia_m"])


def cercanos_a(garaje, ini, fin, modalidad=Modalidad.HORA, categoria=None):
    return garajes_con_disponibilidad(
        garaje.lat, garaje.lng, ini, fin, modalidad, excluir_id=garaje.id, solo_con_lugar=True, categoria=categoria
    )
