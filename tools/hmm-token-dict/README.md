# HMM ForwardTokenDictionary tools

`ftd.py` reads/writes Gboard's HMM `ForwardTokenDictionary` files (verified byte-exact
against the stock zh_TW and zh_CN files). `gen_tw_shuangpin.py` builds zh_TW double-pinyin
token dictionaries from the public HMM language packs.

    pip install marisa-trie
    # packs: https://www.gstatic.com/android/keyboard/hmmpack/2025090313/metadata_2025090313.json
    python gen_tw_shuangpin.py <dir containing zh_CN/ and zh_TW/ unzipped packs> \
        ../../patches/src/main/resources/gboard/shuangpin/

After regenerating, bump `DATA_VERSION` in
`extensions/extension/src/main/java/app/template/extension/gboard/TraditionalShuangpinPatch.java`
so devices re-copy the dictionaries.

## File format
    u32 22, "ForwardTokenDictionary", pad8
    u64 trie_size, u64 0, marisa trie (LABEL_ORDER), pad8
    u32 len, ForwardTokenDictionaryMetaData proto, pad8
    tables, each: u32 count, u32 bit_width, little-endian bit-packed values, pad8
      T1 26b  per key id: token code (low 16, 0xE000+token) | flags << 16
              flags: 0x20 bare initial, 0x80 complete syllable, 0x200 extendable syllable
      T2 8b   per key score (zh_CN only; empty table in zh_TW)
      T3 4b   key length in UTF-8 bytes
      T4 16b  all token codes, sorted
      T5 ⌈log2 n⌉b  for each T4 entry: largest key id carrying that code
      (empty table)
