package server.maps.nav;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public final class WZNavV1Codec {
    public static final int FORMAT_VERSION = 1;

    private static final String MAGIC = "WZNV";
    private static final int ABSENT_ID = -1;

    public void write(Path path, NavGraph graph, Metadata metadata) throws IOException {
        Objects.requireNonNull(path);
        try (OutputStream fileOutput = Files.newOutputStream(path)) {
            write(fileOutput, graph, metadata);
        }
    }

    public void write(OutputStream output, NavGraph graph, Metadata metadata) throws IOException {
        Objects.requireNonNull(output);
        Objects.requireNonNull(graph);
        Objects.requireNonNull(metadata);

        DataOutputStream data = new DataOutputStream(new BufferedOutputStream(output));
        data.writeUTF(MAGIC);
        data.writeInt(FORMAT_VERSION);
        data.writeInt(metadata.requestedMapId());
        data.writeInt(metadata.sourceMapId());
        data.writeInt(metadata.movementProfileVersion());
        data.writeInt(metadata.graphBuilderVersion());
        data.writeUTF(metadata.sourceMetadata());
        data.writeInt(graph.nodes().size());
        data.writeInt(graph.edges().size());

        for (NavNode node : graph.nodes()) {
            data.writeInt(node.id());
            data.writeDouble(node.x());
            data.writeDouble(node.y());
            data.writeUTF(node.kind().name());
            data.writeInt(nullableId(node.footholdId()));
            data.writeInt(nullableId(node.climbableId()));
        }

        for (NavEdge edge : graph.edges()) {
            data.writeInt(edge.fromNodeId());
            data.writeInt(edge.toNodeId());
            data.writeUTF(edge.type().name());
            data.writeDouble(edge.cost());
            data.writeInt(nullableId(edge.sourceGeometryId()));
        }
        data.flush();
    }

    public NavFile read(Path path) throws IOException {
        Objects.requireNonNull(path);
        try (InputStream fileInput = Files.newInputStream(path)) {
            return read(fileInput);
        }
    }

    public NavFile read(InputStream input) throws IOException {
        Objects.requireNonNull(input);

        DataInputStream data = new DataInputStream(new BufferedInputStream(input));
        String magic = data.readUTF();
        if (!MAGIC.equals(magic)) {
            throw new IOException("bad WZNavV1 magic: " + magic);
        }

        int version = data.readInt();
        if (version != FORMAT_VERSION) {
            throw new IOException("unsupported WZNavV1 version: " + version);
        }

        Metadata metadata = new Metadata(
                data.readInt(),
                data.readInt(),
                data.readInt(),
                data.readInt(),
                data.readUTF());
        int nodeCount = readNonNegativeCount(data, "node");
        int edgeCount = readNonNegativeCount(data, "edge");

        try {
            List<NavNode> nodes = new ArrayList<>(initialCapacity(nodeCount));
            for (int i = 0; i < nodeCount; i++) {
                int id = data.readInt();
                double x = data.readDouble();
                double y = data.readDouble();
                NavNodeKind kind = readNodeKind(data);
                Integer footholdId = nullableId(data.readInt());
                Integer climbableId = nullableId(data.readInt());
                nodes.add(new NavNode(
                        id,
                        x,
                        y,
                        footholdId,
                        climbableId,
                        kind));
            }

            List<NavEdge> edges = new ArrayList<>(initialCapacity(edgeCount));
            for (int i = 0; i < edgeCount; i++) {
                edges.add(new NavEdge(
                        data.readInt(),
                        data.readInt(),
                        readEdgeType(data),
                        data.readDouble(),
                        nullableId(data.readInt())));
            }

            return new NavFile(metadata, new NavGraph(nodes, edges));
        } catch (IllegalArgumentException exception) {
            throw new IOException("invalid WZNavV1 graph content", exception);
        }
    }

    private static int readNonNegativeCount(DataInputStream data, String label) throws IOException {
        int count = data.readInt();
        if (count < 0) {
            throw new IOException("negative WZNavV1 " + label + " count: " + count);
        }
        return count;
    }

    private static int initialCapacity(int count) {
        return Math.min(count, 16_384);
    }

    private static NavNodeKind readNodeKind(DataInputStream data) throws IOException {
        String name = data.readUTF();
        try {
            return NavNodeKind.valueOf(name);
        } catch (IllegalArgumentException exception) {
            throw new IOException("unknown nav node kind: " + name, exception);
        }
    }

    private static NavEdgeType readEdgeType(DataInputStream data) throws IOException {
        String name = data.readUTF();
        try {
            return NavEdgeType.valueOf(name);
        } catch (IllegalArgumentException exception) {
            throw new IOException("unknown nav edge type: " + name, exception);
        }
    }

    private static int nullableId(Integer id) {
        return id == null ? ABSENT_ID : id;
    }

    private static Integer nullableId(int id) {
        return id == ABSENT_ID ? null : id;
    }

    public record Metadata(
            int requestedMapId,
            int sourceMapId,
            int movementProfileVersion,
            int graphBuilderVersion,
            String sourceMetadata) {

        public Metadata {
            sourceMetadata = Objects.requireNonNull(sourceMetadata);
        }

        public boolean isCompatibleWith(Metadata expected) {
            Objects.requireNonNull(expected);
            return requestedMapId == expected.requestedMapId
                    && sourceMapId == expected.sourceMapId
                    && movementProfileVersion == expected.movementProfileVersion
                    && graphBuilderVersion == expected.graphBuilderVersion;
        }
    }

    public record NavFile(Metadata metadata, NavGraph graph) {
        public NavFile {
            Objects.requireNonNull(metadata);
            Objects.requireNonNull(graph);
        }
    }
}
