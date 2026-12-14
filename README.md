# Latitud Sur · Fletes

App Android para el chofer + servidor (Apps Script) del seguimiento de fletes.

- `app/` — app del chofer (Java, sin librerías externas). Graba el GPS con un servicio en primer plano,
  guarda todo en el celular y lo sube cuando hay señal.
- `apps_script/fletes.gs` — servidor: planilla privada de Google con fleteros, viajes, paradas, eventos y recorridos.
- `docs/` — páginas públicas (GitHub Pages): instalación de la app (`/`) y link del viaje (`/v/#CODIGO`).
- `.github/workflows/compilar_app.yml` — arma `fletes.apk` y lo publica en Releases.

Configuración del repositorio (Settings › Secrets and variables › Actions):
- Variable `FLETES_URL`: URL de la aplicación web del Apps Script.
- Secretos `FIRMA_KEYSTORE_B64` y `FIRMA_CLAVE`: llave de firma de la app (siempre la misma, para poder actualizar).

No hay datos de clientes ni claves en este repositorio.
