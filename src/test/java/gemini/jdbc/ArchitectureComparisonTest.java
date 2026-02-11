package gemini.jdbc;

import gemini.jdbc.model.UserDTO;
import org.junit.jupiter.api.*;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.Statement;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class ArchitectureComparisonTest {

    private Connection connection;

    // Estrategia Lenta: Simula una cola JMS saturada o red lenta (1ms por envío)
    private final AuditStrategy slowStrategy = (sql, ms, rows, err) -> {
        try { Thread.sleep(1); } catch (InterruptedException e) {}
    };

    @BeforeAll
    void setup() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:bench;DB_CLOSE_DELAY=-1");
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE users (user_id INT, user_name VARCHAR(50), status VARCHAR(10), created_at TIMESTAMP)");
            // Insertar 1 dato semilla
            stmt.execute("INSERT INTO users VALUES (1, 'Test', 'A', NOW())");
        }
    }

    @Test
    @DisplayName("Comparativa: Impacto del Monitoreo en el Negocio")
    void compareArchitectures() {
        int ITERATIONS = 5000;
        Map<String, Object> params = new HashMap<>();
        params.put("id", 1);
        String sql = "SELECT * FROM users WHERE user_id = :id";

        // --- ROUND 1: Standard (Sincrono) ---
        CustomJdbcTemplate standard = new CustomJdbcTemplate(connection, slowStrategy);

        long startStd = System.currentTimeMillis();
        for (int i = 0; i < ITERATIONS; i++) {
            standard.query(sql, UserDTO.class, params);
        }
        long timeStd = System.currentTimeMillis() - startStd;

        // --- ROUND 2: Industrial (Asíncrono + Caché) ---
        GeminiIndustrialTemplate.ServiceLocator.setStrategy(slowStrategy);
        GeminiIndustrialTemplate industrial = new GeminiIndustrialTemplate(connection);

        long startInd = System.currentTimeMillis();
        for (int i = 0; i < ITERATIONS; i++) {
            industrial.query(sql, UserDTO.class, params);
        }
        long timeInd = System.currentTimeMillis() - startInd;

        // --- RESULTADOS ---
        System.out.println("=========================================");
        System.out.println("RESULTADOS DE ARQUITECTURA (" + ITERATIONS + " ejecuciones)");
        System.out.println("=========================================");
        System.out.println("STANDARD (Bloqueante):  " + timeStd + " ms");
        System.out.println("INDUSTRIAL (Non-Block): " + timeInd + " ms");
        System.out.println("Mejora de Latencia:     " + (timeStd / (double)timeInd) + "x más rápido");
        System.out.println("=========================================");

        // Validaciones
        // La versión industrial debe ser drásticamente más rápida porque no espera el sleep(1)
        Assertions.assertTrue(timeInd < timeStd, "La versión industrial debe ser más rápida");
        Assertions.assertTrue(timeInd < 1000, "La versión industrial no debe sufrir por el monitor lento");
    }
}
