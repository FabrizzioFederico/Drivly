"""Lugares iniciales de "Explorá la ciudad". Coordenadas verificadas con Mapbox (búsqueda de lugares y direcciones)."""
from decimal import Decimal

from django.db import migrations

LUGARES = [
    # (nombre, barrio, categoría, lat, lng)
    ("Obelisco", "San Nicolás", "MONUMENTO", "-34.603760", "-58.381620"),
    ("La Bombonera", "La Boca", "ESTADIO", "-34.635650", "-58.364650"),
    ("Estadio Monumental", "Núñez", "ESTADIO", "-34.545278", "-58.449722"),
    ("Distrito Arcos", "Palermo", "COMPRAS", "-34.579793", "-58.426932"),
    ("Teatro Colón", "San Nicolás", "CULTURA", "-34.601083", "-58.383083"),
    ("Movistar Arena", "Villa Crespo", "CULTURA", "-34.594167", "-58.448056"),
    ("Casa Rosada", "Monserrat", "MONUMENTO", "-34.608056", "-58.370278"),
    ("Puerto Madero", "Puerto Madero", "PASEO", "-34.607939", "-58.364911"),
    ("Caminito", "La Boca", "PASEO", "-34.639348", "-58.362655"),
    ("Cementerio de la Recoleta", "Recoleta", "PASEO", "-34.588056", "-58.393056"),
    ("Planetario", "Palermo", "CULTURA", "-34.569722", "-58.411667"),
    ("La Rural", "Palermo", "CULTURA", "-34.580390", "-58.420139"),
    ("Abasto Shopping", "Balvanera", "COMPRAS", "-34.603611", "-58.410833"),
    ("Luna Park", "San Nicolás", "CULTURA", "-34.602269", "-58.368672"),
    ("Plaza Dorrego (San Telmo)", "San Telmo", "PASEO", "-34.620613", "-58.371309"),
    ("Hipódromo de Palermo", "Palermo", "ESTADIO", "-34.566100", "-58.426600"),
    ("Aeroparque", "Palermo", "TRANSPORTE", "-34.558889", "-58.416389"),
]


def cargar(apps, schema_editor):
    Lugar = apps.get_model("garajes", "LugarDestacado")
    for orden, (nombre, barrio, categoria, lat, lng) in enumerate(LUGARES):
        Lugar.objects.get_or_create(nombre=nombre, defaults={
            "barrio": barrio, "categoria": categoria, "lat": Decimal(lat), "lng": Decimal(lng), "orden": orden * 10,
        })


def borrar(apps, schema_editor):
    apps.get_model("garajes", "LugarDestacado").objects.filter(nombre__in=[l[0] for l in LUGARES]).delete()


class Migration(migrations.Migration):
    dependencies = [("garajes", "0005_lugar_destacado")]
    operations = [migrations.RunPython(cargar, borrar)]
