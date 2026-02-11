package gemini.jdbc;

import gemini.jdbc.model.FullTypeDTO;
import gemini.jdbc.model.UserDTO;
import org.junit.jupiter.api.*;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class CustomJdbcTemplateTest {

    private Connection connection;
    private CustomJdbcTemplate template;
    private boolean auditCalled = false;

    @BeforeAll
    void setupDatabase() throws Exception {
        // 1. Iniciar H2 en memoria
        connection = DriverManager.getConnection("jdbc:h2:mem:testdb;DB_CLOSE_DELAY=-1", "sa", "");

        // 2. Crear tabla de prueba
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE users (user_id INT PRIMARY KEY, user_name VARCHAR(100), status VARCHAR(20))");
            stmt.execute("INSERT INTO users VALUES (1, 'Gemini Admin', 'ACTIVE')");
            stmt.execute("INSERT INTO users VALUES (2, 'Test User', 'INACTIVE')");
        }

        // 3. Mock de estrategia para validar que el core "avisa" al monitor
        AuditStrategy mockStrategy = (sql, ms, rows, error) -> {
            auditCalled = true;
            System.out.println("Audit Logged: " + sql + " | Rows: " + rows + " | Time: " + ms + "ms");
        };

        template = new CustomJdbcTemplate(connection, mockStrategy);
    }

    @Test
    @DisplayName("Prueba de Named Parameters y Mapeo de Alto Rendimiento")
    void testNamedParameterQuery() {
        // Preparar parámetros
        Map<String, Object> params = new HashMap<>();
        params.put("statusParam", "ACTIVE");
        params.put("minId", 0);

        String sql = "SELECT * FROM users WHERE status = :statusParam AND user_id > :minId";

        // Ejecutar
        List<UserDTO> results = template.query(sql, UserDTO.class, params);

        // Validaciones
        assertNotNull(results);
        assertEquals(1, results.size());
        assertEquals("Gemini Admin", results.get(0).getUserName());
        assertTrue(auditCalled, "La estrategia de auditoría debió ser invocada");
    }

    @Test
    @DisplayName("Validación de Error en Parámetro Inexistente")
    void testMissingParameter() {
        Map<String, Object> params = new HashMap<>();
        String sql = "SELECT * FROM users WHERE user_id = :id";

        assertThrows(IllegalArgumentException.class, () -> {
            template.query(sql, UserDTO.class, params);
        }, "Debería lanzar error si falta un parámetro requerido");
    }

    @Test
    @DisplayName("Mapeo de Tipos Diversos y Prueba de Carga Masiva")
    void testMassiveLoadAndTypeMapping() throws Exception {
        // 1. Preparar tabla con múltiples tipos
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE stress_test (" +
                    "id INT, text_val VARCHAR(255), decimal_val DECIMAL(10,2), " +
                    "date_time_val TIMESTAMP, date_only_val DATE, " +
                    "active BOOLEAN, big_int_val BIGINT)");

            // 2. Inserción Masiva (10,000 registros)
            connection.setAutoCommit(false);
            try (PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO stress_test VALUES (?, ?, ?, ?, ?, ?, ?)")) {
                for (int i = 1; i <= 10000; i++) {
                    ps.setInt(1, i);
                    ps.setString(2, "Name " + i);
                    ps.setBigDecimal(3, new BigDecimal(i + ".50"));
                    ps.setTimestamp(4, Timestamp.valueOf(LocalDateTime.now()));
                    ps.setDate(5, java.sql.Date.valueOf(LocalDate.now()));
                    ps.setBoolean(6, i % 2 == 0);
                    ps.setLong(7, 1000000L + i);
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            connection.commit();
        }

        // 3. Prueba de Lectura Masiva (Stress Test del Core)
        long startTime = System.nanoTime();

        Map<String, Object> params = new HashMap<>();
        params.put("limit", 7500);
        String sql = "SELECT * FROM stress_test WHERE id <= :limit";

        List<FullTypeDTO> results = template.query(sql, FullTypeDTO.class, params);

        long endTime = System.nanoTime();
        long durationMs = (endTime - startTime) / 1_000_000;

        // 4. Validaciones
        assertEquals(7500, results.size());
        FullTypeDTO first = results.get(0);
        assertNotNull(first.getDateTimeVal());
        assertNotNull(first.getDecimalVal());
        assertEquals(true, results.get(1).getActive()); // ID 2 es par

        System.out.println(">>> Stress Test: 7500 filas mapeadas con MethodHandles en: " + durationMs + "ms");

        // El benchmark debería ser < 100ms en la mayoría de CPUs modernas para 5k filas
        assertTrue(durationMs < 500, "El mapeo es demasiado lento");
    }

    @AfterAll
    void tearDown() throws Exception {
        if (connection != null) {
            connection.close();
        }
    }
}

