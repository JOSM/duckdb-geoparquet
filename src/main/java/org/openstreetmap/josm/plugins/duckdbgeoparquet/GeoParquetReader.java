package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.UploadPolicy;

/**
 * Reads GeoParquet (geometry column) or coordinate-bearing Parquet files (lat/lon columns)
 * into a JOSM {@link DataSet} using {@link DuckDBService}.
 */
public final class GeoParquetReader {

    private static final Set<String> GEOMETRY_COLUMN_NAMES = Set.of("geometry", "geom", "wkb_geometry", "shape");
    private static final List<String[]> LAT_LON_PAIRS = List.of(
        new String[] {"lat", "lon"},
        new String[] {"latitude", "longitude"},
        new String[] {"stop_lat", "stop_lon"},
        new String[] {"shape_pt_lat", "shape_pt_lon"},
        new String[] {"y", "x"}
    );

    private GeoParquetReader() {
    }

    public static final class ReadResult {
        private final DataSet dataSet;
        private final int featureCount;
        private final boolean truncated;
        private final String geometrySource;

        public ReadResult(DataSet dataSet, int featureCount, boolean truncated, String geometrySource) {
            this.dataSet = dataSet;
            this.featureCount = featureCount;
            this.truncated = truncated;
            this.geometrySource = geometrySource;
        }

        public DataSet getDataSet() {
            return dataSet;
        }

        public int getFeatureCount() {
            return featureCount;
        }

        public boolean isTruncated() {
            return truncated;
        }

        public String getGeometrySource() {
            return geometrySource;
        }
    }

    private static final class ColumnInfo {
        final String name;
        final String type;

        ColumnInfo(String name, String type) {
            this.name = name;
            this.type = type == null ? "" : type.toUpperCase(Locale.ROOT);
        }
    }

    public static ReadResult read(DuckDBService service, Path parquetFile, int maxFeatures) throws SQLException {
        String escapedPath = DuckDBService.escapeSqlString(parquetFile.toAbsolutePath().toString());
        DataSet dataSet = new DataSet();
        dataSet.setUploadPolicy(UploadPolicy.DISCOURAGED);

        try (Connection conn = service.openInMemory()) {
            List<ColumnInfo> columns = describeParquet(conn, escapedPath);
            ColumnInfo geomCol = findGeometryColumn(columns);

            if (geomCol != null) {
                if (geomCol.type.contains("GEOMETRY") || geomCol.type.contains("BLOB")) {
                    service.ensureSpatial(conn);
                }
                return readWithGeometryColumn(conn, escapedPath, columns, geomCol, dataSet, maxFeatures);
            }

            String[] latLon = findLatLonColumns(columns);
            if (latLon != null) {
                return readWithLatLonColumns(conn, escapedPath, columns, latLon[0], latLon[1], dataSet, maxFeatures);
            }

            throw new SQLException(
                "No geometry column (GEOMETRY/WKB) or lat/lon columns found in " + parquetFile.getFileName());
        }
    }

