"""Java dependency review, not deslop-please. Consume JDK jdeps; no lint allowlists.
Class/package SCCs are facts about bytecode references, not proof of a design defect.
Getter-use counts are review candidates, not semantic field-leak diagnostics.
"""
from pathlib import Path
import json,re,sys
from collections import defaultdict,Counter
root=Path(__file__).resolve().parents[2]
phase=sys.argv[1] if len(sys.argv)>1 else 'before'
folder=root/'outputs/structure-audit-20261128'
raw=(folder/f'jdeps-{phase}.txt').read_bytes()
text=raw.decode('utf-16') if raw.startswith((b'\xff\xfe',b'\xfe\xff')) else raw.decode('utf-8-sig')
sources={}
for module in ('core','app'):
 for path in (root/module/'src/main/java').rglob('*.java'):
  s=path.read_text(encoding='utf-8-sig')
  pkg=re.search(r'^package\s+([\w.]+);',s,re.M)
  if pkg:sources[pkg[1]+'.'+path.stem]=(module,path,s)
edges=set()
for a,b in re.findall(r'^\s*(com\.vjstb\.[\w.$]+)\s+->\s+(com\.vjstb\.[\w.$]+)',text,re.M):
 a=a.split('$')[0];b=b.split('$')[0]
 if a in sources and b in sources and a!=b:edges.add((a,b))
def components(edges):
 graph=defaultdict(set)
 for a,b in edges:graph[a].add(b);graph[b]
 number={};low={};stack=[];active=set();out=[]
 def visit(v):
  number[v]=low[v]=len(number);stack.append(v);active.add(v)
  for w in sorted(graph[v]):
   if w not in number:visit(w);low[v]=min(low[v],low[w])
   elif w in active:low[v]=min(low[v],number[w])
  if low[v]==number[v]:
   part=[]
   while True:
    w=stack.pop();active.remove(w);part.append(w)
    if w==v:break
   if len(part)>1:out.append(sorted(part))
 for v in sorted(graph):
  if v not in number:visit(v)
 return sorted(out,key=lambda s:(-len(s),s))
packages={(a.rsplit('.',1)[0],b.rsplit('.',1)[0]) for a,b in edges if a.rsplit('.',1)[0]!=b.rsplit('.',1)[0]}
fanout=Counter(a for a,b in edges);fanin=Counter(b for a,b in edges)
references=[]
for a,(mod,p,s) in sources.items():
 for accessor in ('getWorkspace','getStore','getLibraryStore','preparePendingSave','awaitPendingSave'):
  count=len(re.findall(r'\.'+accessor+r'\s*\(',s))
  if count:references.append({'class':a,'accessor':accessor,'occurrences':count,'file':p.relative_to(root).as_posix()})
out={'method':'JDK jdeps bytecode references; getter counts use source text and require manual review','sourceFiles':len(sources),'classEdges':len(edges),'mavenEdges':sorted({sources[a][0]+' -> '+sources[b][0] for a,b in edges if sources[a][0]!=sources[b][0]}),'packageCycles':components(packages),'classCycles':components(edges),'edges':sorted(edges),'largestFiles':[{'class':a,'lines':len(s.splitlines()),'fanin':fanin[a],'fanout':fanout[a]} for a,(m,p,s) in sorted(sources.items(),key=lambda t:-len(t[1][2].splitlines()))[:15]],'encapsulationCandidates':references}
(folder/f'java-{phase}.json').write_text(json.dumps(out,ensure_ascii=False,indent=2),encoding='utf-8')
print(json.dumps({k:v for k,v in out.items() if k not in ('edges','encapsulationCandidates','classCycles')},indent=2))
print('CLASS SCC SIZES', [len(x) for x in out['classCycles']])
for c in out['classCycles']:
 if len(c)<15:print('CYCLE', c)

if phase == 'after':
 prefix='com.vjstb.ledscheme.'
 contract=prefix+'theme.schema.ThemeContract'
 codec=prefix+'theme.ThemeCodec';net=prefix+'net.NetCodec'
 storage=prefix+'theme.ThemeLibrary';factory=prefix+'theme.BuiltInThemes'
 assert {contract,codec,net,storage,factory}.issubset(sources), 'Required boundary classes missing'
 assert not any(a==contract for a,b in edges), 'Format vocabulary depends on project implementation'
 assert not any(a==net and b.startswith(prefix+'theme.') and b!=contract for a,b in edges), 'Node codec depends on theme implementation'
 assert not any(a==codec and b in (storage,factory) for a,b in edges), 'Document codec depends on persistence or factories'
 assert not any({net,codec,storage,factory,contract}.intersection(c) for c in out['classCycles']), 'Theme boundary cycle returned'
 print('THEME BOUNDARY CHECKS PASS (other cycles remain reported)')
