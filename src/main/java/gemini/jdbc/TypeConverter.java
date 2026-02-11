package gemini.jdbc;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class TypeConverter {
    public static Object convert(Object value, Class<?> targetType) {
        if (value == null || targetType.isAssignableFrom(value.getClass())) {
            return value;
        }

        // Soporte para Java Time (JDK 11)
        if (value instanceof java.sql.Timestamp) {
            Timestamp ts = (Timestamp) value;
            if (targetType == LocalDateTime.class) return ts.toLocalDateTime();
            if (targetType == LocalDate.class) return ts.toLocalDateTime().toLocalDate();
        }

        if (value instanceof java.sql.Date && targetType == LocalDate.class) {
            return ((java.sql.Date) value).toLocalDate();
        }

        // Añadir al TypeConverter existente
        if (value instanceof BigDecimal && (targetType == Double.class || targetType == double.class)) {
            return ((BigDecimal) value).doubleValue();
        }
        if (value instanceof Boolean && (targetType == Boolean.class || targetType == boolean.class)) {
            return value;
        }

        // Tipos numéricos
        if (value instanceof Number) {
            Number n = (Number) value;
            if (targetType == Long.class || targetType == long.class) return n.longValue();
            if (targetType == Integer.class || targetType == int.class) return n.intValue();
            if (targetType == Double.class || targetType == double.class) return n.doubleValue();
        }

        return value;
    }
}
