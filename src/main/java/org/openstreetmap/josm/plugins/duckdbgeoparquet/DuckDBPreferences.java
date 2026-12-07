package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.awt.GridBagLayout;
import java.nio.file.Path;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;

import org.openstreetmap.josm.gui.preferences.DefaultTabPreferenceSetting;
import org.openstreetmap.josm.gui.preferences.PreferenceTabbedPane;
import org.openstreetmap.josm.spi.preferences.Config;
import org.openstreetmap.josm.tools.GBC;
import org.openstreetmap.josm.tools.Logging;

/**
 * Preferences tab for DuckDB JDBC extension management and GeoParquet import settings.
 */
public class DuckDBPreferences extends DefaultTabPreferenceSetting {

    private JCheckBox autoInstallCheckbox;
    private JTextField extensionDirField;
    private JSpinner maxFeaturesSpinner;
    private JLabel versionLabel;
    private JLabel spatialStatusLabel;
    private JLabel httpfsStatusLabel;

    public DuckDBPreferences() {
        super(
            "duckdb-geoparquet",
            tr("DuckDB / GeoParquet"),
            tr("Configure DuckDB JDBC, spatial/httpfs extensions, and GeoParquet import limits.")
        );
    }

    @Override
    public void addGui(PreferenceTabbedPane gui) {
        JPanel panel = new JPanel(new GridBagLayout());
        DuckDBService service = DuckDBService.getInstance();

        versionLabel = new JLabel(tr("DuckDB version: checking..."));
        panel.add(versionLabel, GBC.eol().insets(5, 5, 5, 10));

        autoInstallCheckbox = new JCheckBox(
            tr("Automatically download and install DuckDB extensions (spatial, httpfs) on demand"),
            service.isAutoInstallEnabled()
        );
        panel.add(autoInstallCheckbox, GBC.eol().insets(5, 0, 5, 5));

        panel.add(new JLabel(tr("Extension cache directory (leave blank for JOSM plugin data dir):")),
            GBC.std().insets(5, 5, 5, 5));
        extensionDirField = new JTextField(Config.getPref().get(DuckDBService.PREF_EXTENSION_DIR, ""), 30);
        Path resolved = service.resolveExtensionDirectory();
        if (resolved != null) {
            extensionDirField.setToolTipText(tr("Current default: {0}", resolved.toAbsolutePath()));
        }
        panel.add(extensionDirField, GBC.eol().fill(GBC.HORIZONTAL).insets(5, 5, 5, 5));

        panel.add(new JLabel(tr("Maximum features per GeoParquet import:")), GBC.std().insets(5, 5, 5, 10));
        maxFeaturesSpinner = new JSpinner(new SpinnerNumberModel(
            service.getMaxFeatures(), 100, 10_000_000, 10_000));
        panel.add(maxFeaturesSpinner, GBC.eol().insets(5, 5, 5, 10));

        spatialStatusLabel = new JLabel(tr("spatial extension: checking..."));
        JButton installSpatialBtn = new JButton(tr("Install / Update spatial"));
        installSpatialBtn.addActionListener(e -> runExtensionInstall("spatial", spatialStatusLabel, installSpatialBtn));
        panel.add(spatialStatusLabel, GBC.std().insets(5, 5, 10, 5));
        panel.add(installSpatialBtn, GBC.eol().insets(5, 5, 5, 5));

        httpfsStatusLabel = new JLabel(tr("httpfs extension: checking..."));
        JButton installHttpfsBtn = new JButton(tr("Install / Update httpfs"));
        installHttpfsBtn.addActionListener(e -> runExtensionInstall("httpfs", httpfsStatusLabel, installHttpfsBtn));
        panel.add(httpfsStatusLabel, GBC.std().insets(5, 5, 10, 5));
        panel.add(installHttpfsBtn, GBC.eol().insets(5, 5, 5, 5));

        panel.add(new JPanel(), GBC.eol().fill(GBC.BOTH));
        createPreferenceTabWithScrollPane(gui, panel);

        refreshStatusAsync();
    }

    private void refreshStatusAsync() {
        new SwingWorker<String[], Void>() {
            @Override
            protected String[] doInBackground() {
                DuckDBService service = DuckDBService.getInstance();
                String version;
                try {
                    version = service.getDuckDBVersion();
                } catch (Exception e) {
                    Logging.warn(e);
                    version = tr("error: {0}", e.getMessage());
                }
                String spatial = checkExtension(service, "spatial");
                String httpfs = checkExtension(service, "httpfs");
                return new String[] {version, spatial, httpfs};
            }

            @Override
            protected void done() {
                try {
                    String[] res = get();
                    versionLabel.setText(tr("DuckDB version: {0}", res[0]));
                    spatialStatusLabel.setText(tr("spatial extension: {0}", res[1]));
                    httpfsStatusLabel.setText(tr("httpfs extension: {0}", res[2]));
                } catch (Exception e) {
                    Logging.warn(e);
                }
            }
        }.execute();
    }

    private static String checkExtension(DuckDBService service, String name) {
        try {
            return service.isExtensionInstalled(name) ? tr("installed") : tr("not installed");
        } catch (Exception e) {
            Logging.warn(e);
            return tr("error: {0}", e.getMessage());
        }
    }

    private void runExtensionInstall(String extensionName, JLabel statusLabel, JButton button) {
        button.setEnabled(false);
        statusLabel.setText(tr("{0} extension: installing...", extensionName));
        new SwingWorker<String, Void>() {
            @Override
            protected String doInBackground() {
                try {
                    DuckDBService.getInstance().installExtension(extensionName);
                    return tr("installed");
                } catch (Exception e) {
                    Logging.warn(e);
                    return tr("failed ({0})", e.getMessage());
                }
            }

            @Override
            protected void done() {
                try {
                    statusLabel.setText(tr("{0} extension: {1}", extensionName, get()));
                } catch (Exception e) {
                    Logging.warn(e);
                } finally {
                    button.setEnabled(true);
                }
            }
        }.execute();
    }

    @Override
    public boolean ok() {
        Config.getPref().putBoolean(DuckDBService.PREF_AUTO_INSTALL, autoInstallCheckbox.isSelected());
        Config.getPref().put(DuckDBService.PREF_EXTENSION_DIR, extensionDirField.getText().trim());
        Config.getPref().putInt(DuckDBService.PREF_MAX_FEATURES, ((Number) maxFeaturesSpinner.getValue()).intValue());
        return false;
    }
}
