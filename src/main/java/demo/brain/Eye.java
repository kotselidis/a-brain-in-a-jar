package demo.brain;

import uk.ac.manchester.tornado.api.KernelContext;
import uk.ac.manchester.tornado.api.math.TornadoMath;
import uk.ac.manchester.tornado.api.types.arrays.FloatArray;
import uk.ac.manchester.tornado.api.types.arrays.IntArray;

/**
 * The kernels that draw. All neurons leave a little light, and those that fired just now a lot, which runs along their branches.
 * View: 0 eye, 3 right, 6 up, 9 ahead, 12 focal length, 13 time in milliseconds, 14 light of what rests, 15 middle, 16 light of what fires.
 */
final class Eye {

    static final int VIEW = 17;
    static final int LAYERS = 4; // what rests, and red, green and blue of what fires
    static final int SMALL = 4; // the glow is made at a quarter of the size
    private static final int GLOW = 12;
    private static final float SPEED = 350f; // micrometers in a millisecond
    private static final float SEEN = 40f; // milliseconds after which a signal is dark again

    private Eye() {
    }

    static void darken(KernelContext gpu, IntArray light, int size) {
        int id = gpu.globalIdx;
        if (id < size) {
            light.set(id, 0);
        }
    }

    /** How bright a place is that a signal passes: dark before it comes, then bright, then fading. */
    static float signal(float age, float along) {
        float passed = age - along / SPEED;
        if (passed < 0f || age > SEEN) {
            return 0f;
        }
        return 2.6f * TornadoMath.exp(-passed * 1.6f) + 0.55f * TornadoMath.exp(-passed * 0.12f);
    }

    /** One line, from a point to its parent. */
    static void shine(KernelContext gpu, FloatArray places, FloatArray along, IntArray back, IntArray owner, IntArray kind, FloatArray last, FloatArray view, IntArray light, int points, int width, int height) {
        int id = gpu.globalIdx;
        if (id < points) {
            int parent = id - back.get(id);
            float x = places.get(3 * id) - view.get(0);
            float y = places.get(3 * id + 1) - view.get(1);
            float z = places.get(3 * id + 2) - view.get(2);
            float x2 = places.get(3 * parent) - view.get(0);
            float y2 = places.get(3 * parent + 1) - view.get(1);
            float z2 = places.get(3 * parent + 2) - view.get(2);
            float depth = x * view.get(9) + y * view.get(10) + z * view.get(11);
            float depth2 = x2 * view.get(9) + y2 * view.get(10) + z2 * view.get(11);
            if (depth > 5f && depth2 > 5f) {
                float ax = (x * view.get(3) + y * view.get(4) + z * view.get(5)) / depth * view.get(12) + view.get(15);
                float ay = height * 0.42f - (x * view.get(6) + y * view.get(7) + z * view.get(8)) / depth * view.get(12);
                float bx = (x2 * view.get(3) + y2 * view.get(4) + z2 * view.get(5)) / depth2 * view.get(12) + view.get(15);
                float by = height * 0.42f - (x2 * view.get(6) + y2 * view.get(7) + z2 * view.get(8)) / depth2 * view.get(12);
                float pixels = TornadoMath.max(TornadoMath.abs(ax - bx), TornadoMath.abs(ay - by));
                int lottery = (id * 1103515245 + 12345) >>> 16 & 1023;
                float t = lottery / 1023f;
                int px = (int) (ax + (bx - ax) * t);
                int py = (int) (ay + (by - ay) * t);
                if (px >= 0 && py >= 0 && px < width && py < height) {
                    gpu.atomicAdd(light, LAYERS * (py * width + px), (int) (view.get(14) * TornadoMath.min(pixels, 60f)) + 1);
                }
                int neuron = owner.get(id);
                float age = view.get(13) - last.get(2 * neuron);
                float age2 = view.get(13) - last.get(2 * neuron + 1);
                if (age < 0f) {
                    age = SEEN + 1f; // not yet
                }
                if (age < SEEN || age2 < SEEN) {
                    int what = kind.get(neuron);
                    float red = 1f;
                    float green = 0.50f;
                    float blue = 0.13f;
                    float power = view.get(16);
                    if ((what & Cells.ACTS) != 0) {
                        green = 0.16f;
                        blue = 0.55f;
                        power = power * 5f;
                    } else if ((what & (Cells.CALMS - 1)) != 0) {
                        red = 0.55f;
                        green = 1f;
                        blue = 0.45f;
                        power = power * 2f;
                    } else if ((what & Cells.CALMS) != 0) {
                        red = 0.10f;
                        green = 0.45f;
                        blue = 1f;
                    }
                    float d = along.get(id);
                    float d2 = along.get(parent);
                    int steps = 1 + (int) TornadoMath.min(pixels, 255f);
                    float share = power * TornadoMath.min(1f, pixels / steps + 0.05f);
                    for (int i = 0; i < steps; i++) {
                        float u = (i + 0.5f) / steps;
                        int qx = (int) (ax + (bx - ax) * u);
                        int qy = (int) (ay + (by - ay) * u);
                        if (qx >= 0 && qy >= 0 && qx < width && qy < height) {
                            float far = d + (d2 - d) * u;
                            float bright = share * TornadoMath.max(signal(age, far), signal(age2, far));
                            if (bright > 1f) {
                                int at = LAYERS * (qy * width + qx);
                                gpu.atomicAdd(light, at + 1, (int) (bright * red));
                                gpu.atomicAdd(light, at + 2, (int) (bright * green));
                                gpu.atomicAdd(light, at + 3, (int) (bright * blue));
                            }
                        }
                    }
                }
            }
        }
    }

