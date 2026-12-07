package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Objects;
import java.util.Properties;
import java.util.regex.Pattern;

import org.duckdb.DuckDBDriver;
import org.openstreetmap.josm.spi.preferences.Config;

/**
 * Reusable DuckDB JDBC service for JOSM plugins.
 *
 * <p>Consumer plugins (e.g. {@code pt_assistant}) can declare
 * {@code Plugin-Requires: duckdb-geoparquet} and obtain managed DuckDB
 * connections with extension caching inside JOSM's plugin data directory.
 */
public final class DuckDBService {

    public static final String PREF_AUTO_INSTALL = "duckdb-geoparquet.auto-install-extensions";
    public static final String PREF_EXTENSION_DIR = "duckdb-geoparquet.extension-dir";
    public static final String PREF_MAX_FEATURES = "duckdb-geoparquet.max-features";
    public static final int DEFAULT_MAX_FEATURES = 100_000;

    private static final Pattern SAFE_EXTENSION_NAME = Pattern.compile("^[a-z0-9_]+$");
    private static final DuckDBService INSTANCE = new DuckDBService();

    public enum ConsentDecision {
        INSTALL_ONCE,
        ALWAYS_ALLOW,
        DENY
    }

    @FunctionalInterface
    public interface ExtensionConsentPrompt {
        ConsentDecision ask(String extensionName, Path targetDirectory);
    }

    private final DuckDBDriver driver = new DuckDBDriver();
    private volatile Path defaultExtensionDirectory;
    private volatile Boolean autoInstallOverride;
    private volatile ExtensionConsentPrompt consentPrompt;

    private DuckDBService() {
    }

    /**
     * Package-private constructor for isolated unit tests.
     */
    DuckDBService(Path extensionDirectory, boolean autoInstall) {
        this.defaultExtensionDirectory = extensionDirectory;
        this.autoInstallOverride = autoInstall;
    }

    public static DuckDBService getInstance() {
        return INSTANCE;
    }

    public void setDefaultExtensionDirectory(Path extensionDirectory) {
        this.defaultExtensionDirectory = extensionDirectory;
    }

    public void setConsentPrompt(ExtensionConsentPrompt consentPrompt) {
        this.consentPrompt = consentPrompt;
    }

    public Path resolveExtensionDirectory() {
        if (autoInstallOverride != null) {
            return defaultExtensionDirectory;
        }
        String configured = Config.getPref().get(PREF_EXTENSION_DIR, "").trim();
        if (!configured.isEmpty()) {
            return Path.of(configured);
        }
        return defaultExtensionDirectory;
    }

    public boolean isAutoInstallEnabled() {
        if (autoInstallOverride != null) {
            return autoInstallOverride;
        }
        return Config.getPref().getBoolean(PREF_AUTO_INSTALL, false);
    }

    public int getMaxFeatures() {
        return Math.max(1, Config.getPref().getInt(PREF_MAX_FEATURES, DEFAULT_MAX_FEATURES));
    }

    /**
     * Opens a new in-memory DuckDB JDBC connection configured with JOSM's extension directory.
     */
    public Connection openInMemory() throws SQLException {
        return open("jdbc:duckdb:", new Properties());
    }

    /**
     * Opens a DuckDB database file at {@code databasePath}.
     */
    public Connection openFile(Path databasePath) throws SQLException {
        Objects.requireNonNull(databasePath, "databasePath");
        return open("jdbc:duckdb:" + databasePath.toAbsolutePath(), new Properties());
    }

    /**
     * Opens a DuckDB database file in read-only mode.
     */
    public Connection openReadOnly(Path databasePath) throws SQLException {
        Objects.requireNonNull(databasePath, "databasePath");
        Properties props = new Properties();
        props.setProperty("duckdb.read_only", "true");
        return open("jdbc:duckdb:" + databasePath.toAbsolutePath(), props);
    }

