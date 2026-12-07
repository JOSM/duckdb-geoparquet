package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import org.openstreetmap.josm.data.Preferences;
import org.openstreetmap.josm.data.projection.ProjectionRegistry;
import org.openstreetmap.josm.data.projection.Projections;
import org.openstreetmap.josm.spi.preferences.Config;

final class TestJosmInit {

    private static boolean initialized;

    private TestJosmInit() {
    }

    static synchronized void init() {
        if (initialized) {
            return;
        }
        Preferences prefs = new Preferences();
        Config.setPreferencesInstance(prefs);
        ProjectionRegistry.setProjection(Projections.getProjectionByCode("EPSG:3857"));
        initialized = true;
    }
}
