# Fletes Latitud Sur — memoria del proyecto

Dueño: Diego Benedettini (Latitud Sur S.A., Paraguay). Español rioplatense/paraguayo con voseo, conciso.
Forma de trabajo: **analizar antes de actuar, confirmar antes de cambiar, nunca romper lo que funciona**.
Todo se pide desde una sola conversación (Dashboard + Cotizador + Fletes). La pestaña Fletes vive en el repo Dashboard.

## Para qué es
Latitud Sur contrata fletes de terceros (8-10 fleteros, 3-4 viajes por semana en temporada). Los caminos se inundan y
se descarga en cascos o lotes, por eso se graba el recorrido real con el GPS del celular del chofer (Android).

## Partes
- `app/` — app Android en Java, **sin librerías externas**. Servicio en primer plano con GPS (graba con pantalla
  bloqueada u otras apps), guarda todo en SQLite y sube cuando hay señal (más del 90% de los viajes es sin señal).
  Botones: Iniciar viaje, Descargué en… (por parada, también fuera de orden), Finalizar. **No corta sola**: graba hasta que el chofer
  toca Finalizar (hay fletes de más de 24 h; el corte automático se sacó en diciembre 2026). El servidor y el dashboard siguen
  entendiendo `fin_auto` por viajes viejos o celulares con la versión anterior.
  Si la cierran normal sigue grabando; si el celular se reinicia, avisa para tocar y seguir.
- `.github/workflows/compilar_app.yml` — arma `fletes.apk` y lo publica en Releases
  (link fijo: https://github.com/dgbenedettini/Fletes/releases/latest/download/fletes.apk).
  Necesita: variable `FLETES_URL` (URL del Apps Script) y secretos `FIRMA_KEYSTORE_B64` + `FIRMA_CLAVE` (llave de firma
  fija, para que las actualizaciones se instalen encima).
- `docs/` — GitHub Pages: instalación con guía de permisos por marca (`/`) y link del viaje (`/v/#CODIGO`, abre la app).
- `apps_script/fletes.gs` — servidor. Planilla privada "Latitud Sur - Fletes" con hojas Fleteros, Viajes, Paradas,
  Eventos, Puntos, Descuentos (las hojas/columnas nuevas se crean solas).
  - Chofer: solo con el código de su viaje (acciones `viaje`, `eventos`, `puntos`; sin duplicados en reintentos).
  - Dashboard: con la LLAVE (secreto `FLETES_TOKEN` del repo Dashboard): listar, fleteros, crear/editar/anular viaje,
    puntos, descuentos (desvíos), pagado, `actualizar_dashboard` (usa la propiedad `GITHUB_TOKEN`: token fine-grained,
    solo Actions del repo Dashboard, sin vencimiento).
  - Todo se guarda como **texto** (la planilla en español convertía fechas y sacaba el punto decimal).

## Actualizar el Apps Script
El código vive en este repo. Para publicar: pegar `apps_script/fletes.gs` en el editor del proyecto
"Latitud Sur - Fletes", guardar, Implementar › Gestionar implementaciones › lápiz › **Nueva versión**.
La URL no cambia. Versión 5 publicada el 21/12/2026 (columna pagado).

## Antes de publicar un cambio
Probar el servidor con el simulador (mock de Apps Script) y la pestaña con Playwright. La app compila en GitHub
(se puede verificar sintaxis local con `javac` contra `android.jar`). Commit como Diego, push a `main`.
