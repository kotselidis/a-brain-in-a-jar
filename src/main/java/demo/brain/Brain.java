package demo.brain;

import io.quarkus.runtime.ShutdownEvent;
import io.quarkus.runtime.StartupEvent;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.event.Observes;
import java.lang.foreign.ValueLayout;
import java.nio.file.Path;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import uk.ac.manchester.tornado.api.GridScheduler;
import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.TaskGraph;
import uk.ac.manchester.tornado.api.TornadoExecutionPlan;
import uk.ac.manchester.tornado.api.WorkerGrid1D;
import uk.ac.manchester.tornado.api.enums.DataTransferMode;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/** The whole brain of a fruit fly. It lives, slower than a real one, and is drawn while it does. */
@ApplicationScoped
public class Brain {

    static final int WIDTH = 1600;
    static final int HEIGHT = 896;
    static final String[] SENSES = {"sugar", "bitter", "water", "antenna"};
    private static final double BLOCK = Cells.STEPS * Cells.STEP_MS; // milliseconds of life that are worked out at once
    private static final double TOUCH = 200; // how often a touched neuron fires in a second
    private static final double WINDOW = 60; // milliseconds over which a rate is measured
    private static final float NEVER = -1e6f;
    private static final int TEAM = 64;
    private static final Logger LOG = Logger.getLogger("Brain");

    /** Where somebody looks from, and what the fly feels. @param pace milliseconds of life in a second @param touched one bit for each sense @param afresh forget everything first */
    record Look(float yaw, float pitch, float distance, float side, float pace, int touched, boolean afresh) {
    }

    /** @param life milliseconds since it began @param firing neurons that fired just now @param mouth how often the mouth neuron fires in a second @param leg the same for those that clean the antennae */
    record State(double life, int firing, double mouth, double leg) {
    }

    record Frame(byte[] picture, State state) {
    }

    @ConfigProperty(name = "quarkus.http.port")
    int port;
    @ConfigProperty(name = "brain.data")
    String folder;

    private final ExecutorService gpu = Executors.newSingleThreadExecutor(Thread.ofPlatform().name("gpu").factory());
    private Wiring wiring;
    private Shapes shapes;
    private IntArray kind;
    private IntArray heard;
    private IntArray fired;
    private IntArray pause;
    private FloatArray volt;
    private FloatArray input;
    private FloatArray last;
    private final FloatArray touch = new FloatArray(Cells.SENSES);
    private final IntArray clock = new IntArray(3);
    private final FloatArray view = new FloatArray(Eye.VIEW);
    private final IntArray light = new IntArray(Eye.LAYERS * WIDTH * HEIGHT);
    private final FloatArray small = new FloatArray(Eye.LAYERS * WIDTH / Eye.SMALL * HEIGHT / Eye.SMALL);
    private final FloatArray blurred = new FloatArray(Eye.LAYERS * WIDTH / Eye.SMALL * HEIGHT / Eye.SMALL);
    private final IntArray picture = new IntArray(WIDTH * HEIGHT);
    private int[] mouth;
    private int[] leg;
    private TornadoExecutionPlan plan;
    private int plans;
    private int blocks; // worked out since it began
    private double life; // milliseconds that were shown
    private long before;
    private double mouthRate;
    private double legRate;
    private int firing;
    private volatile boolean ready;
    private volatile String doing = "Waking the brain";
    private volatile String problem = "";

    void start(@Observes StartupEvent event) {
        gpu.submit(() -> {
            try {
                long begin = System.nanoTime();
                load();
                afresh();
                ready = true;
                LOG.infof("Ready in %.1f s: %,d neurons, %,d connections, %,d lines", (System.nanoTime() - begin) / 1e9, wiring.neurons(), wiring.connections(), shapes.points());
                System.out.printf("%nOpen http://localhost:%d in your browser%n%n", port);
            } catch (Throwable t) {
                problem = String.valueOf(t.getMessage());
                LOG.error("The brain did not start", t);
            }
        });
    }

