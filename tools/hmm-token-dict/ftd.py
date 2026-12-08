"""Reader/writer for Gboard HMM ForwardTokenDictionary files."""
import struct, marisa_trie

NAME = b"ForwardTokenDictionary"

def _pad(buf):
    buf += b"\0" * (-len(buf) % 8)
    return buf

def _pack(vals, w):
    x = 0
    for i, v in enumerate(vals):
        assert 0 <= v < (1 << w), (v, w)
        x |= v << (i * w)
    nb = (len(vals) * w + 7) // 8
    return x.to_bytes(nb, "little") if nb else b""

def read(path):
    b = open(path, "rb").read()
    assert b[4:4 + len(NAME)] == NAME
    size = struct.unpack_from("<Q", b, 0x20)[0]
    trie = marisa_trie.Trie(); trie.frombytes(b[0x30:0x30 + size])
    o = 0x30 + size
    mlen = struct.unpack_from("<I", b, o)[0]; meta = b[o + 4:o + 4 + mlen]
    o = (o + 4 + mlen + 7) // 8 * 8
    tables = []
    while o + 8 <= len(b):
        cnt, w = struct.unpack_from("<II", b, o)
        nb = (cnt * w + 7) // 8
        if w > 32 or o + 8 + nb > len(b) or (tables and w and cnt != tables[0][0]):
            break  # zh_CN files carry extra trailing sections we don't need
        x = int.from_bytes(b[o + 8:o + 8 + nb], "little")
        tables.append((cnt, w, [(x >> (i * w)) & ((1 << w) - 1) for i in range(cnt)]))
        o = (o + 8 + nb + 7) // 8 * 8
    keys = [trie.restore_key(i) for i in range(len(trie))]
    return dict(keys=keys, meta=meta, tables=tables, raw=b)

def build(entries, meta, scores=None):
    """entries: {key: (token_code, flags)}; several keys may share a token code.
    scores: optional {key: byte} (table T2); omitted like the zh_TW files when None."""
    trie = marisa_trie.Trie(list(entries), order=marisa_trie.LABEL_ORDER)
    n = len(trie)
    keys = [trie.restore_key(i) for i in range(n)]
    codes = [entries[k][0] for k in keys]
    canon = {}  # token code -> largest key id using it (what Gboard's own files store)
    for i, c in enumerate(codes):
        canon[c] = i
    recs = [(entries[k][1] << 16) | entries[k][0] for k in keys]
    order = sorted(range(n), key=lambda i: codes[i])
    tb = trie.tobytes()
    out = bytearray(struct.pack("<I", len(NAME)) + NAME)
    out = _pad(out)
    out += struct.pack("<QQ", len(tb), 0) + tb
    out = _pad(out)
    out += struct.pack("<I", len(meta)) + meta
    out = _pad(out)
    def table(vals, w):
        nonlocal out
        out += struct.pack("<II", len(vals) if w else 0, w) + _pack(vals, w) if w else struct.pack("<II", 0, 0)
        out = _pad(out)
    table(recs, 26)
    if scores is None: table([], 0)
    else: table([scores[k] for k in keys], 8)
    table([len(k.encode()) for k in keys], 4)
    table([codes[i] for i in order], 16)
    table([canon[codes[i]] for i in order], max(1, (n - 1).bit_length()))
    table([], 0)
    return bytes(out)
