"""
Foto ilustrativa del vehículo (marca y modelo de DataCar) desde Wikipedia y Wikimedia Commons.

1. Se busca el artículo del modelo en Wikipedia ("Ford EcoSport") y se toma su foto principal.
2. Se piden a Commons la miniatura y los datos de la foto: autor y licencia. Las licencias de Commons (CC BY, CC BY-SA)
   obligan a mostrar ese crédito junto a la foto. Las fotos que no están en Commons (imágenes con derechos que
   Wikipedia usa por "uso justo") se descartan: sólo se usan fotos libres.

Antes se usaba carapi.trustcar.info, que hacía esto mismo por detrás; ese servicio dejó de existir.
Sin clave ni costo. Cualquier falla devuelve None: la foto es decorativa y nunca frena el alta de un vehículo.
"""
import logging
import re
from dataclasses import dataclass

import requests

logger = logging.getLogger(__name__)

URL_WIKIPEDIA = "https://en.wikipedia.org/w/api.php"  # la inglesa tiene artículo y foto de casi todos los modelos
URL_COMMONS = "https://commons.wikimedia.org/w/api.php"
# Wikimedia pide identificar a la aplicación (sin datos personales)
ENCABEZADOS = {"User-Agent": "Drivly/1.0 (https://drivly-4smp.onrender.com; proyecto academico)"}
TIMEOUT_S = 4
ANCHO_PX = 640


@dataclass
class Foto:
    url: str
    credito: str


def _modelos_a_probar(modelo: str) -> list[str]:
    """DataCar manda la versión completa ("KANGOO II EXPRESS EMOTION"); el artículo es del modelo base ("KANGOO")."""
    modelo = " ".join(modelo.split())
    if not modelo:
        return []
    base = modelo.split(" ")[0]
    # "504XSDTCADA": a veces la versión viene pegada al número del modelo
    numero = re.match(r"^\d{3,4}(?=[A-Z])", base.upper())
    candidatos = [modelo, base, numero.group(0) if numero else ""]
    return list(dict.fromkeys(c for c in candidatos if c))  # sin repetidos, en orden


def _consultar(url, parametros):
    r = requests.get(url, headers=ENCABEZADOS, timeout=TIMEOUT_S,
                     params={"action": "query", "format": "json", "formatversion": 2, **parametros})
    r.raise_for_status()
    return r.json().get("query", {})


def _articulo(marca: str, modelo: str, exigir_marca: bool):
    """(título, archivo de la foto principal) del primer resultado que es de ese modelo, o None."""
    paginas = _consultar(URL_WIKIPEDIA, {
        "generator": "search", "gsrsearch": f"{marca} {modelo}", "gsrlimit": 5, "prop": "pageimages", "piprop": "name",
    }).get("pages", [])
    palabra = modelo.split(" ")[0].lower()
    for p in sorted(paginas, key=lambda p: p.get("index", 0)):
        titulo = p.get("title", "").lower()
        if palabra in titulo and (marca.lower() in titulo or not exigir_marca) and p.get("pageimage"):
            return p["title"], p["pageimage"]
    return None


def _foto_de_commons(archivo: str, titulo: str) -> Foto | None:
    paginas = _consultar(URL_COMMONS, {
        "titles": f"File:{archivo}", "prop": "imageinfo", "iiprop": "url|extmetadata", "iiurlwidth": ANCHO_PX,
    }).get("pages", [])
    if not paginas or paginas[0].get("missing") or not paginas[0].get("imageinfo"):
        return None  # no está en Commons: no es una foto libre
    info = paginas[0]["imageinfo"][0]
    meta = info.get("extmetadata", {})
    autor = re.sub(r"<[^>]+>", "", meta.get("Artist", {}).get("value", "")).strip().lstrip("©").strip()
    licencia = meta.get("LicenseShortName", {}).get("value", "").strip()
    url = info.get("thumburl") or info.get("url", "")
    if not url.startswith("https://"):
        return None
    credito = f"{titulo} — © {autor or 'autor desconocido'}" + (f", {licencia}" if licencia else "") + ", vía Wikimedia Commons"
    return Foto(url=url[:500], credito=credito[:200])


def buscar(marca: str, modelo: str, anio: int | None = None) -> Foto | None:
    """El año no se usa: Wikipedia tiene una foto por modelo, que es ilustrativa (no del auto del conductor)."""
    if not marca or not modelo:
        return None
    candidatos = _modelos_a_probar(modelo)
    try:
        # Primero con la marca en el título ("Ford EcoSport"); después sin ella: el Renault Sandero de Argentina
        # está en Wikipedia como "Dacia Sandero"
        for exigir_marca in (True, False):
            for candidato in candidatos:
                if not exigir_marca and len(candidato.split(" ")[0]) < 4:
                    continue  # "504" o "GOL" solos, sin la marca, pueden ser cualquier cosa
                encontrado = _articulo(marca, candidato, exigir_marca)
                foto = encontrado and _foto_de_commons(encontrado[1], encontrado[0])
                if foto:
                    return foto  # si la foto del artículo no es libre, se sigue probando
    except (requests.RequestException, ValueError) as error:
        logger.info("No se pudo buscar la foto de %s %s: %s", marca, modelo, type(error).__name__)
    return None
