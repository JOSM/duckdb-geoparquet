package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DuckDBServiceTest {

    @TempDir
    Path tempDir;

    @Test
    void opensInMemoryAndRunsQuery() throws SQLException {
        DuckDBService service = new DuckDBService(tempDir.resolve("ext"), false);
        try (Connection conn = service.openInMemory();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT 40 + 2 AS answer")) {
            assertTrue(rs.next());
            assertEquals(42, rs.getInt("answer"));
        }
        String version = service.getDuckDBVersion();
        assertNotNull(version);
        assertFalse(version.isBlank());
    }

    @Test
    void rejectsInvalidExtensionNames() {
        assertThrows(IllegalArgumentException.class, () -> DuckDBService.validateExtensionName(null));
        assertThrows(IllegalArgumentException.class, () -> DuckDBService.validateExtensionName(""));
        assertThrows(IllegalArgumentException.class, () -> DuckDBService.validateExtensionName("spatial; DROP TABLE x"));
        assertThrows(IllegalArgumentException.class, () -> DuckDBService.validateExtensionName("../evil"));
    }

    @Test
    void escapesStringsAndQuotesIdentifiers() {
        assertEquals("O''Hare", DuckDBService.escapeSqlString("O'Hare"));
        assertEquals("\"ref:De_Lijn\"", DuckDBService.quoteIdentifier("ref:De_Lijn"));
        assertEquals("\"a\"\"b\"", DuckDBService.quoteIdentifier("a\"b"));
    }

    @Test
    void failsCleanlyWhenAutoInstallDisabledAndExtensionMissing() throws SQLException {
        DuckDBService service = new DuckDBService(tempDir.resolve("empty-ext"), false);
        try (Connection conn = service.openInMemory()) {
            SQLException ex = assertThrows(SQLException.class,
                () -> service.ensureExtension(conn, "nonexistent_ext_xyz"));
            assertTrue(ex.getMessage().contains("auto-install is disabled"));
        }
    }
}
