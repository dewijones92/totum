import glob, xml.etree.ElementTree as E
cases = [c for f in glob.glob("**/build/test-results/**/*.xml", recursive=True) for c in E.parse(f).getroot().iter("testcase")]
print("RAN", len(cases), "SKIPPED", sum(1 for c in cases if c.findall("skipped")))
for c in cases:
    for x in c.findall("failure") + c.findall("error"):
        print("RED |", c.get("classname").split(".")[-1], "|", c.get("name"), "|", (x.get("message") or x.text or "")[:700].replace("\n", " "))
