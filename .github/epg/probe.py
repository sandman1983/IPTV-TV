import collections,concurrent.futures as cf,datetime as dt,json,re,urllib.request,urllib.parse,sys,os
sys.path.insert(0,os.path.dirname(os.path.abspath(__file__)))
from grab import size
H={"User-Agent":"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36","Accept":"*/*","Accept-Language":"fr"}
def g(u,n=None):
    try:
        with urllib.request.urlopen(urllib.request.Request(u,headers=H),timeout=40) as r: return r.read(n) if n else r.read()
    except Exception as e: return ("ERR %s"%e).encode()
now=dt.datetime.now(dt.timezone.utc)
ids=[re.findall(r"blue:(\d+)",l) for l in open('.github/epg/france.txt') if l[0]!='#']
ids=[x for y in ids for x in y]
def blue(i):
    b=g(f"https://services.sg101.prd.sctv.ch/catalog/tv/channels/list/(ids={i};start={now:%Y%m%d}0000;end={now+dt.timedelta(2):%Y%m%d}0000;level=normal)")
    try: return i,json.loads(b)
    except Exception: return i,b[:100]
gen=collections.defaultdict(collections.Counter); ex=collections.Counter(); shp=collections.Counter()
print("## BLUE")
with cf.ThreadPoolExecutor(8) as p:
  for i,d in p.map(blue,ids):
    if not isinstance(d,dict): print(i,d); continue
    n=0;se=0;im=0
    for c in d["Nodes"].get("Items",[]):
      for x in (c["Content"].get("Nodes") or {}).get("Items",[]):
        n+=1; C=x["Content"]; se+=bool((C.get("Series") or {}).get("Season"))
        for r in x.get("Relations",[]):
          if r.get("Role")=="Genre" : gen[r["TargetIdentifier"]][C["Description"].get("Title","")]+=1
        for q in (C.get("Nodes") or {}).get("Items",[]):
          if q.get("Kind")=="Image": shp[(q["Role"],q.get("Shape"),q.get("HasTitle",False))]+=1; im=1
    print(i,n,se,im,end="; ")
print("\n## IMG",shp.most_common(30))
print("## GENRES")
for k,v in sorted(gen.items()): print(k,sum(v.values()),[t for t,_ in v.most_common(7)])
print("## SITE JS")
seen=set(); todo=["https://tv.blue.ch/fr/tv-guide","https://tv.blue.ch/"]
while todo and len(seen)<250:
    u=todo.pop(0)
    if u in seen: continue
    seen.add(u); s=g(u).decode("utf-8","replace")
    if len(seen)<4: print(u,len(s),s[:200].replace("\n"," "))
    for m in re.findall(r"""["'(]([^"'() ]+?\.(?:js|json))["')?]""",s):
        v=urllib.parse.urljoin(u if u.startswith("http") else "https://tv.blue.ch/",m)
        if "blue.ch" in v and v not in seen: todo.append(v)
    for m in list(re.finditer(r"400\.412|400412|Film historique|Reportage",s))[:3]: print("HIT",u,s[max(0,m.start()-300):m.start()+500].replace("\n"," "))
print("files",len(seen))
print("## SFR")
for d in range(4):
    b=g(f"https://static-cdn.tv.sfr.net/data/epg/gen8/guide_web_{now+dt.timedelta(d):%Y%m%d}.json")
    try: e=json.loads(b)["epg"]
    except Exception as x: print(d,b[:80],x); continue
    for l in open('.github/epg/france.txt'):
        m=re.match(r"sfr:(\d+) \| (.*)",l)
        if m:
            q=e.get(m[1]) or []; print(m[2],len(q),sum(bool(y.get("seasonNumber")) for y in q),end="; ")
    print()
    if d==1:
        for c in ("191","49","1290","4068"):
            for y in (e.get(c) or [])[8:10]:
                print(json.dumps(y,ensure_ascii=False)[:1500])
                for im in y.get("images",[]): print(im, size(g(im["url"].replace("http:","https:"),200000)))
print("## TELENET")
W={"launehd","ladeuxhd","latrois","rtltvihd","clubrtlhd","plugrtl"}
for d in range(4):
    b=g(f"https://staticqbr-prod-be.gnp.cloud.telenet.tv/eng/web/epg-service-lite/be/fr/events/segments/{now+dt.timedelta(d):%Y%m%d}180000")
    try: e=json.loads(b)["entries"]
    except Exception as x: print(d,b[:100],x); continue
    for c in e:
        if c["channelId"] in W:
            ev=c.get("events",[]); print(d,c["channelId"],len(ev))
            if d==1:
                for v in ev[:3]:
                    print(json.dumps(v,ensure_ascii=False)); print(g(f"https://spark-prod-be.gnp.cloud.telenet.tv/eng/web/linear-service/v2/replayEvent/{v['id']}?returnLinearContent=true&language=fr").decode()[:1600])
                    for t in ("episodeStill","posterTile"):
                        z=g(f"https://staticqbr-prod-be.gnp.cloud.telenet.tv/image-service/intent/{v['id']}/{t}",200000); print(t,size(z),z[:12])
