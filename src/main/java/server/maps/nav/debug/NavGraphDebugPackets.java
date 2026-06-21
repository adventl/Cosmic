package server.maps.nav.debug;

import net.opcodes.SendOpcode;
import net.packet.ByteBufOutPacket;
import net.packet.Packet;
import server.maps.nav.NavEdge;
import server.maps.nav.NavEdgeType;
import server.maps.nav.NavGraph;
import server.maps.nav.NavNode;

import java.util.ArrayList;
import java.util.List;

public final class NavGraphDebugPackets {
    public static final int PROTOCOL_VERSION = 1;
    public static final int MAX_PACKET_BYTES = 24 * 1024;
    public static final int MAX_NODES = 200_000;
    public static final int MAX_EDGES = 500_000;

    static final int CLEAR = 0;
    static final int BEGIN = 1;
    static final int NODES = 2;
    static final int EDGES = 3;
    static final int COMMIT = 4;

    private static final int CHUNK_HEADER_BYTES = 16;
    private static final int NODE_RECORD_BYTES = 12;
    private static final int EDGE_RECORD_BYTES = 9;
    private static final int NODES_PER_CHUNK = (MAX_PACKET_BYTES - CHUNK_HEADER_BYTES) / NODE_RECORD_BYTES;
    private static final int EDGES_PER_CHUNK = (MAX_PACKET_BYTES - CHUNK_HEADER_BYTES) / EDGE_RECORD_BYTES;

    private NavGraphDebugPackets() {
    }

    public static Packet clear(int transferId, int mapId) {
        ByteBufOutPacket packet = packet(CLEAR, transferId);
        packet.writeInt(mapId);
        return packet;
    }

    public static List<Packet> transfer(int transferId, int mapId, NavGraph graph) {
        if (graph.nodes().size() > MAX_NODES) {
            throw new IllegalArgumentException("nav graph exceeds node limit: " + graph.nodes().size());
        }
        if (graph.edges().size() > MAX_EDGES) {
            throw new IllegalArgumentException("nav graph exceeds edge limit: " + graph.edges().size());
        }

        List<RoundedNode> nodes = roundNodes(graph.nodes());
        List<Packet> packets = new ArrayList<>(2 + chunkCount(nodes.size(), NODES_PER_CHUNK)
                + chunkCount(graph.edges().size(), EDGES_PER_CHUNK));
        packets.add(begin(transferId, mapId, nodes.size(), graph.edges().size()));
        appendNodeChunks(packets, transferId, mapId, nodes);
        appendEdgeChunks(packets, transferId, mapId, graph.edges());
        packets.add(commit(transferId, mapId));
        return List.copyOf(packets);
    }

    public static int edgeTypeWireId(NavEdgeType type) {
        return switch (type) {
            case WALK -> 0;
            case CLIMB -> 1;
            case DROP -> 2;
            case JUMP -> 3;
            case TEMP_CONNECTOR -> 4;
        };
    }

    public static int roundCoordinate(double coordinate) {
        if (!Double.isFinite(coordinate) || coordinate < Integer.MIN_VALUE || coordinate > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("nav node coordinate is not a finite signed integer pixel: " + coordinate);
        }
        return (int) Math.round(coordinate);
    }

    private static Packet begin(int transferId, int mapId, int nodeCount, int edgeCount) {
        ByteBufOutPacket packet = packet(BEGIN, transferId);
        packet.writeInt(mapId);
        packet.writeInt(nodeCount);
        packet.writeInt(edgeCount);
        return packet;
    }

    private static Packet commit(int transferId, int mapId) {
        ByteBufOutPacket packet = packet(COMMIT, transferId);
        packet.writeInt(mapId);
        return packet;
    }

    private static void appendNodeChunks(
            List<Packet> packets, int transferId, int mapId, List<RoundedNode> nodes) {
        int chunkIndex = 0;
        for (int start = 0; start < nodes.size(); start += NODES_PER_CHUNK) {
            int end = Math.min(start + NODES_PER_CHUNK, nodes.size());
            ByteBufOutPacket packet = chunkPacket(NODES, transferId, mapId, chunkIndex++, end - start);
            for (int i = start; i < end; i++) {
                RoundedNode node = nodes.get(i);
                packet.writeInt(node.id());
                packet.writeInt(node.x());
                packet.writeInt(node.y());
            }
            requireBounded(packet);
            packets.add(packet);
        }
    }

    private static void appendEdgeChunks(
            List<Packet> packets, int transferId, int mapId, List<NavEdge> edges) {
        int chunkIndex = 0;
        for (int start = 0; start < edges.size(); start += EDGES_PER_CHUNK) {
            int end = Math.min(start + EDGES_PER_CHUNK, edges.size());
            ByteBufOutPacket packet = chunkPacket(EDGES, transferId, mapId, chunkIndex++, end - start);
            for (int i = start; i < end; i++) {
                NavEdge edge = edges.get(i);
                packet.writeInt(edge.fromNodeId());
                packet.writeInt(edge.toNodeId());
                packet.writeByte(edgeTypeWireId(edge.type()));
            }
            requireBounded(packet);
            packets.add(packet);
        }
    }

    private static ByteBufOutPacket chunkPacket(
            int messageType, int transferId, int mapId, int chunkIndex, int recordCount) {
        if (chunkIndex > 0xFFFF || recordCount > 0xFFFF) {
            throw new IllegalArgumentException("nav graph chunk field exceeds u16 range");
        }
        ByteBufOutPacket packet = packet(messageType, transferId);
        packet.writeInt(mapId);
        packet.writeShort(chunkIndex);
        packet.writeShort(recordCount);
        return packet;
    }

    private static ByteBufOutPacket packet(int messageType, int transferId) {
        ByteBufOutPacket packet = new ByteBufOutPacket(SendOpcode.NAV_GRAPH_DEBUG);
        packet.writeByte(PROTOCOL_VERSION);
        packet.writeByte(messageType);
        packet.writeInt(transferId);
        return packet;
    }

    private static List<RoundedNode> roundNodes(List<NavNode> nodes) {
        List<RoundedNode> rounded = new ArrayList<>(nodes.size());
        for (NavNode node : nodes) {
            rounded.add(new RoundedNode(node.id(), roundCoordinate(node.x()), roundCoordinate(node.y())));
        }
        return rounded;
    }

    private static int chunkCount(int recordCount, int recordsPerChunk) {
        return recordCount == 0 ? 0 : (recordCount + recordsPerChunk - 1) / recordsPerChunk;
    }

    private static void requireBounded(Packet packet) {
        if (packet.getBytes().length > MAX_PACKET_BYTES) {
            throw new IllegalStateException("nav graph packet exceeds " + MAX_PACKET_BYTES + " bytes");
        }
    }

    private record RoundedNode(int id, int x, int y) {
    }
}
