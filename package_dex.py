from pathlib import Path
import shutil,zipfile
r=Path(__file__).resolve().parent
shutil.copyfile(r/'build/base.apk',r/'build/unsigned.apk')
with zipfile.ZipFile(r/'build/unsigned.apk','a',compression=zipfile.ZIP_DEFLATED) as z:
 for p in sorted((r/'build/dex').glob('*.dex')):z.write(p,p.name)
