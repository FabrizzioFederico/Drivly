"""Precios de CABA: no se puede cargar un precio loco, y el horario pico recarga las reservas por hora."""
from datetime import datetime, time, timedelta
from decimal import Decimal
from zoneinfo import ZoneInfo

import pytest

from garajes.models import Tarifa
from reservas.services import desglose

BA = ZoneInfo("America/Argentina/Buenos_Aires")
REAL = {"categoria": "AUTO", "modalidad": "HORA", "precio_primera_hora": 8500, "precio_fraccion": 680,
        "fraccion_min": 5, "minimo_fracciones": 12, "tope_12h": 28000, "tope_24h": 35000, "precio_periodo": None}


def guardar(c, garaje, filas):
    return c.put(f"/api/garajes/{garaje.id}/tarifas/", filas, format="json")


def test_precios_reales_de_caba_se_guardan(admin_garaje, garaje, cliente):
    mensual = {"categoria": "AUTO", "modalidad": "MENSUAL", "precio_periodo": 220500}
    assert guardar(cliente(admin_garaje), garaje, [REAL, mensual]).status_code == 200


@pytest.mark.parametrize("campo, valor, error", [
    ("precio_primera_hora", 50, "precio_primera_hora"),         # $50 la hora
    ("precio_primera_hora", 500000, "precio_primera_hora"),     # $500.000 la hora
    ("precio_fraccion", 9000, "precio_fraccion"),               # $9.000 cada 5 minutos
    ("tope_24h", 900000, "tope_24h"),
])
def test_precio_loco_no_se_guarda_y_explica_el_rango(admin_garaje, garaje, cliente, campo, valor, error):
    Tarifa.objects.create(garaje=garaje, categoria="AUTO", modalidad="HORA", precio_fraccion=700,
                          fraccion_min=5, minimo_fracciones=12, precio_primera_hora=8000)
    r = guardar(cliente(admin_garaje), garaje, [{**REAL, campo: valor}])
    assert r.status_code == 400
    assert "en CABA cuesta entre $" in str(r.data[error][0]) and "noviembre de 2026" in str(r.data[error][0])
    assert garaje.tarifas.get().precio_primera_hora == 8000  # lo anterior queda como estaba


def test_abono_y_moto_tienen_su_rango(admin_garaje, garaje, cliente):
    c = cliente(admin_garaje)
    r = guardar(c, garaje, [{"categoria": "AUTO", "modalidad": "MENSUAL", "precio_periodo": 5000}])
    assert r.status_code == 400 and "abono mensual de auto" in str(r.data["precio_periodo"][0])
    # Una moto puede costar menos que el mínimo de un auto
    moto = {**REAL, "categoria": "MOTO", "precio_primera_hora": 3000, "precio_fraccion": 250, "tope_12h": None,
            "tope_24h": None}
    assert guardar(c, garaje, [moto]).status_code == 200


def test_el_rango_se_actualiza_con_la_inflacion(admin_garaje, garaje, cliente, settings):
    settings.DRIVLY_AJUSTE_PRECIOS_CABA = 2  # los precios se duplicaron
    assert guardar(cliente(admin_garaje), garaje, [{**REAL, "precio_primera_hora": 25000, "precio_fraccion": 1500,
                                                    "tope_12h": None, "tope_24h": None}]).status_code == 200
    ref = cliente(admin_garaje).get("/api/precios-referencia/").json()
    assert ref["rangos"]["AUTO"]["primera_hora"] == [8000, 30000]


def test_referencia_para_el_panel(admin_garaje, cliente):
    ref = cliente(admin_garaje).get("/api/precios-referencia/").json()
    assert ref["rangos"]["AUTO"]["primera_hora"] == [4000, 15000]
    assert ref["rangos"]["MOTO"]["primera_hora"][0] < 4000 < ref["rangos"]["CAMIONETA"]["primera_hora"][1]
    assert ref["recargo_pico_max"] == 0.2


def test_configurar_horario_pico(admin_garaje, garaje, cliente):
    c = cliente(admin_garaje)
    url = f"/api/garajes/{garaje.id}/"
    assert c.patch(url, {"recargo_pico": "0.50", "pico_desde": "19:00", "pico_hasta": "06:00"},
                   format="json").status_code == 400  # 50 % no es un precio de CABA
    assert c.patch(url, {"recargo_pico": "0.08"}, format="json").status_code == 400  # falta la franja
    r = c.patch(url, {"recargo_pico": "0.08", "pico_desde": "19:00", "pico_hasta": "06:00"}, format="json")
    assert r.status_code == 200 and r.json()["pico_desde"] == "19:00:00"


@pytest.mark.parametrize("hora, recargado", [(21, True), (2, True), (6, False), (12, False), (19, True)])
def test_el_horario_pico_cruza_la_medianoche(garaje, hora, recargado):
    garaje.recargo_pico, garaje.pico_desde, garaje.pico_hasta = Decimal("0.08"), time(19), time(6)
    garaje.save()
    t = Tarifa.objects.create(garaje=garaje, categoria="AUTO", modalidad="HORA", precio_fraccion=700,
                              fraccion_min=5, minimo_fracciones=12, precio_primera_hora=8000)
    inicio = datetime(2026, 12, 10, hora, 0, tzinfo=BA)
    assert t.cotizar(inicio, inicio + timedelta(hours=1)) == (Decimal("8640") if recargado else Decimal("8000"))


def test_desglose_avisa_el_recargo(garaje):
    garaje.recargo_pico, garaje.pico_desde, garaje.pico_hasta = Decimal("0.08"), time(19), time(6)
    garaje.save()
    t = Tarifa.objects.create(garaje=garaje, categoria="AUTO", modalidad="HORA", precio_fraccion=700,
                              fraccion_min=5, minimo_fracciones=12, precio_primera_hora=8000, tope_12h=30000)
    noche = datetime(2026, 12, 10, 20, 0, tzinfo=BA)
    d = desglose(t, noche, noche + timedelta(hours=9))
    assert d["recargo_pico"] == {"porcentaje": 8, "desde": "19:00", "hasta": "06:00"}
    assert (d["total"], d["tope_aplicado"]) == (Decimal("32400"), "12h")  # la estadía de $30.000 + 8 %
    dia = datetime(2026, 12, 10, 10, 0, tzinfo=BA)
    assert desglose(t, dia, dia + timedelta(hours=1))["recargo_pico"] is None
