import math
import uuid
from decimal import Decimal

from django.conf import settings
from django.core.exceptions import ValidationError
from django.core.validators import MaxValueValidator, MinValueValidator
from django.db import models
from django.utils import timezone
from django.db.models import F, Q

from vehiculos.models import Categoria


def validar_cuit(valor: str) -> None:
    """CUIT de 11 dígitos con dígito verificador (módulo 11)."""
    digitos = "".join(c for c in valor if c.isdigit())
    if len(digitos) != 11:
        raise ValidationError("El CUIT debe tener 11 dígitos.", code="cuit_invalido")
    pesos = [5, 4, 3, 2, 7, 6, 5, 4, 3, 2]
    resto = sum(int(d) * p for d, p in zip(digitos[:10], pesos)) % 11
    verificador = 0 if resto == 0 else 9 if resto == 1 else 11 - resto
    if verificador != int(digitos[10]):
        raise ValidationError("El dígito verificador del CUIT no es válido.", code="cuit_invalido")


class Modalidad(models.TextChoices):
    """Modalidades con tarifa. PRESENCIAL se cobra con la tarifa HORA."""

    HORA = "HORA", "Por hora"
    SEMANAL = "SEMANAL", "Abono semanal"
    MENSUAL = "MENSUAL", "Abono mensual"
    ANUAL = "ANUAL", "Abono anual"


def ruta_foto_garaje(garaje, _nombre_original):
    """Nombre nuevo en cada subida: así la app y el navegador nunca muestran la foto vieja desde su caché."""
    return f"garajes/{garaje.id}/{uuid.uuid4().hex}.jpg"


class Garaje(models.Model):
    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    admin = models.ForeignKey(
        settings.AUTH_USER_MODEL,
        on_delete=models.PROTECT,
        related_name="garajes_administrados",
        limit_choices_to={"rol": "ADMIN_GARAJE"},
    )
    nombre = models.CharField(max_length=120)
    cuit = models.CharField(max_length=13, validators=[validar_cuit])
    direccion = models.CharField(max_length=255)
    lat = models.DecimalField(
        max_digits=9, decimal_places=6,
        validators=[MinValueValidator(Decimal("-90")), MaxValueValidator(Decimal("90"))],
    )
    lng = models.DecimalField(
        max_digits=9, decimal_places=6,
        validators=[MinValueValidator(Decimal("-180")), MaxValueValidator(Decimal("180"))],
    )
    # Capacidad publicada en Drivly (puede ser menor a la física). La comparten app y presenciales.
    capacidad = models.PositiveIntegerField()
    # Máximo de lugares que pueden ocupar abonos semanales/mensuales/anuales (regla 5).
    cupo_abonos = models.PositiveIntegerField(default=0)
    tolerancia_min = models.PositiveIntegerField(default=10)
    # Salida estimada por defecto para clientes presenciales (regla 6).
    salida_estimada_default_min = models.PositiveIntegerField(default=120)
    recargo_overstay = models.DecimalField(
        max_digits=4, decimal_places=2, default=Decimal("0.50"),
        help_text="0.50 = 50 % de recargo sobre la fracción de overstay.",
    )
    # Horario pico (ej. la noche de 19 a 6 h): las reservas por hora que empiezan en esa franja cuestan
    # `recargo_pico` más (0.08 = 8 %, como Paseo La Plaza). Tope: precios_caba.RECARGO_PICO_MAX.
    recargo_pico = models.DecimalField(max_digits=4, decimal_places=2, default=Decimal("0"),
                                       help_text="0.08 = 8 % más en el horario pico.")
    pico_desde = models.TimeField(null=True, blank=True)
    pico_hasta = models.TimeField(null=True, blank=True, help_text="Si es menor que «desde», cruza la medianoche.")
    # Foto del frente o de la entrada: el conductor la ve al elegir dónde estacionar (1280x720 JPEG)
    foto = models.ImageField(upload_to=ruta_foto_garaje, blank=True, default="")
    activo = models.BooleanField(default=True)
    creado_en = models.DateTimeField(auto_now_add=True)

    class Meta:
        ordering = ["nombre"]
        constraints = [
            models.CheckConstraint(name="capacidad_positiva", condition=Q(capacidad__gt=0)),
            models.CheckConstraint(name="cupo_abonos_valido", condition=Q(cupo_abonos__lte=F("capacidad"))),
            models.CheckConstraint(name="recargo_no_negativo", condition=Q(recargo_overstay__gte=0)),
            models.CheckConstraint(name="recargo_pico_valido", condition=Q(recargo_pico__gte=0, recargo_pico__lte=0.2)),
        ]
        indexes = [models.Index(fields=["lat", "lng"], name="garaje_ubicacion_idx")]

    def __str__(self):
        return self.nombre

    def clean(self):
        from .precios_caba import RECARGO_PICO_MAX

        errores = {}
        if self.capacidad is not None and self.cupo_abonos is not None and self.cupo_abonos > self.capacidad:
            errores["cupo_abonos"] = "No puede superar la capacidad."
        recargo = self.recargo_pico or 0
        if recargo < 0 or recargo > RECARGO_PICO_MAX:
            errores["recargo_pico"] = (f"El recargo del horario pico va de 0 a {int(RECARGO_PICO_MAX * 100)} % "
                                       "(en CABA ronda el 8 %).")
        elif recargo > 0:
            if self.pico_desde is None or self.pico_hasta is None:
                errores["pico_desde"] = "Indicá desde y hasta qué hora es el horario pico."
            elif self.pico_desde == self.pico_hasta:
                errores["pico_hasta"] = "El horario pico tiene que empezar y terminar a distinta hora."
        if errores:
            raise ValidationError(errores)

    def recargo_en(self, momento) -> Decimal:
        """El recargo pico (0.08) si `momento` cae en la franja; si no, 0. La franja puede cruzar la medianoche."""
        if not self.recargo_pico or self.pico_desde is None or self.pico_hasta is None:
            return Decimal("0")
        hora = timezone.localtime(momento).time()
        desde, hasta = self.pico_desde, self.pico_hasta
        adentro = desde <= hora < hasta if desde < hasta else (hora >= desde or hora < hasta)
        return self.recargo_pico if adentro else Decimal("0")


