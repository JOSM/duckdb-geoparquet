package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.openstreetmap.josm.data.osm.UploadPolicy;

class GeoParquetReaderTest {

    @BeforeAll
    static void setUpJosm() {
        TestJosmInit.init();
    }

    @TempDir
    Path tempDir;

    @Test
    void readsTabularStopsParquetAndRespectsMaxFeatures() throws SQLException {
        DuckDBService service = new DuckDBService(tempDir.resolve("ext"), false);
        Path parquet = tempDir.resolve("stops.parquet");

        try (Connection conn = service.openInMemory(); Statement stmt = conn.createStatement()) {
            stmt.execute(
                "COPY ("
                    + "SELECT '101' AS stop_id, 'Centraal' AS stop_name, 51.2172 AS stop_lat, 4.4211 AS stop_lon "
                    + "UNION ALL "
                    + "SELECT '102', 'Meir', 51.2185, 4.4080 "
                    + "UNION ALL "
                    + "SELECT '103', 'Groenplaats', 51.2190, 4.4015"
                    + ") TO '" + DuckDBService.escapeSqlString(parquet.toString()) + "' (FORMAT PARQUET)"
            );
        }

        GeoParquetReader.ReadResult full = GeoParquetReader.read(service, parquet, 100);
        assertEquals(3, full.getFeatureCount());
        assertFalse(full.isTruncated());
        assertEquals("stop_lat/stop_lon", full.getGeometrySource());
        assertEquals(UploadPolicy.DISCOURAGED, full.getDataSet().getUploadPolicy());
        assertEquals(3, full.getDataSet().getNodes().size());

        GeoParquetReader.ReadResult limited = GeoParquetReader.read(service, parquet, 2);
        assertEquals(2, limited.getFeatureCount());
        assertTrue(limited.isTruncated());
        assertEquals(2, limited.getDataSet().getNodes().size());
    }

    @Test
    void readsWktGeometryColumnParquet() throws SQLException {
        DuckDBService service = new DuckDBService(tempDir.resolve("ext"), false);
        Path parquet = tempDir.resolve("wkt.parquet");

        try (Connection conn = service.openInMemory(); Statement stmt = conn.createStatement()) {
            stmt.execute(
                "COPY ("
                    + "SELECT 'POINT (4.4211 51.2172)' AS geometry, 'Stop A' AS name "
                    + "UNION ALL "
                    + "SELECT 'LINESTRING (4.42 51.21, 4.43 51.22)', 'Line 1'"
                    + ") TO '" + DuckDBService.escapeSqlString(parquet.toString()) + "' (FORMAT PARQUET)"
            );
        }

        GeoParquetReader.ReadResult result = GeoParquetReader.read(service, parquet, 100);
        assertEquals(2, result.getFeatureCount());
        assertFalse(result.isTruncated());
        assertEquals("geometry", result.getGeometrySource());
        assertEquals(1, result.getDataSet().getWays().size());
        assertEquals(3, result.getDataSet().getNodes().size());
    }
}
