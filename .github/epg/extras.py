#!/usr/bin/env python3
"""Small guides with only the channels used, taken as they are from the big public guides (each downloaded once).

extras.py OUT_FOLDER [PREVIOUS_FOLDER]      uk.txt -> uk.xml.gz, football.txt -> football.xml.gz, extras.txt -> extras.xml.gz
A big guide that does not answer: its channels keep what the previous file had for them.
"""
import collections, copy, datetime as dt, gzip, io, os, sys, time, urllib.request
import xml.etree.ElementTree as ET
from grab import HEAD

LISTS = ("uk", "football", "extras")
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
    lists = {k: list(dict.fromkeys(l.rstrip("\r\n") for l in open(os.path.join(HERE, k + ".txt"), encoding="utf-8") if l.strip() and not l.startswith("#"))) for k in LISTS}
    ids = list(dict.fromkeys(i for l in lists.values() for i in l))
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
    for k, l in lists.items() if down and previous else ():
        old = os.path.join(previous, k + ".xml.gz")
        if not os.path.exists(old):
            continue
        root = ET.parse(gzip.open(old)).getroot()
        need, wasc = set(l) - set(progs), {e.get("id"): e for e in root.iter("channel")}
        for e in root.iter("programme"):
            i = e.get("channel")
            if i in need and when(e.get("stop") or e.get("start")) >= since:
                progs.setdefault(i, {})[e.get("start")], src[i] = e, "previous"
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
    for k, l in lists.items():
        tv = ET.Element("tv", {"generator-info-name": "Elite TV " + k})
        l = [i for i in l if i in progs]
        for i in l:
            c = chans.get(i)
            if c is None:
                c = ET.Element("channel", id=i)
                ET.SubElement(c, "display-name").text = i
            c.tail = "\n"
            tv.append(c)
        for i in l:
            for st in sorted(progs[i], key=when):
                progs[i][st].tail = "\n"
                tv.append(progs[i][st])
        f = os.path.join(out, k + ".xml.gz")
        with gzip.open(f, "wb", 9) as z:
            z.write(ET.tostring(tv, encoding="utf-8", xml_declaration=True))
        print(f"{k}.xml.gz: {len(l)} channels, {sum(len(progs[i]) for i in l)} programmes, {os.path.getsize(f) / 1e6:.2f} MB")


if __name__ == "__main__":
    main(*sys.argv[1:3])
