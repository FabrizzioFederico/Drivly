/**
 * Búsqueda de direcciones con Mapbox Geocoding (v6). Devuelve [{ direccion, lat, lng }].
 * Prioriza Argentina y los alrededores de CABA. Sin VITE_MAPBOX_TOKEN usa Nominatim (OpenStreetMap), como antes.
 * La clave es la PÚBLICA de Mapbox (pk.): está hecha para viajar en el navegador.
 */
const TOKEN = import.meta.env.VITE_MAPBOX_TOKEN;
const CENTRO_CABA = '-58.4370,-34.6037'; // lng,lat: los resultados cercanos aparecen primero

export async function buscarDirecciones(texto, { limite = 5, signal } = {}) {
  const q = texto.trim();
  if (!q) return [];
  if (!TOKEN) return nominatim(q, signal);
  const params = new URLSearchParams({
    q, access_token: TOKEN, country: 'ar', language: 'es', limit: String(limite), proximity: CENTRO_CABA,
    types: 'address,street',
  });
  const res = await fetch(`https://api.mapbox.com/search/geocode/v6/forward?${params}`, { signal });
  if (!res.ok) throw new Error('No se pudo buscar la dirección. Probá de nuevo en un rato.');
  const { features = [] } = await res.json();
  return features.map((f) => ({
    direccion: f.properties.full_address ?? f.properties.name,
    lng: f.geometry.coordinates[0],
    lat: f.geometry.coordinates[1],
  }));
}

async function nominatim(q, signal) {
  const res = await fetch(`https://nominatim.openstreetmap.org/search?q=${encodeURIComponent(`${q}, Argentina`)}&format=json&limit=1`, {
    headers: { 'Accept-Language': 'es' }, signal,
  });
  const data = await res.json();
  return data.map((d) => ({ direccion: d.display_name, lat: Number(d.lat), lng: Number(d.lon) }));
}
