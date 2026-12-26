package demo.brain;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.channels.FileChannel;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;
import uk.ac.manchester.tornado.api.types.arrays.ShortArray;

/** Who is connected to whom, sorted by the neuron that listens. @param first where the connections of a neuron begin @param from who speaks @param synapses how many, below 0 if they calm */
record Wiring(int neurons, int connections, long[] ids, IntArray first, IntArray from, ShortArray synapses) {

    static Wiring read(Path file) throws IOException {
        try (var channel = FileChannel.open(file); var arena = Arena.ofConfined()) {
            var all = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size(), arena);
            int n = all.get(ValueLayout.JAVA_INT, 0);
            int m = all.get(ValueLayout.JAVA_INT, 4);
            long at = 8;
            long[] ids = all.asSlice(at, 8L * n).toArray(ValueLayout.JAVA_LONG);
            at += 8L * n;
            var first = new IntArray(n + 1);
            at = copy(all, at, first.getSegment());
            var from = new IntArray(m);
            at = copy(all, at, from.getSegment());
            var synapses = new ShortArray(m);
            copy(all, at, synapses.getSegment());
            return new Wiring(n, m, ids, first, from, synapses);
        }
    }

    private static long copy(MemorySegment all, long at, MemorySegment to) {
        MemorySegment.copy(all, at, to, 0, to.byteSize());
        return at + to.byteSize();
    }

    /** From the number that science knows a neuron by to ours. */
    Map<Long, Integer> numbers() {
        var result = new HashMap<Long, Integer>();
        for (int i = 0; i < neurons; i++) {
            result.put(ids[i], i);
        }
        return result;
    }
}
