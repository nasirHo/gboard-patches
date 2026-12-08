"""Generate zh_TW double-pinyin ForwardTokenDictionary files.

Maps every double-pinyin key of a zh_CN scheme to the zh_TW (Zhuyin) token that the
zh_TW full-pinyin dictionary assigns to the same syllable, plus tone-suffixed variants.
usage: gen_tw_shuangpin.py <hmmpack dir> <out dir>
"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import ftd

SCHEMES = ["abc", "flypy", "jiajia", "ms", "ziguang", "ziranma"]

def main(H, out):
    os.makedirs(out, exist_ok=True)
    cn = ftd.read(f"{H}/zh_CN/pinyin_token_v_3"); r = cn["tables"][0][2]
    code2syl = {r[i] & 0xFFFF: k for i, k in enumerate(cn["keys"])}
    tw = ftd.read(f"{H}/zh_TW/pinyin_token"); tr = tw["tables"][0][2]
    twmap = {k: (tr[i] & 0xFFFF, tr[i] >> 16) for i, k in enumerate(tw["keys"])}
    for s in SCHEMES:
        sp = ftd.read(f"{H}/zh_CN/tokens_shuangpin_{s}"); sr = sp["tables"][0][2]
        entries = {"<unused_token>": twmap["<unused_token>"]}
        dropped = 0
        for k in sp["keys"]:
            if k == "<unused_token>": continue
            syl = code2syl.get(sr[sp["keys"].index(k)] & 0xFFFF)
            if syl not in twmap:
                dropped += 1; continue
            for suffix in [""] + list("12345"):
                tk = syl + suffix
                if tk not in twmap: continue
                entries[k + suffix] = twmap[tk]
        data = ftd.build(entries, tw["meta"])
        path = f"{out}/zh_tw_shuangpin_{s}_token"
        open(path, "wb").write(data)
        # Self-check by re-reading.
        chk = ftd.read(path); cr = chk["tables"][0][2]
        assert {k: (cr[i] & 0xFFFF, cr[i] >> 16) for i, k in enumerate(chk["keys"])} == entries
        print(f"{s:8} keys={len(entries):5} bytes={len(data):6} dropped(non-syllable)={dropped}")

if __name__ == "__main__":
    main(*sys.argv[1:3])
