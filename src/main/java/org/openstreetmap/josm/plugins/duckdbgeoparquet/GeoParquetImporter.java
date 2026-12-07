package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import static org.openstreetmap.josm.tools.I18n.tr;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;

import javax.swing.UIManager;

import org.openstreetmap.josm.actions.ExtensionFileFilter;
import org.openstreetmap.josm.gui.MainApplication;
import org.openstreetmap.josm.gui.Notification;
import org.openstreetmap.josm.gui.io.importexport.FileImporter;
import org.openstreetmap.josm.gui.layer.OsmDataLayer;
import org.openstreetmap.josm.gui.progress.ProgressMonitor;
import org.openstreetmap.josm.gui.util.GuiHelper;
import org.openstreetmap.josm.io.IllegalDataException;

/**
 * JOSM {@link FileImporter} for {@code .geoparquet} and {@code .parquet} files.
 */
public class GeoParquetImporter extends FileImporter {

    public static final ExtensionFileFilter FILE_FILTER = new ExtensionFileFilter(
        "geoparquet,parquet",
        "geoparquet",
        tr("GeoParquet / Parquet files") + " (*.geoparquet, *.parquet)"
    );

    public GeoParquetImporter() {
        super(FILE_FILTER);
    }

    @Override
    public void importData(File file, ProgressMonitor progressMonitor) throws IOException, IllegalDataException {
        progressMonitor.beginTask(tr("Reading GeoParquet file ''{0}''...", file.getName()));
        try {
            DuckDBService service = DuckDBService.getInstance();
            int maxFeatures = service.getMaxFeatures();
            GeoParquetReader.ReadResult result = GeoParquetReader.read(service, file.toPath(), maxFeatures);

            OsmDataLayer layer = new OsmDataLayer(result.getDataSet(), file.getName(), file);
            MainApplication.getLayerManager().addLayer(layer);

            if (result.isTruncated()) {
                GuiHelper.runInEDT(() -> new Notification(
                    tr("Imported first {0} features from ''{1}''. Increase the limit in Preferences -> DuckDB / GeoParquet to load more.",
                        maxFeatures, file.getName()))
                    .setIcon(UIManager.getIcon("OptionPane.warningIcon"))
                    .show());
            } else if (result.getFeatureCount() == 0) {
                GuiHelper.runInEDT(() -> new Notification(
                    tr("No valid WGS84 features were found in ''{0}'' (column: {1}).",
                        file.getName(), result.getGeometrySource()))
                    .setIcon(UIManager.getIcon("OptionPane.informationIcon"))
                    .show());
            }
        } catch (SQLException e) {
            throw new IllegalDataException(
                tr("Failed to read GeoParquet file ''{0}'': {1}", file.getName(), e.getMessage()), e);
        } finally {
            progressMonitor.finishTask();
        }
    }
}
