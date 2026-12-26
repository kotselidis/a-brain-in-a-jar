import java.io.BufferedOutputStream;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.stream.IntStream;

/**
 * Makes the shapes small enough for a demo: cuts short twigs, and straightens what is nearly straight.
 * Usage: Shapes folder wiring.bin out.bin [shortest twig in micrometers] [how far a line may be off]
 */
public class Shapes {

    static final float UNIT = 0.02f; // micrometers

    record Shape(short[] nodes) { // x, y, z, and how many nodes back its parent is; 0 for a beginning
    }

    static MemorySegment map(Path file) throws IOException {
        try (var c = FileChannel.open(file)) {
            return c.map(FileChannel.MapMode.READ_ONLY, 0, c.size(), Arena.global());
        }
    }

    public static void main(String[] args) throws Exception {
        var folder = Path.of(args[0]);
        double twig = args.length > 3 ? Double.parseDouble(args[3]) : 5;
        double off = args.length > 4 ? Double.parseDouble(args[4]) : 0.6;
        var neuron = map(folder.resolve("neuron.bin"));
        var node = map(folder.resolve("node_id.bin"));
        var parent = map(folder.resolve("parent_id.bin"));
        MemorySegment[] at = {map(folder.resolve("x.bin")), map(folder.resolve("y.bin")), map(folder.resolve("z.bin"))};
        long total = neuron.byteSize() / 8;

        var somas = new HashMap<Long, Integer>();
        for (String line : Files.readAllLines(folder.resolve("somas.txt"))) {
            somas.put(Long.parseLong(line.split(" ")[0]), Integer.parseInt(line.split(" ")[1]));
        }
        var ours = new HashMap<Long, Integer>();
        var wiring = map(Path.of(args[1]));
        int neurons = wiring.get(ValueLayout.JAVA_INT, 0);
        for (int i = 0; i < neurons; i++) {
            ours.put(wiring.get(ValueLayout.JAVA_LONG, 8 + 8L * i), i);
        }
        var begins = new ArrayList<Long>();
        for (long i = 0; i < total; i++) {
            if (i == 0 || neuron.getAtIndex(ValueLayout.JAVA_LONG, i) != neuron.getAtIndex(ValueLayout.JAVA_LONG, i - 1)) {
                begins.add(i);
            }
        }
        int found = begins.size();
        begins.add(total);
        double[] low = {1e9, 1e9, 1e9};
        double[] high = {-1e9, -1e9, -1e9};
        for (int k = 0; k < 3; k++) {
            for (long i = 0; i < total; i += 7) {
                float v = at[k].getAtIndex(ValueLayout.JAVA_FLOAT, i) / 1000;
                low[k] = Math.min(low[k], v);
                high[k] = Math.max(high[k], v);
            }
        }
        double[] middle = {(low[0] + high[0]) / 2, (low[1] + high[1]) / 2, (low[2] + high[2]) / 2};
        System.out.printf("%d points, %d neurons, %.0f x %.0f x %.0f micrometers%n", total, found, high[0] - low[0], high[1] - low[1], high[2] - low[2]);

        var shapes = new Shape[neurons];
        IntStream.range(0, found).parallel().forEach(i -> {
            long id = neuron.getAtIndex(ValueLayout.JAVA_LONG, begins.get(i));
            Integer to = ours.get(id);
            if (to != null) {
                shapes[to] = shape(node, parent, at, begins.get(i), (int) (begins.get(i + 1) - begins.get(i)), somas.getOrDefault(id, -1), middle, twig, off);
            }
        });
        long kept = 0;
        int with = 0;
        try (var out = new BufferedOutputStream(Files.newOutputStream(Path.of(args[2])), 1 << 20)) {
            for (var s : shapes) {
                kept += s == null ? 0 : s.nodes.length / 4;
                with += s == null ? 0 : 1;
            }
            var head = ByteBuffer.allocate(8 + 4 * neurons).order(ByteOrder.LITTLE_ENDIAN).putInt(neurons).putInt((int) kept);
            for (var s : shapes) {
                head.putInt(s == null ? 0 : s.nodes.length / 4);
            }
            out.write(head.array());
            for (var s : shapes) {
                if (s != null) {
                    var b = ByteBuffer.allocate(2 * s.nodes.length).order(ByteOrder.LITTLE_ENDIAN);
                    b.asShortBuffer().put(s.nodes);
                    out.write(b.array());
                }
            }
        }
        System.out.printf("%d points kept, for %d of %d neurons, %.1f MB%n", kept, with, neurons, Files.size(Path.of(args[2])) / 1e6);
    }