class Tarifa(models.Model):
    """
    Una tarifa por garaje, categoría y modalidad.
    HORA cobra como los garajes de CABA: la primera hora completa (las `minimo_fracciones` iniciales, a
    `precio_primera_hora` si está cargado) y después por fracción (`precio_fraccion` cada `fraccion_min`).
    Nunca supera la estadía: `tope_12h` para hasta 12 h y `tope_24h` para hasta 24 h
    (ej.: $9.000 la hora y estadía de $36.000 -> 9 h cuestan $36.000, no $81.000).
    Los abonos usan un precio fijo por período (precio_periodo).
    """

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    garaje = models.ForeignKey(Garaje, on_delete=models.CASCADE, related_name="tarifas")
    categoria = models.CharField(max_length=10, choices=Categoria.choices)
    modalidad = models.CharField(max_length=10, choices=Modalidad.choices, default=Modalidad.HORA)
    precio_fraccion = models.DecimalField(max_digits=12, decimal_places=2, null=True, blank=True)
    fraccion_min = models.PositiveIntegerField(null=True, blank=True)
    minimo_fracciones = models.PositiveIntegerField(null=True, blank=True)
    # Precio del bloque mínimo (la primera hora). Vacío: minimo_fracciones × precio_fraccion.
    precio_primera_hora = models.DecimalField(max_digits=12, decimal_places=2, null=True, blank=True)
    # Estadía: lo máximo que se cobra por hasta 12 h y por hasta 24 h. Vacío: sin tope.
    tope_12h = models.DecimalField(max_digits=12, decimal_places=2, null=True, blank=True)
    tope_24h = models.DecimalField(max_digits=12, decimal_places=2, null=True, blank=True)
    precio_periodo = models.DecimalField(max_digits=12, decimal_places=2, null=True, blank=True)
    actualizado_en = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["garaje", "categoria", "modalidad"]
        constraints = [
            models.UniqueConstraint(
                fields=["garaje", "categoria", "modalidad"], name="tarifa_unica_por_categoria_modalidad"
            ),
            models.CheckConstraint(
                name="tarifa_campos_segun_modalidad",
                condition=(
                    Q(modalidad="HORA", precio_fraccion__gt=0, fraccion_min__gt=0,
                      minimo_fracciones__gte=1, precio_periodo__isnull=True)
                    | (~Q(modalidad="HORA") & Q(precio_periodo__gt=0, precio_fraccion__isnull=True,
                                                fraccion_min__isnull=True, minimo_fracciones__isnull=True,
                                                precio_primera_hora__isnull=True, tope_12h__isnull=True,
                                                tope_24h__isnull=True))
                ),
            ),
        ]

    def __str__(self):
        return f"{self.garaje} · {self.get_categoria_display()} · {self.get_modalidad_display()}"

    def clean(self):
        errores = {}
        if self.modalidad == Modalidad.HORA:
            for campo in ("precio_fraccion", "fraccion_min", "minimo_fracciones"):
                if not getattr(self, campo):
                    errores[campo] = "Obligatorio para la tarifa por hora."
            if self.precio_periodo is not None:
                errores["precio_periodo"] = "Sólo se usa en abonos."
            if not errores:
                for campo in ("precio_primera_hora", "tope_12h", "tope_24h"):
                    valor = getattr(self, campo)
                    if valor is not None and valor <= 0:
                        errores[campo] = "Tiene que ser mayor a cero, o quedar vacío."
            if not errores:
                errores.update(self._fuera_de_caba())
            if not errores:
                primera = self.precio_base(self.minimo_fracciones * self.fraccion_min)
                if self.tope_12h is not None and self.tope_12h < primera:
                    errores["tope_12h"] = "La estadía de 12 h no puede costar menos que la primera hora."
                if self.tope_24h is not None and self.tope_24h < (self.tope_12h or primera):
                    errores["tope_24h"] = "La estadía de 24 h no puede costar menos que la de 12 h."
        else:
            if not self.precio_periodo:
                errores["precio_periodo"] = "Obligatorio para abonos."
            else:
                errores.update(self._fuera_de_caba())
            for campo in ("precio_fraccion", "fraccion_min", "minimo_fracciones",
                          "precio_primera_hora", "tope_12h", "tope_24h"):
                if getattr(self, campo) is not None:
                    errores[campo] = "Sólo se usa en la tarifa por hora."
        if errores:
            raise ValidationError(errores)

    def _fuera_de_caba(self) -> dict:
        """Precios que no son de CABA (ver precios_caba): no se pueden guardar."""
        from . import precios_caba

        if self.modalidad != Modalidad.HORA:
            conceptos = {"precio_periodo": (self.modalidad, self.precio_periodo)}
        else:
            conceptos = {
                "precio_primera_hora": ("primera_hora", self.precio_base(self.minimo_fracciones * self.fraccion_min)),
                "precio_fraccion": ("cada_5", self.precio_fraccion * 5 / self.fraccion_min),
                "tope_12h": ("tope_12h", self.tope_12h),
                "tope_24h": ("tope_24h", self.tope_24h),
            }
        errores = {}
        for campo, (concepto, valor) in conceptos.items():
            mensaje = precios_caba.fuera_de_rango(self.categoria, concepto, valor)
            if mensaje:
                errores[campo] = mensaje
        return errores

    def fracciones(self, minutos: int) -> int:
        """Cantidad de fracciones a cobrar: redondeo hacia arriba y nunca menos del mínimo."""
        return max(self.minimo_fracciones, math.ceil(minutos / self.fraccion_min))

    def precio_base(self, minutos: int) -> Decimal:
        """Primera hora + fracciones siguientes, sin aplicar la estadía."""
        fracciones = self.fracciones(minutos)
        if self.precio_primera_hora is None:
            return self.precio_fraccion * fracciones
        return self.precio_primera_hora + self.precio_fraccion * (fracciones - self.minimo_fracciones)

    def tope(self, minutos: int):
        """La estadía que corresponde a esa duración: ("12h" | "24h", monto) o None si no hay tope."""
        topes = []
        if self.tope_12h is not None and minutos <= 12 * 60:
            topes.append(("12h", self.tope_12h))
        if self.tope_24h is not None and minutos <= 24 * 60:
            topes.append(("24h", self.tope_24h))
        return min(topes, key=lambda t: t[1]) if topes else None

    def precio_por_minutos(self, minutos: int) -> Decimal:
        base = self.precio_base(minutos)
        tope = self.tope(minutos)
        return min(base, tope[1]) if tope else base

    @property
    def precio_hora(self) -> Decimal:
        """Lo que cuesta una hora: es el "desde" que ve el conductor en el mapa."""
        return self.precio_por_minutos(60)

    def cotizar(self, inicio, fin) -> Decimal:
        """Precio total de una reserva. El monto se congela en la reserva al crearla."""
        if fin <= inicio:
            raise ValueError("El fin debe ser posterior al inicio.")
        if self.modalidad != Modalidad.HORA:
            return self.precio_periodo
        precio = self.precio_por_minutos(math.ceil((fin - inicio).total_seconds() / 60))
        recargo = self.garaje.recargo_en(inicio)
        # Horario pico: se recarga si la estadía empieza en la franja, como cobran los garajes de CABA
        return (precio * (1 + recargo)).quantize(Decimal("1")) if recargo else precio


