import sys, re, subprocess, time
import xml.etree.ElementTree as ET
# usage: tapt.py "Text" [nth]  -> taps the centre of the nth (default first) node whose text/content-desc equals Text
A = "/home/ubuntu/Cashier/.android-sdk/platform-tools/adb"
want = sys.argv[1]; nth = int(sys.argv[2]) if len(sys.argv) > 2 else 0
for attempt in range(3):
    x = subprocess.run([A, "exec-out", "uiautomator", "dump", "/dev/tty"], capture_output=True, text=True).stdout
    x = x[x.find("<?xml"):x.rfind("</hierarchy>") + len("</hierarchy>")]
    hits = []
    try:
        for n in ET.fromstring(x).iter("node"):
            if want in (n.get("text"), n.get("content-desc")):
                a, b, c, e = map(int, re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get("bounds")).groups())
                hits.append(((a + c) // 2, (b + e) // 2))
    except ET.ParseError:
        pass
    if len(hits) > nth:
        subprocess.run([A, "shell", "input", "tap", str(hits[nth][0]), str(hits[nth][1])])
        print("tapped", want, hits[nth]); sys.exit(0)
    time.sleep(1)
print("NOT FOUND", want); sys.exit(1)
