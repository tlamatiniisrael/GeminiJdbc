package gemini.jdbc;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Motor JDBC de Grado Industrial.
 * Características:
 * 1. Caché de Parseo SQL (Evita recomponer Regex).
 * 2. Envío de Métricas Asíncrono (Fire-and-Forget).
 * 3. Mapeo por MethodHandles (Reflexión Optimizada).
 * 4. Resiliencia (Si la cola se llena, no bloquea el negocio).
 */
public class GeminiIndustrialTemplate {

    private final Connection connection;
    private static final Map<Class<?>, BeanMetadata> metaCache = new ConcurrentHashMap<>();

    // 1. CACHÉ DE ESTRUCTURA SQL (Optimización CPU)
    private static final Map<String, SqlStructure> sqlStructureCache = new ConcurrentHashMap<>();
    private static final Pattern NAMED_PARAM_PATTERN = Pattern.compile("(?<!:):(\\w+)");

    // 2. BUFFER ASÍNCRONO DE MÉTRICAS (Optimización Latencia)
    // Capacidad: 10,000 métricas en espera. Si se llena, se descartan las nuevas (Circuit Breaker).
    private static final BlockingQueue<MetricEvent> metricQueue = new ArrayBlockingQueue<>(10000);

    // 3. WORKER SILENCIOSO
    static {
        Thread worker = new Thread(() -> {
            AuditStrategy strategy = ServiceLocator.getStrategy(); // Debes registrar tu estrategia aquí
            while (!Thread.currentThread().isInterrupted()) {
                try {
                    MetricEvent event = metricQueue.take(); // Bloquea si está vacía (cero CPU usage)
                    if (strategy != null) {
                        strategy.dispatch(event.sql, event.duration, event.rows, event.error);
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } catch (Exception e) {
                    // Fallo silencioso del monitor para no afectar logs del server
                }
            }
        }, "Gemini-Monitor-Worker");
        worker.setDaemon(true); // Permite que la JVM se apague sin esperar a este hilo
        worker.start();
    }

    public GeminiIndustrialTemplate(Connection connection) {
        this.connection = connection;
    }

    public <T> List<T> query(String sql, Class<T> clazz, Map<String, Object> params) {
        long start = System.nanoTime();
        int rows = 0;
        Throwable error = null;

        // A. Obtener estructura parseada del caché (O(1))
        SqlStructure struct = sqlStructureCache.computeIfAbsent(sql, this::parseSql);

        try (PreparedStatement ps = connection.prepareStatement(struct.targetSql)) {
            // B. Binding rápido de parámetros
            for (int i = 0; i < struct.paramNames.size(); i++) {
                String name = struct.paramNames.get(i);
                if (!params.containsKey(name)) throw new IllegalArgumentException("Param falta: " + name);
                ps.setObject(i + 1, params.get(name));
            }

            try (ResultSet rs = ps.executeQuery()) {
                List<T> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRow(rs, clazz));
                }
                rows = list.size();
                return list;
            }
        } catch (Throwable e) {
            error = e;
            throw new RuntimeException(e);
        } finally {
            // C. Envío No Bloqueante (offer vs put)
            // Si la cola está llena, retorna false y sigue. El negocio NO ESPERA.
            long durationNs = System.nanoTime() - start;
            metricQueue.offer(new MetricEvent(sql, durationNs / 1_000_000, rows, error));
        }
    }

    // Dentro de GeminiIndustrialTemplate.java

    /**
     * Ejecuta operaciones DML (INSERT, UPDATE, DELETE).
     * @return Número de filas afectadas.
     */
    public int update(String sql, Map<String, Object> params) {
        long start = System.nanoTime();
        int rowsAffected = 0;
        Throwable error = null;

        // A. Obtener estructura parseada del caché
        SqlStructure struct = sqlStructureCache.computeIfAbsent(sql, this::parseSql);

        try (PreparedStatement ps = connection.prepareStatement(struct.targetSql)) {
            // B. Binding de parámetros
            for (int i = 0; i < struct.paramNames.size(); i++) {
                String name = struct.paramNames.get(i);
                ps.setObject(i + 1, params.get(name));
            }

            // C. Ejecución
            rowsAffected = ps.executeUpdate();
            return rowsAffected;

        } catch (Exception e) {
            error = e;
            throw new RuntimeException("Error en DML: " + sql, e);
        } finally {
            // D. Envío a la cola de métricas
            long durationMs = (System.nanoTime() - start) / 1_000_000;
            metricQueue.offer(new MetricEvent(sql, durationMs, rowsAffected, error));
        }
    }

    /**
     * Ejecuta inserciones o actualizaciones masivas (Batch).
     * Optimizado para minimizar la latencia de red.
     */
    public int[] batchUpdate(String sql, List<Map<String, Object>> batchParams) {
        if (batchParams == null || batchParams.isEmpty()) return new int[0];

        long start = System.nanoTime();
        int[] affectedRows;
        Throwable error = null;

        // 1. Obtener estructura del caché
        SqlStructure struct = sqlStructureCache.computeIfAbsent(sql, this::parseSql);

        try (PreparedStatement ps = connection.prepareStatement(struct.targetSql)) {
            connection.setAutoCommit(false); // Recomendado para batches grandes

            for (Map<String, Object> params : batchParams) {
                // Binding de parámetros para cada fila del batch
                for (int i = 0; i < struct.paramNames.size(); i++) {
                    String name = struct.paramNames.get(i);
                    ps.setObject(i + 1, params.get(name));
                }
                ps.addBatch();
            }

            affectedRows = ps.executeBatch();
            connection.commit();
            return affectedRows;

        } catch (Exception e) {
            error = e;
            try { connection.rollback(); } catch (SQLException ex) { /* ignored */ }
            throw new RuntimeException("Error en Batch Update: " + sql, e);
        } finally {
            // Enviar métrica agregada al monitor
            long durationMs = (System.nanoTime() - start) / 1_000_000;
            int totalRows = batchParams.size();
            metricQueue.offer(new MetricEvent(sql + " [BATCH]", durationMs, totalRows, error));
        }
    }

    // --- Estructuras Internas ---

    private SqlStructure parseSql(String sql) {
        List<String> params = new ArrayList<>();
        Matcher matcher = NAMED_PARAM_PATTERN.matcher(sql);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            params.add(matcher.group(1));
            matcher.appendReplacement(sb, "?");
        }
        matcher.appendTail(sb);
        return new SqlStructure(sb.toString(), params);
    }

    private <T> T mapRow(ResultSet rs, Class<T> clazz) throws Throwable {
        // Reutilizamos la lógica de MethodHandles ya creada
        BeanMetadata meta = metaCache.computeIfAbsent(clazz, BeanMetadata::new);
        T bean = (T) meta.newInstance();
        ResultSetMetaData rsmd = rs.getMetaData();
        for (int i = 1; i <= rsmd.getColumnCount(); i++) {
            String col = rsmd.getColumnLabel(i).toLowerCase().replace("_", "");
            var setter = meta.getSetter(col);
            if (setter != null) {
                setter.invoke(bean, TypeConverter.convert(rs.getObject(i), meta.getType(col)));
            }
        }
        return bean;
    }

    // Clases inmutables ligeras
    private static class SqlStructure {
        final String targetSql;
        final List<String> paramNames;
        SqlStructure(String t, List<String> p) { targetSql = t; paramNames = p; }
    }

    private static class MetricEvent {
        final String sql;
        final long duration;
        final int rows;
        final Throwable error;
        MetricEvent(String s, long d, int r, Throwable e) {
            this.sql = s; duration = d; rows = r; error = e;
        }
    }

    // Singleton simple para inyección de dependencias manual sin Spring/CDI en el Core
    public static class ServiceLocator {
        private static AuditStrategy strategy;
        public static void setStrategy(AuditStrategy s) { strategy = s; }
        public static AuditStrategy getStrategy() { return strategy; }
    }
}
