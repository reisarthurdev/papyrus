"""Converte dicionario-aberto.tsv.gz no formato binário lido direto do APK (DictAsset.kt).

Layout (big-endian):
  int  MAGIC 'PDA1'
  int  tamanho do dicionário-semente do zlib + bytes (amostra de verbetes: blocos pequenos comprimem quase como o arquivo inteiro)
  int  blocos
  por bloco: u16 tamanho + bytes UTF-8 da 1ª chave (fold), int offset, int tamanho
  blocos: zlib (com o dicionário-semente) de linhas "palavra<TAB>definição\n" em UTF-8
Entradas ordenadas pela chave sem acento (ordem UTF-16, igual a String.compareTo do Kotlin).
"""
import gzip, struct, sys, unicodedata, zlib

src, dst = sys.argv[1], sys.argv[2]
BLOCK = 256

def fold(s):
    s = unicodedata.normalize("NFD", s.lower())
    return "".join(c for c in s if unicodedata.category(c) != "Mn").strip()

rows = []
with gzip.open(src, "rt", encoding="utf-8", newline="") as f:
    for i, line in enumerate(f):
        # só "\n" separa verbetes; "\r" e outros controles soltos dentro da definição são descartados
        line = line.rstrip("\n").replace("\r", "")
        tab = line.find("\t")
        if tab <= 0:
            # quebra de linha dentro da definição: a continuação pertence ao verbete anterior
            if rows and line.strip():
                k, j, w, d = rows[-1]
                rows[-1] = (k, j, w, d + line)
            continue
        w, d = line[:tab].strip(), line[tab + 1:]
        if not w or not d.strip():
            continue
        rows.append((fold(w).encode("utf-16-be"), i, w, d))
rows.sort(key=lambda r: (r[0], r[1]))

import random
random.seed(7)
sample = random.sample(rows, 600)
zdict = "\n".join(w + "\t" + d for _, _, w, d in sample).encode("utf-8")[-32768:]

def u(s):
    b = s.encode("utf-8")
    return b

blocks, index = [], []
for start in range(0, len(rows), BLOCK):
    chunk = rows[start:start + BLOCK]
    raw = bytearray()
    for key, _, w, d in chunk:
        assert "\t" not in w and "\n" not in w and "\n" not in d
        raw += u(w) + b"\t" + u(d) + b"\n"
    c = zlib.compressobj(9, zdict=zdict)
    blocks.append(c.compress(bytes(raw)) + c.flush())
    index.append(chunk[0][0].decode("utf-16-be"))

header = bytearray(struct.pack(">ii", 0x50444131, len(zdict)) + zdict + struct.pack(">i", len(blocks)))
header_len = len(header) + sum(2 + len(u(k)) + 8 for k in index)
off = header_len
for k, b in zip(index, blocks):
    kb = u(k)
    header += struct.pack(">H", len(kb)) + kb + struct.pack(">ii", off, len(b))
    off += len(b)
assert len(header) == header_len
with open(dst, "wb") as f:
    f.write(header)
    for b in blocks:
        f.write(b)
print(len(rows), "verbetes,", len(blocks), "blocos,", off, "bytes")