    private static List<ColumnInfo> describeParquet(Connection conn, String escapedPath) throws SQLException {
        List<ColumnInfo> cols = new ArrayList<>();
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("DESCRIBE SELECT * FROM read_parquet('" + escapedPath + "')")) {
            while (rs.next()) {
                cols.add(new ColumnInfo(rs.getString("column_name"), rs.getString("column_type")));
            }
        }
        return cols;
    }

    private static ColumnInfo findGeometryColumn(List<ColumnInfo> columns) {
        for (ColumnInfo col : columns) {
            if (col.type.contains("GEOMETRY") || col.type.contains("WKB_BLOB")) {
                return col;
            }
        }
        for (ColumnInfo col : columns) {
            if (GEOMETRY_COLUMN_NAMES.contains(col.name.toLowerCase(Locale.ROOT))
                && (col.type.contains("BLOB") || col.type.contains("VARCHAR") || col.type.contains("GEOMETRY"))) {
                return col;
            }
        }
        return null;
    }

    private static String[] findLatLonColumns(List<ColumnInfo> columns) {
        Map<String, String> byLower = new LinkedHashMap<>();
        for (ColumnInfo col : columns) {
            byLower.put(col.name.toLowerCase(Locale.ROOT), col.name);
        }
        for (String[] pair : LAT_LON_PAIRS) {
            String latCol = byLower.get(pair[0]);
            String lonCol = byLower.get(pair[1]);
            if (latCol != null && lonCol != null) {
                return new String[] {latCol, lonCol};
            }
        }
        return null;
    }

    private static ReadResult readWithGeometryColumn(
        Connection conn,
        String escapedPath,
        List<ColumnInfo> columns,
        ColumnInfo geomCol,
        DataSet dataSet,
        int maxFeatures
    ) throws SQLException {
        String quotedGeom = DuckDBService.quoteIdentifier(geomCol.name);
        String wktExpr;
        if (geomCol.type.contains("GEOMETRY")) {
            wktExpr = "ST_AsText(" + quotedGeom + ")";
        } else if (geomCol.type.contains("BLOB")) {
            wktExpr = "ST_AsText(ST_GeomFromWKB(" + quotedGeom + "))";
        } else {
            wktExpr = "CAST(" + quotedGeom + " AS VARCHAR)";
        }

        List<String> tagCols = new ArrayList<>();
        StringBuilder select = new StringBuilder();
        select.append("SELECT ").append(wktExpr).append(" AS __wkt");
        for (ColumnInfo col : columns) {
            if (!col.name.equals(geomCol.name)) {
                tagCols.add(col.name);
                select.append(", CAST(").append(DuckDBService.quoteIdentifier(col.name)).append(" AS VARCHAR)");
            }
        }
        select.append(" FROM read_parquet('").append(escapedPath).append("') LIMIT ").append((long) maxFeatures + 1);

        int count = 0;
        boolean truncated = false;
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(select.toString())) {
            while (rs.next()) {
                if (count >= maxFeatures) {
                    truncated = true;
                    break;
                }
                String wkt = rs.getString(1);
                Map<String, String> tags = readTags(rs, tagCols, 2);
                if (WktGeometryConverter.addWktGeometry(dataSet, wkt, tags)) {
                    count++;
                }
            }
        }
        return new ReadResult(dataSet, count, truncated, geomCol.name);
    }

    private static ReadResult readWithLatLonColumns(
        Connection conn,
        String escapedPath,
        List<ColumnInfo> columns,
        String latCol,
        String lonCol,
        DataSet dataSet,
        int maxFeatures
    ) throws SQLException {
        List<String> tagCols = new ArrayList<>();
        StringBuilder select = new StringBuilder();
        select.append("SELECT TRY_CAST(").append(DuckDBService.quoteIdentifier(latCol)).append(" AS DOUBLE), ")
            .append("TRY_CAST(").append(DuckDBService.quoteIdentifier(lonCol)).append(" AS DOUBLE)");
        for (ColumnInfo col : columns) {
            if (!col.name.equals(latCol) && !col.name.equals(lonCol)) {
                tagCols.add(col.name);
                select.append(", CAST(").append(DuckDBService.quoteIdentifier(col.name)).append(" AS VARCHAR)");
            }
        }
        select.append(" FROM read_parquet('").append(escapedPath).append("') LIMIT ").append((long) maxFeatures + 1);

        int count = 0;
        boolean truncated = false;
        try (Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(select.toString())) {
            while (rs.next()) {
                if (count >= maxFeatures) {
                    truncated = true;
                    break;
                }
                double lat = rs.getDouble(1);
                boolean latNull = rs.wasNull();
                double lon = rs.getDouble(2);
                boolean lonNull = rs.wasNull();
                if (latNull || lonNull) {
                    continue;
                }
                Map<String, String> tags = readTags(rs, tagCols, 3);
                if (WktGeometryConverter.addPoint(dataSet, lat, lon, tags)) {
                    count++;
                }
            }
        }
        return new ReadResult(dataSet, count, truncated, latCol + "/" + lonCol);
    }

    private static Map<String, String> readTags(ResultSet rs, List<String> tagCols, int startIndex)
        throws SQLException {
        Map<String, String> tags = new LinkedHashMap<>();
        for (int i = 0; i < tagCols.size(); i++) {
            String value = rs.getString(startIndex + i);
            if (value != null && !value.isBlank()) {
                tags.put(tagCols.get(i), value);
            }
        }
        return tags;
    }
}
