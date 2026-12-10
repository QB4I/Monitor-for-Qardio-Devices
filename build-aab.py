#!/usr/bin/env python3
"""Build a signed Android App Bundle from the exact canonical consumer APK."""
from __future__ import annotations
from pathlib import Path, PurePosixPath
import argparse
import difflib
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile

ROOT = Path(__file__).resolve().parent
BUNDLETOOL_NAME = "bundletool-all-1.18.3.jar"
BUNDLETOOL_SHA256 = "a099cfa1543f55593bc2ed16a70a7c67fe54b1747bb7301f37fdfd6d91028e29"
AAPT2_NAME = "aapt2-9.5.3-16666295"
AAPT2_SHA256 = "d0c30c343c61bfdc837abd02e195741dba7407bcb61ca34e037bcc1dc26ea06c"
DEFAULT_APK = ROOT / "artifacts" / "Monitor-for-Qardio-Devices-0.0.0.1-alpha-code53.apk"
DEFAULT_AAB = ROOT / "artifacts" / "Monitor-for-Qardio-Devices-0.0.0.1-alpha-code53.aab"


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            h.update(chunk)
    return h.hexdigest()


def require_hash(path: Path, expected: str) -> None:
    if not path.is_file():
        raise RuntimeError(f"Missing tool/input: {path}")
    got = sha256_file(path)
    if got != expected:
        raise RuntimeError(f"SHA-256 mismatch for {path.name}: expected {expected}, got {got}")


def run(args: list[str], *, env=None, log: Path | None = None) -> str:
    p = subprocess.run(args, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                       text=True, env=env, check=False)
    if log is not None:
        log.write_text(p.stdout, encoding="utf-8")
    if p.returncode:
        raise RuntimeError(f"Command failed ({p.returncode}): {' '.join(args)}\n{p.stdout[-5000:]}")
    return p.stdout


def zip_hashes(path: Path) -> dict[str, str]:
    result: dict[str, str] = {}
    with zipfile.ZipFile(path, "r") as z:
        bad = z.testzip()
        if bad:
            raise RuntimeError(f"ZIP CRC failure in {path.name}: {bad}")
        for info in z.infolist():
            if info.is_dir():
                continue
            name = info.filename
            p = PurePosixPath(name)
            if p.is_absolute() or "\\" in name or any(x in ("", ".", "..") for x in p.parts):
                raise RuntimeError(f"Unsafe ZIP entry path: {name!r}")
            if name in result:
                raise RuntimeError(f"Duplicate ZIP entry: {name}")
            result[name] = hashlib.sha256(z.read(info)).hexdigest()
    return result


