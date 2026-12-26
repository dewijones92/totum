"""Which piece of each recording sounds most like its animal, and what the listener calls the finished sound."""
import csv,sys,tempfile
from pathlib import Path
import numpy as np, torch
sys.path[:0]=["tools/kids-sounds","tools/kids-voices"]
import make, sound
from transformers import ASTFeatureExtractor, ASTForAudioClassification
N="MIT/ast-finetuned-audioset-10-10-0.4593"
F=ASTFeatureExtractor.from_pretrained(N); M=ASTForAudioClassification.from_pretrained(N).eval(); L=M.config.id2label
W=dict(cow=("Moo","Cattle, bovinae"),sheep=("Bleat","Sheep","Goat"),pig=("Oink","Pig"),hen=("Cluck","Chicken, rooster"),duck=("Quack","Duck"),cat=("Meow","Cat"),dog=("Bark","Dog","Bow-wow"))
def hears(x48):
    x=np.interp(np.arange(0,len(x48),3),np.arange(len(x48)),x48).astype(np.float32)
    with torch.no_grad(): p=torch.sigmoid(M(**F(x,sampling_rate=16000,return_tensors="pt")).logits[0]).numpy()
    return p
def top(p): return ", ".join(f"{L[i]} {p[i]:.2f}" for i in p.argsort()[::-1][:5])
rows=list(csv.DictReader(open("extra.tsv",encoding="utf-8"),delimiter="\t")); out=Path(sys.argv[1]); out.mkdir()
ids={v:k for k,v in L.items()}
with tempfile.TemporaryDirectory() as d:
    for nth,r in enumerate(rows):
        x=sound.read(make.fetched(r,d)); mine=[ids[w] for w in W[r["id"]] if w in ids]
        print("##",r["id"],r["start_ms"],r["author"],f"{len(x)/48000:.2f}s whole:")
        s,ms=(int(r['start_ms']),int(r['ms'])) if int(r['ms']) else sorted(best,reverse=True)[0][1:]
        f=out/(f"{r['id']}-{r['start_ms']}.ogg"); sound.finish(x[s*48:(s+ms)*48],f,sound.LOUDNESS-6); print("   made:",sound.facts(f),top(hears(sound.read(f)))); y=sound.read(f); print("   as loud as a word:",top(hears(y*(10**(-3/20)/np.abs(y).max()))))
