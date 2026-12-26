"""Turns the published wiring into one small file. Usage: wiring.py connectivity.parquet completeness.csv out.bin"""
import sys
import numpy as np, pandas as pd

con, comp, out = sys.argv[1:]
ids = pd.read_csv(comp, index_col=0).index.values.astype('<i8')
d = pd.read_parquet(con, columns=['Presynaptic_Index', 'Postsynaptic_Index', 'Excitatory x Connectivity'])
pre, post, w = (d[c].values for c in d.columns)
order = np.lexsort((pre, post))
first = np.zeros(len(ids) + 1, '<i4')
first[1:] = np.cumsum(np.bincount(post, minlength=len(ids)))
with open(out, 'wb') as f:
    np.array([len(ids), len(d)], '<i4').tofile(f)
    ids.tofile(f)
    first.tofile(f)
    pre[order].astype('<i4').tofile(f)
    w[order].astype('<i2').tofile(f)
print(len(ids), 'neurons', len(d), 'connections')
