package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.Relation;
import org.openstreetmap.josm.data.osm.Way;

class WktGeometryConverterTest {

    @BeforeAll
    static void setUpJosm() {
        TestJosmInit.init();
    }

    @Test
    void convertsPointAndPointZ() {
        DataSet ds = new DataSet();
        assertTrue(WktGeometryConverter.addWktGeometry(ds, "POINT (4.4025 51.2194)", Map.of("name", "Antwerpen")));
        assertTrue(WktGeometryConverter.addWktGeometry(ds, "POINT Z (4.3517 50.8503 15.0)", Map.of("name", "Bruxelles")));

        assertEquals(2, ds.getNodes().size());
        Node antwerp = ds.getNodes().stream().filter(n -> "Antwerpen".equals(n.get("name"))).findFirst().orElseThrow();
        assertEquals(51.2194, antwerp.lat(), 1e-6);
        assertEquals(4.4025, antwerp.lon(), 1e-6);
    }

    @Test
    void convertsLineString() {
        DataSet ds = new DataSet();
        assertTrue(WktGeometryConverter.addWktGeometry(
            ds, "LINESTRING (4.40 51.21, 4.41 51.22, 4.42 51.23)", Map.of("route", "bus")));

        assertEquals(1, ds.getWays().size());
        Way way = ds.getWays().iterator().next();
        assertEquals(3, way.getNodesCount());
        assertEquals("bus", way.get("route"));
    }

    @Test
    void convertsSimplePolygonToClosedWay() {
        DataSet ds = new DataSet();
        assertTrue(WktGeometryConverter.addWktGeometry(
            ds, "POLYGON ((4.40 51.21, 4.41 51.21, 4.41 51.22, 4.40 51.21))", Map.of("building", "yes")));

        assertEquals(1, ds.getWays().size());
        assertEquals(0, ds.getRelations().size());
        Way way = ds.getWays().iterator().next();
        assertTrue(way.isClosed());
        assertEquals("yes", way.get("building"));
    }

    @Test
    void convertsPolygonWithHoleToMultipolygonRelation() {
        DataSet ds = new DataSet();
        String wkt = "POLYGON ((4.0 51.0, 4.5 51.0, 4.5 51.5, 4.0 51.5, 4.0 51.0), "
            + "(4.1 51.1, 4.2 51.1, 4.2 51.2, 4.1 51.1))";
        assertTrue(WktGeometryConverter.addWktGeometry(ds, wkt, Map.of("landuse", "forest")));

        assertEquals(2, ds.getWays().size());
        assertEquals(1, ds.getRelations().size());
        Relation rel = ds.getRelations().iterator().next();
        assertEquals("multipolygon", rel.get("type"));
        assertEquals("forest", rel.get("landuse"));
        assertEquals(2, rel.getMembersCount());
        assertEquals("outer", rel.getMember(0).getRole());
        assertEquals("inner", rel.getMember(1).getRole());
    }

    @Test
    void ignoresEmptyAndInvalidCoordinates() {
        DataSet ds = new DataSet();
        assertFalse(WktGeometryConverter.addWktGeometry(ds, "POINT EMPTY", Map.of()));
        assertFalse(WktGeometryConverter.addWktGeometry(ds, "POINT (500000 6000000)", Map.of()));
        assertEquals(0, ds.allPrimitives().size());
    }
}
