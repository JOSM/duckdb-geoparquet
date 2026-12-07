package org.openstreetmap.josm.plugins.duckdbgeoparquet;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.openstreetmap.josm.data.coor.LatLon;
import org.openstreetmap.josm.data.osm.DataSet;
import org.openstreetmap.josm.data.osm.Node;
import org.openstreetmap.josm.data.osm.OsmPrimitive;
import org.openstreetmap.josm.data.osm.Relation;
import org.openstreetmap.josm.data.osm.RelationMember;
import org.openstreetmap.josm.data.osm.Way;

/**
 * Converts OGC Well-Known Text (WKT) geometries (WGS84 lon/lat) into JOSM {@link DataSet} primitives.
 */
public final class WktGeometryConverter {

    private WktGeometryConverter() {
    }

    /**
     * Parses a WKT geometry string and adds corresponding primitives to {@code dataSet} with {@code tags}.
     *
     * @return {@code true} if at least one primitive was added.
     */
    public static boolean addWktGeometry(DataSet dataSet, String wkt, Map<String, String> tags) {
        if (wkt == null || wkt.isBlank()) {
            return false;
        }
        Parser parser = new Parser(wkt);
        List<OsmPrimitive> created = parser.parseGeometry(dataSet, true);
        if (created.isEmpty()) {
            return false;
        }
        applyTags(created, tags);
        return true;
    }

    /**
     * Adds a single WGS84 point node to {@code dataSet} with {@code tags}.
     */
    public static boolean addPoint(DataSet dataSet, double lat, double lon, Map<String, String> tags) {
        if (!isValidLatLon(lat, lon)) {
            return false;
        }
        Node node = new Node(new LatLon(lat, lon));
        dataSet.addPrimitive(node);
        applyTags(List.of(node), tags);
        return true;
    }

    private static void applyTags(List<OsmPrimitive> primitives, Map<String, String> tags) {
        if (tags == null || tags.isEmpty()) {
            return;
        }
        for (OsmPrimitive primitive : primitives) {
            for (Map.Entry<String, String> entry : tags.entrySet()) {
                String k = entry.getKey();
                String v = entry.getValue();
                if (k != null && !k.isBlank() && v != null && !v.isBlank()) {
                    if (!"type".equals(k) || !(primitive instanceof Relation)) {
                        primitive.put(k, v);
                    }
                }
            }
        }
    }

    static boolean isValidLatLon(double lat, double lon) {
        return Double.isFinite(lat) && Double.isFinite(lon)
            && lat >= -90.0 && lat <= 90.0
            && lon >= -180.0 && lon <= 180.0;
    }

    private static final class Parser {
        private final String input;
        private int pos;

        Parser(String input) {
            this.input = input;
        }

        List<OsmPrimitive> parseGeometry(DataSet ds, boolean topLevel) {
            skipWhitespace();
            String type = readWord().toUpperCase(Locale.ROOT);
            skipWhitespace();

            // Consume optional Z / M / ZM dimension qualifiers.
            if (peekWordIs("ZM") || peekWordIs("Z") || peekWordIs("M")) {
                readWord();
                skipWhitespace();
            }
            if (peekWordIs("EMPTY")) {
                readWord();
                return List.of();
            }

            return switch (type) {
                case "POINT" -> parsePoint(ds);
                case "LINESTRING" -> parseLineString(ds);
                case "POLYGON" -> parsePolygon(ds);
                case "MULTIPOINT" -> parseMultiPoint(ds);
                case "MULTILINESTRING" -> parseMultiLineString(ds);
                case "MULTIPOLYGON" -> parseMultiPolygon(ds);
                case "GEOMETRYCOLLECTION" -> parseGeometryCollection(ds);
                default -> List.of();
            };
        }

        private List<OsmPrimitive> parsePoint(DataSet ds) {
            if (!consume('(')) {
                return List.of();
            }
            LatLon ll = readCoord();
            consume(')');
            if (ll == null) {
                return List.of();
            }
            Node node = new Node(ll);
            ds.addPrimitive(node);
            return List.of(node);
        }

        private List<OsmPrimitive> parseLineString(DataSet ds) {
            List<LatLon> coords = readCoordSequence();
            Way way = createWay(ds, coords, false);
            return way == null ? List.of() : List.of(way);
        }

        private List<OsmPrimitive> parsePolygon(DataSet ds) {
            List<List<LatLon>> rings = readPolygonRings();
            if (rings.isEmpty()) {
                return List.of();
            }
            if (rings.size() == 1) {
                Way outer = createWay(ds, rings.get(0), true);
                return outer == null ? List.of() : List.of(outer);
            }
            Relation rel = new Relation();
            rel.put("type", "multipolygon");
            boolean addedAny = false;
            for (int i = 0; i < rings.size(); i++) {
                Way ring = createWay(ds, rings.get(i), true);
                if (ring != null) {
                    rel.addMember(new RelationMember(i == 0 ? "outer" : "inner", ring));
                    addedAny = true;
                }
            }
            if (!addedAny) {
                return List.of();
            }
            ds.addPrimitive(rel);
            return List.of(rel);
        }

        private List<OsmPrimitive> parseMultiPoint(DataSet ds) {
            if (!consume('(')) {
                return List.of();
            }
            List<OsmPrimitive> result = new ArrayList<>();
            while (true) {
                skipWhitespace();
                boolean wrapped = consume('(');
                LatLon ll = readCoord();
                if (wrapped) {
                    consume(')');
                }
                if (ll != null) {
                    Node node = new Node(ll);
                    ds.addPrimitive(node);
                    result.add(node);
                }
                skipWhitespace();
                if (!consume(',')) {
                    break;
                }
            }
            consume(')');
            return result;
        }