    private Connection open(String jdbcUrl, Properties properties) throws SQLException {
        // Use DuckDBDriver directly to avoid DriverManager classloader issues under JOSM's PluginClassLoader.
        Connection conn = driver.connect(jdbcUrl, properties);
        if (conn == null) {
            throw new SQLException("DuckDBDriver declined JDBC URL: " + jdbcUrl);
        }
        configureExtensionDirectory(conn);
        return conn;
    }

    private void configureExtensionDirectory(Connection conn) throws SQLException {
        Path extDir = resolveExtensionDirectory();
        if (extDir == null) {
            return;
        }
        try {
            Files.createDirectories(extDir);
        } catch (Exception e) {
            throw new SQLException("Could not create DuckDB extension directory: " + extDir, e);
        }
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("SET extension_directory = '" + escapeSqlString(extDir.toAbsolutePath().toString()) + "'");
        }
    }

    /**
     * Loads a DuckDB extension, installing it first if needed and auto-install is enabled.
     */
    public void ensureExtension(Connection conn, String extensionName) throws SQLException {
        validateExtensionName(extensionName);
        try (Statement stmt = conn.createStatement()) {
            try {
                stmt.execute("LOAD " + extensionName);
                return;
            } catch (SQLException loadError) {
                if (!isAutoInstallEnabled()) {
                    ConsentDecision decision = consentPrompt != null
                        ? consentPrompt.ask(extensionName, resolveExtensionDirectory())
                        : ConsentDecision.DENY;
                    if (decision == ConsentDecision.ALWAYS_ALLOW && autoInstallOverride == null) {
                        Config.getPref().putBoolean(PREF_AUTO_INSTALL, true);
                    } else if (decision != ConsentDecision.INSTALL_ONCE) {
                        throw new SQLException(
                            "DuckDB extension '" + extensionName + "' is not installed and auto-install is disabled. "
                                + "Install it in JOSM Preferences -> DuckDB / GeoParquet.",
                            loadError
                        );
                    }
                }
            }
            stmt.execute("INSTALL " + extensionName);
            stmt.execute("LOAD " + extensionName);
        }
    }

    public void ensureSpatial(Connection conn) throws SQLException {
        ensureExtension(conn, "spatial");
    }

    public void ensureHttpfs(Connection conn) throws SQLException {
        ensureExtension(conn, "httpfs");
    }

    /**
     * Explicitly installs (or updates) and loads an extension regardless of the auto-install preference.
     */
    public void installExtension(String extensionName) throws SQLException {
        validateExtensionName(extensionName);
        try (Connection conn = openInMemory(); Statement stmt = conn.createStatement()) {
            stmt.execute("FORCE INSTALL " + extensionName);
            stmt.execute("LOAD " + extensionName);
        }
    }

    /**
     * Checks whether the given extension is currently installed in the configured extension directory.
     */
    public boolean isExtensionInstalled(String extensionName) throws SQLException {
        validateExtensionName(extensionName);
        try (Connection conn = openInMemory();
             PreparedStatement ps = conn.prepareStatement(
                 "SELECT installed FROM duckdb_extensions() WHERE extension_name = ?")) {
            ps.setString(1, extensionName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getBoolean(1);
            }
        }
    }

    public String getDuckDBVersion() throws SQLException {
        try (Connection conn = openInMemory();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT version()")) {
            return rs.next() ? rs.getString(1) : "unknown";
        }
    }

    public static void validateExtensionName(String extensionName) {
        if (extensionName == null || !SAFE_EXTENSION_NAME.matcher(extensionName).matches()) {
            throw new IllegalArgumentException("Invalid DuckDB extension name: " + extensionName);
        }
    }

    public static String escapeSqlString(String value) {
        return value.replace("'", "''");
    }

    public static String quoteIdentifier(String identifier) {
        return "\"" + identifier.replace("\"", "\"\"") + "\"";
    }
}
