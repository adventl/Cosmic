package server.maps.nav;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WZNavV1CodecTest {
    private static final int MAP_ID = 104040000;

    private final WZNavV1Codec codec = new WZNavV1Codec();

    @Test
    void roundTripsSmallGraphWithAllNodeKindsAndEdgeTypes() throws IOException {
        NavGraph graph = graphWithAllEnums();
        WZNavV1Codec.Metadata metadata = metadata();

        WZNavV1Codec.NavFile decoded = roundTrip(graph, metadata);

        assertEquals(metadata, decoded.metadata());
        assertEquals(
                EnumSet.allOf(NavNodeKind.class),
                EnumSet.copyOf(decoded.graph().nodes().stream().map(NavNode::kind).toList()));
        assertEquals(
                EnumSet.allOf(NavEdgeType.class),
                EnumSet.copyOf(decoded.graph().edges().stream().map(NavEdge::type).toList()));
    }

    @Test
    void roundTripPreservesNodeAndEdgeFields() throws IOException {
        NavGraph graph = graphWithAllEnums();

        NavGraph decoded = roundTrip(graph, metadata()).graph();

        assertEquals(graph.nodes().size(), decoded.nodes().size());
        for (int i = 0; i < graph.nodes().size(); i++) {
            assertNodeEquals(graph.nodes().get(i), decoded.nodes().get(i));
        }

        assertEquals(graph.edges().size(), decoded.edges().size());
        for (int i = 0; i < graph.edges().size(); i++) {
            assertEdgeEquals(graph.edges().get(i), decoded.edges().get(i));
        }
    }

    @Test
    void rejectsBadMagic() throws IOException {
        IOException exception = assertThrows(IOException.class, () -> codec.read(new ByteArrayInputStream(badMagicBytes())));

        assertTrue(exception.getMessage().contains("bad WZNavV1 magic"));
    }

    @Test
    void rejectsUnsupportedVersion() throws IOException {
        IOException exception = assertThrows(IOException.class, () -> codec.read(new ByteArrayInputStream(unsupportedVersionBytes())));

        assertTrue(exception.getMessage().contains("unsupported WZNavV1 version"));
    }

    @Test
    void rejectsTruncatedFiles() throws IOException {
        assertThrows(IOException.class, () -> codec.read(new ByteArrayInputStream(truncatedBytes())));
    }

    @Test
    void rejectsUnknownNodeKind() throws IOException {
        IOException exception = assertThrows(IOException.class, () -> codec.read(new ByteArrayInputStream(unknownNodeKindBytes())));

        assertTrue(exception.getMessage().contains("unknown nav node kind"));
    }

    @Test
    void rejectsUnknownEdgeType() throws IOException {
        IOException exception = assertThrows(IOException.class, () -> codec.read(new ByteArrayInputStream(unknownEdgeTypeBytes())));

        assertTrue(exception.getMessage().contains("unknown nav edge type"));
    }

    private WZNavV1Codec.NavFile roundTrip(NavGraph graph, WZNavV1Codec.Metadata metadata) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        codec.write(output, graph, metadata);
        return codec.read(new ByteArrayInputStream(output.toByteArray()));
    }

    private static NavGraph graphWithAllEnums() {
        List<NavNode> nodes = new ArrayList<>();
        int nodeId = 1;
        for (NavNodeKind kind : NavNodeKind.values()) {
            nodes.add(new NavNode(
                    nodeId,
                    nodeId * 10.0,
                    nodeId * -5.0,
                    footholdId(kind, nodeId),
                    climbableId(kind, nodeId),
                    kind));
            nodeId++;
        }

        List<NavEdge> edges = new ArrayList<>();
        int from = 1;
        for (NavEdgeType type : NavEdgeType.values()) {
            int to = from == nodes.size() ? 1 : from + 1;
            edges.add(new NavEdge(from, to, type, from + 0.25, sourceGeometryId(type, from)));
            from++;
        }
        return new NavGraph(nodes, edges);
    }

    private static Integer footholdId(NavNodeKind kind, int nodeId) {
        return switch (kind) {
            case FOOTHOLD_ENDPOINT, FOOTHOLD_SAMPLE, DROP_LANDING -> nodeId * 100;
            case CLIMB_TOP, CLIMB_BOTTOM, TEMP_START, TEMP_TARGET -> null;
        };
    }

    private static Integer climbableId(NavNodeKind kind, int nodeId) {
        return switch (kind) {
            case CLIMB_TOP, CLIMB_BOTTOM -> nodeId * 200;
            case FOOTHOLD_ENDPOINT, FOOTHOLD_SAMPLE, DROP_LANDING, TEMP_START, TEMP_TARGET -> null;
        };
    }

    private static Integer sourceGeometryId(NavEdgeType type, int edgeIndex) {
        return type == NavEdgeType.JUMP || type == NavEdgeType.TEMP_CONNECTOR ? null : edgeIndex * 300;
    }

    private static WZNavV1Codec.Metadata metadata() {
        return new WZNavV1Codec.Metadata(MAP_ID, MAP_ID, 1, 1, "sourceMapId=" + MAP_ID);
    }

    private static void assertNodeEquals(NavNode expected, NavNode actual) {
        assertEquals(expected.id(), actual.id());
        assertEquals(expected.x(), actual.x(), 0.000001);
        assertEquals(expected.y(), actual.y(), 0.000001);
        assertEquals(expected.kind(), actual.kind());
        assertEquals(expected.footholdId(), actual.footholdId());
        assertEquals(expected.climbableId(), actual.climbableId());
    }

    private static void assertEdgeEquals(NavEdge expected, NavEdge actual) {
        assertEquals(expected.fromNodeId(), actual.fromNodeId());
        assertEquals(expected.toNodeId(), actual.toNodeId());
        assertEquals(expected.type(), actual.type());
        assertEquals(expected.cost(), actual.cost(), 0.000001);
        assertEquals(expected.sourceGeometryId(), actual.sourceGeometryId());
    }

    private static byte[] badMagicBytes() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeUTF("NOPE");
        output.writeInt(WZNavV1Codec.FORMAT_VERSION);
        output.flush();
        return bytes.toByteArray();
    }

    private static byte[] unsupportedVersionBytes() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeUTF("WZNV");
        output.writeInt(WZNavV1Codec.FORMAT_VERSION + 1);
        output.flush();
        return bytes.toByteArray();
    }

    private static byte[] truncatedBytes() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        output.writeUTF("WZNV");
        output.writeInt(WZNavV1Codec.FORMAT_VERSION);
        output.writeInt(MAP_ID);
        output.flush();
        return bytes.toByteArray();
    }

    private static byte[] unknownNodeKindBytes() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        writeHeader(output, 1, 0);
        output.writeInt(1);
        output.writeDouble(0.0);
        output.writeDouble(0.0);
        output.writeUTF("NOT_A_NODE_KIND");
        output.writeInt(-1);
        output.writeInt(-1);
        output.flush();
        return bytes.toByteArray();
    }

    private static byte[] unknownEdgeTypeBytes() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream output = new DataOutputStream(bytes);
        writeHeader(output, 2, 1);
        writeNode(output, 1);
        writeNode(output, 2);
        output.writeInt(1);
        output.writeInt(2);
        output.writeUTF("NOT_AN_EDGE_TYPE");
        output.writeDouble(1.0);
        output.writeInt(-1);
        output.flush();
        return bytes.toByteArray();
    }

    private static void writeHeader(DataOutputStream output, int nodeCount, int edgeCount) throws IOException {
        output.writeUTF("WZNV");
        output.writeInt(WZNavV1Codec.FORMAT_VERSION);
        output.writeInt(MAP_ID);
        output.writeInt(MAP_ID);
        output.writeInt(1);
        output.writeInt(1);
        output.writeUTF("sourceMapId=" + MAP_ID);
        output.writeInt(nodeCount);
        output.writeInt(edgeCount);
    }

    private static void writeNode(DataOutputStream output, int id) throws IOException {
        output.writeInt(id);
        output.writeDouble(id);
        output.writeDouble(id);
        output.writeUTF(NavNodeKind.FOOTHOLD_ENDPOINT.name());
        output.writeInt(id);
        output.writeInt(-1);
    }
}
