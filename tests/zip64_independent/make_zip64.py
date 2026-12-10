import pathlib, zipfile, time, hashlib, json, sys
if len(sys.argv)!=3: raise SystemExit('usage: make_zip64.py SYNTHETIC_SESSION_ZIP OUTPUT_DIR')
src=pathlib.Path(sys.argv[1]);root=pathlib.Path(sys.argv[2]);root.mkdir(parents=True,exist_ok=True)
started=time.monotonic(); total=4*1024**3+65536
out=root/'synthetic-session-zip64.zip'
with zipfile.ZipFile(src) as original, zipfile.ZipFile(out,'w',compression=zipfile.ZIP_DEFLATED,compresslevel=1,allowZip64=True) as z:
    for i in original.infolist(): z.writestr(i.filename,original.read(i))
    with z.open('synthetic-large-payload.bin','w',force_zip64=True) as w:
        block=bytes(65536)
        for _ in range(total//len(block)): w.write(block)
sha=hashlib.sha256()
with out.open('rb') as f:
    for b in iter(lambda:f.read(1024*1024),b''):sha.update(b)
print(json.dumps(dict(path=str(out),uncompressed_payload=total,archive_bytes=out.stat().st_size,sha256=sha.hexdigest(),generation_seconds=time.monotonic()-started,synthetic=True),indent=2),flush=True)

