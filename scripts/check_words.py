#!/usr/bin/env python3
"""Check that every word in web/commands.js exists in the Vosk model vocabulary.

Vosk silently drops unknown words from the phrase list, so a typo would make
a command never work. Usage:
    python3 scripts/check_words.py <model-dir> web/commands.js
"""
import re
import sys

model_dir, commands = sys.argv[1], sys.argv[2]

# The vocabulary is stored inside graph/Gr.fst as plain UTF-8 strings.
data = open(model_dir + "/graph/Gr.fst", "rb").read()
vocab = {m.decode("utf-8") for m in re.findall(rb"(?:[\xd0\xd1][\x80-\xbf]|-)+", data)}

text = open(commands, encoding="utf-8").read()
lists = re.findall(r"(?:phrases|name)\s*:\s*\[(.*?)\]", text, re.S)
words = {w for lst in lists for phrase in re.findall(r'"([^"]*)"', lst) for w in phrase.split()}

missing = sorted(w for w in words if w not in vocab)
if missing:
    print("Words not in the speech model (Bipo will never hear them):")
    for w in missing:
        print("  " + w)
    sys.exit(1)
print(f"OK: all {len(words)} words are known to the model")