    /** The picture at a quarter of the size, one value for each thread. */
    static void shrink(KernelContext gpu, IntArray light, FloatArray small, int width, int smallWidth, int smallHeight) {
        int id = gpu.globalIdx;
        if (id < LAYERS * smallWidth * smallHeight) {
            int pixel = id / LAYERS;
            int layer = id - pixel * LAYERS;
            int y = pixel / smallWidth;
            int x = pixel - y * smallWidth;
            float sum = 0f;
            for (int dy = 0; dy < SMALL; dy++) {
                for (int dx = 0; dx < SMALL; dx++) {
                    sum += light.get(LAYERS * ((y * SMALL + dy) * width + x * SMALL + dx) + layer);
                }
            }
            small.set(id, sum / (256f * SMALL * SMALL));
        }
    }

    /** Blurs in one direction. */
    static void glow(KernelContext gpu, FloatArray from, FloatArray to, int down, int smallWidth, int smallHeight) {
        int id = gpu.globalIdx;
        if (id < LAYERS * smallWidth * smallHeight) {
            int pixel = id / LAYERS;
            int layer = id - pixel * LAYERS;
            int y = pixel / smallWidth;
            int x = pixel - y * smallWidth;
            float sum = 0f;
            float all = 0f;
            for (int i = -GLOW; i <= GLOW; i++) {
                int px = down == 0 ? x + i : x;
                int py = down == 0 ? y : y + i;
                float weight = 1f / (1f + 0.4f * i * i) + 0.03f;
                all += weight;
                if (px >= 0 && px < smallWidth && py >= 0 && py < smallHeight) {
                    sum += weight * from.get(LAYERS * (py * smallWidth + px) + layer);
                }
            }
            to.set(id, sum / all);
        }
    }

    static float soft(FloatArray small, float x, float y, int layer, int smallWidth, int smallHeight) {
        float sx = TornadoMath.max(0f, TornadoMath.min(x / SMALL - 0.5f, smallWidth - 1.01f));
        float sy = TornadoMath.max(0f, TornadoMath.min(y / SMALL - 0.5f, smallHeight - 1.01f));
        int left = (int) sx;
        int top = (int) sy;
        float fx = sx - left;
        float fy = sy - top;
        int at = LAYERS * (top * smallWidth + left) + layer;
        int below = at + LAYERS * smallWidth;
        return small.get(at) * (1f - fx) * (1f - fy) + small.get(at + LAYERS) * fx * (1f - fy) + small.get(below) * (1f - fx) * fy + small.get(below + LAYERS) * fx * fy;
    }

    static void develop(KernelContext gpu, IntArray light, FloatArray small, IntArray picture, int width, int height) {
        int id = gpu.globalIdx;
        if (id < width * height) {
            int y = id / width;
            int x = id - y * width;
            int smallWidth = width / SMALL;
            int smallHeight = height / SMALL;
            float rest = light.get(LAYERS * id) / 256f * 0.6f + 0.4f * soft(small, x + 0.5f, y + 0.5f, 0, smallWidth, smallHeight);
            rest = rest / (9f + rest); // the deep parts must not get white
            rest = rest * TornadoMath.sqrt(rest);
            float red = light.get(LAYERS * id + 1) / 256f + 0.5f * soft(small, x + 0.5f, y + 0.5f, 1, smallWidth, smallHeight);
            float green = light.get(LAYERS * id + 2) / 256f + 0.5f * soft(small, x + 0.5f, y + 0.5f, 2, smallWidth, smallHeight);
            float blue = light.get(LAYERS * id + 3) / 256f + 0.5f * soft(small, x + 0.5f, y + 0.5f, 3, smallWidth, smallHeight);
            // all three get darker together, or many lines on top of each other would turn white
            float most = TornadoMath.max(red, TornadoMath.max(green, blue));
            float less = 1f / (1f + 0.55f * most);
            float white = most * less * most * less * 0.10f;
            red = red * less + white + 0.085f * rest + 0.0004f;
            green = green * less + white + 0.23f * rest + 0.0007f;
            blue = blue * less + white + 0.52f * rest + 0.0016f;
            int h = (x * 374761393 + y * 668265263) * 1274126177;
            float grain = (((h ^ (h >>> 16)) & 0xffff) / 65536f - 0.5f) * 0.008f; // or dark parts would show steps
            int r8 = (int) (255f * TornadoMath.max(0f, TornadoMath.min(1f, TornadoMath.sqrt(1f - TornadoMath.exp(-red)) + grain)));
            int g8 = (int) (255f * TornadoMath.max(0f, TornadoMath.min(1f, TornadoMath.sqrt(1f - TornadoMath.exp(-green)) + grain)));
            int b8 = (int) (255f * TornadoMath.max(0f, TornadoMath.min(1f, TornadoMath.sqrt(1f - TornadoMath.exp(-blue)) + grain)));
            picture.set(id, 0xff000000 | b8 << 16 | g8 << 8 | r8);
        }
    }
}
