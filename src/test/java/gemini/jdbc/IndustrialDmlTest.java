package gemini.jdbc;

import gemini.jdbc.*;
import org.junit.jupiter.api.*;
import java.sql.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class IndustrialDmlTest {

    private Connection connection;
    private GeminiIndustrialTemplate template;
    private List<String> capturedMetrics = new ArrayList<>();

    @BeforeAll
    void setup() throws Exception {
        connection = DriverManager.getConnection("jdbc:h2:mem:dml_test;DB_CLOSE_DELAY=-1");
        try (Statement stmt = connection.createStatement()) {
            stmt.execute("CREATE TABLE inventory (id INT PRIMARY KEY, item_name VARCHAR(50), stock INT)");
        }

        // Estrategia para capturar qué se envía al monitor
        GeminiIndustrialTemplate.ServiceLocator.setStrategy((sql, ms, rows, err) -> {
            capturedMetrics.add(sql + " | Rows: " + rows + " | Ms: " + ms);
        });

        template = new GeminiIndustrialTemplate(connection);
    }

    @Test
    @Order(1)
    @DisplayName("Prueba de INSERT con Named Parameters")
    void testInsert() {
        Map<String, Object> params = new HashMap<>();
        params.put("id", 101);
        params.put("name", "Laptop Pro");
        params.put("qty", 50);

        String sql = "INSERT INTO inventory (id, item_name, stock) VALUES (:id, :name, :qty)";

        int rows = template.update(sql, params);

        assertEquals(1, rows);
        // Validar en DB real
        assertNotNull(findItem(101));
    }

    @Test
    @Order(2)
    @DisplayName("Prueba de UPDATE masivo")
    void testUpdate() {
        // Insertar segundo item para la prueba
        executeSimple("INSERT INTO inventory VALUES (102, 'Mouse', 10)");

        Map<String, Object> params = new HashMap<>();
        params.put("newStock", 100);

        // Update que afecta a todos
        String sql = "UPDATE inventory SET stock = :newStock";
        int affected = template.update(sql, params);

        assertEquals(10002, affected);
    }

    @Test
    @Order(3)
    @DisplayName("Verificación de asincronía en métricas")
    void verifyMetrics() throws InterruptedException {
        // Le damos un momento al hilo Worker para procesar la cola
        Thread.sleep(10000);

        assertFalse(capturedMetrics.isEmpty());
        assertTrue(capturedMetrics.get(0).contains("INSERT INTO inventory"));
        System.out.println("Métricas capturadas en el worker: " + capturedMetrics);
    }

    @Test
    @DisplayName("Comparativa de Rendimiento: Unitario vs Batch Update")
    void compareBatchPerformance() {
        int TOTAL_RECORDS = 5000;
        String sql = "INSERT INTO inventory (id, item_name, stock) VALUES (:id, :name, :qty)";

        // --- Escenario A: Inserciones Individuales ---
        long startSingle = System.currentTimeMillis();
        for (int i = 0; i < TOTAL_RECORDS; i++) {
            Map<String, Object> p = new HashMap<>();
            p.put("id", i + 2000);
            p.put("name", "Item " + i);
            p.put("qty", 10);
            template.update(sql, p);
        }
        long timeSingle = System.currentTimeMillis() - startSingle;

        // --- Escenario B: Inserción Batch ---
        List<Map<String, Object>> batchList = new ArrayList<>();
        for (int i = 0; i < TOTAL_RECORDS; i++) {
            Map<String, Object> p = new HashMap<>();
            p.put("id", i + 8000);
            p.put("name", "Batch Item " + i);
            p.put("qty", 10);
            batchList.add(p);
        }

        long startBatch = System.currentTimeMillis();
        template.batchUpdate(sql, batchList);
        long timeBatch = System.currentTimeMillis() - startBatch;

        // --- Resultados ---
        System.out.println(">>> Rendimiento DML (1000 registros) <<<");
        System.out.println("Unitario: " + timeSingle + " ms");
        System.out.println("Batch:    " + timeBatch + " ms");

        assertTrue(timeBatch < timeSingle, "Batch debe ser significativamente más rápido");
    }

    // --- Helpers ---
    private void executeSimple(String sql) {
        try (Statement s = connection.createStatement()) { s.execute(sql); } catch (Exception e) {}
    }

    private String findItem(int id) {
        try (PreparedStatement ps = connection.prepareStatement("SELECT item_name FROM inventory WHERE id = ?")) {
            ps.setInt(1, id);
            ResultSet rs = ps.executeQuery();
            return rs.next() ? rs.getString(1) : null;
        } catch (Exception e) { return null; }
    }
}
