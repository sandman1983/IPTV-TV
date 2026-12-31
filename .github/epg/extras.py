#!/usr/bin/env python3
"""Small guide with only the channels of extras.txt, taken as they are from the big public guides.

extras.py OUT.xml.gz [PREVIOUS.xml.gz]
A big guide that does not answer: its channels keep what the previous file had for them.
"""
import collections, copy, datetime as dt, gzip, io, os, sys, time, urllib.request
import xml.etree.ElementTree as ET
from grab import HEAD

HERE = os.path.dirname(os.path.abspath(__file__))
SHARE = "https://epgshare01.online/epgshare01/epg_ripper_{}.xml.gz"
# In this order: an ID found in two guides comes from the first one.
SOURCES = [("dobleM", "https://raw.githubusercontent.com/davidmuma/EPG_dobleM/master/guiafanart.xml.gz")] + \
          [(x, SHARE.format(x)) for x in ("UK1", "FR1", "BE2", "CH1", "DE1", "NL1", "BEIN1", "HK1")]


def download(url):
    for n in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": HEAD["User-Agent"], "Accept": "*/*"}), timeout=180) as r:
                return r.read()
        except Exception as e:
            print(f"failed: {url}: {e}", flush=True)
            time.sleep(5 * (n + 1))
    return None


def when(s):
    """XMLTV time -> UTC, for comparing."""
    s = (s or "").strip()
    t = dt.datetime.strptime(s[:14].ljust(14, "0"), "%Y%m%d%H%M%S")
    z = s[14:].strip()
    if len(z) == 5 and z[0] in "+-":
        t -= dt.timedelta(hours=int(z[1:3]), minutes=int(z[3:5])) * (1 if z[0] == "+" else -1)
    return t


def pick(body, want, since):
    """Channels and programmes of one guide, only for the wanted IDs."""
    f = gzip.open(io.BytesIO(body)) if body[:2] == b"\x1f\x8b" else io.BytesIO(body)
    chans, progs, names, root = {}, collections.defaultdict(dict), set(), None
    for ev, e in ET.iterparse(f, events=("start", "end")):
        if root is None:
            root = e
        elif ev == "end" and e.tag == "channel":
            i = e.get("id") or ""
            names.add(i)
            if i in want and i not in chans:
                chans[i] = copy.deepcopy(e)
            root.clear()
        elif ev == "end" and e.tag == "programme":
            i = e.get("channel") or ""
            try:
                if i in want and when(e.get("stop") or e.get("start")) >= since:
                    progs[i][e.get("start")] = copy.deepcopy(e)
            except ValueError:
                pass
            root.clear()
    return chans, progs, names


def main(out, previous=None):
    ids = list(dict.fromkeys(l.rstrip("\r\n") for l in open(os.path.join(HERE, "extras.txt"), encoding="utf-8") if l.strip() and not l.startswith("#")))
    since = dt.datetime.now(dt.timezone.utc).replace(tzinfo=None) - dt.timedelta(hours=26)      # yesterday stays: for the replay
    chans, progs, src, down, names = {}, {}, {}, [], {}
    for name, url in SOURCES:
        body, got = download(url), None
        if body:
            try:
                got = pick(body, set(ids) - set(progs), since)
            except Exception as e:
                print(f"{name}: unreadable: {e}")
        if got is None:
            down.append(name)
            continue
        c, p, names[name] = got
        for i, l in p.items():
            if l:
                progs[i], src[i] = l, name
                if i in c:
                    chans[i] = c[i]
        print(f"{name}: {len(body) / 1e6:.1f} MB, {len(names[name])} channels, kept {len(p)}", flush=True)
    if down and previous and os.path.exists(previous):
        root = ET.parse(gzip.open(previous)).getroot()
        was, wasc = collections.defaultdict(dict), {e.get("id"): e for e in root.iter("channel")}
        for e in root.iter("programme"):
            if e.get("channel") in ids and e.get("channel") not in progs and when(e.get("stop") or e.get("start")) >= since:
                was[e.get("channel")][e.get("start")] = e
        for i, l in was.items():
            progs[i], src[i] = l, "previous"
            if i in wasc:
                chans[i] = wasc[i]
    print("not answering:", ", ".join(down) or "none")
    print(f"channels {len(progs)}/{len(ids)}, programmes {sum(map(len, progs.values()))}")
    print("no programmes:")
    for i in ids:
        if i not in progs:
            print("  -", i, "| listed in", ", ".join(n for n, s in names.items() if i in s) or "no guide")
    if len(progs) < len(ids) * 0.4:
        sys.exit("Guide too small: the previous one stays in place.")
    tv = ET.Element("tv", {"generator-info-name": "Elite TV extras 1"})
    for i in ids:
        if i in progs:
            c = chans.get(i)
            if c is None:
                c = ET.Element("channel", id=i)
                ET.SubElement(c, "display-name").text = i
            c.tail = "\n"
            tv.append(c)
    for i in ids:
        for st in sorted(progs.get(i, {}), key=when):
            progs[i][st].tail = "\n"
            tv.append(progs[i][st])
    with gzip.open(out, "wb", 9) as f:
        f.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
    print(f"{out}: {os.path.getsize(out) / 1e6:.2f} MB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
