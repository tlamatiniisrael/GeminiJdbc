package gemini.jdbc;

public interface AuditStrategy {
    /**
     * Despacha la métrica de ejecución.
     * @param sql SQL original o normalizado.
     * @param durationMs Tiempo en milisegundos.
     * @param rows Filas afectadas o retornadas.
     * @param error Throwable en caso de fallo, null si fue exitoso.
     */
    void dispatch(String sql, long durationMs, int rows, Throwable error);
}
