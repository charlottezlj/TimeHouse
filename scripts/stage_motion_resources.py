#!/usr/bin/env python3
"""Build-only resource selection. No edits to source media or approval records."""
import argparse
import hashlib
import json
import re
import shutil
from pathlib import Path
from zipfile import ZipFile

MAIN = Path(__file__).resolve().parents[1] / "app/src/main"
ASSETS = MAIN / "assets"
RES = MAIN / "res"
CANDIDATES = ASSETS / "motion_candidates"


def sha(data):
    return hashlib.sha256(data).hexdigest()


def require(ok, message):
    if not ok:
        raise ValueError(message)


def check_candidates():
    index = json.loads((CANDIDATES / "index.json").read_text(encoding="utf-8"))
    ids = set()
    expected = {"index.json"}
    licenses = {"Flow": "CC0-1.0", "Workout Guide": "CC-BY-SA-4.0", "wger": "CC-BY-SA-4.0"}
    for item in index:
        key = item["local_id"]
        require(key not in ids and re.fullmatch(r"[a-z0-9_]+", key), f"Duplicate or invalid candidate {key}")
        ids.add(key)
        require(item["license"] == licenses[item["provider"]], f"Missing candidate license {key}")
        require(len(item["frames"]) == (1 if item["provider"] == "wger" else 3), f"Invalid pose count {key}")
        digests = set()
        for number, frame in enumerate(item["frames"]):
            file = frame["file"]
            require(file == f"{key}_{number}.png" and file not in expected, f"Unexpected pose file {file}")
            require(frame["source"].startswith("https://") and re.fullmatch(r"[0-9a-f]{64}", frame["source_sha256"]),
                    f"Invalid provenance {file}")
            digest = sha((CANDIDATES / file).read_bytes())
            require(frame["sha256"] == digest and digest not in digests, f"Changed or duplicate pose {file}")
            expected.add(file)
            digests.add(digest)
    require({p.name for p in CANDIDATES.iterdir() if not p.name.startswith(".")} == expected,
            "Unregistered files in candidate gallery")


def select(mode):
    ledger = json.loads((ASSETS / "exercise_reviews.json").read_text(encoding="utf-8"))
    definitions = (ASSETS / "exercises_1324.json").read_bytes()
    require(ledger["dataset_sha256"] == sha(definitions), "Exercise review dataset changed")
    lookup = {"dataset_1324_" + row["id"]: row["media"] for row in json.loads(definitions)["exercises"]}
    # The source catalog also contains duplicate files under unreviewed aliases.
    # Keep only the referenced path when the reviewed record is an imported item.
    selected = {}
    seed_hashes = set()
    for row in ledger["reviewed"]:
        if row["id"] in lookup:
            name = lookup[row["id"]]
            require(re.fullmatch(r"raw:[a-z0-9_]+", name), "Invalid raw resource " + name)
            selected[name[4:] + ".webp"] = row["media_sha256"]
        else:
            # Seed definitions live in Java. Their approved hashes identify the required files.
            seed_hashes.add(row["media_sha256"])
    if mode == "full" or seed_hashes:
        for path in (RES / "raw").glob("*motion_*.webp"):
            digest = sha(path.read_bytes())
            if mode == "full" or digest in seed_hashes:
                selected.setdefault(path.name, digest)
    require(seed_hashes <= set(selected.values()), "Reviewed seed motion missing or changed")
    for name, digest in selected.items():
        require(sha((RES / "raw" / name).read_bytes()) == digest, "Reviewed motion mismatch for " + name)
    return selected


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--mode", choices=("reviewed", "full"), default="reviewed")
    action = parser.add_mutually_exclusive_group(required=True)
    action.add_argument("--stage", type=Path)
    action.add_argument("--check-apk", type=Path)
    args = parser.parse_args()
    check_candidates()
    selected = select(args.mode)
    if args.stage:
        # Build tools only see a fresh staging directory. The complete catalog stays in Git.
        def ignore(directory, names):
            if Path(directory) != RES / "raw":
                return []
            return [n for n in names if n.endswith(".webp") and "motion_" in n and n not in selected]
        shutil.copytree(RES, args.stage, ignore=ignore)
    else:
        with ZipFile(args.check_apk) as apk:
            actual = {Path(n).name: sha(apk.read(n)) for n in apk.namelist()
                      if n.startswith("res/raw/") and n.endswith(".webp") and "motion_" in n}
            require(actual == selected, "Packaged motion inventory or SHA-256 mismatch")
            for file in CANDIDATES.iterdir():
                if file.is_file() and not file.name.startswith("."):
                    require(apk.read("assets/motion_candidates/" + file.name) == file.read_bytes(),
                            "Packaged candidate mismatch for " + file.name)
    print(f"Motion media ({args.mode}): {len(selected)} verified resources")


if __name__ == "__main__":
    main()