    private void load() throws Exception {
        var data = Path.of(folder);
        long all = 0;
        for (var d : Data.values()) {
            all += d.missing(data) ? d.packed : 0;
        }
        long done = 0;
        if (all > 0) {
            LOG.infof("Fetching the brain, %d MB, into %s. This happens only once.", all / 1_000_000, data);
        }
        for (var d : Data.values()) {
            if (d.missing(data)) {
                long before = done;
                long sum = all;
                d.fetch(data, bytes -> doing = "Fetching the brain, %d of %d MB. This happens only once.".formatted((before + bytes) / 1_000_000, sum / 1_000_000));
                done += d.packed;
            }
        }
        doing = "Waking the brain";
        wiring = Wiring.read(data.resolve(Data.WIRING.file));
        shapes = Shapes.read(data.resolve(Data.SHAPES.file));
        int n = wiring.neurons();
        kind = new IntArray(n);
        kind.init(0);
        for (int e = 0; e < wiring.connections(); e++) {
            if (wiring.synapses().get(e) < 0) {
                kind.set(wiring.from().get(e), Cells.CALMS);
            }
        }
        var names = new Properties();
        try (var in = Brain.class.getResourceAsStream("/neurons.properties")) {
            names.load(in);
        }
        for (int s = 0; s < SENSES.length; s++) {
            for (int i : find(names, SENSES[s])) {
                kind.set(i, kind.get(i) | 1 << s);
            }
        }
        mouth = find(names, "mouth");
        leg = find(names, "leg");
        for (int[] group : new int[][] {mouth, leg}) {
            for (int i : group) {
                kind.set(i, kind.get(i) | Cells.ACTS);
            }
        }
        heard = new IntArray(n);
        fired = new IntArray(n);
        pause = new IntArray(n);
        volt = new FloatArray(n);
        input = new FloatArray(n);
        last = new FloatArray(2 * n);
    }

    private int[] find(Properties names, String group) {
        var numbers = wiring.numbers();
        return java.util.Arrays.stream(names.getProperty(group).split(",")).map(Long::parseLong).filter(numbers::containsKey).mapToInt(numbers::get).toArray();
    }

    boolean ready() {
        return ready;
    }

    /** What it does until it is ready. */
    String doing() {
        return doing;
    }

    String problem() {
        return problem;
    }

    int neurons() {
        return ready ? wiring.neurons() : 0;
    }

    int connections() {
        return ready ? wiring.connections() : 0;
    }

    /** A brain in which nothing ever happened. */
    private void afresh() throws Exception {
        close();
        heard.init(0);
        fired.init(0);
        pause.init(0);
        volt.init(0f);
        input.init(0f);
        last.init(NEVER);
        blocks = 0;
        life = 0;
        mouthRate = 0;
        legRate = 0;
        firing = 0;
        plan = plan();
    }

    /** Lets it live a little, and draws it. */
    Frame frame(Look look) throws Exception {
        return gpu.submit(() -> {
            if (look.afresh) {
                afresh();
            }
            long now = System.nanoTime();
            double seconds = before == 0 ? 0.016 : Math.min(0.05, (now - before) / 1e9);
            before = now;
            life = Math.min(life + seconds * Math.clamp(look.pace, 0f, 200f), (blocks + 1) * BLOCK);
            boolean live = life > blocks * BLOCK;
            for (int s = 0; s < Cells.SENSES; s++) {
                touch.set(s, (look.touched >> s & 1) == 1 ? (float) (TOUCH * Cells.STEP_MS / 1000) : 0);
            }
            clock.set(0, blocks);
            clock.set(1, 1);
            clock.set(2, live ? 1 : 0);
            see(look);
            plan.execute();
            if (live) {
                blocks++;
                mouthRate = rate(mouthRate, mouth);
                legRate = rate(legRate, leg);
                firing = 0;
                for (int i = 0; i < wiring.neurons(); i++) {
                    firing += blocks * BLOCK - last.get(2 * i) < 20 ? 1 : 0;
                }
            }
            return new Frame(picture.getSegment().toArray(ValueLayout.JAVA_BYTE), new State(life, firing, mouthRate, legRate));
        }).get();
    }

    private double rate(double was, int[] group) {
        double spikes = 0;
        for (int i : group) {
            spikes += Integer.bitCount(fired.get(i));
        }
        double keep = Math.exp(-BLOCK / WINDOW);
        return was * keep + spikes / group.length / BLOCK * 1000 * (1 - keep);
    }

