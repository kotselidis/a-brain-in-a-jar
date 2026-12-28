# A Brain in a JAR

Every neuron in the brain of a fruit fly, 138,639 of them with 15 million connections, live on the GPU in one Java process. Give the fly sugar and watch the signal travel until the neuron that moves its mouth fires. Add something bitter, and it refuses.

![The brain while the fly tastes sugar](media/sugar.jpg)

| | |
|---|---|
| ![Sugar and something bitter: the mouth stays in](media/bitter.jpg) | ![Touched antennae: the signal reaches the cleaning neurons](media/antennae.jpg) |
| Sugar and something bitter: it refuses | Touch the antennae: it wants to clean them |

Drag to turn the brain, and scroll to come closer. Every line is a branch of a real neuron.

![Close to the neurons that taste](media/close.jpg)

## Run it

You need a Mac with Apple silicon. With [JBang](https://www.jbang.dev), without cloning anything:

```bash
jbang brain@kotselidis/a-brain-in-a-jar
```

When it is ready, the terminal says so: open http://localhost:8130. The first start downloads the brain, 167 MB, into `~/.cache/brain-in-a-jar`. JBang fetches JDK 25 if you do not have it, and TornadoVM comes from Maven Central.

To end it, close the page: a few seconds later the server stops too. Ctrl+C in the terminal works as well, and `KEEP=true` keeps the server running without a page.

Or from a clone, with [SDKMAN](https://sdkman.io) for Java and JBang:

```bash
git clone https://github.com/kotselidis/a-brain-in-a-jar && cd a-brain-in-a-jar
sdk env install
jbang brain
```

`./run.sh` builds with Maven instead, and runs the tests. `PORT` changes the port, `DATA` the folder of the brain, and `GPU_MEMORY` how much memory the GPU may use at most (8GB).

## What is real

- **The wiring and the shapes** come from a real fly. Small twigs are left out of the picture, not out of the calculation.
- **The neurons** follow the model of Shiu et al.: they add up what they hear, forget it slowly, and fire above a threshold. It leaves out much of what a living brain does.
- **The fly's head** and the sentences are our reading of a few neurons: MN9, which moves the mouth, and aDN1 and aDN2, which make the fly clean its antennae.
- **How fast the light runs** along the branches is chosen for the eye.

## Credits

- Model, lists of neurons and wiring table: Shiu et al., *A Drosophila computational brain model reveals sensorimotor processing*, Nature 2024. [MIT](https://github.com/philshiu/Drosophila_brain_model)
- Wiring: Dorkenwald et al., *Neuronal wiring diagram of an adult brain*, Nature 2024, and the FlyWire consortium. [CC BY 4.0](https://zenodo.org/records/10676866)
- Shapes, simplified here: Schlegel et al., *Whole-brain annotation and multi-connectome cell typing of Drosophila*, Nature 2024. [CC BY 4.0](https://zenodo.org/records/10877326)

## Make the brain yourself

The files in the [release](https://github.com/kotselidis/a-brain-in-a-jar/releases/tag/data-1) are made from `Connectivity_783.parquet` and `Completeness_783.csv` of [Drosophila_brain_model](https://github.com/philshiu/Drosophila_brain_model), and `sk_lod1_783_healed_ds2.parquet` (5.4 GB) from [Zenodo](https://zenodo.org/records/10877326). With Python, pandas and pyarrow:

```bash
python tools/wiring.py Connectivity_783.parquet Completeness_783.csv wiring.bin
python tools/points.py sk_lod1_783_healed_ds2.parquet points
java -Xmx16g tools/Shapes.java points wiring.bin shapes.bin 16 0.6
```