class Resena(models.Model):
    """
    Calificación de 1 a 5 estrellas (y un comentario opcional) que deja el conductor sobre una estadía terminada.
    Una por reserva: así sólo opina quien estacionó de verdad. El admin del garaje puede responderla.
    """

    id = models.UUIDField(primary_key=True, default=uuid.uuid4, editable=False)
    reserva = models.OneToOneField("reservas.Reserva", on_delete=models.CASCADE, related_name="resena")
    garaje = models.ForeignKey(Garaje, on_delete=models.CASCADE, related_name="resenas")
    conductor = models.ForeignKey(settings.AUTH_USER_MODEL, on_delete=models.CASCADE, related_name="resenas")
    estrellas = models.PositiveSmallIntegerField(validators=[MinValueValidator(1), MaxValueValidator(5)])
    comentario = models.TextField(max_length=500, blank=True, default="")
    respuesta = models.TextField(max_length=500, blank=True, default="")  # del admin del garaje
    respondida_en = models.DateTimeField(null=True, blank=True)
    creada_en = models.DateTimeField(auto_now_add=True)
    actualizada_en = models.DateTimeField(auto_now=True)

    class Meta:
        ordering = ["-creada_en"]
        constraints = [
            models.CheckConstraint(name="estrellas_1_a_5", condition=Q(estrellas__gte=1, estrellas__lte=5)),
        ]

    def __str__(self):
        return f"{self.garaje} · {self.estrellas}★"


