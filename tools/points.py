"""Unpacks the published skeletons for Shapes.java. Usage: points.py skeletons.parquet folder"""
import os, sys
import numpy as np, pyarrow.parquet as pq

f = pq.ParquetFile(sys.argv[1])
os.makedirs(sys.argv[2], exist_ok=True)
meta = f.metadata.metadata
with open(sys.argv[2] + '/somas.txt', 'w') as out:
    for k, v in meta.items():
        if k.endswith(b':soma') and v.isdigit():
            out.write(k.decode().split(':')[0] + ' ' + v.decode() + '\n')
files = {c: open(f'{sys.argv[2]}/{c}.bin', 'wb') for c in ('neuron', 'node_id', 'parent_id', 'x', 'y', 'z')}
for g in range(f.metadata.num_row_groups):
    for c, to in files.items():
        a = f.read_row_group(g, columns=[c])[c].combine_chunks().to_numpy()
        a.astype('<i8' if c == 'neuron' else '<f4' if c in 'xyz' else '<i4').tofile(to)
    print('part', g + 1, 'of', f.metadata.num_row_groups, flush=True)