        private List<OsmPrimitive> parseMultiLineString(DataSet ds) {
            if (!consume('(')) {
                return List.of();
            }
            List<OsmPrimitive> result = new ArrayList<>();
            while (true) {
                List<LatLon> coords = readCoordSequence();
                Way way = createWay(ds, coords, false);
                if (way != null) {
                    result.add(way);
                }
                skipWhitespace();
                if (!consume(',')) {
                    break;
                }
            }
            consume(')');
            return result;
        }

        private List<OsmPrimitive> parseMultiPolygon(DataSet ds) {
            if (!consume('(')) {
                return List.of();
            }
            Relation rel = new Relation();
            rel.put("type", "multipolygon");
            List<Way> singleOuterWays = new ArrayList<>();
            boolean hasInner = false;

            while (true) {
                List<List<LatLon>> rings = readPolygonRings();
                for (int i = 0; i < rings.size(); i++) {
                    Way ring = createWay(ds, rings.get(i), true);
                    if (ring != null) {
                        if (i == 0) {
                            singleOuterWays.add(ring);
                            rel.addMember(new RelationMember("outer", ring));
                        } else {
                            hasInner = true;
                            rel.addMember(new RelationMember("inner", ring));
                        }
                    }
                }
                skipWhitespace();
                if (!consume(',')) {
                    break;
                }
            }
            consume(')');

            if (rel.getMembersCount() == 0) {
                return List.of();
            }
            if (!hasInner && singleOuterWays.size() == 1) {
                return List.of(singleOuterWays.get(0));
            }
            ds.addPrimitive(rel);
            return List.of(rel);
        }

        private List<OsmPrimitive> parseGeometryCollection(DataSet ds) {
            if (!consume('(')) {
                return List.of();
            }
            List<OsmPrimitive> result = new ArrayList<>();
            while (true) {
                result.addAll(parseGeometry(ds, false));
                skipWhitespace();
                if (!consume(',')) {
                    break;
                }
            }
            consume(')');
            return result;
        }

        private List<List<LatLon>> readPolygonRings() {
            if (!consume('(')) {
                return List.of();
            }
            List<List<LatLon>> rings = new ArrayList<>();
            while (true) {
                List<LatLon> ring = readCoordSequence();
                if (!ring.isEmpty()) {
                    rings.add(ring);
                }
                skipWhitespace();
                if (!consume(',')) {
                    break;
                }
            }
            consume(')');
            return rings;
        }

        private List<LatLon> readCoordSequence() {
            skipWhitespace();
            if (!consume('(')) {
                return List.of();
            }
            List<LatLon> coords = new ArrayList<>();
            while (true) {
                LatLon ll = readCoord();
                if (ll != null) {
                    coords.add(ll);
                }
                skipWhitespace();
                if (!consume(',')) {
                    break;
                }
            }
            consume(')');
            return coords;
        }

        private LatLon readCoord() {
            skipWhitespace();
            Double lon = readNumber();
            skipWhitespace();
            Double lat = readNumber();
            // Skip any extra Z/M dimensions.
            while (true) {
                skipWhitespace();
                int saved = pos;
                if (readNumber() == null) {
                    pos = saved;
                    break;
                }
            }
            if (lon == null || lat == null || !isValidLatLon(lat, lon)) {
                return null;
            }
            return new LatLon(lat, lon);
        }

        private Way createWay(DataSet ds, List<LatLon> coords, boolean closeRing) {
            if (coords.size() < 2) {
                return null;
            }
            Way way = new Way();
            List<Node> nodes = new ArrayList<>(coords.size());
            int limit = coords.size();
            if (closeRing && coords.size() >= 3 && coords.get(0).equalsEpsilon(coords.get(coords.size() - 1))) {
                limit = coords.size() - 1;
            }
            for (int i = 0; i < limit; i++) {
                Node n = new Node(coords.get(i));
                ds.addPrimitive(n);
                nodes.add(n);
            }
            if (closeRing && !nodes.isEmpty()) {
                nodes.add(nodes.get(0));
            }
            if (nodes.size() < 2) {
                return null;
            }
            way.setNodes(nodes);
            ds.addPrimitive(way);
            return way;
        }

        private void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
        }

        private boolean consume(char expected) {
            skipWhitespace();
            if (pos < input.length() && input.charAt(pos) == expected) {
                pos++;
                return true;
            }
            return false;
        }

        private String readWord() {
            skipWhitespace();
            int start = pos;
            while (pos < input.length() && Character.isLetter(input.charAt(pos))) {
                pos++;
            }
            return input.substring(start, pos);
        }

        private boolean peekWordIs(String target) {
            int saved = pos;
            String word = readWord();
            pos = saved;
            return word.equalsIgnoreCase(target);
        }

        private Double readNumber() {
            skipWhitespace();
            int start = pos;
            if (pos < input.length() && (input.charAt(pos) == '-' || input.charAt(pos) == '+')) {
                pos++;
            }
            boolean hasDigits = false;
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
                hasDigits = true;
            }
            if (pos < input.length() && input.charAt(pos) == '.') {
                pos++;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                    hasDigits = true;
                }
            }
            if (!hasDigits) {
                pos = start;
                return null;
            }
            if (pos < input.length() && (input.charAt(pos) == 'e' || input.charAt(pos) == 'E')) {
                int expStart = pos;
                pos++;
                if (pos < input.length() && (input.charAt(pos) == '-' || input.charAt(pos) == '+')) {
                    pos++;
                }
                boolean hasExpDigits = false;
                while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                    pos++;
                    hasExpDigits = true;
                }
                if (!hasExpDigits) {
                    pos = expStart;
                }
            }
            try {
                return Double.parseDouble(input.substring(start, pos));
            } catch (NumberFormatException e) {
                pos = start;
                return null;
            }
        }
    }
}
