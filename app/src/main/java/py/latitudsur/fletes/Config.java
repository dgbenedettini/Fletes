package py.latitudsur.fletes;

/** Datos fijos de la app. */
final class Config {
    private Config() {}

    /** URL del Apps Script de Fletes. El workflow de GitHub la completa al compilar
     *  (variable FLETES_URL del repositorio). */
    static final String URL_SERVIDOR = "__FLETES_URL__";

    /** Cada cuanto pide posicion al GPS (ms) y distancia minima entre puntos (m). */
    static final long GPS_INTERVALO_MS = 10_000L;
    static final float GPS_DISTANCIA_M = 15f;
    /** Puntos con precision peor que esto se descartan (m). */
    static final float PRECISION_MAX_M = 60f;
    /** Cada cuanto intenta subir lo pendiente si hay señal (ms). */
    static final long SUBIDA_INTERVALO_MS = 60_000L;
    /** Puntos por envio (mantiene cada envio chico para conexiones malas). */
    static final int PUNTOS_POR_ENVIO = 300;
    /** Si el chofer no finaliza, el viaje se corta solo a las 24 h. */
    static final long VIAJE_MAX_MS = 24L * 3600_000L;
    /** Despues de finalizar, sigue intentando subir hasta 3 dias. */
    static final long SUBIDA_MAX_MS = 72L * 3600_000L;
}
