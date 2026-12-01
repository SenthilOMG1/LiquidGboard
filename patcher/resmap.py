#!/usr/bin/env python3
"""aapt2 dump resources <apk> (stdin) -> json {"0x7f170005": {"config": "res/path"}} keyed by resource ID
(names can't be used: stock Gboard ships obfuscated resource names)."""
import json, re, sys
m, cur = {}, None
for line in sys.stdin:
    a = re.match(r'\s+resource (0x[0-9a-f]+) ', line)
    if a: cur = a.group(1); continue
    b = re.match(r'\s+\((.*?)\) \(file\) (res/\S+) type=', line)
    if b and cur: m.setdefault(cur, {})[b.group(1)] = b.group(2)
json.dump(m, open(sys.argv[1], 'w'))
print(f'resmap: {len(m)} file resources')