class CategoriaLugar(models.TextChoices):
    ESTADIO = "ESTADIO", "Estadio"
    MONUMENTO = "MONUMENTO", "Monumento"
    CULTURA = "CULTURA", "Cultura y espectáculos"
    PASEO = "PASEO", "Paseo"
    COMPRAS = "COMPRAS", "Compras"
    TRANSPORTE = "TRANSPORTE", "Transporte"


class LugarDestacado(models.Model):
    """
    "Explorá la ciudad": lugares conocidos de CABA (el Obelisco, La Bombonera...). Al tocarlo en la app se buscan los
    garajes más cercanos a ese lugar. Se editan desde el admin de Django; las coordenadas se verificaron con Mapbox.
    """

    nombre = models.CharField(max_length=80)
    barrio = models.CharField(max_length=60)
    categoria = models.CharField(max_length=12, choices=CategoriaLugar.choices)
    lat = models.DecimalField(max_digits=9, decimal_places=6,
                              validators=[MinValueValidator(Decimal("-90")), MaxValueValidator(Decimal("90"))])
    lng = models.DecimalField(max_digits=9, decimal_places=6,
                              validators=[MinValueValidator(Decimal("-180")), MaxValueValidator(Decimal("180"))])
    orden = models.PositiveSmallIntegerField(default=0, help_text="Menor = aparece antes en la app.")
    activo = models.BooleanField(default=True)

    class Meta:
        ordering = ["orden", "nombre"]
        verbose_name = "lugar destacado"
        verbose_name_plural = "lugares destacados"

    def __str__(self):
        return self.nombre
