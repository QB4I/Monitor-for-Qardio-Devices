from pathlib import Path
root=Path(__file__).resolve().parents[2]
ui=(root/"src/org/qardiocore/lab/ProductUi.java").read_text()
links=(root/"src/org/qardiocore/lab/ProjectLinks.java").read_text()
start=ui.index("private void contactProject(){")
end=ui.index("\n",start)
method=ui[start:end]
for token in ("Intent.ACTION_SENDTO", "mailto:", "ProjectLinks.PUBLIC_CONTACT", "Intent.EXTRA_SUBJECT", "Monitor for Qardio Devices support", "Intent.createChooser"):
 assert token in method,token
assert "kubachilab@gmail.com" in links
print("CONTACT_INTENT_SOURCE_PASS: SENDTO, approved mailto contact, support subject and chooser; no Activity launched")
