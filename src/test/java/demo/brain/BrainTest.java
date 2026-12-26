package demo.brain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;
import uk.ac.manchester.tornado.api.types.arrays.ShortArray;

class BrainTest {

    @BeforeAll
    static void gpu() {
        Main.prepareGpu();
    }

    /** Neuron 0 tastes sugar and excites 1. Neuron 2 hears less from 0, so 1 is quicker and can calm it. Nobody speaks to 3. @return how often each fires in 180 ms */
    private static int[] live(float sugar, int calming) throws Exception {
        int n = 4;
        var first = IntArray.fromElements(0, 0, 1, 3, 3);
        var from = IntArray.fromElements(0, 0, 1);
        var synapses = ShortArray.fromElements((short) 1000, (short) 250, (short) calming);
        var kind = IntArray.fromElements(1, 0, 0, 0);
        var heard = new IntArray(n);
        var fired = new IntArray(n);
        var pause = new IntArray(n);
        var volt = new FloatArray(n);
        var input = new FloatArray(n);
        var last = new FloatArray(2 * n);
        for (var a : new IntArray[] {heard, fired, pause}) {
            a.init(0);
        }
        volt.init(0f);
        input.init(0f);
        last.init(-1e6f);
        var touch = FloatArray.fromElements(sugar, 0, 0, 0);
        var clock = IntArray.fromElements(0, 1, 1);
        var context = new KernelContext();
        var graph = new TaskGraph("small").transferToDevice(DataTransferMode.FIRST_EXECUTION, first, from, synapses, kind, heard, fired, pause, volt, input, last)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, touch, clock)
                .task("live", Cells::live, context, first, from, synapses, heard, fired, volt, input, pause, kind, touch, clock, n)
                .task("pass", Cells::pass, context, heard, fired, last, clock, n)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, fired, last);
        var grid = new WorkerGrid1D(64);
        grid.setLocalWork(64, 1, 1);
        var scheduler = new GridScheduler("small.live", grid);
        scheduler.addWorkerGrid("small.pass", grid);
        int[] count = new int[n];
        try (var plan = new TornadoExecutionPlan(graph.snapshot())) {
            plan.withGridScheduler(scheduler);
            for (int block = 0; block < 100; block++) {
                clock.set(0, block);
                plan.execute();
                for (int i = 0; i < n; i++) {
                    count[i] += Integer.bitCount(fired.get(i));
                    if (fired.get(i) != 0) {
                        int step = 31 - Integer.numberOfLeadingZeros(fired.get(i));
                        assertEquals((block * Cells.STEPS + step) * 0.1f, last.get(2 * i), 0.01f);
                    }
                }
            }
        }
        return count;
    }

    @Test
    void aSignalTravels() throws Exception {
        int[] count = live(0.02f, 0);
        assertTrue(count[0] > 15 && count[0] < 60, "about 36 expected: " + count[0]);
        assertTrue(count[1] > 10, "excited: " + count[1]);
        assertEquals(0, count[3]);
    }

    @Test
    void othersCanCalmANeuron() throws Exception {
        int free = live(0.02f, 0)[2];
        int calmed = live(0.02f, -2000)[2];
        assertTrue(calmed < free, calmed + " of " + free);
    }

    @Test
    void nothingHappensByItself() throws Exception {
        for (int c : live(0, 0)) {
            assertEquals(0, c);
        }
    }

    @Test
    void aDamagedFileIsNotKept(@TempDir Path folder) throws Exception {
        var packed = new ByteArrayOutputStream();
        try (var out = new GZIPOutputStream(packed)) {
            out.write("not a brain".getBytes());
        }
        assertThrows(IOException.class, () -> Data.WIRING.unpack(new ByteArrayInputStream(packed.toByteArray()), folder, bytes -> { }));
        assertTrue(Data.WIRING.missing(folder));
        try (var left = Files.list(folder)) {
            assertEquals(0, left.count());
        }
    }

    @Test
    void onlyOurPageMayTalkToTheBrain() {
        assertTrue(Door.ours("http://localhost:8130", 8130));
        assertFalse(Door.ours("http://example.com", 8130));
        assertFalse(Door.ours(null, 8130));
    }
}
