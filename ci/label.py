import re
import sys
from xml.etree import ElementTree as etree

root = etree.parse(sys.stdin).getroot()
for node in root.iter("node"):
    if any(node.attrib.get(k) in sys.argv[1:] for k in ("text", "content-desc")):
        x, y, right, bottom = map(int, re.findall(r"\d+",node.attrib["bounds"]))
        print((x+right)//2, (y+bottom)//2)
        sys.exit(0)
sys.exit(1)
