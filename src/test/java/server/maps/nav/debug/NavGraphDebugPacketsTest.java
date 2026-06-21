package server.maps.nav.debug;

import net.packet.Packet;
import org.junit.jupiter.api.Test;
import server.maps.nav.NavEdge;
import server.maps.nav.NavEdgeType;
import server.maps.nav.NavGraph;
import server.maps.nav.NavNode;
import server.maps.nav.NavNodeKind;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NavGraphDebugPacketsTest {
    private static final int MAP_ID = 104040000;

    @Test
    void edgeTypeWireIdsAreStable() {
        assertEquals(0, NavGraphDebugPackets.edgeTypeWireId(NavEdgeType.WALK));
        assertEquals(1, NavGraphDebugPackets.edgeTypeWireId(NavEdgeType.CLIMB));
        assertEquals(2, NavGraphDebugPackets.edgeTypeWireId(NavEdgeType.DROP));
        assertEquals(3, NavGraphDebugPackets.edgeTypeWireId(NavEdgeType.JUMP));
        assertEquals(4, NavGraphDebugPackets.edgeTypeWireId(NavEdgeType.TEMP_CONNECTOR));
    }

    @Test
    void coordinatesRoundPredictablyAndRejectInvalidValues() {
        assertEquals(2, NavGraphDebugPackets.roundCoordinate(1.5));
        assertEquals(-1, NavGraphDebugPackets.roundCoordinate(-1.5));
        assertEquals(Integer.MAX_VALUE, NavGraphDebugPackets.roundCoordinate(Integer.MAX_VALUE));
        assertThrows(IllegalArgumentException.class,
                () -> NavGraphDebugPackets.roundCoordinate(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> NavGraphDebugPackets.roundCoordinate((double) Integer.MAX_VALUE + 1));
    }

    @Test
    void emptyGraphProducesBeginThenCommit() {
        List<Packet> packets = NavGraphDebugPackets.transfer(7, MAP_ID, new NavGraph(List.of(), List.of()));

        assertEquals(List.of(NavGraphDebugPackets.BEGIN, NavGraphDebugPackets.COMMIT), messageTypes(packets));
    }

    @Test
    void multiChunkGraphIsOrderedAndEveryPacketIsBounded() {
        NavGraph graph = linearGraph(5_000);

        List<Packet> packets = NavGraphDebugPackets.transfer(11, MAP_ID, graph);
        List<Integer> types = messageTypes(packets);

        assertEquals(NavGraphDebugPackets.BEGIN, types.getFirst());
        assertEquals(NavGraphDebugPackets.COMMIT, types.getLast());
        int firstEdge = types.indexOf(NavGraphDebugPackets.EDGES);
        int lastNode = types.lastIndexOf(NavGraphDebugPackets.NODES);
        assertTrue(lastNode > 0);
        assertTrue(firstEdge > lastNode);
        assertTrue(packets.stream().allMatch(packet -> packet.getBytes().length <= NavGraphDebugPackets.MAX_PACKET_BYTES));
    }

    @Test
    void fixedSingleRecordFixtureMatchesProtocol() {
        NavGraph graph = linearGraph(2);

        List<Packet> packets = NavGraphDebugPackets.transfer(0x01020304, MAP_ID, graph);
        ByteBuffer begin = littleEndian(packets.getFirst());
        assertEquals(0x167, Short.toUnsignedInt(begin.getShort()));
        assertEquals(1, Byte.toUnsignedInt(begin.get()));
        assertEquals(NavGraphDebugPackets.BEGIN, Byte.toUnsignedInt(begin.get()));
        assertEquals(0x01020304, begin.getInt());
        assertEquals(MAP_ID, begin.getInt());
        assertEquals(2, begin.getInt());
        assertEquals(1, begin.getInt());

        ByteBuffer nodes = littleEndian(packets.get(1));
        nodes.position(8);
        assertEquals(MAP_ID, nodes.getInt());
        assertEquals(0, Short.toUnsignedInt(nodes.getShort()));
        assertEquals(2, Short.toUnsignedInt(nodes.getShort()));
        assertEquals(1, nodes.getInt());
        assertEquals(10, nodes.getInt());
        assertEquals(20, nodes.getInt());
    }

    private static NavGraph linearGraph(int nodeCount) {
        List<NavNode> nodes = new ArrayList<>(nodeCount);
        List<NavEdge> edges = new ArrayList<>(Math.max(0, nodeCount - 1));
        for (int i = 0; i < nodeCount; i++) {
            int id = i + 1;
            nodes.add(new NavNode(id, id * 10.0, id * 20.0, null, null, NavNodeKind.FOOTHOLD_SAMPLE));
            if (id > 1) {
                edges.add(new NavEdge(id - 1, id, NavEdgeType.WALK, 1.0));
            }
        }
        return new NavGraph(nodes, edges);
    }

    private static List<Integer> messageTypes(List<Packet> packets) {
        return packets.stream().map(packet -> Byte.toUnsignedInt(packet.getBytes()[3])).toList();
    }

    private static ByteBuffer littleEndian(Packet packet) {
        return ByteBuffer.wrap(packet.getBytes()).order(ByteOrder.LITTLE_ENDIAN);
    }
}
