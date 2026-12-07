package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import java.nio.file.Path;

import org.openstreetmap.josm.actions.ExtensionFileFilter;
import org.openstreetmap.josm.gui.preferences.PreferenceSetting;
import org.openstreetmap.josm.plugins.Plugin;
import org.openstreetmap.josm.plugins.PluginInformation;

/**
 * Main entry point for the JOSM DuckDB GeoParquet plugin.
 */
public class DuckDBGeoParquetPlugin extends Plugin {

    public DuckDBGeoParquetPlugin(PluginInformation info) {
        super(info);
        Path extDir = getPluginDirs().getUserDataDirectory(true).toPath().resolve("extensions");
        DuckDBService.getInstance().setDefaultExtensionDirectory(extDir);
        ExtensionFileFilter.addImporter(new GeoParquetImporter());
    }

    @Override
    public PreferenceSetting getPreferenceSetting() {
        return new DuckDBPreferences();
    }
}
