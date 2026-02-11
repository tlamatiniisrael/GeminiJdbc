package gemini.jdbc;

import java.sql.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CustomJdbcTemplate {
    private final Connection connection;
    private final AuditStrategy strategy;
    private static final Map<Class<?>, BeanMetadata> metaCache = new ConcurrentHashMap<>();

    // Regex para detectar parámetros tipo :nombre (evitando los :: de PostgreSQL)
    private static final Pattern NAMED_PARAM_PATTERN = Pattern.compile("(?<!:):(\\w+)");

    public CustomJdbcTemplate(Connection connection, AuditStrategy strategy) {
        this.connection = connection;
        this.strategy = strategy;
    }

    /**
     * Ejecuta consulta con parámetros por nombre.
     * Ejemplo: "SELECT * FROM users WHERE id = :id"
     */
    public <T> List<T> query(String sql, Class<T> clazz, Map<String, Object> paramMap) {
        long start = System.currentTimeMillis();
        int rows = 0;
        Throwable error = null;
        List<T> results = new ArrayList<>();

        // 1. Traducir Named Parameters a JDBC estándar (?)
        List<Object> orderedValues = new ArrayList<>();
        String parsedSql = parseSql(sql, paramMap, orderedValues);

        try (PreparedStatement ps = connection.prepareStatement(parsedSql)) {
            // 2. Setear parámetros en orden
            for (int i = 0; i < orderedValues.size(); i++) {
                ps.setObject(i + 1, orderedValues.get(i));
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(mapRow(rs, clazz));
                }
                rows = results.size();
            }
        } catch (Exception e) {
            error = e;
            throw new RuntimeException("Error en Named Query: " + sql, e);
        } finally {
            if (strategy != null) {
                strategy.dispatch(sql, System.currentTimeMillis() - start, rows, error);
            }
        }
        return results;
    }

    /**
     * Transforma "WHERE id = :id" en "WHERE id = ?" y extrae el valor de la lista.
     */
    private String parseSql(String sql, Map<String, Object> paramMap, List<Object> orderedValues) {
        Matcher matcher = NAMED_PARAM_PATTERN.matcher(sql);
        StringBuilder sb = new StringBuilder();
        int lastIndex = 0;

        while (matcher.find()) {
            sb.append(sql, lastIndex, matcher.start());
            sb.append("?");

            String paramName = matcher.group(1);
            if (paramMap == null || !paramMap.containsKey(paramName)) {
                throw new IllegalArgumentException("Falta el parámetro: " + paramName);
            }
            orderedValues.add(paramMap.get(paramName));
            lastIndex = matcher.end();
        }
        sb.append(sql.substring(lastIndex));
        return sb.toString();
    }

    private <T> T mapRow(ResultSet rs, Class<T> clazz) throws Exception {
        BeanMetadata meta = metaCache.computeIfAbsent(clazz, BeanMetadata::new);
        try {
            T bean = (T) meta.newInstance();
            ResultSetMetaData rsmd = rs.getMetaData();
            int cols = rsmd.getColumnCount();

            for (int i = 1; i <= cols; i++) {
                String colLabel = rsmd.getColumnLabel(i).toLowerCase().replace("_", "");
                var setter = meta.getSetter(colLabel);
                if (setter != null) {
                    Object val = rs.getObject(i);
                    Object converted = TypeConverter.convert(val, meta.getType(colLabel));
                    setter.invoke(bean, converted);
                }
            }
            return bean;
        } catch (Throwable t) {
            throw new Exception("Error mapeando a " + clazz.getName(), t);
        }
    }
}