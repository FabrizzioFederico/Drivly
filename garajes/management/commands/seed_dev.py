"""
python manage.py seed_dev

Carga los 4 garajes de Palermo (los mismos del mock del frontend) en la DB de desarrollo.
Idempotente: si ya existe el admin o los garajes, no los duplica.
Solo disponible con DEBUG=True.
"""
from decimal import Decimal

from django.conf import settings
from django.core.management.base import BaseCommand, CommandError
from django.db import transaction

from cuentas.models import Rol, Usuario
from garajes.models import Garaje, Tarifa


ADMIN_EMAIL = "fabrizzio.federico@davinci.edu.ar"
PLAYERO_EMAIL = "dev.playero@drivly.local"

GARAJES = [
    {
        "nombre": "Garage Plaza Serrano",
        "cuit": "30-12345678-1",
        "direccion": "Honduras 4870, Palermo",
        "lat": Decimal("-34.588900"),
        "lng": Decimal("-58.430600"),
        "capacidad": 80,
        "cupo_abonos": 10,
        "tolerancia_min": 15,
        "salida_estimada_default_min": 120,
        "recargo_overstay": Decimal("0.50"),
    },
    {
        "nombre": "Estacionamiento Gurruchaga",
        "cuit": "30-23456789-2",
        "direccion": "Gurruchaga 1650, Palermo",
        "lat": Decimal("-34.587200"),
        "lng": Decimal("-58.429100"),
        "capacidad": 50,
        "cupo_abonos": 5,
        "tolerancia_min": 10,
        "salida_estimada_default_min": 120,
        "recargo_overstay": Decimal("0.50"),
    },
    {
        "nombre": "Parking Armenia",
        "cuit": "30-34567890-1",
        "direccion": "Armenia 1420, Palermo",
        "lat": Decimal("-34.590100"),
        "lng": Decimal("-58.428500"),
        "capacidad": 60,
        "cupo_abonos": 0,
        "tolerancia_min": 15,
        "salida_estimada_default_min": 90,
        "recargo_overstay": Decimal("0.50"),
    },
    {
        "nombre": "Cochera Thames",
        "cuit": "30-45678901-9",
        "direccion": "Thames 1580, Palermo",
        "lat": Decimal("-34.587800"),
        "lng": Decimal("-58.433400"),
        "capacidad": 30,
        "cupo_abonos": 6,
        "tolerancia_min": 10,
        "salida_estimada_default_min": 120,
        "recargo_overstay": Decimal("0.50"),
    },
]

# Tarifas por garaje (nombre → lista de tarifas), con los precios relevados en garajes de CABA (nov. 2026):
# primera hora completa, después cada 5 min, estadías de 12 y 24 h. Moto ~45 % y camioneta ~25 % más que un auto.
def _hora(categoria, primera, cada_5, tope_12h, tope_24h):
    return {"categoria": categoria, "modalidad": "HORA", "precio_primera_hora": Decimal(primera),
            "precio_fraccion": Decimal(cada_5), "fraccion_min": 5, "minimo_fracciones": 12,
            "tope_12h": Decimal(tope_12h), "tope_24h": Decimal(tope_24h)}


def _tarifas(primera, cada_5, tope_12h, tope_24h, mensual):
    moto = lambda v, f=Decimal("0.45"): (Decimal(v) * f).quantize(Decimal("100"))
    camioneta = lambda v: (Decimal(v) * Decimal("1.25")).quantize(Decimal("100"))
    return [
        _hora("AUTO", primera, cada_5, tope_12h, tope_24h),
        _hora("MOTO", moto(primera), moto(cada_5, Decimal("0.5")).quantize(Decimal("10")) or 300, moto(tope_12h),
              moto(tope_24h)),
        _hora("CAMIONETA", camioneta(primera), (Decimal(cada_5) * Decimal("1.25")).quantize(Decimal("10")),
              camioneta(tope_12h), camioneta(tope_24h)),
        {"categoria": "AUTO", "modalidad": "SEMANAL", "precio_periodo": Decimal(mensual * 30 // 100 // 100 * 100)},
        {"categoria": "AUTO", "modalidad": "MENSUAL", "precio_periodo": Decimal(mensual)},
        {"categoria": "AUTO", "modalidad": "ANUAL", "precio_periodo": Decimal(mensual * 10)},
        {"categoria": "MOTO", "modalidad": "MENSUAL", "precio_periodo": moto(mensual)},
    ]


TARIFAS = {
    "Garage Plaza Serrano": _tarifas(8500, 700, 34000, 42500, 220500),
    "Estacionamiento Gurruchaga": _tarifas(7000, 580, 21000, 28000, 180000),
    "Parking Armenia": _tarifas(9000, 750, 36000, 45000, 210000),
    "Cochera Thames": _tarifas(8000, 680, 27000, 36000, 200000),
}


class Command(BaseCommand):
    help = "Carga garajes de prueba (equivalentes al mock del frontend). Solo para desarrollo."

    def handle(self, *args, **options):
        if not settings.DEBUG:
            raise CommandError("seed_dev solo está disponible con DEBUG=True.")

        with transaction.atomic():
            admin, created = Usuario.objects.update_or_create(
                email=ADMIN_EMAIL,
                defaults={"nombre": "Fabrizzio Federico", "rol": Rol.ADMIN_GARAJE},
            )
            if created:
                self.stdout.write(f"  Usuario admin creado: {ADMIN_EMAIL}")
            else:
                self.stdout.write(f"  Usuario actualizado a ADMIN_GARAJE: {ADMIN_EMAIL}")

            for datos in GARAJES:
                # Si ya existe sólo cambia de dueño: volver a correr el seed no pisa lo editado en el panel
                garaje, creado = Garaje.objects.update_or_create(
                    nombre=datos["nombre"],
                    defaults={"admin": admin},
                    create_defaults={**datos, "admin": admin},
                )
                if creado:
                    self.stdout.write(f"  Garaje creado: {garaje.nombre}")
                    for t in TARIFAS[garaje.nombre]:
                        Tarifa.objects.create(garaje=garaje, **t)
                    self.stdout.write(f"    Tarifas: {len(TARIFAS[garaje.nombre])}")
                else:
                    self.stdout.write(f"  Garaje reasignado a {ADMIN_EMAIL}: {garaje.nombre}")

            # El acceso rápido de playero necesita un garaje asignado
            garaje = Garaje.objects.get(nombre=GARAJES[0]["nombre"])
            Usuario.objects.update_or_create(
                email=PLAYERO_EMAIL,
                defaults={"nombre": "Dev Playero", "rol": Rol.PLAYERO, "garaje": garaje},
            )
            self.stdout.write(f"  Playero {PLAYERO_EMAIL} asignado a {garaje.nombre}")

        self.stdout.write(self.style.SUCCESS("\nseed_dev completado."))
