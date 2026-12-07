package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.nio.file.Path;

import javax.swing.JOptionPane;

import org.openstreetmap.josm.actions.ExtensionFileFilter;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.preferences.PreferenceSetting;
import org.openstreetmap.josm.gui.util.GuiHelper;
import org.openstreetmap.josm.plugins.Plugin;
import org.openstreetmap.josm.plugins.PluginInformation;
import org.openstreetmap.josm.plugins.duckdbgeoparquet.DuckDBService.ConsentDecision;

/**
 * Main entry point for the JOSM DuckDB GeoParquet plugin.
 */
public class DuckDBGeoParquetPlugin extends Plugin {

    public DuckDBGeoParquetPlugin(PluginInformation info) {
        super(info);
        Path extDir = getPluginDirs().getUserDataDirectory(true).toPath().resolve("extensions");
        DuckDBService service = DuckDBService.getInstance();
        service.setDefaultExtensionDirectory(extDir);
        service.setConsentPrompt(DuckDBGeoParquetPlugin::promptExtensionInstall);
        ExtensionFileFilter.addImporter(new GeoParquetImporter());
    }

    private static ConsentDecision promptExtensionInstall(String extensionName, Path targetDir) {
        return GuiHelper.runInEDTAndWaitAndReturn(() -> {
            Object[] options = {tr("Install Once"), tr("Always Allow"), tr("Cancel")};
            String dirText = targetDir != null ? targetDir.toAbsolutePath().toString() : "DuckDB default";
            int choice = JOptionPane.showOptionDialog(
                MainApplication.getMainFrame(),
                tr("The DuckDB ''{0}'' extension is required but not installed yet.\n"
                    + "Download and install it from DuckDB''s official extension repository into:\n{1}",
                    extensionName, dirText),
                tr("Install DuckDB Extension"),
                JOptionPane.YES_NO_CANCEL_OPTION,
                JOptionPane.QUESTION_MESSAGE,
                null,
                options,
                options[0]
            );
            if (choice == 0) {
                return ConsentDecision.INSTALL_ONCE;
            }
            if (choice == 1) {
                return ConsentDecision.ALWAYS_ALLOW;
            }
            return ConsentDecision.DENY;
        });
    }

    @Override
    public PreferenceSetting getPreferenceSetting() {
        return new DuckDBPreferences();
    }
}
