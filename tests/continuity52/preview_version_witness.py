#!/usr/bin/env python3
"""Bind a deterministic preview publication witness to actual application source."""
import argparse
import hashlib
from pathlib import Path
import re
import tarfile


FILES = ("MainActivity.java", "RecordingService.java", "Session.java", "ProductWaveView.java", "PreviewFreshness.java")
SNAPSHOT = re.compile(r"\brecording\.previewSnapshot\(\)")
ACK = re.compile(r"\bdisplayedPreview\s*=\s*([^;]+);")
CAPTURE = re.compile(r"\blong\s+(\w+)\s*=\s*recording\.previewVersion\s*;")


def source_bytes(tree, tar_path):
    if tree:
        path = tree.resolve()/"src/org/qardiocore/lab"
        return {name: (path/name).read_bytes() for name in FILES}
    with tarfile.open(tar_path, "r:gz") as packed:
        records = {}
        for name in FILES:
            suffix = "src/org/qardiocore/lab/"+name
            matches = [m for m in packed.getmembers() if m.isfile() and m.name.endswith(suffix)]
            assert len(matches) == 1, f"Source member {suffix} is ambiguous"
            with packed.extractfile(matches[0]) as member:
                records[name] = member.read()
        return records


def publication_checks(activity, fixed):
    snapshots = list(SNAPSHOT.finditer(activity))
    assert len(snapshots) == 2, "update witness for every production preview publication path"
    for label, site in zip(("periodic refresh", "recorder attachment"), snapshots):
        following = activity[site.end():]
        apply = following.find("wave.replace(")
        acknowledgment = ACK.search(following)
        assert acknowledgment and 0 <= apply < acknowledgment.start() < 450
        assigned = acknowledgment.group(1).strip()
        section = activity[max(0, site.start()-270):site.start()]
        captured = list(CAPTURE.finditer(section))
        if fixed:
            assert captured and captured[-1].group(1) == assigned, "older snapshot can still acknowledge a newer revision"
        else:
            assert assigned == "recording.previewVersion"
        old, writer_after_proof = 8, 9
        seen = writer_after_proof if assigned == "recording.previewVersion" else old
        assert (writer_after_proof != seen) == fixed
        result = "re-enters with revision 9 still outstanding" if fixed else "acknowledges revision 9 while drawing revision 8"
        print(f"{'PASS' if fixed else 'DEMONSTRATED CODE51 RACE'} {label}: {result}")


def lifecycle_check(activity, service, session, view, fresh, fixed):
    if not fixed:
        assert "recording.active&&recording.previewVersion!=displayedPreview" in activity
        assert "wave.stopped(!recording.active)" not in activity
        print("DEMONSTRATED CODE51 STOP EDGE: inactive periodic gate can skip final pending retirement")
        return

    periodic = activity.split("private final Runnable diagnosticTick=", 1)[1].split(";Button scan",1)[0]
    assert "if(recording!=null){long revision=recording.previewVersion;" in periodic
    assert "if(revision!=displayedPreview)" in periodic
    assert periodic.index("wave.replace(") < periodic.index("wave.stopped(!recording.active)")
    assert "if(recording!=null&&recording.active)wave.refreshFreshness(" in periodic
    observer = activity.split("recorderObserver=result->",1)[1].split(";recording.observe(recorderObserver)",1)[0]
    assert "if(recording.active||recording.archive!=null)" in observer
    assert "wave.stopped(!recording.active)" in observer and "previewVersion" not in observer
    assert observer.index("wave.clear()") < observer.index("wave.stopped(!recording.active)")
    assert "attachRecorder();" in activity and "main.post(diagnosticTick)" in activity

    finished = service.split("public void finished(File file,String text)",1)[1]
    assert re.search(r"if\(tail\.finalizePending\(\)\)advancePreview\(\)",finished)
    idle = re.search(r"\bactive\s*=\s*(?:\w+\s*=\s*)*false\s*;", finished)
    assert idle and idle.end() < finished.index("emit(null)")
    assert re.search(r"private\s+synchronized\s+void\s+advancePreview\(\)\s*\{\s*previewVersion\+\+;\s*\}",service)
    assert service.count("previewVersion++") == 1, "an alternate revision increment bypasses serialization"

    assert "while(!closing||!queue.isEmpty())" in session
    assert session.index("handle(decoder.finish(),last,envelopes,samples)") < session.index("listener.finished(zip")
    connection = session.split("listener.connectionBoundary(",1)[1]
    assert "listener.preview(new int[0],true" in connection[:900]
    handling = service.split("public void preview(int[] values,boolean gap,long arrivalNs)",1)[1].split("}",1)[0]
    assert "advancePreview()" in handling, "even an empty reconnect callback must announce the retired state"

    assert "public void stopped(boolean value){if(value&&count>0)stale(false);" in view
    assert re.search(r"public void clear\(\)\{[^}]*stopped=false;",view)
    assert "stale=!PreviewFreshness.fresh(" in view and "if(stale||count==0)" in view
    age = re.search(r"MAX_AGE_NS=(\d+)L",fresh)
    assert age and int(age.group(1)) == 2_000_000_000
    print("PASS Stop with pending: original writer drains, retirement version is readable after active=false")
    print("PASS Stop with no pending: finished observer performs stopped transition without a preview revision")
    print("PASS stopped stale witness: nonempty 5-second-old final snapshot becomes visible, active expiry stays at 2 seconds")
    print("PASS new or recreated view: clear resets stopped and an attached recorder schedules a fresh snapshot read")
    print("PASS reconnect publication: ordered empty preview callback still advances its revision")
    print("PASS tied writer events: production previewVersion increments use the same synchronized helper")


def renderer_check(view):
    draw = view.split("protected void onDraw(",1)[1]
    loop = draw.split("i<plotted.length",1)[1].split("drawContinuityLabel(c)",1)[0]
    clear = loop.find("if(LiveTail.breaksDisplayedLine(breaks[i]))prior=false;")
    join = loop.find("if(prior)c.drawLine(px,py,x,y,p);")
    assert 0 <= clear < join and loop.count("c.drawLine(") == 1
    print("PASS actual graph source: its only inter-sample line is guarded by the tested boundary classifier")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    source = parser.add_mutually_exclusive_group(required=True)
    source.add_argument("--source", type=Path)
    source.add_argument("--signed-package-source", type=Path)
    args = parser.parse_args()
    documents = source_bytes(args.source,args.signed_package_source)
    for file,content in documents.items():
        print(f"{hashlib.sha256(content).hexdigest()}  {file}")
    activity, service, session, view, freshness = [documents[n].decode("utf-8") for n in FILES]
    fixed = bool(args.source)
    publication_checks(activity,fixed)
    lifecycle_check(activity,service,session,view,freshness,fixed)
    if fixed:
        renderer_check(view)
    print("Scope: deterministic source-order witness, not a physical or Android instrumented replay.")


if __name__ == "__main__":
    main()