    private void see(Look look) {
        double yaw = look.yaw;
        double pitch = Math.clamp(look.pitch, -1.5, 1.5);
        float distance = Math.clamp(look.distance, 60f, 2500f);
        double[] to = {Math.cos(pitch) * Math.sin(yaw), Math.sin(pitch), Math.cos(pitch) * Math.cos(yaw)};
        double[] right = {Math.cos(yaw), 0, -Math.sin(yaw)};
        double[] up = {-Math.sin(pitch) * Math.sin(yaw), Math.cos(pitch), -Math.sin(pitch) * Math.cos(yaw)};
        for (int i = 0; i < 3; i++) {
            view.set(i, (float) (distance * to[i]));
            view.set(3 + i, (float) right[i]);
            view.set(6 + i, (float) up[i]);
            view.set(9 + i, (float) -to[i]);
        }
        view.set(12, WIDTH * 1.1f);
        view.set(13, (float) life);
        view.set(14, 5.5f);
        view.set(15, WIDTH * (0.5f + Math.clamp(look.side, -0.4f, 0.4f)));
        view.set(16, 70f);
    }

    private TornadoExecutionPlan plan() {
        String name = "brain" + plans++;
        int n = wiring.neurons();
        int smallWidth = WIDTH / Eye.SMALL;
        int smallHeight = HEIGHT / Eye.SMALL;
        var context = new KernelContext();
        var graph = new TaskGraph(name)
                .transferToDevice(DataTransferMode.FIRST_EXECUTION, wiring.first(), wiring.from(), wiring.synapses(), heard, fired, volt, input, pause, kind, last, shapes.places(), shapes.along(), shapes.back(), shapes.owner(), light, small, blurred)
                .transferToDevice(DataTransferMode.EVERY_EXECUTION, touch, clock, view)
                .task("live", Cells::live, context, wiring.first(), wiring.from(), wiring.synapses(), heard, fired, volt, input, pause, kind, touch, clock, n)
                .task("pass", Cells::pass, context, heard, fired, last, clock, n)
                .task("darken", Eye::darken, context, light, light.getSize())
                .task("shine", Eye::shine, context, shapes.places(), shapes.along(), shapes.back(), shapes.owner(), kind, last, view, light, shapes.points(), WIDTH, HEIGHT)
                .task("shrink", Eye::shrink, context, light, small, WIDTH, smallWidth, smallHeight)
                .task("glow", Eye::glow, context, small, blurred, 0, smallWidth, smallHeight).task("glow2", Eye::glow, context, blurred, small, 1, smallWidth, smallHeight)
                .task("develop", Eye::develop, context, light, small, picture, WIDTH, HEIGHT)
                .transferToHost(DataTransferMode.EVERY_EXECUTION, picture, fired, last);
        var grid = new GridScheduler();
        grid.addWorkerGrid(name + ".live", threads(n));
        grid.addWorkerGrid(name + ".pass", threads(n));
        grid.addWorkerGrid(name + ".darken", threads(light.getSize()));
        grid.addWorkerGrid(name + ".shine", threads(shapes.points()));
        for (String task : new String[] {".shrink", ".glow", ".glow2"}) {
            grid.addWorkerGrid(name + task, threads(small.getSize()));
        }
        grid.addWorkerGrid(name + ".develop", threads(WIDTH * HEIGHT));
        return new TornadoExecutionPlan(graph.snapshot()).withGridScheduler(grid);
    }

    private static WorkerGrid1D threads(int needed) {
        var grid = new WorkerGrid1D((needed + TEAM - 1) / TEAM * TEAM);
        grid.setLocalWork(TEAM, 1, 1);
        return grid;
    }

    private void close() throws Exception {
        if (plan != null) {
            plan.freeDeviceMemory();
            plan.close();
            plan = null;
        }
    }

    void stop(@Observes ShutdownEvent event) throws Exception {
        gpu.submit(() -> {
            close();
            return null;
        });
        gpu.shutdown();
        gpu.awaitTermination(5, TimeUnit.SECONDS);
    }
}