def map_module_entry(name: str) -> str | None:
    if name.startswith("META-INF/") or name == "META-INF":
        return None
    if name == "AndroidManifest.xml":
        return "manifest/AndroidManifest.xml"
    if name == "resources.pb":
        return "resources.pb"
    if name.startswith(("res/", "assets/", "lib/")):
        return name
    if re.fullmatch(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex", name):
        return "dex/" + name
    if name == "classes.dex":
        return "dex/classes.dex"
    return "root/" + name


def make_module_zip(proto_apk: Path, module_zip: Path) -> dict[str, str]:
    mapped: dict[str, str] = {}
    with zipfile.ZipFile(proto_apk, "r") as src:
        bad = src.testzip()
        if bad:
            raise RuntimeError(f"Proto APK CRC failure: {bad}")
        for info in src.infolist():
            if info.is_dir():
                continue
            target = map_module_entry(info.filename)
            if target is None:
                continue
            if target in mapped:
                raise RuntimeError(f"Duplicate bundle module path: {target}")
            mapped[target] = hashlib.sha256(src.read(info)).hexdigest()
        required = {"manifest/AndroidManifest.xml", "resources.pb", "dex/classes.dex"}
        missing = sorted(required - mapped.keys())
        if missing:
            raise RuntimeError("Proto APK lacks required bundle entries: " + ", ".join(missing))
        with zipfile.ZipFile(module_zip, "w", compression=zipfile.ZIP_DEFLATED,
                             compresslevel=6, allowZip64=True) as out:
            for info in src.infolist():
                if info.is_dir():
                    continue
                target = map_module_entry(info.filename)
                if target is None:
                    continue
                out.writestr(target, src.read(info), compress_type=zipfile.ZIP_DEFLATED)
    return mapped


def manifest_semantics(aapt2: Path, apk: Path) -> list[str]:
    text = run([str(aapt2), "dump", "xmltree", str(apk), "--file", "AndroidManifest.xml"])
    lines = [re.sub(r" \(line=\d+\)", "", line).rstrip()
             for line in text.splitlines() if line.strip()]
    normalized: list[str] = []
    i = 0
    while i < len(lines):
        line = lines[i]
        stripped = line.strip()
        # AAPT2 reports Raw values for these legacy, un-namespaced platform attributes
        # on APK input, while bundletool serializes the same numeric values without Raw.
        if stripped.startswith("A: platformBuildVersionCode=") or stripped.startswith("A: platformBuildVersionName="):
            line = re.sub(r' \(Raw: "[^"]*"\)$', "", line)
            stripped = line.strip()
        # bundletool adds these exact base-module delivery records to a universal APK.
        # All other manifest elements and attributes remain part of the strict comparison.
        if stripped == "E: meta-data" and i + 2 < len(lines):
            name_line = lines[i + 1].strip()
            value_line = lines[i + 2].strip()
            if "com.android.dynamic.apk.fused.modules" in name_line and '="base" (Raw: "base")' in value_line:
                i += 3
                continue
            if "com.android.vending.splits" in name_line and ":resource(" in value_line and "=@0x" in value_line:
                i += 3
                continue
        normalized.append(line)
        i += 1
    return normalized


def resource_semantics(aapt2: Path, apk: Path) -> list[str]:
    text = run([str(aapt2), "dump", "resources", str(apk)])
    lines = text.splitlines()
    if lines and lines[0].strip().endswith("APK"):
        lines = lines[1:]
    return [line.rstrip() for line in lines if line.strip()]



def certificate_sha256_from_apk(apksigner: Path, apk: Path) -> str:
    text = run([str(apksigner), "verify", "--verbose", "--print-certs", str(apk)])
    m = re.search(r"Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F:]+)", text)
    if not m:
        raise RuntimeError("Could not read APK signer SHA-256 fingerprint")
    return m.group(1).replace(":", "").lower()


def certificate_sha256_from_aab(keytool: Path, aab: Path) -> str:
    text = run([str(keytool), "-printcert", "-jarfile", str(aab)])
    m = re.search(r"SHA256:\s*([0-9a-fA-F:]+)", text)
    if not m:
        raise RuntimeError("Could not read AAB signer SHA-256 fingerprint")
    return m.group(1).replace(":", "").lower()


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, default=DEFAULT_APK,
                        help="Canonical signed APK to package (default: consumer artifact)")
    parser.add_argument("--output", type=Path, default=DEFAULT_AAB,
                        help="New AAB path; existing files are never overwritten")
    parser.add_argument("--tool-dir", type=Path,
                        default=Path(os.environ.get("AAB_TOOL_DIR", ROOT / "release-tools" / "aab-tools")))
    parser.add_argument("--keystore", type=Path, default=ROOT / "signing" / "lab.p12")
    parser.add_argument("--password-file", type=Path, default=ROOT / "signing" / "password.txt")
    parser.add_argument("--alias", default="qardiocore-lab")
    args = parser.parse_args()

    apk = args.apk.resolve()
    output = args.output.resolve()
    tool_dir = args.tool_dir.resolve()
    keystore = args.keystore.resolve()
    password_file = args.password_file.resolve()
    if not apk.is_file() or not keystore.is_file() or not password_file.is_file():
        raise RuntimeError("Canonical APK or authorized signing input is missing")
    universal_artifact = output.with_name(output.stem + "-universal.apk")
    sidecars = (output.with_suffix(".build.json"), output.with_suffix(".bundletool-validate.txt"), output.with_suffix(".jarsigner-verify.txt"), universal_artifact)
    if output.exists() or any(p.exists() for p in sidecars):
        raise RuntimeError(f"Refusing to overwrite existing AAB or receipt: {output}")
    if not password_file.read_text(encoding="utf-8").strip():
        raise RuntimeError("Signing password file is empty")

    bundletool = tool_dir / BUNDLETOOL_NAME
    aapt2 = tool_dir / AAPT2_NAME
    jdk = ROOT / "tools" / "jdk-21.0.13+9" / "bin"
    os.environ["JAVA_HOME"] = str(jdk.parent.resolve())
    os.environ["PATH"] = str(jdk.resolve()) + os.pathsep + os.environ.get("PATH", "")
    jarsigner = jdk / "jarsigner"
    keytool = jdk / "keytool"
    java = jdk / "java"
    aapt = ROOT / "tools" / "build-tools-35" / "aapt"
    apksigner = ROOT / "tools" / "build-tools-35" / "apksigner"
    for path in (java, jarsigner, keytool, aapt, apksigner):
        if not path.is_file():
            raise RuntimeError(f"Missing required build tool: {path}")
    require_hash(bundletool, BUNDLETOOL_SHA256)
    require_hash(aapt2, AAPT2_SHA256)
    apk_cert = certificate_sha256_from_apk(apksigner, apk)
    original_entries = zip_hashes(apk)
    original_manifest = manifest_semantics(aapt2, apk)

    output.parent.mkdir(parents=True, exist_ok=True)
    (ROOT / "tmp").mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="qardio-aab-", dir=ROOT / "tmp") as temp_name:
        temp = Path(temp_name)
        proto_apk = temp / "input-proto.apk"
        module_zip = temp / "base.zip"
        unsigned_aab = temp / "unsigned.aab"
        signed_aab = temp / "signed.aab"
        apks_set = temp / "generated.apks"
        universal_apk = temp / "universal.apk"
        universal_proto = temp / "universal-proto.apk"

        run([str(aapt2), "convert", "--output-format", "proto", "-o",
             str(proto_apk), str(apk)])
        proto_entries = zip_hashes(proto_apk)
        original_resources = resource_semantics(aapt2, proto_apk)
        module_entries = make_module_zip(proto_apk, module_zip)

        # Conversion must preserve code and app-owned assets byte for byte.
        for name, digest in original_entries.items():
            if name.endswith(".dex") or name.startswith(("assets/", "lib/")):
                if proto_entries.get(name) != digest:
                    raise RuntimeError(f"AAPT2 conversion changed executable or asset payload: {name}")

        run([str(java), "-jar", str(bundletool), "build-bundle",
             "--modules=" + str(module_zip), "--output=" + str(unsigned_aab)])
        validate_log = temp / "bundletool-validate.txt"
        run([str(java), "-jar", str(bundletool), "validate",
             "--bundle=" + str(unsigned_aab)], log=validate_log)

        password = password_file.read_text(encoding="utf-8").strip()
        signer_env = os.environ.copy()
        signer_env["QARDIO_AAB_STOREPASS"] = password
        sign_log = temp / "jarsigner-sign.txt"
        run([str(jarsigner), "-keystore", str(keystore), "-storetype", "PKCS12",
             "-storepass:env", "QARDIO_AAB_STOREPASS", "-keypass:env", "QARDIO_AAB_STOREPASS",
             "-signedjar", str(signed_aab), str(unsigned_aab), args.alias],
            env=signer_env, log=sign_log)
        signer_env.pop("QARDIO_AAB_STOREPASS", None)
        verify_log = temp / "jarsigner-verify.txt"
        run([str(jarsigner), "-verify", "-verbose", "-certs", str(signed_aab)], log=verify_log)
        aab_cert = certificate_sha256_from_aab(keytool, signed_aab)
        if aab_cert != apk_cert:
            raise RuntimeError("AAB and canonical APK are signed by different certificates")

        run([str(java), "-jar", str(bundletool), "validate",
             "--bundle=" + str(signed_aab)], log=validate_log)
        apks_log = temp / "bundletool-build-apks.txt"
        run([str(java), "-jar", str(bundletool), "build-apks",
             "--bundle=" + str(signed_aab), "--output=" + str(apks_set),
             "--mode=universal", "--ks=" + str(keystore),
             "--ks-key-alias=" + args.alias,
             "--ks-pass=file:" + str(password_file),
             "--key-pass=file:" + str(password_file)], log=apks_log)
        with zipfile.ZipFile(apks_set, "r") as z:
            names = [n for n in z.namelist() if n == "universal.apk"]
            if len(names) != 1:
                raise RuntimeError("bundletool output did not contain exactly one universal.apk")
            universal_apk.write_bytes(z.read(names[0]))

        generated_entries = zip_hashes(universal_apk)
        generated_cert = certificate_sha256_from_apk(apksigner, universal_apk)
        if generated_cert != apk_cert:
            raise RuntimeError("Bundle-generated universal APK signer differs from canonical APK")
        for name, digest in original_entries.items():
            if name.endswith(".dex") or name.startswith(("assets/", "lib/")):
                if generated_entries.get(name) != digest:
                    raise RuntimeError(f"Bundle APK changed code or app-owned asset: {name}")

        original_badging = run([str(aapt), "dump", "badging", str(apk)])
        package_line = next((line for line in original_badging.splitlines() if line.startswith("package:")), "")
        if not all(token in package_line for token in ("name='org.qardiocore.lab'", "versionCode='53'", "versionName='0.0.0.1-alpha'")):
            raise RuntimeError("Input APK is not the expected consumer 0.0.0.1-alpha / code 53 artifact")
        if "targetSdkVersion:'36'" not in original_badging:
            raise RuntimeError("Input APK does not target API 36")
        generated_badging = run([str(aapt), "dump", "badging", str(universal_apk)])
        generated_manifest = manifest_semantics(aapt2, universal_apk)
        if original_manifest != generated_manifest:
            diff = "\n".join(difflib.unified_diff(
                original_manifest, generated_manifest, fromfile="canonical", tofile="bundle",
                lineterm=""))
            (output.parent / (output.stem + "-manifest-diff.txt")).write_text(diff + "\n", encoding="utf-8")
            raise RuntimeError("Bundle APK semantic manifest differs from canonical APK; see " +
                               str(output.parent / (output.stem + "-manifest-diff.txt")) + "\n" + diff[:5000])

        run([str(aapt2), "convert", "--output-format", "proto", "-o",
             str(universal_proto), str(universal_apk)])
        universal_proto_entries = zip_hashes(universal_proto)
        generated_resources = resource_semantics(aapt2, universal_proto)
        # bundletool adds its universal-delivery XML resource (referenced by the
        # exact com.android.vending.splits manifest record accepted above).
        normalized_resources = list(generated_resources)
        split_block = [
            line for line in normalized_resources
            if re.search(r"\btype xml id=[0-9a-fA-F]+ entryCount=1$", line.strip())
        ]
        if len(split_block) == 1:
            block_index = normalized_resources.index(split_block[0])
            candidate = normalized_resources[block_index:block_index + 3]
            if (len(candidate) == 3 and "xml/splits0" in candidate[1]
                    and "res/xml/splits0.xml" in candidate[2]):
                del normalized_resources[block_index:block_index + 3]
        if original_resources != normalized_resources:
            diff = "\n".join(difflib.unified_diff(
                original_resources, normalized_resources, fromfile="canonical resources",
                tofile="bundle resources", lineterm=""))
            (output.parent / (output.stem + "-resources-diff.txt")).write_text(diff + "\n", encoding="utf-8")
            raise RuntimeError("Bundle APK resource IDs or values differ from canonical APK; see " +
                               str(output.parent / (output.stem + "-resources-diff.txt")) + "\n" + diff[:5000])
        for prefix in ("res/", "assets/"):
            left = {n: h for n, h in proto_entries.items() if n.startswith(prefix)}
            right = {n: h for n, h in universal_proto_entries.items() if n.startswith(prefix)}
            if prefix == "res/" and "res/xml/splits0.xml" not in left:
                split_hash = right.pop("res/xml/splits0.xml", None)
                if split_hash is None:
                    raise RuntimeError("Bundle APK omitted bundletool's expected res/xml/splits0.xml")
            if left != right:
                raise RuntimeError(f"Bundle APK {prefix} payload differs from canonical APK")

        # Keep the bundle-generated APK for independent emulator validation.
        shutil.copyfile(signed_aab, output)
        shutil.copyfile(universal_apk, universal_artifact)
        receipt = {
            "format": "AAB build validation receipt v1",
            "apk": str(apk),
            "apk_sha256": sha256_file(apk),
            "aab": str(output),
            "aab_sha256": sha256_file(output),
            "universal_apk": str(universal_artifact),
            "universal_apk_sha256": sha256_file(universal_artifact),
            "bundletool_version": "1.18.3",
            "bundletool_sha256": BUNDLETOOL_SHA256,
            "aapt2_maven_version": "9.5.3-16666295",
            "aapt2_version_output": run([str(aapt2), "version"]).strip(),
            "aapt2_executable_sha256": AAPT2_SHA256,
            "manifest_semantic_line_count": len(original_manifest),
            "resource_semantic_line_count": len(original_resources),
            "apk_signer_certificate_sha256": apk_cert,
            "aab_signer_certificate_sha256": aab_cert,
            "universal_apk_signer_certificate_sha256": generated_cert,
            "classes_dex_sha256": {n: h for n, h in original_entries.items() if re.fullmatch(r"classes(?:[2-9]|[1-9][0-9]+)?\.dex", n) or n == "classes.dex"},
            "assets_count": sum(1 for n in original_entries if n.startswith("assets/")),
            "resource_entries_count": sum(1 for n in proto_entries if n.startswith("res/")),
            "module_entry_count": len(module_entries),
            "validation":  "bundletool validate, jarsigner verify, signer, full semantic manifest/resources, DEX/assets and res-file checks passed; allowed only bundletool base-module records and res/xml/splits0.xml",
            "store_upload": False,
            "published": False,
        }
        receipt_path = output.with_suffix(".build.json")
        receipt_path.write_text(json.dumps(receipt, indent=2) + "\n", encoding="utf-8")
        shutil.copyfile(validate_log, output.with_suffix(".bundletool-validate.txt"))
        shutil.copyfile(verify_log, output.with_suffix(".jarsigner-verify.txt"))
        print(json.dumps(receipt, indent=2))
    return 0


if __name__ == "__main__":
    try:
        raise SystemExit(main())
    except Exception as exc:
        print(f"AAB build failed: {exc}", file=sys.stderr)
        raise SystemExit(1)
