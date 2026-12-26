package demo.brain;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.ValueLayout;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.stream.IntStream;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/** What the neurons look like: points, each with a line to its parent. @param places x, y and z in micrometers @param along how far a signal goes to get there @param back how many points back the parent is @param owner the neuron */
record Shapes(int points, FloatArray places, FloatArray along, IntArray back, IntArray owner) {

    static final float UNIT = 0.02f;

    static Shapes read(Path file) throws IOException {
        try (var channel = FileChannel.open(file); var arena = Arena.ofShared()) {
            var all = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size(), arena);
            int neurons = all.get(ValueLayout.JAVA_INT, 0);
            int points = all.get(ValueLayout.JAVA_INT, 4);
            int[] first = new int[neurons + 1];
            for (int i = 0; i < neurons; i++) {
                first[i + 1] = first[i] + all.get(ValueLayout.JAVA_INT, 8 + 4L * i);
            }
            var shapes = new Shapes(points, new FloatArray(3 * points), new FloatArray(points), new IntArray(points), new IntArray(points));
            var nodes = all.asSlice(8 + 4L * neurons);
            IntStream.range(0, neurons).parallel().forEach(n -> {
                for (int i = first[n]; i < first[n + 1]; i++) {
                    int back = nodes.get(ValueLayout.JAVA_SHORT, 8L * i + 6) & 0xffff;
                    double far = 0;
                    for (int k = 0; k < 3; k++) {
                        float v = nodes.get(ValueLayout.JAVA_SHORT, 8L * i + 2 * k) * UNIT;
                        shapes.places.set(3 * i + k, k == 0 ? v : -v); // in the file, y goes down and z to the back
                        double d = v - (k == 0 ? 1 : -1) * shapes.places.get(3 * (i - back) + k);
                        far += d * d;
                    }
                    shapes.back.set(i, back);
                    shapes.owner.set(i, n);
                    shapes.along.set(i, back == 0 ? 0 : shapes.along.get(i - back) + (float) Math.sqrt(far));
                }
            });
            return shapes;
        }
    }
}