    static Shape shape(MemorySegment node, MemorySegment parent, MemorySegment[] at, long begin, int n, int soma, double[] middle, double twig, double off) {
        var index = new HashMap<Integer, Integer>(2 * n);
        for (int i = 0; i < n; i++) {
            index.put(node.getAtIndex(ValueLayout.JAVA_INT, begin + i), i);
        }
        float[][] p = new float[3][n];
        int[] up = new int[n];
        for (int i = 0; i < n; i++) {
            for (int k = 0; k < 3; k++) {
                p[k][i] = (float) (at[k].getAtIndex(ValueLayout.JAVA_FLOAT, begin + i) / 1000 - middle[k]);
            }
            up[i] = index.getOrDefault(parent.getAtIndex(ValueLayout.JAVA_INT, begin + i), -1);
        }
        Integer s = index.get(soma);
        if (s != null) { // the cell body is where it begins
            int before = -1;
            for (int i = s; i >= 0; ) {
                int next = up[i];
                up[i] = before;
                before = i;
                i = next;
            }
        }
        // children as linked lists, and an order in which parents come first
        int[] child = new int[n];
        int[] sibling = new int[n];
        java.util.Arrays.fill(child, -1);
        for (int i = 0; i < n; i++) {
            if (up[i] >= 0) {
                sibling[i] = child[up[i]];
                child[up[i]] = i;
            }
        }
        for (int i = 0; i < n; i++) {
            if (up[i] < 0) {
                sibling[i] = -1;
            }
        }
        int[] order = new int[n];
        int[] stack = new int[n + 1];
        int size = 0;
        for (int root = 0; root < n; root++) {
            if (up[root] < 0) {
                int top = 0;
                stack[top++] = root;
                while (top > 0) {
                    int i = stack[--top];
                    order[size++] = i;
                    for (int c = child[i]; c >= 0; c = sibling[c]) {
                        stack[top++] = c;
                    }
                }
            }
        }
        double[] reach = new double[n]; // the longest way down from here
        int[] longest = new int[n];
        java.util.Arrays.fill(longest, -1);
        for (int k = size - 1; k >= 0; k--) {
            int i = order[k];
            int u = up[i];
            if (u >= 0) {
                double r = reach[i] + distance(p, i, u);
                if (longest[u] < 0 || r > reach[u]) {
                    reach[u] = r;
                    longest[u] = i;
                }
            }
        }
        boolean[] stays = new boolean[n];
        int[] children = new int[n];
        for (int k = 0; k < size; k++) {
            int i = order[k];
            int u = up[i];
            stays[i] = u < 0 || stays[u] && (i == longest[u] || reach[i] + distance(p, i, u) >= twig);
            if (stays[i] && u >= 0) {
                children[u]++;
            }
        }
        boolean[] corner = new boolean[n];
        int[] line = new int[n];
        for (int k = 0; k < size; k++) {
            int i = order[k];
            if (stays[i] && (up[i] < 0 || children[i] != 1)) {
                corner[i] = true;
                int m = 0;
                line[m++] = i;
                for (int u = up[i]; u >= 0; u = up[u]) {
                    line[m++] = u;
                    if (up[u] < 0 || children[u] != 1) {
                        break;
                    }
                }
                straighten(p, line, 0, m - 1, off, corner);
            }
        }
        int kept = 0;
        for (int i = 0; i < n; i++) {
            kept += corner[i] ? 1 : 0;
        }
        short[] nodes = new short[4 * kept];
        int[] number = new int[n];
        int m = 0;
        for (int k = 0; k < size; k++) {
            int i = order[k];
            if (corner[i]) {
                int u = up[i];
                while (u >= 0 && !corner[u]) {
                    u = up[u];
                }
                number[i] = m;
                for (int c = 0; c < 3; c++) {
                    nodes[4 * m + c] = (short) Math.clamp(Math.round(p[c][i] / UNIT), Short.MIN_VALUE, Short.MAX_VALUE);
                }
                int back = u < 0 ? 0 : m - number[u];
                nodes[4 * m + 3] = (short) (back > 65535 ? 0 : back);
                m++;
            }
        }
        return new Shape(nodes);
    }

    static double distance(float[][] p, int a, int b) {
        double x = p[0][a] - p[0][b];
        double y = p[1][a] - p[1][b];
        double z = p[2][a] - p[2][b];
        return Math.sqrt(x * x + y * y + z * z);
    }

    /** Douglas and Peucker: the point that is farthest off the line stays, and so on. */
    static void straighten(float[][] p, int[] line, int from, int to, double off, boolean[] stays) {
        var todo = new java.util.ArrayDeque<int[]>();
        todo.push(new int[] {from, to});
        while (!todo.isEmpty()) {
            int[] part = todo.pop();
            int a = line[part[0]];
            int b = line[part[1]];
            double bx = p[0][b] - p[0][a];
            double by = p[1][b] - p[1][a];
            double bz = p[2][b] - p[2][a];
            double all = bx * bx + by * by + bz * bz;
            double worst = off * off;
            int where = -1;
            for (int k = part[0] + 1; k < part[1]; k++) {
                int i = line[k];
                double x = p[0][i] - p[0][a];
                double y = p[1][i] - p[1][a];
                double z = p[2][i] - p[2][a];
                double t = all == 0 ? 0 : Math.clamp((x * bx + y * by + z * bz) / all, 0, 1);
                x -= t * bx;
                y -= t * by;
                z -= t * bz;
                double d = x * x + y * y + z * z;
                if (d > worst) {
                    worst = d;
                    where = k;
                }
            }
            if (where >= 0) {
                stays[line[where]] = true;
                todo.push(new int[] {part[0], where});
                todo.push(new int[] {where, part[1]});
            }
        }
    }
}
