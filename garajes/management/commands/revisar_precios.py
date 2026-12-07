"""
Lista las tarifas cargadas que quedaron fuera de los precios de CABA (garajes/precios_caba.py).
No cambia nada: el admin de cada garaje las corrige desde el panel (no lo deja guardar hasta que estén bien).
Uso: python manage.py revisar_precios
"""
from django.core.management.base import BaseCommand

from garajes.models import Tarifa


class Command(BaseCommand):
    help = "Lista las tarifas que están fuera de los precios de referencia de CABA."

    def handle(self, *args, **options):
        fuera = 0
        for t in Tarifa.objects.select_related("garaje").order_by("garaje__nombre", "categoria", "modalidad"):
            errores = t._fuera_de_caba()
            if errores:
                fuera += 1
                self.stdout.write(f"{t}: " + " ".join(errores.values()))
        total = Tarifa.objects.count()
        self.stdout.write(self.style.SUCCESS(f"{fuera} de {total} tarifas fuera de los precios de CABA."))
