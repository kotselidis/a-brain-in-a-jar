package demo.brain;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;
import uk.ac.manchester.tornado.api.types.arrays.ShortArray;

/**
 * Every neuron of the brain, as Shiu et al. (Nature, 2024) describe it: it adds up what it hears, forgets it slowly, and fires above a threshold.
 * A signal takes 1.8 ms to the next neuron, so 18 steps of 0.1 ms can be done at once: nobody hears during them what happens in them.
 */
final class Cells {

    static final int SENSES = 4;
    static final int CALMS = 1 << 4; // it makes others fire less
    static final int ACTS = 1 << 5; // it moves a part of the body
    static final int STEPS = 18;
    static final double STEP_MS = 0.1;
    static final float SYNAPSE = 0.275f; // millivolts that one synapse adds
    static final float THRESHOLD = 7f; // millivolts above rest
    static final int PAUSE = 22; // steps in which a neuron cannot fire again
    // exact for one step: what is left of the voltage after 20 ms, and of the input after 5 ms
    private static final float KEEP_VOLT = (float) Math.exp(-STEP_MS / 20);
    private static final float KEEP_INPUT = (float) Math.exp(-STEP_MS / 5);
    private static final float TAKE = (KEEP_VOLT - KEEP_INPUT) / 3; // from the input into the voltage

    /**
     * @param heard who fired in the 18 steps before, one bit for each step @param fired the same for the 18 steps now
     * @param touch how likely the neurons of each sense are made to fire in one step @param kind one bit for each sense that a neuron belongs to, and more
     * @param clock 0 number of the block of steps, 1 a seed, 2 is 1 if there is something to do
     */
    static void live(KernelContext gpu, IntArray first, IntArray from, ShortArray synapses, IntArray heard, IntArray fired, FloatArray volt, FloatArray input, IntArray pause, IntArray kind, FloatArray touch, IntArray clock, int neurons) {
        int id = gpu.globalIdx;
        if (id < neurons && clock.get(2) == 1) {
            float[] in = new float[STEPS];
            for (int s = 0; s < STEPS; s++) {
                in[s] = 0f;
            }
            int end = first.get(id + 1);
            for (int e = first.get(id); e < end; e++) {
                int bits = heard.get(from.get(e));
                if (bits != 0) {
                    float w = SYNAPSE * synapses.get(e);
                    for (int s = 0; s < STEPS; s++) {
                        if (((bits >> s) & 1) != 0) {
                            in[s] = in[s] + w;
                        }
                    }
                }
            }
            float v = volt.get(id);
            float g = input.get(id);
            int wait = pause.get(id);
            int what = kind.get(id);
            float push = 0f;
            for (int t = 0; t < SENSES; t++) {
                if (((what >> t) & 1) != 0) {
                    push = push + touch.get(t);
                }
            }
            int now = 0;
            for (int s = 0; s < STEPS; s++) {
                boolean fires = false;
                if (wait > 0) { // it also hears nothing
                    wait = wait - 1;
                } else {
                    v = v * KEEP_VOLT + g * TAKE;
                    g = g * KEEP_INPUT + in[s];
                    fires = v > THRESHOLD;
                }
                if (push > 0f) {
                    int h = id * 747796405 + (clock.get(0) * STEPS + s) * 277803737 + clock.get(1) * 915488749;
                    h = (h ^ (h >>> 15)) * 739982445;
                    h = (h ^ (h >>> 12)) * 695872825;
                    h = h ^ (h >>> 15);
                    if ((h & 0xFFFFFF) * (1f / 16777216f) < push) {
                        v = v + 250f * SYNAPSE;
                    }
                }
                if (fires) {
                    now = now | (1 << s);
                    v = 0f;
                    g = 0f;
                    wait = push > 0f ? 0 : PAUSE - 1;
                }
            }
            volt.set(id, v);
            input.set(id, g);
            pause.set(id, wait);
            fired.set(id, now);
        }
    }

    /** What was fired now is heard next. Remembers when each neuron fired last, and before that, in milliseconds. */
    static void pass(KernelContext gpu, IntArray heard, IntArray fired, FloatArray last, IntArray clock, int neurons) {
        int id = gpu.globalIdx;
        if (id < neurons && clock.get(2) == 1) {
            int bits = fired.get(id);
            heard.set(id, bits);
            float latest = last.get(2 * id);
            float before = last.get(2 * id + 1);
            for (int s = 0; s < STEPS; s++) {
                if (((bits >> s) & 1) != 0) {
                    before = latest;
                    latest = (clock.get(0) * STEPS + s) * 0.1f;
                }
            }
            last.set(2 * id, latest);
            last.set(2 * id + 1, before);
        }
    }

    private Cells() {
    }
}
