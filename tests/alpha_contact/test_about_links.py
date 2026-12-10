from pathlib import Path
root = Path(__file__).resolve().parents[2]
ui = (root / "src/org/qardiocore/lab/ProductUi.java").read_text(encoding="utf-8")
links = (root / "src/org/qardiocore/lab/ProjectLinks.java").read_text(encoding="utf-8")
about = ui[ui.index("private void about(){"):].split("\n", 1)[0]
for token in ("Website", "ProjectLinks.WEBSITE", "Source code on GitHub", "ProjectLinks.SOURCE", "ProjectLinks.PUBLIC_CONTACT", "installedVersionCode()", "a.productVersion()", "Open-source license", "ConsumerCopy.INDEPENDENT"):
    assert token in about, token
for url in ("https://qb4ilab.com", "https://github.com/QB4I/Monitor-for-Qardio"):
    assert url in links, url
print("ABOUT_LINKS_SOURCE_PASS: approved links and installed version fields; no Android navigation executed")
