"""Last touch on a guide, just before it is written: a picture for the hours with nothing on, and their pieces joined.

The pictures are in the pictures folder: another one with the same name takes its place.
"""
import datetime as dt, re
import xml.etree.ElementTree as ET

OURS = "https://raw.githubusercontent.com/sandman1983/IPTV-TV/main/.github/epg/pictures/{}.jpg"
OFF = re.compile(r"(?:Sendepause|Sendeschluss|Geen uitzending|Fin des programmes|Close)\.?$", re.I)
SHOP = re.compile(r"(?:Tele-?shopping|Infomercial|Dauerwerbesendung|T[ée]l[ée]-?achat|Teletienda|Televendas)", re.I)
KIDS = re.compile(r"(?:KiKA|Ketnet|Nick|Disney|Cartoon|Boomerang|Tiji|Piwi|CANAL\.J|Gulli|CBBC|CBeebies|BBC\.Three\./|BabyTV|Toggo|Super\.?RTL|Duck|POP|Tiny|Baby|OUFtivi)", re.I)
LONGEST = dt.timedelta(hours=12)


def when(s):
    t = dt.datetime.strptime(s[:14], "%Y%m%d%H%M%S")
    z = s[14:].strip()
    return t - dt.timedelta(hours=int(z[1:3]), minutes=int(z[3:5])) * (1 if z[0] == "+" else -1) if len(z) == 5 else t


def finish(tv):
    """Changes the guide in place. Gives back (pictures added, pieces joined)."""
    chans, added, gone = {}, 0, []
    for e in tv.iter("programme"):
        chans.setdefault(e.get("channel"), []).append(e)
    for cid, l in chans.items():
        last = None
        for e in sorted(l, key=lambda e: when(e.get("start"))):
            title = (e.findtext("title") or "").strip()
            if last is not None:
                if title == last.findtext("title").strip() and when(e.get("start")) <= when(last.get("stop")) + dt.timedelta(minutes=10) \
                        and when(e.get("stop")) - when(last.get("start")) <= LONGEST:
                    if when(e.get("stop")) > when(last.get("stop")):
                        last.set("stop", e.get("stop"))
                    gone.append(e)
                    continue
                if when(last.get("stop")) > when(e.get("start")) > when(last.get("start")):
                    last.set("stop", e.get("start"))
            off = bool(OFF.match(title))
            if e.find("icon") is None and (off or SHOP.match(title)):
                ET.SubElement(e, "icon", src=OURS.format("shopping" if not off else "night-kids" if KIDS.match(cid) else "night"))
                added += 1
            last = e if off else None
    for e in gone:
        tv.remove(e)
    print(f"nothing on: {added} pictures added, {len(gone)} pieces joined")
    return added, len(gone)
