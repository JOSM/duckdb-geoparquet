# JOSM DuckDB GeoParquet Plugin

A reusable [JOSM](https://josm.openstreetmap.de/) plugin that bundles **DuckDB JDBC** (`org.duckdb:duckdb_jdbc`), manages DuckDB extensions (`spatial`, `httpfs`) inside JOSM's plugin data directory, and adds direct **`File → Open`** support for **GeoParquet / Parquet** files (`.geoparquet`, `.parquet`).

## Features

- **Reusable DuckDB JDBC library for other JOSM plugins:** Consumer plugins (such as `pt_assistant` for GTFS Parquet/CSV import) can declare `Plugin-Requires: duckdb-geoparquet` and use `DuckDBService` directly.
- **Extension Manager (Preferences):** Configure auto-installation, custom extension directory, and manually install or verify `spatial` and `httpfs` extensions from **Edit → Preferences → DuckDB / GeoParquet**.
- **GeoParquet `FileImporter`:** Open `.geoparquet` and `.parquet` files directly in JOSM as an `OsmDataLayer` (with `upload="discouraged"` by default so reference data is not accidentally uploaded raw). Supports both `GEOMETRY` columns (via DuckDB `spatial`) and tabular `lat`/`lon` (or `stop_lat`/`stop_lon`) point tables.

## Using from Another JOSM Plugin

1. Add `duckdb-geoparquet` to your plugin manifest:
   ```xml
   <Plugin-Requires>duckdb-geoparquet</Plugin-Requires>
   ```
2. Add `duckdb-geoparquet` (or `org.duckdb:duckdb_jdbc`) as `<scope>provided</scope>` in your `pom.xml`.
3. Open a managed connection via `DuckDBService`:
   ```java
   import org.openstreetmap.josm.plugins.duckdbgeoparquet.DuckDBService;
   import java.sql.Connection;

   try (Connection conn = DuckDBService.getInstance().openInMemory()) {
       DuckDBService.getInstance().ensureSpatial(conn);
       // Query Parquet, GeoParquet, CSV, or OSM PBF files with SQL
   }
   ```

## Building

This plugin follows the standard JOSM plugin Ant + Maven layout (`build.xml` importing `../build-common.xml` and `pom.xml` inheriting `org.openstreetmap.josm.plugins:plugin-root`):

```bash
# Inside a standard josm/plugins/duckdb-geoparquet checkout:
nice ant clean dist
# Or with Maven (from the josm plugins parent):
nice mvn clean verify
```

The built plugin JAR is `duckdb-geoparquet.jar`. Copy it into `~/.local/share/JOSM/plugins/` and restart JOSM to test locally.

## License

MIT — see [LICENSE](LICENSE).
